package com.nuvio.app.features.player

import android.app.Application
import android.content.Context
import androidx.compose.ui.Modifier
import com.nuvio.app.features.streams.StreamBehaviorHints
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import com.nuvio.app.features.watchprogress.WatchProgressStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * In-player recovery for Calium, driven by the provider bridge.
 *
 * Calium is not an add-on, so the add-on fetcher that the expired-link refresh and the source
 * fallback use can only answer "no streams". These pin the provider-backed replacement: the same
 * rendition is renewed, another one only when the source was actually auto-selected, local files
 * are never refreshed, and the work is bounded and fenced.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class CaliumRecoveryRuntimeTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val failedUrl = "https://cdn.example/tr-1080-expired"
    private val renewedUrl = "https://cdn.example/tr-1080-renewed"
    private val otherQualityUrl = "https://cdn.example/tr-720"

    private var providerCalls = 0
    private var lastRequest: PlayerSourceStreamsRequest? = null

    @Before
    fun initialize() {
        val context = RuntimeEnvironment.getApplication()
        listOf("nuvio_watch_progress", "nuvio_player_settings").forEach {
            context.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().commit()
        }
        PlayerSettingsStorage.initialize(context)
        WatchProgressStorage.initialize(context)
        WatchProgressRepository.clearLocalState()
        PlayerSourceStreamsProvider.clear()
        providerCalls = 0
        lastRequest = null
    }

    @After
    fun cleanup() {
        scope.cancel()
        PlayerSourceStreamsProvider.clear()
        WatchProgressRepository.clearLocalState()
    }

    @Test
    fun anExpiredLinkIsRenewedAtTheSamePosition() {
        installProvider(
            listOf(
                stream("tr", "1080p", renewedUrl),
                stream("tr", "720p", otherQualityUrl),
            ),
        )
        val player = playerRuntime(initialLoadCompleted = true)
        player.playbackSnapshot = PlayerPlaybackSnapshot(isLoading = false, positionMs = 90_000L)

        assertTrue(player.tryRecoverCaliumPlaybackAfterError("playback failed"))

        assertEquals(renewedUrl, player.activeSourceUrl)
        assertEquals(90_000L, player.activeInitialPositionMs)
        assertNull(player.errorMessage)
        assertEquals(1, providerCalls)
        assertEquals("calium:123:1:1", lastRequest?.videoId)
        assertEquals(1, lastRequest?.season)
        assertEquals(1, lastRequest?.episode)
    }

    @Test
    fun aFailedAutoSelectedStartMovesToAnotherQualityOfTheSameLanguage() {
        installProvider(
            listOf(
                // The provider can hand the same expired URL back; it must be skipped.
                stream("tr", "1080p", failedUrl),
                stream("tr", "720p", otherQualityUrl),
                stream("en", "1080p", "https://cdn.example/en-1080"),
            ),
        )
        val player = playerRuntime(autoSelected = true)

        assertTrue(player.tryRecoverCaliumPlaybackAfterError("playback failed"))

        assertEquals(otherQualityUrl, player.activeSourceUrl)
        assertNull(player.errorMessage)
    }

    @Test
    fun aSourceTheUserPickedNeverSwitchesToAnotherRendition() {
        installProvider(listOf(stream("tr", "720p", otherQualityUrl)))
        val player = playerRuntime(autoSelected = false)

        assertTrue(player.tryRecoverCaliumPlaybackAfterError("playback failed"))

        assertEquals(failedUrl, player.activeSourceUrl)
        assertEquals("playback failed", player.errorMessage)
    }

    @Test
    fun anExplicitTrackChoiceIsNeverReplacedButStillGetsItsOwnLinkRenewed() {
        installProvider(listOf(stream("tr", "720p", otherQualityUrl)))
        val declined = playerRuntime(autoSelected = true)
        declined.caliumUserSelectedAudio = true

        assertTrue(declined.tryRecoverCaliumPlaybackAfterError("playback failed"))
        assertEquals(failedUrl, declined.activeSourceUrl)

        installProvider(listOf(stream("tr", "1080p", renewedUrl)))
        val renewed = playerRuntime(autoSelected = true)
        renewed.caliumUserSelectedAudio = true

        assertTrue(renewed.tryRecoverCaliumPlaybackAfterError("playback failed"))
        assertEquals(renewedUrl, renewed.activeSourceUrl)
        assertNull(renewed.errorMessage)
    }

    @Test
    fun aDownloadedEpisodeIsNeverRefreshed() {
        installProvider(listOf(stream("tr", "1080p", renewedUrl)))
        val player = playerRuntime(sourceUrl = "file:///data/user/0/app/files/episode.mp4")

        assertFalse(player.tryRecoverCaliumPlaybackAfterError("playback failed"))

        assertEquals(0, providerCalls)
    }

    @Test
    fun nonCaliumPlaybackKeepsTheExistingPaths() {
        installProvider(listOf(stream("tr", "1080p", renewedUrl)))
        val player = playerRuntime(providerAddonId = "some-addon", providerName = "Some Addon")

        assertFalse(player.tryRecoverCaliumPlaybackAfterError("playback failed"))

        assertEquals(0, providerCalls)
        assertNull(player.caliumRecoveryJob)
    }

    @Test
    fun aMissingProviderLeavesTheFailureToNuvio() {
        val player = playerRuntime()

        assertFalse(player.tryRecoverCaliumPlaybackAfterError("playback failed"))
    }

    @Test
    fun theSameFailedUrlIsRecoveredOnlyOnce() {
        installProvider(emptyList())
        val player = playerRuntime()

        assertTrue(player.tryRecoverCaliumPlaybackAfterError("playback failed"))
        assertFalse(player.tryRecoverCaliumPlaybackAfterError("playback failed"))

        assertEquals(1, providerCalls)
        assertEquals("playback failed", player.errorMessage)
    }

    @Test
    fun recoveryStopsAfterItsBoundedAttempts() {
        installProvider(emptyList())
        val player = playerRuntime()

        repeat(MAX_CALIUM_RECOVERY_ATTEMPTS) { index ->
            player.activeSourceUrl = "https://cdn.example/failed-$index"
            assertTrue(player.tryRecoverCaliumPlaybackAfterError("playback failed"))
        }
        player.activeSourceUrl = "https://cdn.example/failed-last"

        assertFalse(player.tryRecoverCaliumPlaybackAfterError("playback failed"))
        assertEquals(MAX_CALIUM_RECOVERY_ATTEMPTS, providerCalls)
    }

    @Test
    fun aSourceThatMovedDuringTheProviderCallIsNotReplaced() {
        val movedUrl = "https://cdn.example/moved.mkv"
        val player = playerRuntime()
        installProvider(listOf(stream("tr", "1080p", renewedUrl))) {
            player.activeSourceUrl = movedUrl
        }

        assertTrue(player.tryRecoverCaliumPlaybackAfterError("playback failed"))

        assertEquals(movedUrl, player.activeSourceUrl)
        assertNull(player.errorMessage)
    }

    @Test
    fun aSpentBudgetStillOwnsTheFailureInsteadOfPollingAddOns() {
        installProvider(emptyList())
        val player = playerRuntime()
        repeat(MAX_CALIUM_RECOVERY_ATTEMPTS) { index ->
            player.activeSourceUrl = "https://cdn.example/attempt-$index"
            assertTrue(player.tryRecoverCaliumPlaybackAfterError("playback failed"))
        }
        player.activeSourceUrl = "https://cdn.example/attempt-last"
        player.errorMessage = null

        // The add-on refresh and fallback cannot answer for a provider item, so the failure is
        // reported here instead of falling through to an empty add-on search.
        assertTrue(player.handleCaliumPlaybackFailure("startup timed out"))
        assertEquals("startup timed out", player.errorMessage)
        assertEquals(MAX_CALIUM_RECOVERY_ATTEMPTS, providerCalls)
    }

    @Test
    fun aProviderFailureIsReportedAndTheUrlCanStillBeRecovered() {
        PlayerSourceStreamsProvider.installWithTiming { throw IllegalStateException("bridge down") }
        val player = playerRuntime()

        assertTrue(player.handleCaliumPlaybackFailure("playback failed"))
        assertEquals("playback failed", player.errorMessage)
        // The bridge failed, so nothing was learned about the URL: it is not written off.
        assertNull(player.caliumRecoveryAttemptedSourceUrl)
        assertEquals(1, player.caliumRecoveryAttempts)

        installProvider(listOf(stream("tr", "1080p", renewedUrl)))
        assertTrue(player.handleCaliumPlaybackFailure("playback failed"))
        assertEquals(renewedUrl, player.activeSourceUrl)
    }

    @Test
    fun nonCaliumPlaybackIsNotOwnedByTheProviderBridge() {
        installProvider(emptyList())
        val player = playerRuntime(providerAddonId = "some-addon", providerName = "Some Addon")

        assertFalse(player.handleCaliumPlaybackFailure("playback failed"))
        assertNull(player.errorMessage)
        assertEquals(0, providerCalls)
    }

    private fun installProvider(
        streams: List<StreamItem>,
        beforeAnswer: () -> Unit = {},
    ) {
        PlayerSourceStreamsProvider.installWithTiming { request ->
            providerCalls += 1
            lastRequest = request
            beforeAnswer()
            PlayerProvidedSources(streams = streams)
        }
    }

    private fun stream(
        language: String,
        quality: String,
        url: String,
    ) = StreamItem(
        name = quality,
        description = language,
        url = url,
        sourceName = language,
        addonName = "Calium",
        addonId = CALIUM_PLAYER_PROVIDER_ID,
        behaviorHints = StreamBehaviorHints(bingeGroup = "calium:$language"),
    )

    private fun playerRuntime(
        sourceUrl: String = failedUrl,
        autoSelected: Boolean = true,
        providerAddonId: String = CALIUM_PLAYER_PROVIDER_ID,
        providerName: String = "Calium",
        initialLoadCompleted: Boolean = false,
    ) = PlayerScreenRuntime(
        PlayerScreenArgs(
            profileId = 1,
            title = "Frieren",
            sourceUrl = sourceUrl,
            sourceAudioUrl = null,
            sourceHeaders = emptyMap(),
            sourceResponseHeaders = emptyMap(),
            streamType = null,
            providerName = providerName,
            streamTitle = "Türkçe Dublaj",
            streamSubtitle = null,
            initialBingeGroup = "calium:tr",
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
            videoId = "calium:123:1:1",
            parentMetaId = "calium:123",
            parentMetaType = "series",
            providerAddonId = providerAddonId,
            torrentInfoHash = null,
            torrentFileIdx = null,
            torrentFilename = null,
            torrentTrackers = emptyList(),
            initialPositionMs = 0L,
            initialProgressFraction = null,
            stream = stream("tr", "1080p", sourceUrl),
            sourceAutoSelected = autoSelected,
        ),
    ).apply {
        scope = this@CaliumRecoveryRuntimeTest.scope
        this.initialLoadCompleted = initialLoadCompleted
        playerSettingsUiState = PlayerSettingsUiState()
    }
}
