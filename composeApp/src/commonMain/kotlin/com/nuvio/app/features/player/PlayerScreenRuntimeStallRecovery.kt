package com.nuvio.app.features.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.player_error_stream_unavailable
import org.jetbrains.compose.resources.getString

private data class StallWatchSample(
    val eligible: Boolean,
    val buffering: Boolean,
    val positionMs: Long,
)

private fun PlayerScreenRuntime.stallWatchSample(): StallWatchSample {
    val snapshot = playbackSnapshot
    // After the first reopen the surface may never finish opening; that counts as a failed
    // attempt too. The first startup is left to the existing source-startup timeout.
    val recoveringFromStall = stallRecovery.attempts > 0
    val eligible = playerController != null &&
        playbackSnapshotKey == activePlaybackKey &&
        (initialLoadCompleted || recoveringFromStall) &&
        shouldPlay &&
        errorMessage == null &&
        !isScrubbingTimeline &&
        !snapshot.isEnded &&
        (snapshot.durationMs > 0L || recoveringFromStall) &&
        !isPartyControlLocked &&
        activeTorrentInfoHash == null &&
        p2pResolvedSourceUrl == null &&
        isReopenableNetworkSource(activeSourceUrl)
    return StallWatchSample(
        eligible = eligible,
        buffering = snapshot.isLoading,
        positionMs = snapshot.positionMs,
    )
}

/**
 * Watches for a silent stall (buffering forever, position frozen) on a plain network source and
 * reopens the same source at the same position, at most [MAX_STALL_RECOVERY_ATTEMPTS] times.
 * After that the player stops trying and shows its normal terminal error with the back action,
 * matching Calium's bounded reconnect instead of retrying forever.
 */
@Composable
internal fun PlayerScreenRuntime.BindPlaybackStallRecoveryEffect() {
    LaunchedEffect(playerController, activePlaybackKey) {
        stallRecovery.resetStagnation()
        var elapsedMs = 0L
        while (true) {
            delay(STALL_WATCH_INTERVAL_MS)
            elapsedMs += STALL_WATCH_INTERVAL_MS
            if (playerController == null) break

            val sample = stallWatchSample()
            when (stallRecovery.observe(
                isEligible = sample.eligible,
                isBuffering = sample.buffering,
                positionMs = sample.positionMs,
                nowMs = elapsedMs,
            )) {
                PlaybackStallDecision.None -> Unit
                PlaybackStallDecision.Reopen -> reopenAfterStall(sample.positionMs)
                PlaybackStallDecision.Exhausted -> {
                    errorMessage = getString(Res.string.player_error_stream_unavailable)
                    controlsVisible = !playerControlsLocked
                }
            }
        }
    }
}

/**
 * Recreates the player surface through [stallRecoveryGeneration] and starts it at the last known
 * position. The controller is cleared so no command is sent to the dying engine; the new surface
 * reports a fresh controller once ready.
 */
private fun PlayerScreenRuntime.reopenAfterStall(positionMs: Long) {
    val resumeAtMs = positionMs.coerceAtLeast(0L)
    roomSession?.onPlayerReconnect()
    activeInitialPositionMs = resumeAtMs
    activeInitialProgressFraction = null
    initialSeekApplied = resumeAtMs <= 0L
    playerController = null
    playerControllerSourceUrl = null
    stallRecoveryGeneration += 1
}
