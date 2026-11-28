package com.nuvio.app.features.caliumnotifications

import com.nuvio.app.features.caliumcontent.CaliumContentIds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Local notification poller for the Calium shell.
 *
 * Session rule: every poll captures an immutable [CaliumNotificationSessionFence] (account id,
 * bearer token and a local session epoch) before its first suspension. Every signed call and
 * every side effect after a suspension re-checks the fence; a stale poll returns without saving
 * seen state, presenting a notification, enqueueing a download, or publishing UI state. The auth
 * state collector increments the epoch, drops the active fence and cancels foreground work on
 * logout, expiry or account switch.
 *
 * Cancellation rule: [CancellationException] is always rethrown. Only ordinary failures are
 * converted to `Result.failure`/skipped work; a cancelled sync must stay cancelled.
 *
 * Account fencing: state is stored under `calium.notifications.<accountId>` and favorites are
 * read for the captured account only. No side effect is ever attributed to the current session
 * merely because it is the current session when the effect runs.
 *
 * Flood control: episode notifications and auto-download use a first-poll baseline; each poll
 * shows at most [socialBurstLimit] social rows and [episodeBurstLimit] episodes; auto-download
 * queues at most [autoDownloadBurstLimit] episode per cycle.
 */
internal class CaliumNotificationsRepository(
    private val api: CaliumNotificationsApi,
    private val sessionSource: CaliumNotificationSessionSource,
    private val storage: CaliumNotificationStorage,
    private val presenter: CaliumNotificationPresenter,
    private val text: CaliumNotificationTextProvider,
    private val autoDownload: CaliumAutoDownloadSink,
    private val favorites: suspend (accountId: String) -> List<String>,
    private val nowEpochMs: () -> Long,
    private val scope: CoroutineScope,
    private val socialBurstLimit: Int = 4,
    private val episodeBurstLimit: Int = 4,
    private val autoDownloadBurstLimit: Int = 1,
    private val permissionRetryMs: Long = 10 * 60 * 1000L,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val mutex = Mutex()
    private val _state = MutableStateFlow(CaliumNotificationUiState())
    val state: StateFlow<CaliumNotificationUiState> = _state.asStateFlow()

    private var sessionJob: Job? = null
    private var foregroundJob: Job? = null
    private var observed: ObservedSession? = null
    private var epoch = 0L
    private var activeFence: CaliumNotificationSessionFence? = null
    private var lastPermissionAttemptAtEpochMs: Long? = null

    private data class ObservedSession(
        val status: CaliumNotificationSessionStatus,
        val accountId: String?,
    )

    init {
        // Adopt the current auth state without advancing the epoch. The first collector emission
        // is then a no-op instead of racing the first sync cycle and aborting it.
        observed = sessionSource.state.value.toObserved()
    }

    /** Starts the auth observer. Idempotent. */
    fun start() {
        if (sessionJob?.isActive == true) return
        sessionJob = scope.launch {
            sessionSource.state.collect { state -> onSessionState(state) }
        }
    }

    fun stop() {
        sessionJob?.cancel()
        sessionJob = null
        foregroundJob?.cancel()
        foregroundJob = null
        observed = null
        activeFence = null
        epoch++
    }

    /**
     * Called by the account sync coordinator after a successful cycle. [accountId] is the
     * account that cycle belonged to; a late hook after another login is ignored.
     */
    suspend fun onSyncCompleted(accountId: String) {
        val expected = accountId.trim().takeIf { it.isNotEmpty() } ?: return
        val fence = captureFence(expected) ?: run {
            clearForCurrentState()
            return
        }
        mutex.withLock { pollFenced(fence) }
    }

    /** Manual foreground refresh; never calls the API while signed out or expired. */
    fun onForeground() {
        foregroundJob?.cancel()
        foregroundJob = scope.launch {
            val fence = captureFence(expectedAccountId = null) ?: return@launch
            mutex.withLock { pollFenced(fence) }
        }
    }

    /** Suspending refresh used by tests and composition code; fenced like any other poll. */
    suspend fun refresh() {
        val fence = captureFence(expectedAccountId = null) ?: return
        mutex.withLock { pollFenced(fence) }
    }

    /**
     * Enabling asks for notification permission before persisting the setting. Denial keeps the
     * setting off. The poller never prompts on its own, so a fresh install does not show a
     * startup permission dialog; this matches the explicit Nuvio notifications setting.
     */
    suspend fun setNotificationsEnabled(enabled: Boolean): Boolean {
        val fence = captureFence(expectedAccountId = null) ?: return false
        if (!enabled) {
            return updateState(fence) { current -> current.copy(notificationsEnabled = false) }
        }
        val granted = authorizedOrRequest(fence, forceRequest = true) ?: return false
        if (!granted) {
            publishPermission(fence, permissionGranted = false)
            return false
        }
        return updateState(fence) { current -> current.copy(notificationsEnabled = true) }
    }

    /**
     * Enabling resets the auto-download baseline, so episodes already on the latest page are not
     * downloaded in a burst. The next poll records the baseline.
     */
    suspend fun setAutoDownloadEnabled(enabled: Boolean): Boolean {
        val fence = captureFence(expectedAccountId = null) ?: return false
        return updateState(fence) { current ->
            current.copy(
                autoDownloadEnabled = enabled,
                autoDownloadBaselineReady = if (enabled) false else current.autoDownloadBaselineReady,
            )
        }
    }

    suspend fun requestPermission(): Boolean {
        val fence = captureFence(expectedAccountId = null) ?: return false
        val granted = authorizedOrRequest(fence, forceRequest = true) ?: return false
        publishPermission(fence, permissionGranted = granted)
        return granted
    }

    private suspend fun onSessionState(state: CaliumNotificationSessionState) {
        val next = state.toObserved()
        if (observed == next) return
        observed = next
        val active = activeFence
        val sameAsActive = active != null &&
            next.status == CaliumNotificationSessionStatus.SignedIn &&
            next.accountId == active.accountId &&
            sessionSource.currentSession()?.let { session ->
                session.accountId == active.accountId && session.token == active.token
            } == true
        if (sameAsActive) return

        epoch++
        activeFence = null
        foregroundJob?.cancel()
        foregroundJob = null

        if (next.status != CaliumNotificationSessionStatus.SignedIn || next.accountId == null) {
            _state.value = CaliumNotificationUiState(accountId = state.accountId)
            return
        }
        val stored = loadState(next.accountId)
        _state.value = CaliumNotificationUiState(
            accountId = next.accountId,
            notificationsEnabled = stored.notificationsEnabled,
            autoDownloadEnabled = stored.autoDownloadEnabled,
            permissionGranted = currentPermission(),
        )
    }

    /**
     * Captures the current session. When [expectedAccountId] is set, a different active account
     * means the hook is stale and nothing may run.
     */
    private suspend fun captureFence(expectedAccountId: String?): CaliumNotificationSessionFence? {
        val state = sessionSource.state.value
        if (state.status != CaliumNotificationSessionStatus.SignedIn) return null
        val session = sessionSource.currentSession() ?: return null
        if (session.accountId.isBlank() || session.token.isBlank()) return null
        if (expectedAccountId != null && session.accountId != expectedAccountId) return null
        if (state.accountId != null && state.accountId != session.accountId) return null
        return CaliumNotificationSessionFence(
            accountId = session.accountId,
            token = session.token,
            generation = session.generation,
            epoch = epoch,
        )
    }

    /** True only while the exact captured session is still the signed-in one. */
    private suspend fun isCurrent(fence: CaliumNotificationSessionFence): Boolean {
        if (epoch != fence.epoch) return false
        val state = sessionSource.state.value
        if (state.status != CaliumNotificationSessionStatus.SignedIn) return false
        if (state.accountId != null && state.accountId != fence.accountId) return false
        val session = sessionSource.currentSession() ?: return false
        return session.accountId == fence.accountId &&
            session.token == fence.token &&
            session.generation == fence.generation
    }

    private fun clearForCurrentState() {
        val state = sessionSource.state.value
        if (state.status != CaliumNotificationSessionStatus.SignedIn) {
            _state.value = CaliumNotificationUiState(accountId = state.accountId)
        }
    }

    private suspend fun pollFenced(fence: CaliumNotificationSessionFence) {
        if (!isCurrent(fence)) return
        activeFence = fence
        var next = loadState(fence.accountId)
        publish(fence, next, permissionGranted = currentPermission(), error = null)

        val notificationsOn = next.notificationsEnabled
        val autoDownloadOn = next.autoDownloadEnabled
        if (!notificationsOn && !autoDownloadOn) return

        // Status-only: polling never asks for permission, even when a previously enabled account
        // has had it revoked. Only the explicit settings action requests it.
        val authorized = currentPermission()
        var error: String? = null

        if (notificationsOn && isCurrent(fence)) {
            val result = guarded { api.notifications(fence.token) }
            if (!isCurrent(fence)) return
            error = result.exceptionOrNull()?.notificationMessage()
            result.getOrNull()?.let { items ->
                next = processSocial(fence, next, items, authorized)
            }
            if (!isCurrent(fence)) return
        }

        if ((next.notificationsEnabled || next.autoDownloadEnabled) && isCurrent(fence)) {
            val favoriteResult = guarded { favorites(fence.accountId) }
            if (!isCurrent(fence)) return
            if (error == null) error = favoriteResult.exceptionOrNull()?.notificationMessage()
            val favoriteIds = favoriteResult.getOrNull()
                .orEmpty()
                .mapNotNull { it.trim().takeIf(String::isNotEmpty) }
                .toSet()
            if (favoriteIds.isNotEmpty()) {
                val result = guarded { api.latestEpisodes(fence.token) }
                if (!isCurrent(fence)) return
                if (error == null) error = result.exceptionOrNull()?.notificationMessage()
                result.getOrNull()?.let { latest ->
                    next = processReleases(
                        fence = fence,
                        state = next,
                        releases = latest.filter { it.animeId in favoriteIds },
                        authorized = authorized,
                    )
                }
            }
        }

        if (!isCurrent(fence)) return
        saveState(fence.accountId, next)
        if (!isCurrent(fence)) return
        publish(fence, next, permissionGranted = authorized, error = error, polledAt = nowEpochMs())
    }

    private suspend fun processSocial(
        fence: CaliumNotificationSessionFence,
        state: CaliumNotificationAccountState,
        items: List<CaliumSocialNotice>,
        authorized: Boolean,
    ): CaliumNotificationAccountState {
        val unread = items.filter { notice ->
            notice.unread && notice.id.isNotBlank() && notice.type != NEW_EPISODE_TYPE
        }
        if (unread.isEmpty()) return state

        val seen = state.seenSocialIds.toSet()
        unread
            .filterNot { it.id in seen }
            .take(socialBurstLimit)
            .forEach { notice ->
                if (!isCurrent(fence)) return state
                if (!authorized) return@forEach
                val copy = guarded { text.social(notice) }.getOrNull() ?: return@forEach
                if (!isCurrent(fence)) return state
                showCurrent(
                    fence = fence,
                    request = CaliumLocalNotification(
                        key = notificationKey(fence.accountId, "social-${notice.id}"),
                        channel = CaliumNotificationChannel.SOCIAL,
                        title = copy.title,
                        body = copy.body,
                        deepLinkUrl = socialDeepLink(notice),
                    ),
                )
                if (!isCurrent(fence)) return state
            }

        // Mark the whole unread page seen even when the burst limit hides older rows: they remain
        // unread in the social screen, but a later poll must not replay them one by one.
        return state.copy(
            seenSocialIds = appendSeen(state.seenSocialIds, unread.map(CaliumSocialNotice::id)),
        )
    }

    private suspend fun processReleases(
        fence: CaliumNotificationSessionFence,
        state: CaliumNotificationAccountState,
        releases: List<CaliumEpisodeRelease>,
        authorized: Boolean,
    ): CaliumNotificationAccountState {
        if (releases.isEmpty()) return state
        var next = state
        val currentKeys = releases.map(CaliumEpisodeRelease::key)

        if (next.notificationsEnabled) {
            if (!next.episodeBaselineReady) {
                next = next.copy(
                    seenEpisodeKeys = appendSeen(next.seenEpisodeKeys, currentKeys),
                    episodeBaselineReady = true,
                )
            } else {
                val unseen = releases.filterNot { it.key in next.seenEpisodeKeys }
                if (authorized) {
                    unseen.take(episodeBurstLimit).forEach { release ->
                        if (!isCurrent(fence)) return state
                        val copy = guarded { text.episode(release) }.getOrNull() ?: return@forEach
                        if (!isCurrent(fence)) return state
                        showCurrent(
                            fence = fence,
                            request = CaliumLocalNotification(
                                key = notificationKey(fence.accountId, "episode-${release.key}"),
                                channel = CaliumNotificationChannel.EPISODES,
                                title = copy.title,
                                body = copy.body,
                                deepLinkUrl = episodeDeepLink(release),
                                imageUrl = release.poster,
                            ),
                        )
                        if (!isCurrent(fence)) return state
                    }
                }
                next = next.copy(
                    seenEpisodeKeys = appendSeen(next.seenEpisodeKeys, currentKeys),
                )
            }
        }

        if (next.autoDownloadEnabled) {
            if (!next.autoDownloadBaselineReady) {
                next = next.copy(
                    autoDownloadAttemptedKeys = appendSeen(next.autoDownloadAttemptedKeys, currentKeys),
                    autoDownloadBaselineReady = true,
                )
            } else {
                val candidates = releases.filterNot { it.key in next.autoDownloadAttemptedKeys }
                if (candidates.isNotEmpty()) {
                    candidates.take(autoDownloadBurstLimit).forEach { release ->
                        if (!isCurrent(fence)) return state
                        guarded {
                            autoDownload.download(release) { isCurrent(fence) }
                        }
                        if (!isCurrent(fence)) return state
                    }
                    // Mark every candidate, not only the burst: a later poll must not turn a
                    // backlog into a download flood one episode at a time.
                    next = next.copy(
                        autoDownloadAttemptedKeys = appendSeen(
                            next.autoDownloadAttemptedKeys,
                            candidates.map(CaliumEpisodeRelease::key),
                        ),
                    )
                }
            }
        }

        return next
    }

    private suspend fun showCurrent(
        fence: CaliumNotificationSessionFence,
        request: CaliumLocalNotification,
    ) {
        if (!isCurrent(fence)) return
        guarded { presenter.show(request) }
    }

    private suspend fun updateState(
        fence: CaliumNotificationSessionFence,
        transform: (CaliumNotificationAccountState) -> CaliumNotificationAccountState,
    ): Boolean = mutex.withLock {
        if (!isCurrent(fence)) return false
        val current = loadState(fence.accountId)
        val next = transform(current)
        if (next != current) {
            activeFence = fence
            saveState(fence.accountId, next)
            if (!isCurrent(fence)) return@withLock false
            publish(
                fence = fence,
                accountState = next,
                permissionGranted = currentPermission(),
                error = null,
                polledAt = _state.value.lastPolledAtEpochMs,
            )
        }
        true
    }

    private suspend fun authorizedOrRequest(
        fence: CaliumNotificationSessionFence,
        forceRequest: Boolean = false,
    ): Boolean? {
        if (!isCurrent(fence)) return null
        if (currentPermission()) return true
        val now = nowEpochMs()
        val lastAttempt = lastPermissionAttemptAtEpochMs
        if (!forceRequest && lastAttempt != null && now - lastAttempt < permissionRetryMs) {
            return false
        }
        lastPermissionAttemptAtEpochMs = now
        val granted = try {
            presenter.requestAuthorization()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Throwable) {
            false
        }
        if (!isCurrent(fence)) return null
        return granted
    }

    private suspend fun currentPermission(): Boolean = try {
        presenter.notificationsAuthorized()
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (_: Throwable) {
        false
    }

    private suspend fun publishPermission(
        fence: CaliumNotificationSessionFence,
        permissionGranted: Boolean,
    ) {
        if (!isCurrent(fence)) return
        activeFence = fence
        publish(
            fence = fence,
            accountState = loadState(fence.accountId),
            permissionGranted = permissionGranted,
            error = null,
            polledAt = _state.value.lastPolledAtEpochMs,
        )
    }

    private fun publish(
        fence: CaliumNotificationSessionFence,
        accountState: CaliumNotificationAccountState,
        permissionGranted: Boolean,
        error: String?,
        polledAt: Long? = null,
    ) {
        if (activeFence != null && activeFence != fence) return
        _state.value = CaliumNotificationUiState(
            accountId = fence.accountId,
            notificationsEnabled = accountState.notificationsEnabled,
            autoDownloadEnabled = accountState.autoDownloadEnabled,
            permissionGranted = permissionGranted,
            lastPolledAtEpochMs = polledAt,
            lastError = error,
        )
    }

    private fun loadState(accountId: String): CaliumNotificationAccountState {
        val raw = storage.load(storageKey(accountId)).orEmpty()
        if (raw.isBlank()) return CaliumNotificationAccountState()
        return runCatching {
            json.decodeFromString<CaliumNotificationAccountState>(raw)
        }.getOrDefault(CaliumNotificationAccountState())
    }

    private fun saveState(accountId: String, state: CaliumNotificationAccountState) {
        // Persistence is synchronous; the caller re-checks the fence immediately before calling
        // this so a stale poll cannot write another account's seen state.
        runCatching {
            storage.save(storageKey(accountId), json.encodeToString(state))
        }
    }

    private suspend fun <T> guarded(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (error: Throwable) {
        Result.failure(error)
    }

    private fun storageKey(accountId: String): String = "calium.notifications.$accountId"

    private fun notificationKey(accountId: String, suffix: String): String =
        "calium-$accountId-$suffix"

    private fun socialDeepLink(notice: CaliumSocialNotice): String {
        if (notice.type != INVITE_TYPE && notice.type != OFFLINE_INVITE_TYPE) {
            return CALIUM_SOCIAL_DEEP_LINK
        }
        val code = notice.payloadString("roomCode") ?: return CALIUM_SOCIAL_DEEP_LINK
        if (code.length !in 4..12) return CALIUM_SOCIAL_DEEP_LINK
        if (!code.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' }) {
            return CALIUM_SOCIAL_DEEP_LINK
        }
        return "calium://room/$code"
    }

    private fun episodeDeepLink(release: CaliumEpisodeRelease): String =
        "nuvio://meta?type=series&id=${CaliumContentIds.contentId(release.animeId)}"

    private fun Throwable.notificationMessage(): String =
        message?.takeIf { it.isNotBlank() } ?: "Calium notifications could not be refreshed"

    private fun appendSeen(current: List<String>, added: List<String>): List<String> {
        if (added.isEmpty()) return current
        val merged = LinkedHashSet<String>(current.size + added.size)
        current.forEach(merged::add)
        added.forEach { value ->
            if (value.isNotBlank()) {
                merged.remove(value)
                merged.add(value)
            }
        }
        return merged.toList().takeLast(MAX_TRACKED_KEYS)
    }

    private fun CaliumNotificationSessionState.toObserved(): ObservedSession =
        ObservedSession(
            status = status,
            accountId = if (status == CaliumNotificationSessionStatus.SignedIn) accountId else null,
        )

    private companion object {
        const val CALIUM_SOCIAL_DEEP_LINK = "calium://social"
        const val NEW_EPISODE_TYPE = "new_episode"
        const val INVITE_TYPE = "invite"
        const val OFFLINE_INVITE_TYPE = "offline_invite"
        const val MAX_TRACKED_KEYS = 800
    }
}
