package com.nuvio.app.features.player

import androidx.compose.ui.Modifier
import kotlinx.coroutines.flow.emptyFlow
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlayerRoomControlAuthorizationTest {

    private val defaultSession = object : PlayerRoomSession {
        override fun bind(control: PlayerRoomControl) = Unit
        override fun unbind() = Unit
        override val events = emptyFlow<PlayerRoomEvent>()
        override fun onLocalPlay() = Unit
        override fun onLocalPause() = Unit
        override fun onLocalSeeked() = Unit
        override fun onLocalRateChanged() = Unit
        override fun onPlayerReady() = Unit
        override fun onEpisodeChanged(episodeId: String, episodeName: String?) = Unit
        override fun onPlayerReconnect() = Unit
    }

    private val hostSession = object : PlayerRoomSession by defaultSession {
        override val canControlPlayback: Boolean
            get() = true
    }

    @Test
    fun roomDefaultDeniesPlaybackControl() {
        assertFalse(defaultSession.canControlPlayback)
        assertFalse(runtimeWith(defaultSession).canControlPlayback)
    }

    @Test
    fun hostOverrideEnablesRoomControl() {
        assertTrue(runtimeWith(hostSession).canControlPlayback)
    }

    @Test
    fun noRoomKeepsInheritedPlayerControls() {
        assertTrue(runtimeWith(null).canControlPlayback)
    }

    private fun runtimeWith(session: PlayerRoomSession?) = PlayerScreenRuntime(
        PlayerScreenArgs(
            profileId = 1,
            title = "Title",
            sourceUrl = "https://example.com/video.mp4",
            sourceAudioUrl = null,
            sourceHeaders = emptyMap(),
            sourceResponseHeaders = emptyMap(),
            streamType = null,
            providerName = "Provider",
            streamTitle = "Source",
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
            seasonNumber = null,
            episodeNumber = null,
            episodeTitle = null,
            episodeThumbnail = null,
            contentType = "movie",
            videoId = "tt1234567",
            parentMetaId = "tt1234567",
            parentMetaType = "movie",
            providerAddonId = null,
            torrentInfoHash = null,
            torrentFileIdx = null,
            torrentFilename = null,
            torrentTrackers = emptyList(),
            initialPositionMs = 0L,
            initialProgressFraction = null,
            roomSession = session,
        ),
    )
}
