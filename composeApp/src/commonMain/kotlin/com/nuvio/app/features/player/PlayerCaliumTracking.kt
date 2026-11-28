package com.nuvio.app.features.player

import com.nuvio.app.features.caliumcontent.CaliumContentProvider
import com.nuvio.app.features.caliumtracking.CaliumTrackingRuntimeHolder
import com.nuvio.app.features.caliumtracking.caliumEpisodeProgress
import com.nuvio.app.features.caliumtracking.caliumTrackingRawSourceId
import com.nuvio.app.features.tracking.TrackingScrobbleAction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlin.coroutines.EmptyCoroutineContext

/**
 * Calium provider progress for the player.
 *
 * Mirrors the original mobile client: >60s episodes, report at >=85%, once per
 * episode/session. Unlike the original, the completed count is cumulative across Calium
 * seasons and the series total comes from the catalog, not the current season's episode list.
 *
 * The progress endpoint writes an exact count, so the write is monotonic and the once flag is
 * set before any suspend work. A failed catalog/network attempt does not retry in the same
 * session; there is no pending queue that could later regress a higher server value.
 */
internal fun PlayerScreenRuntime.reportCaliumTrackingIfNeeded(
    action: TrackingScrobbleAction?,
    percent: Float,
) {
    if (action == TrackingScrobbleAction.START) return
    if (hasReportedCaliumTrackingForCurrentItem) return
    if (playbackSnapshot.durationMs <= 60_000L) return
    if (percent < 85f) return
    if (isNetworkOffline()) return

    val media = currentTrackingMedia ?: currentTrackingMedia() ?: return
    val contentId = media.catalog?.contentId
        ?.takeIf { it.startsWith("calium:") }
        ?: return
    val season = media.episode?.season ?: return
    val episode = media.episode?.number ?: return
    val title = media.title?.takeIf { it.isNotBlank() } ?: return
    val tracking = CaliumTrackingRuntimeHolder.current ?: return
    // Capture the exact account/session before the catalog suspend. The report is dropped if
    // the account switches while the catalog or network is in flight.
    val fence = tracking.currentSessionFence() ?: return

    hasReportedCaliumTrackingForCurrentItem = true
    // Tick work follows the player scope. The terminal STOP/PAUSE flush uses NonCancellable so
    // a screen teardown cannot lose it; that path stays account-bound through [fence].
    val launchContext = when (action) {
        TrackingScrobbleAction.STOP,
        TrackingScrobbleAction.PAUSE,
        -> NonCancellable
        else -> EmptyCoroutineContext
    }
    scope.launch(launchContext) {
        val detail = try {
            CaliumContentProvider.source?.details(contentId)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Throwable) {
            null
        } ?: return@launch
        val progress = caliumEpisodeProgress(detail, season, episode) ?: return@launch
        if (tracking.currentSessionFence() != fence) return@launch

        if (!tracking.state.value.loaded) tracking.refresh()
        if (tracking.currentSessionFence() != fence) return@launch
        if (tracking.state.value.connections.none { it.isUsable }) return@launch

        val sourceId = caliumTrackingRawSourceId(contentId)
        var existing = tracking.state.value.entryFor(sourceId, title)
        if (existing == null) {
            // Do not create from the playback hot path: the unversioned PATCH create is not
            // atomic against a concurrent remote row. Library/settings own entry creation.
            tracking.refresh()
            if (tracking.currentSessionFence() != fence) return@launch
            existing = tracking.state.value.entryFor(sourceId, title) ?: return@launch
        }
        if (existing.value.progress >= progress.completedEpisodes) return@launch

        tracking.reportProgress(
            sourceId = sourceId,
            title = title,
            completedEpisodes = progress.completedEpisodes,
            totalEpisodes = progress.totalEpisodes,
            fence = fence,
        )
    }
}
