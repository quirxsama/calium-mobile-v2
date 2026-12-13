package com.nuvio.app.features.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.p2p.P2pLoadingStatus
import com.nuvio.app.features.player.skip.NextEpisodeCard
import com.nuvio.app.features.player.skip.NextEpisodeInfo
import com.nuvio.app.features.player.skip.SkipIntroButton
import com.nuvio.app.features.player.skip.SkipInterval

@Composable
internal fun BoxScope.PlayerPlaybackOverlays(
    playerControlsLocked: Boolean,
    useLegacyLayout: Boolean,
    lockedOverlayVisible: Boolean,
    showRemainingTime: Boolean = false,
    playbackSnapshot: PlayerPlaybackSnapshot,
    displayedPositionMs: Long,
    metrics: PlayerLayoutMetrics,
    horizontalSafeInsets: PlayerHorizontalSafeInsets,
    onUnlock: () -> Unit,
    showOpeningOverlay: Boolean,
    backdropArtwork: String?,
    logo: String?,
    title: String,
    onBackWithProgress: () -> Unit,
    openingLoadingMessage: String?,
    p2pInitialLoadingProgress: Float?,
    showP2pRebufferStats: Boolean,
    p2pRebufferMessage: String?,
    p2pRebufferProgress: Float?,
    currentGestureFeedback: GestureFeedbackState?,
    renderedGestureFeedback: GestureFeedbackState?,
    initialLoadCompleted: Boolean,
    pausedOverlayVisible: Boolean,
    activeSkipInterval: SkipInterval?,
    skipsToPostCredits: Boolean,
    skipIntervalDismissed: Boolean,
    controlsVisible: Boolean,
    onSkipInterval: (SkipInterval) -> Unit,
    onDismissSkipInterval: () -> Unit,
    sliderEdgeInsets: PlayerHorizontalSafeInsets,
    overlayBottomPadding: Dp,
    isSeries: Boolean,
    nextEpisodeInfo: NextEpisodeInfo?,
    showNextEpisodeCard: Boolean,
    nextEpisodeAutoPlaySearching: Boolean,
    nextEpisodeAutoPlaySourceName: String?,
    nextEpisodeAutoPlayCountdown: Int?,
    blurUnwatchedEpisodes: Boolean,
    onPlayNextEpisode: () -> Unit,
    onDismissNextEpisode: () -> Unit,
    onPlayFillerOnce: (() -> Unit)? = null,
    errorMessage: String?,
    onDismissError: () -> Unit,
    onRetryError: (() -> Unit)? = null,
    introSong: PlayerIntroSong? = null,
    introSongTiming: PlayerSourceTiming? = null,
    introSongDismissed: Boolean = false,
    onDismissIntroSong: () -> Unit = {},
    onOpenIntroSongLink: ((String) -> Unit)? = null,
) {
    AnimatedVisibility(
        visible = playerControlsLocked && lockedOverlayVisible,
        enter = fadeIn(),
        exit = fadeOut(),
    ) {
        LockedPlayerOverlay(
            playbackSnapshot = playbackSnapshot,
            displayedPositionMs = displayedPositionMs,
            metrics = metrics,
            horizontalSafeInsets = horizontalSafeInsets,
            onUnlock = onUnlock,
            useLegacyLayout = useLegacyLayout,
            showRemainingTime = showRemainingTime,
            modifier = Modifier.fillMaxSize(),
        )
    }

    AnimatedVisibility(
        visible = showOpeningOverlay,
        enter = fadeIn(),
        exit = fadeOut(),
    ) {
        OpeningOverlay(
            artwork = backdropArtwork,
            logo = logo,
            title = title,
            onBack = onBackWithProgress,
            horizontalSafeInsets = horizontalSafeInsets,
            modifier = Modifier.fillMaxSize(),
            message = openingLoadingMessage,
            progress = p2pInitialLoadingProgress,
        )
    }

    P2pLoadingStatus(
        visible = showP2pRebufferStats && errorMessage == null,
        message = p2pRebufferMessage,
        progress = p2pRebufferProgress,
        modifier = Modifier
            .align(Alignment.Center)
            .padding(top = 58.dp),
    )

    PlayerGestureOverlay(
        currentFeedback = currentGestureFeedback,
        renderedFeedback = renderedGestureFeedback,
        useLegacyLayout = useLegacyLayout,
        horizontalSafeInsets = horizontalSafeInsets,
        horizontalPadding = metrics.horizontalPadding,
    )

    // Provider action buttons share the safe window's bottom-end corner. Skip Intro sits at the
    // corner (as in Calium) and the Next Episode card stacks above it, so the two can never
    // cover each other when a source marker makes both visible at the same time.
    if (!playerControlsLocked) {
        PlayerBottomEndActions(
            isSeries = isSeries,
            nextEpisodeInfo = nextEpisodeInfo,
            nextEpisodeVisible = showNextEpisodeCard || nextEpisodeAutoPlaySearching ||
                nextEpisodeAutoPlayCountdown != null,
            nextEpisodeAutoPlaySearching = nextEpisodeAutoPlaySearching,
            nextEpisodeAutoPlaySourceName = nextEpisodeAutoPlaySourceName,
            nextEpisodeAutoPlayCountdown = nextEpisodeAutoPlayCountdown,
            blurUnwatchedEpisodes = blurUnwatchedEpisodes,
            onPlayNextEpisode = onPlayNextEpisode,
            onPlayFillerOnce = onPlayFillerOnce,
            onDismissNextEpisode = onDismissNextEpisode,
            activeSkipInterval = if (!initialLoadCompleted || pausedOverlayVisible) null else activeSkipInterval,
            skipsToPostCredits = skipsToPostCredits,
            skipIntervalDismissed = skipIntervalDismissed,
            controlsVisible = controlsVisible,
            onSkipInterval = onSkipInterval,
            onDismissSkipInterval = onDismissSkipInterval,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = sliderEdgeInsets.end, bottom = overlayBottomPadding),
        )
    }

    // The track badge owns the opposite (start) corner; it never shares an anchor with Skip
    // Intro or Next Episode. It stays out of the loading/pause surfaces so those keep the
    // full frame.
    if (introSong != null && initialLoadCompleted && !pausedOverlayVisible) {
        IntroSongBadge(
            song = introSong,
            timing = introSongTiming,
            positionMs = displayedPositionMs,
            dismissed = introSongDismissed,
            onDismiss = onDismissIntroSong,
            onOpenLink = onOpenIntroSongLink,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = sliderEdgeInsets.start, bottom = overlayBottomPadding),
        )
    }

    if (errorMessage != null) {
        ErrorModal(
            message = errorMessage,
            onDismiss = onDismissError,
            onRetry = onRetryError,
        )
    }
}

