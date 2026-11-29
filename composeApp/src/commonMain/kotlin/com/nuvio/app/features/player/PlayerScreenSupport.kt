package com.nuvio.app.features.player

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.streams.StreamItem

internal const val PlaybackProgressPersistIntervalMs = 60_000L
internal const val PlayerDoubleTapSeekStepMs = 10_000L
internal const val PlayerDoubleTapSeekResetDelayMs = 800L
internal const val PlayerLockedOverlayDurationMs = 2_000L
internal const val CALIUM_NEXT_EPISODE_COUNTDOWN_SECONDS = 5

/** Speed presets Calium's player settings expose; Nuvio's own cycle stays unchanged. */
internal val CaliumPlaybackSpeeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)
internal const val PlayerLeftGestureBoundary = 0.4f
internal const val PlayerRightGestureBoundary = 0.6f
internal const val PlayerVerticalGestureSensitivity = 0.65f
internal const val PlayerVerticalGestureTouchSlopMultiplier = 3f
internal const val PlayerVerticalGestureMinHeightFraction = 0.06f
internal const val PlayerVerticalGestureDominanceRatio = 1.2f
internal const val PlayerSeekProgressSyncDebounceMs = 700L
internal const val P2pInitialByteProgressMidpoint = 5_242_880L
internal const val P2pInitialBufferTargetMs = 10_000L
internal const val P2pInitialNetworkStageWeight = 0.45f
internal const val P2pInitialDeliveryStageWeight = 0.30f
internal const val P2pInitialPlayerStageStart = 0.75f
internal const val P2pInitialLoadingMaximum = 0.95f
internal const val NEXT_EPISODE_HARD_TIMEOUT_MS = 120_000L

internal fun p2pInitialLoadingProgress(
    bufferedAheadMs: Long,
    downloadedBytes: Long,
    deliveredBytes: Long,
): Float {
    val networkProgress = saturatingProgress(downloadedBytes, P2pInitialByteProgressMidpoint) *
        P2pInitialNetworkStageWeight
    val deliveryProgress = saturatingProgress(deliveredBytes, P2pInitialByteProgressMidpoint) *
        P2pInitialDeliveryStageWeight
    val engineProgress = networkProgress + deliveryProgress
    val playerProgress = if (bufferedAheadMs > 0L) {
        P2pInitialPlayerStageStart +
            (bufferedAheadMs.toFloat() / P2pInitialBufferTargetMs.toFloat()).coerceIn(0f, 1f) *
            (P2pInitialLoadingMaximum - P2pInitialPlayerStageStart)
    } else {
        0f
    }
    return maxOf(engineProgress, playerProgress).coerceIn(0f, P2pInitialLoadingMaximum)
}

private fun saturatingProgress(value: Long, midpoint: Long): Float {
    val safeValue = value.coerceAtLeast(0L).toDouble()
    return (safeValue / (safeValue + midpoint.toDouble())).toFloat()
}

internal val PlayerSideGestureSystemEdgeExclusion = 72.dp
internal val PlayerSliderOverlayGap = 12.dp
/** Gap between provider action cards stacked in the same screen corner (Next Episode above Skip Intro). */
internal val PlayerOverlayStackGap = 10.dp

/**
 * Bottom padding for provider cards (skip/next/song).
 *
 * [hudTimelineAnchorHeight] is the measured distance from the window bottom to the top of the
 * HUD seek bar. With the HUD up it keeps the cards just above the timeline - the equivalent of
 * the original Calium player's `bottom: 85` - instead of above the whole bottom column, which
 * pushed the Next Episode card toward the top of a short landscape window. The authored constant
 * stays the floor before the first measurement and while the HUD is hidden.
 */
internal fun playerOverlayBottomPadding(
    basePadding: Dp,
    hudTimelineAnchorHeight: Dp,
    gap: Dp = PlayerOverlayStackGap,
): Dp = if (hudTimelineAnchorHeight > 0.dp) {
    maxOf(basePadding, hudTimelineAnchorHeight + gap)
} else {
    basePadding
}
internal val PlayerTimeRowHeight = 36.dp
internal val PlayerActionRowHeight = 50.dp

internal fun sliderOverlayBottomPadding(metrics: PlayerLayoutMetrics) =
    metrics.sliderBottomOffset +
        metrics.sliderTouchHeight +
        PlayerTimeRowHeight +
        PlayerActionRowHeight +
        PlayerSliderOverlayGap

internal enum class PlayerSideGesture {
    Brightness,
    Volume,
}

internal enum class PlayerSeekDirection {
    Backward,
    Forward,
}

internal enum class PlayerGestureMode {
    HorizontalSeek,
    Brightness,
    Volume,
}

internal data class PlayerAccumulatedSeekState(
    val direction: PlayerSeekDirection,
    val baselinePositionMs: Long,
    val amountMs: Long,
)

internal data class PendingPlayerP2pSwitch(
    val stream: StreamItem,
    val episode: MetaVideo?,
    val isAutoPlay: Boolean,
)
