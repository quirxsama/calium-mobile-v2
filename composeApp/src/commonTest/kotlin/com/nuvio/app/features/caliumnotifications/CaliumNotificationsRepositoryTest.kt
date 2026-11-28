package com.nuvio.app.features.caliumnotifications

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class CaliumNotificationsRepositoryTest {

    private class FakeStorage : CaliumNotificationStorage {
        val values = mutableMapOf<String, String>()

        override fun load(key: String): String? = values[key]

        override fun save(key: String, value: String) {
            values[key] = value
        }
    }

    private class FakeSessionSource(
        initialStatus: CaliumNotificationSessionStatus = CaliumNotificationSessionStatus.SignedOut,
        initialAccountId: String? = null,
        initialToken: String? = null,
    ) : CaliumNotificationSessionSource {
        private val _state = MutableStateFlow(
            CaliumNotificationSessionState(initialStatus, initialAccountId),
        )
        override val state: StateFlow<CaliumNotificationSessionState> = _state

        private var generation = 1L
        private var transitionInFlight = false
        var session: CaliumNotificationSession? =
            if (initialStatus == CaliumNotificationSessionStatus.SignedIn &&
                initialAccountId != null && initialToken != null
            ) {
                CaliumNotificationSession(initialAccountId, initialToken, generation)
            } else {
                null
            }

        override suspend fun currentSession(): CaliumNotificationSession? {
            if (transitionInFlight) return null
            return session?.copy(generation = generation)
        }

        fun signIn(accountId: String, token: String) {
            transitionInFlight = false
            generation++
            session = CaliumNotificationSession(accountId, token, generation)
            _state.value = CaliumNotificationSessionState(
                CaliumNotificationSessionStatus.SignedIn,
                accountId,
            )
        }

        /** Simulates sign-out intent before the remote logout returns and state flips. */
        fun invalidateCredential() {
            generation++
            transitionInFlight = true
        }

        fun signOut() {
            transitionInFlight = false
            generation++
            session = null
            _state.value = CaliumNotificationSessionState(CaliumNotificationSessionStatus.SignedOut)
        }

        fun expire(accountId: String) {
            transitionInFlight = false
            generation++
            session = null
            _state.value = CaliumNotificationSessionState(
                CaliumNotificationSessionStatus.Expired,
                accountId,
            )
        }
    }

    private class RecordingPresenter(
        var authorized: Boolean = true,
    ) : CaliumNotificationPresenter {
        val shown = mutableListOf<CaliumLocalNotification>()
        var authorizationRequests = 0

        override suspend fun notificationsAuthorized(): Boolean = authorized

        override suspend fun requestAuthorization(): Boolean {
            authorizationRequests++
            return authorized
        }

        override suspend fun show(request: CaliumLocalNotification) {
            shown += request
        }
    }

    private class RecordingAutoDownload(
        private val gateGuard: Boolean = false,
    ) : CaliumAutoDownloadSink {
        val releases = mutableListOf<CaliumEpisodeRelease>()
        var lastGuardResult: Boolean? = null
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()

        override suspend fun download(
            release: CaliumEpisodeRelease,
            isCurrent: suspend () -> Boolean,
        ): Boolean {
            if (gateGuard) {
                started.complete(Unit)
                this.release.await()
            }
            val current = isCurrent()
            lastGuardResult = current
            if (!current) return false
            releases += release
            return true
        }
    }

    private object FakeText : CaliumNotificationTextProvider {
        override suspend fun social(notice: CaliumSocialNotice): CaliumNotificationCopy =
            CaliumNotificationCopy(
                title = notice.actorName ?: "Calium",
                body = notice.type,
            )

        override suspend fun episode(release: CaliumEpisodeRelease): CaliumNotificationCopy =
            CaliumNotificationCopy(
                title = "Episode ${release.animeTitle}",
                body = "S${release.season}E${release.episode}",
            )
    }

    private class FakeBackend : CaliumNotificationTransport {
        var notifications = notificationsJson()
        var latest = latestJson()
        var status = 200
        var blockPath: String? = null
        val blocked = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val calls = mutableListOf<Pair<String, String>>()

        override suspend fun get(
            path: String,
            bearerToken: String,
        ): CaliumNotificationHttpResponse {
            calls += path to bearerToken
            if (path == blockPath) {
                blocked.complete(Unit)
                release.await()
            }
            return when (path) {
                "/api/notifications" -> CaliumNotificationHttpResponse(status, notifications)
                "/api/anizium/latest" -> CaliumNotificationHttpResponse(status, latest)
                else -> CaliumNotificationHttpResponse(404, """{"success":false}""")
            }
        }
    }

    private class Harness(
        val repository: CaliumNotificationsRepository,
        val storage: FakeStorage,
        val session: FakeSessionSource,
        val presenter: RecordingPresenter,
        val downloader: RecordingAutoDownload,
        val backend: FakeBackend,
        val scope: CoroutineScope,
    )

    private fun harness(
        session: FakeSessionSource = FakeSessionSource(
            CaliumNotificationSessionStatus.SignedIn,
            "acct-a",
            "token-a",
        ),
        enabledAccountId: String? = "acct-a",
        autoDownload: Boolean = false,
        autoDownloadBaselineReady: Boolean = false,
        presenter: RecordingPresenter = RecordingPresenter(),
        downloader: RecordingAutoDownload = RecordingAutoDownload(),
        backend: FakeBackend = FakeBackend(),
        favorites: suspend (String) -> List<String> = { emptyList() },
    ): Harness {
        val storage = FakeStorage()
        if (enabledAccountId != null) {
            val auto = if (autoDownload) {
                ""","autoDownloadEnabled":true,"autoDownloadBaselineReady":$autoDownloadBaselineReady"""
            } else {
                ""
            }
            storage.values["calium.notifications.$enabledAccountId"] =
                """{"version":2,"notificationsEnabled":true$auto}"""
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val repository = CaliumNotificationsRepository(
            api = CaliumNotificationsApi(backend),
            sessionSource = session,
            storage = storage,
            presenter = presenter,
            text = FakeText,
            autoDownload = downloader,
            favorites = favorites,
            nowEpochMs = { 1_000_000L },
            scope = scope,
        )
        repository.start()
        return Harness(repository, storage, session, presenter, downloader, backend, scope)
    }

    private fun Harness.close() {
        repository.stop()
        scope.cancel()
    }

    private suspend fun Harness.awaitCalls(count: Int) {
        withTimeout(2_000) {
            while (backend.calls.size < count) delay(5)
        }
    }

    private suspend fun Harness.awaitAccount(accountId: String) {
        withTimeout(2_000) {
            while (repository.state.value.accountId != accountId) delay(5)
        }
    }

    @Test
    fun socialUnreadPageIsShownOnceAndInviteLinksToItsRoom() = runBlocking {
        val harness = harness()
        try {
            harness.backend.notifications = notificationsJson(
                follow("n1", "Ada"),
                follow("n2", "Read", unread = false),
                """{"id":"n3","type":"new_episode","payload":{}}""",
                invite("n4", "Bora", "ABCD"),
            )

            harness.repository.onSyncCompleted("acct-a")

            assertEquals(2, harness.presenter.shown.size)
            assertEquals(CaliumNotificationChannel.SOCIAL, harness.presenter.shown[0].channel)
            assertTrue(harness.presenter.shown[0].key.startsWith("calium-acct-a-social-"))
            assertEquals("calium://social", harness.presenter.shown[0].deepLinkUrl)
            assertEquals("calium://room/ABCD", harness.presenter.shown[1].deepLinkUrl)
            assertEquals("token-a", harness.backend.calls.single { it.first == "/api/notifications" }.second)

            harness.repository.onSyncCompleted("acct-a")
            assertEquals(2, harness.presenter.shown.size)
        } finally {
            harness.close()
        }
    }

    @Test
    fun socialBurstIsCappedButTheWholePageIsMarkedSeen() = runBlocking {
        val harness = harness()
        try {
            harness.backend.notifications = notificationsJson(
                follow("n1", "A"),
                follow("n2", "B"),
                follow("n3", "C"),
                follow("n4", "D"),
                follow("n5", "E"),
                follow("n6", "F"),
            )

            harness.repository.onSyncCompleted("acct-a")
            assertEquals(4, harness.presenter.shown.size)

            harness.repository.onSyncCompleted("acct-a")
            assertEquals(4, harness.presenter.shown.size)
        } finally {
            harness.close()
        }
    }

    @Test
    fun seenNotificationIdsAreFencedByAccount() = runBlocking {
        val harness = harness()
        try {
            harness.backend.notifications = notificationsJson(follow("n1", "Ada"))

            harness.repository.onSyncCompleted("acct-a")
            harness.session.signIn("acct-b", "token-b")
            harness.awaitAccount("acct-b")
            harness.repository.setNotificationsEnabled(true)
            harness.backend.calls.clear()
            harness.repository.onSyncCompleted("acct-b")

            assertEquals(2, harness.presenter.shown.size)
            assertTrue(harness.presenter.shown[0].key.contains("acct-a"))
            assertTrue(harness.presenter.shown[1].key.contains("acct-b"))
        } finally {
            harness.close()
        }
    }

    @Test
    fun episodeBaselineSuppressesOldReleasesAndNotifiesOnlyNewFavorites() = runBlocking {
        val harness = harness(favorites = { listOf("anime-1") })
        try {
            harness.backend.latest = latestJson(episode("anime-1", "Show One", 1, 1))

            harness.repository.onSyncCompleted("acct-a")
            assertEquals(0, harness.presenter.shown.size)

            harness.backend.latest = latestJson(
                episode("anime-1", "Show One", 1, 2),
                episode("anime-1", "Show One", 1, 1),
                episode("anime-2", "Not Favorite", 1, 7),
            )
            harness.repository.onSyncCompleted("acct-a")

            assertEquals(1, harness.presenter.shown.size)
            assertEquals("nuvio://meta?type=series&id=calium:anime-1", harness.presenter.shown[0].deepLinkUrl)

            harness.repository.onSyncCompleted("acct-a")
            assertEquals(1, harness.presenter.shown.size)
        } finally {
            harness.close()
        }
    }

    @Test
    fun grantedThenRevokedRefreshIsStatusOnlyAndExplicitActionRequestsOnce() = runBlocking {
        val presenter = RecordingPresenter(authorized = true)
        val harness = harness(
            presenter = presenter,
            favorites = { listOf("anime-1") },
        )
        try {
            harness.backend.latest = latestJson(episode("anime-1", "Show One", 1, 1))

            harness.repository.onSyncCompleted("acct-a")
            assertEquals(0, presenter.authorizationRequests)

            presenter.authorized = false
            harness.backend.latest = latestJson(episode("anime-1", "Show One", 1, 2))
            val callsBeforeRefresh = harness.backend.calls.size
            harness.repository.refresh()

            assertEquals(0, presenter.authorizationRequests, "refresh must be status-only")
            assertTrue(harness.backend.calls.size > callsBeforeRefresh, "refresh still polls")
            assertEquals(0, presenter.shown.size)

            // Explicit user action is the only path that requests permission, and only once.
            assertFalse(harness.repository.requestPermission())
            assertEquals(1, presenter.authorizationRequests)

            presenter.authorized = true
            harness.repository.onSyncCompleted("acct-a")
            assertEquals(0, presenter.shown.size, "revoked-cycle seen keys stay deduped")
        } finally {
            harness.close()
        }
    }

    @Test
    fun autoDownloadBaselinesOnEnableAndQueuesOneNewEpisode() = runBlocking {
        val harness = harness(favorites = { listOf("anime-1") })
        try {
            harness.backend.latest = latestJson(
                episode("anime-1", "Show One", 1, 1),
                episode("anime-1", "Show One", 1, 2),
            )

            harness.repository.onSyncCompleted("acct-a")
            assertTrue(harness.repository.setAutoDownloadEnabled(true))
            harness.repository.onSyncCompleted("acct-a")
            assertEquals(0, harness.downloader.releases.size)

            harness.backend.latest = latestJson(
                episode("anime-1", "Show One", 1, 3),
                episode("anime-1", "Show One", 1, 2),
                episode("anime-1", "Show One", 1, 1),
            )
            harness.repository.onSyncCompleted("acct-a")
            assertEquals(1, harness.downloader.releases.size)
            assertEquals(3, harness.downloader.releases.single().episode)

            harness.repository.onSyncCompleted("acct-a")
            assertEquals(1, harness.downloader.releases.size)
        } finally {
            harness.close()
        }
    }

    @Test
    fun blockedAResponseAfterBLoginCannotShowSaveOrPresentUnderB() = runBlocking {
        val harness = harness()
        try {
            harness.backend.notifications = notificationsJson(follow("n-a", "Ada"))
            harness.backend.blockPath = "/api/notifications"

            val poll = harness.scope.launch { harness.repository.onSyncCompleted("acct-a") }
            withTimeout(2_000) { harness.backend.blocked.await() }
            assertEquals("token-a", harness.backend.calls.single().second)

            harness.session.signIn("acct-b", "token-b")
            harness.backend.release.complete(Unit)
            poll.join()

            assertTrue(harness.presenter.shown.isEmpty(), "stale A response must not present under B")
            assertFalse(
                harness.storage.values["calium.notifications.acct-a"].orEmpty().contains("n-a"),
                "stale A response must not save A seen state",
            )

            harness.repository.setNotificationsEnabled(true)
            harness.backend.blockPath = null
            harness.backend.calls.clear()
            harness.backend.notifications = notificationsJson(follow("n-b", "Bora"))
            harness.repository.onSyncCompleted("acct-b")

            assertEquals(1, harness.presenter.shown.size)
            assertTrue(harness.presenter.shown.single().key.contains("acct-b"))
            assertTrue(harness.storage.values.getValue("calium.notifications.acct-b").contains("n-b"))
            assertFalse(
                harness.storage.values.getValue("calium.notifications.acct-a").contains("n-a"),
            )
        } finally {
            harness.close()
        }
    }

    @Test
    fun blockedAResponseAfterLogoutIntentCannotPresent() = runBlocking {
        val harness = harness()
        try {
            harness.backend.notifications = notificationsJson(follow("n-a", "Ada"))
            harness.backend.blockPath = "/api/notifications"

            val poll = harness.scope.launch { harness.repository.onSyncCompleted("acct-a") }
            withTimeout(2_000) { harness.backend.blocked.await() }

            // The account owner advanced the credential generation at signOut() start, but the
            // remote logout has not returned yet, so the state still says SignedIn with A.
            harness.session.invalidateCredential()
            harness.backend.release.complete(Unit)
            poll.join()

            assertTrue(harness.presenter.shown.isEmpty())
            assertFalse(harness.storage.values["calium.notifications.acct-a"].orEmpty().contains("n-a"))
        } finally {
            harness.close()
        }
    }

    @Test
    fun blockedAResponseAfterLogoutCannotPresentAndForegroundStaysSignedOut() = runBlocking {
        val harness = harness()
        try {
            harness.backend.notifications = notificationsJson(follow("n-a", "Ada"))
            harness.backend.blockPath = "/api/notifications"

            val poll = harness.scope.launch { harness.repository.onSyncCompleted("acct-a") }
            withTimeout(2_000) { harness.backend.blocked.await() }

            harness.session.signOut()
            harness.backend.release.complete(Unit)
            poll.join()

            assertTrue(harness.presenter.shown.isEmpty())
            assertFalse(harness.storage.values["calium.notifications.acct-a"].orEmpty().contains("n-a"))
            assertEquals(null, harness.repository.state.value.accountId)

            val callsBefore = harness.backend.calls.size
            harness.repository.onForeground()
            delay(100)
            assertEquals(callsBefore, harness.backend.calls.size, "signed-out foreground must not call the API")
        } finally {
            harness.close()
        }
    }

    @Test
    fun blockedALatestResponseAfterSwitchCannotEnqueueDownloads() = runBlocking {
        val downloader = RecordingAutoDownload()
        val harness = harness(
            autoDownload = true,
            autoDownloadBaselineReady = true,
            downloader = downloader,
            favorites = { listOf("anime-1") },
        )
        try {
            harness.backend.latest = latestJson(episode("anime-1", "Show One", 1, 2))
            harness.backend.blockPath = "/api/anizium/latest"

            val poll = harness.scope.launch { harness.repository.onSyncCompleted("acct-a") }
            withTimeout(2_000) { harness.backend.blocked.await() }
            assertEquals(
                "token-a",
                harness.backend.calls.single { it.first == "/api/anizium/latest" }.second,
            )

            harness.session.signIn("acct-b", "token-b")
            harness.backend.release.complete(Unit)
            poll.join()

            assertTrue(downloader.releases.isEmpty(), "stale A latest must not enqueue under B")
            assertFalse(
                harness.storage.values.getValue("calium.notifications.acct-a").contains("anime-1|1|2"),
            )
        } finally {
            harness.close()
        }
    }

    @Test
    fun autoDownloadSinkGuardSeesSwitchAfterResolution() = runBlocking {
        val downloader = RecordingAutoDownload(gateGuard = true)
        val harness = harness(
            autoDownload = true,
            autoDownloadBaselineReady = true,
            downloader = downloader,
            favorites = { listOf("anime-1") },
        )
        try {
            harness.backend.latest = latestJson(episode("anime-1", "Show One", 1, 2))

            val poll = harness.scope.launch { harness.repository.onSyncCompleted("acct-a") }
            withTimeout(2_000) { downloader.started.await() }

            harness.session.signIn("acct-b", "token-b")
            downloader.release.complete(Unit)
            poll.join()

            assertEquals(false, downloader.lastGuardResult)
            assertTrue(downloader.releases.isEmpty())
        } finally {
            harness.close()
        }
    }

    @Test
    fun cancellationFromTransportIsNotSwallowed() = runBlocking {
        val backend = object : CaliumNotificationTransport {
            override suspend fun get(
                path: String,
                bearerToken: String,
            ): CaliumNotificationHttpResponse = throw CancellationException("cancelled")
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val repository = CaliumNotificationsRepository(
            api = CaliumNotificationsApi(backend),
            sessionSource = FakeSessionSource(
                CaliumNotificationSessionStatus.SignedIn,
                "acct-a",
                "token-a",
            ),
            storage = FakeStorage().apply {
                values["calium.notifications.acct-a"] = """{"version":2,"notificationsEnabled":true}"""
            },
            presenter = RecordingPresenter(),
            text = FakeText,
            autoDownload = RecordingAutoDownload(),
            favorites = { emptyList() },
            nowEpochMs = { 1_000_000L },
            scope = scope,
        )
        try {
            repository.start()
            assertFailsWith<CancellationException> {
                repository.onSyncCompleted("acct-a")
            }
            Unit
        } finally {
            repository.stop()
            scope.cancel()
        }
    }

    @Test
    fun defaultOffDoesNotPromptOrCallApi() = runBlocking {
        val presenter = RecordingPresenter(authorized = false)
        val harness = harness(
            enabledAccountId = null,
            presenter = presenter,
        )
        try {
            harness.repository.onSyncCompleted("acct-a")
            delay(50)

            assertEquals(0, presenter.authorizationRequests)
            assertTrue(harness.backend.calls.isEmpty())
            assertEquals(false, harness.repository.state.value.notificationsEnabled)
        } finally {
            harness.close()
        }
    }

    @Test
    fun explicitEnableRequestsPermissionAndDenialKeepsSettingOff() = runBlocking {
        val presenter = RecordingPresenter(authorized = false)
        val harness = harness(
            enabledAccountId = null,
            presenter = presenter,
        )
        try {
            assertFalse(harness.repository.setNotificationsEnabled(true))
            assertEquals(1, presenter.authorizationRequests)
            assertFalse(harness.repository.state.value.notificationsEnabled)

            presenter.authorized = true
            assertTrue(harness.repository.setNotificationsEnabled(true))
            assertTrue(harness.repository.state.value.notificationsEnabled)
            assertTrue(harness.storage.values.containsKey("calium.notifications.acct-a"))
        } finally {
            harness.close()
        }
    }

    @Test
    fun autoDownloadStateIsFencedByAccount() = runBlocking {
        val harness = harness(
            autoDownload = true,
            autoDownloadBaselineReady = true,
            favorites = { listOf("anime-1") },
        )
        try {
            harness.backend.latest = latestJson(episode("anime-1", "Show One", 1, 2))
            harness.repository.onSyncCompleted("acct-a")
            assertEquals(1, harness.downloader.releases.size)

            // B has its own auto-download preference (off) and baseline.
            harness.session.signIn("acct-b", "token-b")
            harness.backend.latest = latestJson(episode("anime-1", "Show One", 1, 2))
            harness.repository.onSyncCompleted("acct-b")
            assertEquals(1, harness.downloader.releases.size)

            assertTrue(harness.repository.setAutoDownloadEnabled(true))
            harness.repository.onSyncCompleted("acct-b")
            assertEquals(1, harness.downloader.releases.size, "B's baseline must not replay A's episode")

            harness.backend.latest = latestJson(episode("anime-1", "Show One", 1, 3))
            harness.repository.onSyncCompleted("acct-b")
            assertEquals(2, harness.downloader.releases.size)
            assertEquals(3, harness.downloader.releases.last().episode)
        } finally {
            harness.close()
        }
    }

    @Test
    fun settingsGateOnlyAllowsTheSignedInCurrentAccount() {
        assertTrue(isCurrentNotificationAccount(true, "acct-a", "acct-a"))
        assertFalse(isCurrentNotificationAccount(false, "acct-a", "acct-a"))
        assertFalse(isCurrentNotificationAccount(true, "acct-a", "acct-b"))
        assertFalse(isCurrentNotificationAccount(true, null, "acct-a"))
        assertFalse(isCurrentNotificationAccount(true, "acct-a", null))
    }

    @Test
    fun latestWireAcceptsNumericIdsAndStringNumbers() = runBlocking {
        val backend = FakeBackend().apply {
            latest = """{"success":true,"page":{"data":[{"ID":42,"name":"Show","season":"2","episode":"3","poster":"https://img/1.jpg"}]}}"""
        }
        val releases = CaliumNotificationsApi(backend).latestEpisodes("token-a")

        assertEquals(1, releases.size)
        assertEquals("42", releases.single().animeId)
        assertEquals(2, releases.single().season)
        assertEquals(3, releases.single().episode)
        assertNotNull(releases.single().poster)
        Unit
    }

    private companion object {
        fun notificationsJson(vararg items: String): String =
            """{"success":true,"unreadCount":${items.size},"items":[${items.joinToString(",")}]}"""

        fun follow(id: String, actor: String, unread: Boolean = true): String =
            "{\"id\":\"$id\",\"type\":\"follow\",\"payload\":{\"displayName\":\"$actor\"}" +
                (if (unread) "}" else ",\"readAt\":\"2026-01-01T00:00:00Z\"}")

        fun invite(id: String, actor: String, roomCode: String): String =
            """{"id":"$id","type":"invite","payload":{"displayName":"$actor","roomCode":"$roomCode"}}"""

        fun latestJson(vararg items: String): String =
            """{"success":true,"page":{"data":[${items.joinToString(",")}]}}"""

        fun episode(animeId: String, name: String, season: Int, episode: Int): String =
            """{"ID":"$animeId","name":"$name","season":$season,"episode":$episode}"""
    }
}
