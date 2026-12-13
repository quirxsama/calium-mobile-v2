package com.nuvio.app.features.downloads

import com.nuvio.app.core.storage.ProfileScopedKey
import com.nuvio.app.features.caliumaccount.CaliumLocalDataScope
import com.nuvio.app.features.caliumcontent.CaliumContentProvider
import com.nuvio.app.features.caliumcontent.toStreamItems
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.details.components.isCaliumDownloadEligible
import com.nuvio.app.features.details.isReleasedBy
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

private const val GIB = 1024L * 1024 * 1024
private val smartEpisodeOrder = compareBy<MetaVideo> { it.season }.thenBy { it.episode }

@Serializable
internal data class SmartDownloadRule(
    val selection: CaliumDownloadSelection,
    val enabledAt: Long,
    val handledVideoId: String? = null,
)

@Serializable
internal data class SmartDownloadSettings(
    val budgetGiB: Int = 2,
    val series: Map<String, SmartDownloadRule> = emptyMap(),
)

internal object SmartDownloads {
    private val json = Json { ignoreUnknownKeys = true }
    private val _settings = MutableStateFlow(SmartDownloadSettings())
    val settings = _settings.asStateFlow()
    private val _wifiAvailable = MutableStateFlow(false)
    val wifiAvailable = _wifiAvailable.asStateFlow()
    private val retryAt = mutableMapOf<String, Long>()
    private var storageKey: String? = null

    private fun currentKey(): String = CaliumLocalDataScope.scopedKey(ProfileScopedKey.of("smart_downloads"))

    fun ensureLoaded() {
        val key = currentKey()
        if (storageKey == key) return
        storageKey = key
        retryAt.clear()
        _settings.value = DownloadsStorage.loadSmartSettings(key)?.let {
            runCatching { json.decodeFromString<SmartDownloadSettings>(it) }.getOrNull()
        } ?: SmartDownloadSettings()
    }

    fun setBudget(gib: Int) {
        ensureLoaded()
        save(_settings.value.copy(budgetGiB = gib.coerceIn(1, 8)))
    }

    fun setRule(id: String, selection: CaliumDownloadSelection?) {
        ensureLoaded()
        val state = _settings.value
        val previous = state.series[id]
        val series = if (selection == null) state.series - id else {
            val rule = previous?.copy(selection = selection) ?: SmartDownloadRule(selection, DownloadsClock.nowEpochMs())
            state.series + (id to rule)
        }
        retryAt.remove(id)
        save(state.copy(series = series))
    }

    private fun save(state: SmartDownloadSettings) {
        val key = storageKey ?: return
        DownloadsStorage.saveSmartSettings(key, json.encodeToString(state))
        _settings.value = state
    }

    suspend fun observe() {
        if (!DownloadsPlatformDownloader.smartDownloadsSupported) return
        while (currentCoroutineContext().isActive) {
            ensureLoaded()
            _wifiAvailable.value = DownloadsPlatformDownloader.isOnDownloadWifi()
            if (_wifiAvailable.value && _settings.value.series.isNotEmpty()) prepareNextDownloads()
            delay(5_000)
        }
    }

