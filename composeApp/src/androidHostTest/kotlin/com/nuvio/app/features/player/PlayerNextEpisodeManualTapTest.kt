package com.nuvio.app.features.player

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.player.skip.NextEpisodeInfo
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

/**
 * Compose pointer-injection check that the card owns its press in both HUD states.
 *
 * Scope limit: this renders the overlay host alone. It proves the card's own hit path and that
 * `controlsVisible` does not gate it; it cannot prove the absence of a native/ancestor pointer
 * capture in the full player window, and it is not a physical-device tap. That half is covered by
 * the CP21 fixture dumps (card node `clickable=true` at its own bounds while the HUD is up).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w640dp-h360dp-land")
class PlayerNextEpisodeManualTapTest {
    @get:Rule
    val compose = createComposeRule()

    private var plays = 0
    private var dismissals = 0

    @Test
    fun fillerShortcutDoesNotTriggerTheMainStoryCard() {
        var fillerPlays = 0
        showOverlays(controlsVisible = false, onPlayFillerOnce = { fillerPlays++ })
        compose.onNodeWithText("Play S1 E2").assertIsDisplayed().performTouchInput { click() }
        compose.runOnIdle {
            assertEquals(1, fillerPlays)
            assertEquals(0, plays)
        }
    }

    @Test
    fun cardPressIsDeliveredWhileTheHudIsVisible() {
        showOverlays(controlsVisible = true)

        card().assertIsDisplayed()
        card().performTouchInput { click() }

        compose.runOnIdle {
            assertEquals(1, plays)
            assertEquals(0, dismissals)
        }
    }

    @Test
    fun cardPressIsDeliveredWhileTheHudIsHidden() {
        showOverlays(controlsVisible = false)

        card().assertIsDisplayed()
        card().performTouchInput { click() }

        compose.runOnIdle {
            assertEquals(1, plays)
            assertEquals(0, dismissals)
        }
    }

    private fun card() = compose.onNodeWithText("Next Episode")

    private fun showOverlays(controlsVisible: Boolean, onPlayFillerOnce: (() -> Unit)? = null) {
        compose.setContent {
            NuvioTheme {
                Box(Modifier.size(640.dp, 360.dp)) {
                    PlayerPlaybackOverlays(
                        playerControlsLocked = false,
                        useLegacyLayout = false,
                        lockedOverlayVisible = false,
                        playbackSnapshot = PlayerPlaybackSnapshot(
                            isLoading = false,
                            positionMs = 170_000L,
                            durationMs = 180_000L,
                        ),
                        displayedPositionMs = 170_000L,
                        metrics = PlayerLayoutMetrics.fromWidth(640.dp),
                        horizontalSafeInsets = PlayerHorizontalSafeInsets.None,
                        onUnlock = {},
                        showOpeningOverlay = false,
                        backdropArtwork = null,
                        logo = null,
                        title = "Series",
                        onBackWithProgress = {},
                        openingLoadingMessage = null,
                        p2pInitialLoadingProgress = null,
                        showP2pRebufferStats = false,
                        p2pRebufferMessage = null,
                        p2pRebufferProgress = null,
                        currentGestureFeedback = null,
                        renderedGestureFeedback = null,
                        initialLoadCompleted = true,
                        pausedOverlayVisible = false,
                        activeSkipInterval = null,
                        skipsToPostCredits = false,
                        skipIntervalDismissed = false,
                        controlsVisible = controlsVisible,
                        onSkipInterval = {},
                        onDismissSkipInterval = {},
                        sliderEdgeInsets = PlayerHorizontalSafeInsets(20.dp, 20.dp),
                        overlayBottomPadding = 84.dp,
                        isSeries = true,
                        nextEpisodeInfo = NextEpisodeInfo(
                            videoId = "series:1:2",
                            season = 1,
                            episode = 2,
                            title = "Next episode",
                            thumbnail = null,
                            overview = null,
                            released = null,
                            hasAired = true,
                            isWatched = false,
                            unairedMessage = null,
                        ).let { episode ->
                            if (onPlayFillerOnce == null) episode else episode.copy(
                                videoId = "series:1:3",
                                episode = 3,
                                skippedFillerCount = 1,
                                firstSkippedFiller = episode,
                            )
                        },
                        onPlayFillerOnce = onPlayFillerOnce,
                        showNextEpisodeCard = true,
                        nextEpisodeAutoPlaySearching = false,
                        nextEpisodeAutoPlaySourceName = null,
                        nextEpisodeAutoPlayCountdown = null,
                        blurUnwatchedEpisodes = false,
                        onPlayNextEpisode = { plays++ },
                        onDismissNextEpisode = { dismissals++ },
                        errorMessage = null,
                        onDismissError = {},
                    )
                }
            }
        }
    }
}
