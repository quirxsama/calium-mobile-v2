package com.nuvio.app.features.player

import androidx.compose.ui.Modifier
import com.nuvio.app.features.details.MetaVideo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PlayerRoomEpisodeIdentityTest {

    private val runtime = PlayerScreenRuntime(
        PlayerScreenArgs(
            profileId = 1,
            title = "Title",
            sourceUrl = "https://example.com/video.mp4",
            sourceAudioUrl = null,
            sourceHeaders = emptyMap(),
            sourceResponseHeaders = emptyMap(),
            streamType = null,
            providerName = "Calium",
            streamTitle = "1080p",
            streamSubtitle = "Türkçe Dublaj",
            initialBingeGroup = null,
            pauseDescription = null,
            onBack = {},
            onOpenInExternalPlayer = null,
            onOpenExternalUrl = null,
            modifier = Modifier,
            logo = null,
            poster = null,
            background = null,
            seasonNumber = 2,
            episodeNumber = 1,
            episodeTitle = null,
            episodeThumbnail = null,
            contentType = "series",
            videoId = "calium:abc:2:1",
            parentMetaId = "calium:abc",
            parentMetaType = "series",
            providerAddonId = "calium",
            torrentInfoHash = null,
            torrentFileIdx = null,
            torrentFilename = null,
            torrentTrackers = emptyList(),
            initialPositionMs = 0L,
            initialProgressFraction = null,
        ),
    ).apply {
        playerMetaVideos = listOf(
            MetaVideo(id = "calium:abc:1:1", title = "S1E1", season = 1, episode = 1),
            MetaVideo(id = "calium:abc:2:1", title = "S2E1", season = 2, episode = 1),
        )
    }

    @Test
    fun canonicalEpisodeIdWins() {
        assertEquals("calium:abc:2:1", runtime.resolveRoomEpisode("calium:abc:2:1")?.id)
    }

    @Test
    fun equivalentSeasonEpisodeIdentityResolvesWithoutUrls() {
        assertEquals("calium:abc:2:1", runtime.resolveRoomEpisode("other:2:1")?.id)
        assertEquals("calium:abc:1:1", runtime.resolveRoomEpisode("1:1")?.id)
    }

    @Test
    fun unknownIdentityDoesNotFallBackToThePlayingStream() {
        assertNull(runtime.resolveRoomEpisode("12345"))
        assertNull(runtime.resolveRoomEpisode("https://cdn.example/tr/1080p.mp4"))
        assertNull(runtime.resolveRoomEpisode(""))
    }
}