    private suspend fun prepareNextDownloads() {
        val key = currentKey()
        val entries = WatchProgressRepository.uiState.value.entries
        if (entries.isEmpty()) return
        DownloadsRepository.ensureLoaded()
        val now = DownloadsClock.nowEpochMs()
        _settings.value.series.forEach { (id, rule) ->
            val completed = entries.asSequence().filter {
                it.parentMetaId == id && it.isEpisode && it.isCompleted && it.lastUpdatedEpochMs >= rule.enabledAt
            }.maxWithOrNull(compareBy<WatchProgressEntry> { it.seasonNumber }.thenBy { it.episodeNumber })
                ?: return@forEach
            if (rule.handledVideoId == completed.videoId || (retryAt[id] ?: 0L) > now) return@forEach
            retryAt[id] = now + 60_000
            try {
                withTimeoutOrNull(30_000) { prepareNext(key, completed, rule) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // A transient provider or storage failure may be retried on a later Wi-Fi check.
            }
        }
    }

    private suspend fun prepareNext(key: String, finished: WatchProgressEntry, rule: SmartDownloadRule) {
        val id = finished.parentMetaId
        PlayerSettingsRepository.ensureLoaded()
        val mainStoryOnly = PlayerSettingsRepository.uiState.value.caliumMainStoryOnly
        fun current() = key == currentKey() && _settings.value.series[id] == rule &&
            mainStoryOnly == PlayerSettingsRepository.uiState.value.caliumMainStoryOnly
        if (!current() || !DownloadsPlatformDownloader.isOnDownloadWifi()) return
        val source = CaliumContentProvider.source ?: return
        val meta = MetaDetailsRepository.fetch(type = finished.parentMetaType, id = id) ?: return
        if (!current() || !DownloadsPlatformDownloader.isOnDownloadWifi()) return
        val today = CurrentDateProvider.todayIsoDate()
        val watched: (MetaVideo) -> Boolean = { episode ->
            WatchedRepository.isWatched(id, meta.type, episode.season, episode.episode) ||
                WatchProgressRepository.progressForVideo(episode.id, id, episode.season, episode.episode)
                    ?.isEffectivelyCompleted == true
        }
        val target = nextSmartDownloadEpisode(meta.videos, finished, today, mainStoryOnly, watched) ?: return
        val season = checkNotNull(target.season)
        val episode = checkNotNull(target.episode)
        val downloads = DownloadsRepository.uiState.value.items.filter { it.parentMetaId == id && it.isEpisode }

        fun markHandled() {
            if (current()) {
                save(_settings.value.copy(series = _settings.value.series +
                    (id to rule.copy(handledVideoId = finished.videoId))))
            }
        }

        if (downloads.any { it.videoId == target.id }) {
            markHandled()
            return
        }
        if (downloads.any { item ->
            item.smartDownload &&
                !(mainStoryOnly && meta.videos.any { it.id == item.videoId && it.filler }) &&
                !WatchedRepository.isWatched(id, meta.type, item.seasonNumber, item.episodeNumber)
        }) return

        val streams = source.episodeSources(id, season, episode).toStreamItems()
        val catalog = buildCaliumDownloadCatalog(streams, DownloadsPlatformDownloader.supportsHlsDownloads)
        val stream = catalog.smartStreamFor(rule.selection) ?: return
        if (!current() || !DownloadsPlatformDownloader.isOnDownloadWifi()) return
        val bytes = estimateDownloadBytes(stream) ?: return
        currentCoroutineContext().ensureActive()
        if (!current() || !DownloadsPlatformDownloader.isOnDownloadWifi() ||
            bytes > DownloadsPlatformDownloader.availableBytes() ||
            bytes > _settings.value.budgetGiB * GIB - DownloadsPlatformDownloader.smartDownloadUsageBytes()
        ) return
        if (DownloadsRepository.uiState.value.items.any { it.parentMetaId == id && it.videoId == target.id }) {
            markHandled()
            return
        }

        val result = DownloadsRepository.enqueueFromStream(
            contentType = meta.type,
            videoId = target.id,
            parentMetaId = id,
            parentMetaType = meta.type,
            title = meta.name,
            logo = meta.logo,
            poster = meta.poster,
            background = meta.background,
            seasonNumber = season,
            episodeNumber = episode,
            episodeTitle = target.title,
            episodeThumbnail = target.thumbnail,
            stream = stream,
            estimatedBytes = bytes,
            smartDownload = true,
        )
        if (result == DownloadEnqueueResult.Started || result == DownloadEnqueueResult.Replaced) markHandled()
    }
}

internal fun nextSmartDownloadEpisode(
    videos: List<MetaVideo>,
    finished: WatchProgressEntry,
    today: String,
    mainStoryOnly: Boolean = false,
    isWatched: (MetaVideo) -> Boolean,
): MetaVideo? {
    val season = finished.seasonNumber ?: return null
    val episode = finished.episodeNumber ?: return null
    val candidates = videos.asSequence()
        .filterNot { mainStoryOnly && it.filler }
        .filter { it.isCaliumDownloadEligible(finished.parentMetaId) }
        .filter { it.season !in finished.excludedNextUpSeasons }
        .filter { it.season!! > season || (it.season == season && it.episode!! > episode) }
        .sortedWith(smartEpisodeOrder)
    // In story mode, wait for the next story episode even if later episodes are already out.
    return if (mainStoryOnly) {
        candidates.firstOrNull { !isWatched(it) }?.takeIf { it.isReleasedBy(today) }
    } else {
        candidates.firstOrNull { it.isReleasedBy(today) && !isWatched(it) }
    }
}
