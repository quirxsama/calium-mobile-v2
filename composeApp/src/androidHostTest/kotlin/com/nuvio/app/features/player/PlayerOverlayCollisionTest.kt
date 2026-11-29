package com.nuvio.app.features.player

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.player.skip.NextEpisodeInfo
import com.nuvio.app.features.player.skip.SkipInterval
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The player puts Skip Intro on the right (Calium parity) and the intro-song/Spotify badge on the
 * left. If both a skip interval and the next-episode card are visible, the card must stack above
 * the skip button instead of covering it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w640dp-h360dp-land")
class PlayerOverlayCollisionTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun nextEpisodeCardStacksAboveSkipIntroOnTheRightEdge() {
        compose.setContent {
            NuvioTheme {
                Box(modifier = Modifier.size(640.dp, 360.dp)) {
                    PlayerBottomEndActions(
                        isSeries = true,
                        nextEpisodeInfo = nextEpisode(),
                        nextEpisodeVisible = true,
                        nextEpisodeAutoPlaySearching = false,
                        nextEpisodeAutoPlaySourceName = "Source",
                        nextEpisodeAutoPlayCountdown = null,
                        blurUnwatchedEpisodes = false,
                        onPlayNextEpisode = {},
                        onDismissNextEpisode = {},
                        activeSkipInterval = SkipInterval(
                            startTime = 10.0,
                            endTime = 40.0,
                            type = "intro",
                            provider = "calium",
                        ),
                        skipsToPostCredits = false,
                        skipIntervalDismissed = false,
                        controlsVisible = true,
                        onSkipInterval = {},
                        onDismissSkipInterval = {},
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 20.dp, bottom = 20.dp),
                    )
                }
            }
        }

        val nextEpisode = compose.onNodeWithTag(PlayerNextEpisodeCardTag).getUnclippedBoundsInRoot()
        val skipIntro = compose.onNodeWithTag(PlayerSkipIntroTag).getUnclippedBoundsInRoot()

        assertTrue(nextEpisode.bottom <= skipIntro.top, "next episode card must sit above Skip Intro")
        assertTrue(skipIntro.left > 320.dp, "Skip Intro must be anchored in the right half")
        assertTrue(skipIntro.right <= 620.dp, "Skip Intro must stay inside the end padding")
    }

    @Test
    fun introSongBadgeKeepsTheLeftCornerClearOfSkipIntro() {
        compose.setContent {
            NuvioTheme {
                Box(modifier = Modifier.size(640.dp, 360.dp)) {
                    PlayerBottomEndActions(
                        isSeries = false,
                        nextEpisodeInfo = null,
                        nextEpisodeVisible = false,
                        nextEpisodeAutoPlaySearching = false,
                        nextEpisodeAutoPlaySourceName = null,
                        nextEpisodeAutoPlayCountdown = null,
                        blurUnwatchedEpisodes = false,
                        onPlayNextEpisode = {},
                        onDismissNextEpisode = {},
                        activeSkipInterval = SkipInterval(
                            startTime = 10.0,
                            endTime = 40.0,
                            type = "intro",
                            provider = "calium",
                        ),
                        skipsToPostCredits = false,
                        skipIntervalDismissed = false,
                        controlsVisible = true,
                        onSkipInterval = {},
                        onDismissSkipInterval = {},
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 20.dp, bottom = 20.dp),
                    )
                    IntroSongBadge(
                        song = PlayerIntroSong(
                            title = "Song",
                            artist = "Artist",
                            coverUrl = null,
                            spotifyUrl = "https://open.spotify.com/track/abc",
                        ),
                        timing = PlayerSourceTiming(introStartMs = 10_000L, introEndMs = 40_000L),
                        positionMs = 20_000L,
                        dismissed = false,
                        onDismiss = {},
                        onOpenLink = {},
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(start = 20.dp, bottom = 20.dp),
                    )
                }
            }
        }

        val badge = compose.onNodeWithText("Song").getUnclippedBoundsInRoot()
        val skipIntro = compose.onNodeWithText("Skip Intro").getUnclippedBoundsInRoot()

        assertTrue(badge.right < skipIntro.left, "track badge and Skip Intro must not overlap")
        assertTrue(badge.left < 320.dp, "track badge must keep the left anchor")
    }

    private fun nextEpisode() = NextEpisodeInfo(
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
    )

    @Test
    fun timelineAnchorRaisesTheCardFloor() {
        assertEquals(92.dp, playerOverlayBottomPadding(basePadding = 92.dp, hudTimelineAnchorHeight = 0.dp))
        assertEquals(134.dp, playerOverlayBottomPadding(basePadding = 92.dp, hudTimelineAnchorHeight = 124.dp))
        assertEquals(160.dp, playerOverlayBottomPadding(basePadding = 92.dp, hudTimelineAnchorHeight = 150.dp))
    }

    @Test
    fun cardsSitAboveTheTimelineAndStayTappable() {
        var skipClicks = 0
        var timelineClicks = 0
        compose.setContent {
            NuvioTheme {
                Box(modifier = Modifier.size(640.dp, 360.dp)) {
                    // Bottom HUD rows: a 50 dp action row at the window bottom, the seek bar above
                    // it, and 8 dp of bottom inset. The timeline top is therefore 8 + 50 + 48 =
                    // 106 dp from the window bottom - the distance the HUD reports.
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(bottom = 8.dp),
                    ) {
                        Column(modifier = Modifier.align(Alignment.BottomCenter)) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag(PlayerFakeTimelineTag),
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .background(Color.Black)
                                    .clickable { timelineClicks++ }
                                    .testTag(PlayerFakeActionsTag),
                            )
                        }
                    }
                    PlayerBottomEndActions(
                        isSeries = false,
                        nextEpisodeInfo = null,
                        nextEpisodeVisible = false,
                        nextEpisodeAutoPlaySearching = false,
                        nextEpisodeAutoPlaySourceName = null,
                        nextEpisodeAutoPlayCountdown = null,
                        blurUnwatchedEpisodes = false,
                        onPlayNextEpisode = {},
                        onDismissNextEpisode = {},
                        activeSkipInterval = SkipInterval(
                            startTime = 10.0,
                            endTime = 40.0,
                            type = "intro",
                            provider = "calium",
                        ),
                        skipsToPostCredits = false,
                        skipIntervalDismissed = false,
                        controlsVisible = true,
                        onSkipInterval = { skipClicks++ },
                        onDismissSkipInterval = {},
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(
                                end = 20.dp,
                                bottom = playerOverlayBottomPadding(
                                    basePadding = 92.dp,
                                    hudTimelineAnchorHeight = 106.dp,
                                ),
                            ),
                    )
                }
            }
        }

        val timeline = compose.onNodeWithTag(PlayerFakeTimelineTag).getUnclippedBoundsInRoot()
        val skipIntro = compose.onNodeWithTag(PlayerSkipIntroTag).getUnclippedBoundsInRoot()
        assertTrue(
            skipIntro.bottom <= timeline.top,
            "skip button must sit above the seek bar, not above the whole HUD column",
        )

        compose.onNodeWithText("Skip Intro").performClick()
        compose.onNodeWithTag(PlayerFakeActionsTag).performClick()
        compose.runOnIdle {
            assertEquals(1, skipClicks, "skip must stay tappable next to the HUD")
            assertEquals(1, timelineClicks, "the action row must stay tappable below the reserve")
        }
    }

    private companion object {
        const val PlayerFakeTimelineTag = "player_fake_timeline"
        const val PlayerFakeActionsTag = "player_fake_actions"
    }
}
