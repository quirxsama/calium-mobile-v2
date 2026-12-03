package com.nuvio.app.features.caliumnotifications

import com.nuvio.app.features.caliumaccount.CaliumAccountState
import com.nuvio.app.features.caliumaccount.CaliumAccountStorage
import com.nuvio.app.features.caliumaccount.CaliumAuthRepository
import com.nuvio.app.features.caliumaccount.CaliumSessionStatus
import com.nuvio.app.features.caliumaccount.CaliumHttpMethod
import com.nuvio.app.features.caliumaccount.CaliumRequest
import com.nuvio.app.features.caliumaccount.CaliumRequestExecutor
import com.nuvio.app.features.caliumcontent.CaliumContentIds
import com.nuvio.app.features.caliumcontent.CaliumContentProvider
import com.nuvio.app.features.caliumcontent.toStreamItems
import com.nuvio.app.features.downloads.CaliumDownloadCatalog
import com.nuvio.app.features.downloads.DownloadEnqueueResult
import com.nuvio.app.features.downloads.DownloadsPlatformDownloader
import com.nuvio.app.features.downloads.DownloadsRepository
import com.nuvio.app.features.downloads.estimateDownloadBytes
import com.nuvio.app.features.downloads.buildCaliumDownloadCatalog
import com.nuvio.app.features.downloads.selectCaliumDownloadStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * Wires the local poller onto the shared Calium account transport and the existing downloads
 * engine. No second HTTP client, token path or download engine is created here.
 */
internal fun createCaliumNotificationsRepository(
    executor: CaliumRequestExecutor,
    auth: CaliumAuthRepository,
    storage: CaliumAccountStorage,
    scope: CoroutineScope,
    favorites: suspend (accountId: String) -> List<String>,
    nowEpochMs: () -> Long,
): CaliumNotificationsRepository {
    val repository = CaliumNotificationsRepository(
        api = CaliumNotificationsApi(
            transport = CaliumNotificationTransport { path, token ->
                val response = executor.execute(
                    CaliumRequest(
                        method = CaliumHttpMethod.Get,
                        path = path,
                        bearerToken = token,
                    ),
                )
                CaliumNotificationHttpResponse(status = response.status, body = response.body)
            },
        ),
        sessionSource = AuthNotificationSessionSource(auth, scope),
        storage = object : CaliumNotificationStorage {
            override fun load(key: String): String? = storage.loadValue(key)

            override fun save(key: String, value: String) = storage.saveValue(key, value)
        },
        presenter = PlatformCaliumNotificationPresenter,
        text = CaliumNotificationComposeText,
        autoDownload = RepositoryCaliumAutoDownloadSink,
        favorites = favorites,
        nowEpochMs = nowEpochMs,
        scope = scope,
    )

    CaliumNotificationPlatform.registerForegroundCallback { repository.onForeground() }
    repository.start()

    return repository
}

/**
 * Auth adapter. [CaliumAuthRepository.currentSessionSnapshot] must read under the auth state
 * lock; the plain `currentSession()` accessor is an unsynchronized field read and is not a valid
 * fence on its own.
 */
private class AuthNotificationSessionSource(
    private val auth: CaliumAuthRepository,
    scope: CoroutineScope,
) : CaliumNotificationSessionSource {
    override val state: StateFlow<CaliumNotificationSessionState> =
        auth.state
            .map { state ->
                CaliumNotificationSessionState(
                    status = when (state.status) {
                        CaliumSessionStatus.Loading -> CaliumNotificationSessionStatus.Loading
                        CaliumSessionStatus.SignedOut -> CaliumNotificationSessionStatus.SignedOut
                        CaliumSessionStatus.SignedIn -> CaliumNotificationSessionStatus.SignedIn
                        CaliumSessionStatus.Expired -> CaliumNotificationSessionStatus.Expired
                    },
                    accountId = state.user?.id,
                )
            }
            .stateIn(
                scope = scope,
                started = SharingStarted.Eagerly,
                initialValue = auth.state.value.toNotificationSessionState(),
            )

    override suspend fun currentSession(): CaliumNotificationSession? {
        if (auth.isAuthRequestInFlight()) return null
        val snapshot = auth.currentSessionSnapshot()
        val session = snapshot.session ?: return null
        return CaliumNotificationSession(
            accountId = session.user.id,
            token = session.token,
            generation = snapshot.sessionGeneration,
        )
    }
}

