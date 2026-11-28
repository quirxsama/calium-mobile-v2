package com.nuvio.app.features.player

import kotlinx.coroutines.launch

/**
 * Terminal retry for a Calium playback error. It re-resolves the same rendition (language and
 * quality) through the provider bridge and restarts it at the last position, or reopens the same
 * URL when no provider is installed. The bounded stall budget is reset so the retried playback
 * gets its own three attempts.
 *
 * Only Calium playback exposes this action; every other source keeps Nuvio's error overlay with
 * its single back action.
 */
internal fun PlayerScreenRuntime.canRetryCaliumPlayback(): Boolean =
    isCaliumPlayback() &&
        (PlayerSourceStreamsProvider.isInstalled || isReopenableNetworkSource(activeSourceUrl))

internal fun PlayerScreenRuntime.retryCaliumPlayback() {
    if (!isCaliumPlayback()) return
    val resumeAtMs = playbackSnapshot.positionMs
        .takeIf { playbackSnapshotKey == activePlaybackKey && it > 0L }
        ?: activeInitialPositionMs.coerceAtLeast(0L)
    val qualityLabel = activeStream?.name
    val bingeGroup = currentStreamBingeGroup

    stallRecovery.resetAttempts()
    errorMessage = null
    controlsVisible = !playerControlsLocked

    if (!PlayerSourceStreamsProvider.isInstalled) {
        reopenPlaybackAt(resumeAtMs)
        return
    }

    scope.launch {
        val sources = fetchProvidedSourcesForActiveItem()
        val selected = selectProvidedEpisodeStream(
            streams = sources.streams,
            bingeGroup = bingeGroup,
            qualityLabel = qualityLabel,
            fallbackAudioPreference = playerSettingsUiState.caliumDefaultAudioGroup,
            fallbackQualityPreference = playerSettingsUiState.caliumDefaultQuality,
        )
        if (selected?.playableDirectUrl != null && selected.playableDirectUrl != activeSourceUrl) {
            storeProvidedTiming(activeVideoId, sources.timing)
            switchToSource(selected)
            // The source switch starts from the playback snapshot; keep the position the retry
            // captured when the engine had already lost it.
            activeInitialPositionMs = resumeAtMs
            activeInitialProgressFraction = null
        } else {
            storeProvidedTiming(activeVideoId, sources.timing)
            reopenPlaybackAt(resumeAtMs)
        }
    }
}

internal fun PlayerScreenRuntime.reopenPlaybackAt(positionMs: Long, markOpening: Boolean = false) {
    val resumeAtMs = positionMs.coerceAtLeast(0L)
    if (markOpening) initialLoadCompleted = false
    activeInitialPositionMs = resumeAtMs
    activeInitialProgressFraction = null
    initialSeekApplied = resumeAtMs <= 0L
    errorMessage = null
    playerController = null
    playerControllerSourceUrl = null
    stallRecoveryGeneration += 1
}