/**
 * Right-edge action stack for the player.
 *
 * Both children are anchored to the same bottom-end corner but never share a slot: the next
 * episode card is placed above Skip Intro, and the column only grows upward. Keeping this in one
 * composable makes the no-overlap contract testable without a full player runtime.
 */
@Composable
internal fun PlayerBottomEndActions(
    isSeries: Boolean,
    nextEpisodeInfo: NextEpisodeInfo?,
    nextEpisodeVisible: Boolean,
    nextEpisodeAutoPlaySearching: Boolean,
    nextEpisodeAutoPlaySourceName: String?,
    nextEpisodeAutoPlayCountdown: Int?,
    blurUnwatchedEpisodes: Boolean,
    onPlayNextEpisode: () -> Unit,
    onDismissNextEpisode: () -> Unit,
    onPlayFillerOnce: (() -> Unit)? = null,
    activeSkipInterval: SkipInterval?,
    skipsToPostCredits: Boolean,
    skipIntervalDismissed: Boolean,
    controlsVisible: Boolean,
    onSkipInterval: (SkipInterval) -> Unit,
    onDismissSkipInterval: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(PlayerOverlayStackGap),
    ) {
        if (isSeries) {
            NextEpisodeCard(
                nextEpisode = nextEpisodeInfo,
                visible = nextEpisodeVisible,
                isAutoPlaySearching = nextEpisodeAutoPlaySearching,
                autoPlaySourceName = nextEpisodeAutoPlaySourceName,
                autoPlayCountdownSec = nextEpisodeAutoPlayCountdown,
                blurred = blurUnwatchedEpisodes && nextEpisodeInfo?.isWatched == false,
                onPlayNext = onPlayNextEpisode,
                onPlayFillerOnce = onPlayFillerOnce,
                onDismiss = onDismissNextEpisode,
                modifier = Modifier.testTag(PlayerNextEpisodeCardTag),
            )
        }
        SkipIntroButton(
            interval = activeSkipInterval,
            skipsToPostCredits = skipsToPostCredits,
            dismissed = skipIntervalDismissed,
            controlsVisible = controlsVisible,
            onSkip = {
                activeSkipInterval?.let(onSkipInterval)
            },
            onDismiss = onDismissSkipInterval,
            modifier = Modifier.testTag(PlayerSkipIntroTag),
        )
    }
}

internal const val PlayerNextEpisodeCardTag = "player_next_episode_card"
internal const val PlayerSkipIntroTag = "player_skip_intro"