private fun CaliumAccountState.toNotificationSessionState(): CaliumNotificationSessionState =
    CaliumNotificationSessionState(
    status = when (status) {
        CaliumSessionStatus.Loading -> CaliumNotificationSessionStatus.Loading
        CaliumSessionStatus.SignedOut -> CaliumNotificationSessionStatus.SignedOut
        CaliumSessionStatus.SignedIn -> CaliumNotificationSessionStatus.SignedIn
        CaliumSessionStatus.Expired -> CaliumNotificationSessionStatus.Expired
    },
    accountId = user?.id,
)

private object PlatformCaliumNotificationPresenter : CaliumNotificationPresenter {
    override suspend fun notificationsAuthorized(): Boolean =
        CaliumNotificationPlatform.notificationsAuthorized()

    override suspend fun requestAuthorization(): Boolean =
        CaliumNotificationPlatform.requestAuthorization()

    override suspend fun show(request: CaliumLocalNotification) =
        CaliumNotificationPlatform.show(request)
}

/**
 * Auto-download through the download feature's existing Calium source selection and enqueue path.
 *
 * The poller already guarantees one attempt per account/episode and a first-enable baseline. This
 * sink re-checks the captured session after stream resolution and immediately before enqueue, so
 * a logout or account switch cannot attribute the old account's download to the next session.
 * Download rows themselves are global in the current downloads feature, which is why the only
 * cross-account guarantee here is "skip what already exists", not a separate download store.
 */
private object RepositoryCaliumAutoDownloadSink : CaliumAutoDownloadSink {
    override suspend fun download(
        release: CaliumEpisodeRelease,
        isCurrent: suspend () -> Boolean,
    ): Boolean {
        if (!isCurrent()) return false
        val contentId = CaliumContentIds.contentId(release.animeId)
        DownloadsRepository.ensureLoaded()
        val alreadyDownloaded = DownloadsRepository.uiState.value.items.any { item ->
            item.parentMetaId == contentId &&
                item.seasonNumber == release.season &&
                item.episodeNumber == release.episode
        }
        if (alreadyDownloaded) return false

        val source = CaliumContentProvider.source ?: return false
        if (!isCurrent()) return false
        val streams = try {
            source.episodeSources(
                contentId = contentId,
                season = release.season,
                episode = release.episode,
            ).toStreamItems()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Throwable) {
            emptyList()
        }
        if (!isCurrent()) return false
        if (streams.isEmpty()) return false

        val hlsSupported = DownloadsPlatformDownloader.supportsHlsDownloads
        val catalog: CaliumDownloadCatalog = buildCaliumDownloadCatalog(streams, hlsSupported)
        val selection = catalog.defaultSelection() ?: return false
        val stream = selectCaliumDownloadStream(streams, selection, hlsSupported) ?: return false
        if (!isCurrent()) return false

        val estimatedBytes = estimateDownloadBytes(stream) ?: return false
        return withContext(Dispatchers.Main.immediate) {
            if (!isCurrent()) return@withContext false
            val result = DownloadsRepository.enqueueFromStream(
                contentType = "series",
                videoId = CaliumContentIds.episodeVideoId(contentId, release.season, release.episode),
                parentMetaId = contentId,
                parentMetaType = "series",
                title = release.animeTitle,
                logo = null,
                poster = release.poster,
                background = null,
                seasonNumber = release.season,
                episodeNumber = release.episode,
                episodeTitle = null,
                episodeThumbnail = null,
                stream = stream,
                estimatedBytes = estimatedBytes,
            )
            isCurrent() &&
                (result == DownloadEnqueueResult.Started || result == DownloadEnqueueResult.Replaced)
        }
    }
}
