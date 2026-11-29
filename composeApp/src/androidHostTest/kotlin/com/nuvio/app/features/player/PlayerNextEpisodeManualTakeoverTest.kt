package com.nuvio.app.features.player

import android.app.Application
import android.content.Context
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaDetailsUiState
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import com.nuvio.app.features.watchprogress.WatchProgressStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Drives the real player runtime effects, not just [PlayerScreenRuntime.playNextEpisode]: the
 * successor request has to be launched and switched, not merely un-cancelled.
 *
 * Not covered here: a physical device tap. This lane has no ADB/emulator, so the pointer path is
 * covered by [PlayerNextEpisodeManualTapTest] at the Compose hit-test level and by the CP21
 * fixture dumps at the app level.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PlayerNextEpisodeManualTakeoverTest {
    @get:Rule
    val compose = createComposeRule()

    private val dispatcher = StandardTestDispatcher()
    private val scope = CoroutineScope(dispatcher)
    private val episodes = (1..4).map {
        MetaVideo(id = "takeover-test:1:$it", title = "Episode $it", season = 1, episode = it)
    }
    // 7 s before the end: inside the Calium last-seconds fallback and past the 99% threshold.
    private val nearEnd = PlayerPlaybackSnapshot(
        isLoading = false, isPlaying = false, positionMs = 1_193_000L, durationMs = 1_200_000L,
    )
    private val successorUrl = "https://example.com/episode-2-manual.mp4"

    @After
    fun cleanup() {
        PlayerSourceStreamsProvider.clear()
        scope.cancel()
        WatchProgressRepository.clearLocalState()
        RuntimeEnvironment.getApplication()
            .getSharedPreferences("nuvio_watch_progress", Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    @Test
    fun caliumManualTapSupersedesTheAutomaticCountdownAndSwitches() {
        installSuccessorProvider()
        val runtime = startRuntime(calium = true)
        compose.runOnIdle { runtime.updatePlaybackSnapshot(nearEnd) }
        compose.waitForIdle()
        // The automatic request runs on the test dispatcher up to its 5 s countdown.
        dispatcher.scheduler.runCurrent()
        compose.runOnIdle {
            assertTrue(runtime.nextEpisodeAutoPlayAutomatic)
            assertEquals(5, runtime.nextEpisodeAutoPlayCountdown)
            assertEquals(episodes[1].id, runtime.nextEpisodeAutoPlayTargetVideoId)
            val automaticJob = runtime.nextEpisodeAutoPlayJob

            // Its own threshold effect must never cancel the automatic job.
            runtime.playNextEpisode(automatic = true)
            assertSame(automaticJob, runtime.nextEpisodeAutoPlayJob)

            runtime.playNextEpisode()

            assertTrue(automaticJob?.isCancelled == true)
            assertNotSame(automaticJob, runtime.nextEpisodeAutoPlayJob)
            assertTrue(runtime.nextEpisodeAutoPlaySearching)
            assertFalse(runtime.nextEpisodeAutoPlayAutomatic)
        }
        // The successor request is a real switch: the fake Calium provider answers with episode 2.
        dispatcher.scheduler.runCurrent()
        compose.waitForIdle()
        compose.runOnIdle {
            assertEquals(1, runtime.activeSeasonNumber)
            assertEquals(2, runtime.activeEpisodeNumber)
            assertEquals(successorUrl, runtime.activeSourceUrl)
        }
    }

    @Test
    fun caliumManualTapForAnotherEpisodeDoesNotCancelTheRunningRequest() {
        installSuccessorProvider()
        val runtime = startRuntime(calium = true)
        compose.runOnIdle { runtime.updatePlaybackSnapshot(nearEnd) }
        compose.waitForIdle()
        dispatcher.scheduler.runCurrent()
        compose.runOnIdle {
            assertEquals(5, runtime.nextEpisodeAutoPlayCountdown)
            val automaticJob = runtime.nextEpisodeAutoPlayJob
            // A stale card for another episode must not take down the live request.
            runtime.nextEpisodeAutoPlayTargetVideoId = episodes[2].id
            runtime.playNextEpisode()

            assertSame(automaticJob, runtime.nextEpisodeAutoPlayJob)
            assertTrue(automaticJob?.isActive == true)
            assertEquals(5, runtime.nextEpisodeAutoPlayCountdown)
        }
    }

    @Test
    fun legacyPlaybackKeepsTheAutomaticRequestOnManualTap() {
        val runtime = startRuntime(calium = false)
        compose.runOnIdle { runtime.updatePlaybackSnapshot(nearEnd) }
        val automaticJob = compose.runOnIdle {
            assertTrue(runtime.nextEpisodeAutoPlaySearching)
            runtime.nextEpisodeAutoPlayJob
        }
        compose.runOnIdle { runtime.playNextEpisode() }
        compose.runOnIdle {
            assertSame(automaticJob, runtime.nextEpisodeAutoPlayJob)
            assertTrue(automaticJob?.isActive == true)
        }
    }

    private fun installSuccessorProvider() {
        PlayerSourceStreamsProvider.installWithTiming {
            PlayerProvidedSources(
                streams = listOf(
                    StreamItem(
                        name = "1080p",
                        url = successorUrl,
                        sourceName = "tr",
                        addonName = "Calium",
                        addonId = CALIUM_PLAYER_PROVIDER_ID,
                    ),
                ),
            )
        }
    }

    private fun startRuntime(calium: Boolean): PlayerScreenRuntime {
        WatchProgressStorage.initialize(RuntimeEnvironment.getApplication())
        WatchProgressRepository.clearLocalState()
        val runtime = PlayerScreenRuntime(
            PlayerScreenArgs(
                profileId = ProfileRepository.activeProfileId,
                title = "Series",
                sourceUrl = "https://example.com/episode-1.mp4",
                sourceAudioUrl = null,
                sourceHeaders = emptyMap(),
                sourceResponseHeaders = emptyMap(),
                streamType = null,
                providerName = if (calium) "Calium" else "Test",
                streamTitle = "1080p",
                streamSubtitle = null,
                initialBingeGroup = null,
                pauseDescription = null,
                onBack = {},
                onOpenInExternalPlayer = null,
                onOpenExternalUrl = null,
                modifier = Modifier,
                logo = null,
                poster = null,
                background = null,
                seasonNumber = 1,
                episodeNumber = 1,
                episodeTitle = "Episode 1",
                episodeThumbnail = null,
                contentType = "series",
                videoId = episodes[0].id,
                parentMetaId = "takeover-test",
                parentMetaType = "series",
                providerAddonId = if (calium) CALIUM_PLAYER_PROVIDER_ID else "test",
                torrentInfoHash = null,
                torrentFileIdx = null,
                torrentFilename = null,
                torrentTrackers = emptyList(),
                initialPositionMs = 0L,
                initialProgressFraction = null,
            ),
        ).apply {
            scope = this@PlayerNextEpisodeManualTakeoverTest.scope
            playerSettingsUiState = PlayerSettingsUiState(
                skipIntroEnabled = false,
                streamAutoPlayNextEpisodeEnabled = true,
                streamReuseLastLinkEnabled = false,
            )
            metaUiState = MetaDetailsUiState(
                meta = MetaDetails(
                    id = "takeover-test",
                    type = "series",
                    name = "Series",
                    videos = episodes,
                ),
            )
        }
        compose.setContent { runtime.BindPlayerRuntimeEffects() }
        compose.runOnIdle { assertEquals(2, runtime.nextEpisodeInfo?.episode) }
        return runtime
    }
}
