package com.nuvio.app.features.player

import androidx.compose.ui.Modifier
import kotlinx.coroutines.flow.emptyFlow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Player-side room source for the existing party affordance.
 *
 * The details surface already hands its resolved Play selection to the shell. These pin the
 * player equivalent: only a canonical Calium selection can back a room, a movie keeps the
 * backend `film` convention, a series must carry the exact episode that is playing, and a player
 * already bound to a joined room never offers Create.
 */
class CaliumRoomPlaybackSourceTest {

    @Test
    fun nonCaliumPlaybackHasNoRoomSource() {
        assertNull(
            roomSource(
                contentId = "tt1234567",
                contentType = "movie",
                videoId = "tt1234567",
                seasonNumber = 1,
                episodeNumber = 2,
            ),
        )
        assertNull(roomSource(contentId = null))
        assertNull(roomSource(contentId = "  calium:  "))
    }

    @Test
    fun movieUsesTheFilmConventionAndDropsEpisodeFields() {
        val room = assertNotNull(
            roomSource(
                contentId = "calium:123",
                contentTitle = "  Movie Title  ",
                contentType = "movie",
                videoId = "calium:123:1:1",
                seasonNumber = 1,
                episodeNumber = 1,
                episodeTitle = "Feature",
                poster = " https://cdn.example/poster.jpg ",
            ),
        )

        assertEquals("calium:123", room.contentId)
        assertEquals("Movie Title", room.contentTitle)
        assertEquals("movie", room.contentType)
        assertNull(room.videoId)
        assertNull(room.seasonNumber)
        assertNull(room.episodeNumber)
        assertNull(room.episodeTitle)
        assertEquals("https://cdn.example/poster.jpg", room.poster)
        assertFalse(room.isPublic)
    }

    @Test
    fun seriesKeepsTheEpisodeThatIsPlaying() {
        val room = assertNotNull(
            roomSource(
                contentId = "calium:123",
                contentTitle = "Frieren",
                contentType = "series",
                videoId = "calium:123:2:5",
                seasonNumber = 2,
                episodeNumber = 5,
                episodeTitle = "The Journey",
            ),
        )

        assertEquals("calium:123:2:5", room.videoId)
        assertEquals(2, room.seasonNumber)
        assertEquals(5, room.episodeNumber)
        assertEquals("The Journey", room.episodeTitle)
    }

    @Test
    fun seriesWithoutTheExactEpisodeHasNoRoomSource() {
        // A canonical video id alone would force the shell to guess the season/episode.
        assertNull(
            roomSource(
                contentId = "calium:123",
                contentType = "series",
                videoId = "calium:123:2:5",
                seasonNumber = null,
                episodeNumber = null,
            ),
        )
        assertNull(
            roomSource(
                contentId = "calium:123",
                contentType = "series",
                seasonNumber = 2,
                episodeNumber = null,
            ),
        )
    }

    @Test
    fun blankTitleHasNoRoomSource() {
        assertNull(
            roomSource(
                contentId = "calium:123",
                contentTitle = "   ",
                contentType = "movie",
            ),
        )
    }

    @Test
    fun runtimeDerivesTheSourceFromTheActivePlayback() {
        val calium = PlayerScreenRuntime(
            playerArgs(
                parentMetaId = "calium:123",
                parentMetaType = "series",
                contentType = "series",
                videoId = "calium:123:1:4",
                seasonNumber = 1,
                episodeNumber = 4,
                episodeTitle = "Episode 4",
            ),
        )
        val room = assertNotNull(calium.caliumRoomCreateSource())
        assertEquals("calium:123", room.contentId)
        assertEquals(1, room.seasonNumber)
        assertEquals(4, room.episodeNumber)

        val hosted = PlayerScreenRuntime(
            playerArgs(
                parentMetaId = "tt1234567",
                parentMetaType = "movie",
                contentType = "movie",
                videoId = "tt1234567",
            ),
        )
        assertNull(hosted.caliumRoomCreateSource())
    }

    @Test
    fun claimRejectsAConcurrentSecondRequest() {
        val runtime = PlayerScreenRuntime(
            playerArgs(
                parentMetaId = "calium:123",
                parentMetaType = "movie",
                contentType = "movie",
            ),
        )

        assertNotNull(runtime.claimCaliumRoomAction())
        assertTrue(runtime.caliumRoomActionInFlight)
        assertNull(runtime.claimCaliumRoomAction())
    }

    @Test
    fun releasedClaimAllowsRetryAfterAnAbandonedHandOff() {
        // A guest sent to Account, or a shell that fell back to Details, keeps this player in the
        // back stack. Returning must be able to retry; duplicate rooms are the shell's guard.
        val runtime = PlayerScreenRuntime(
            playerArgs(
                parentMetaId = "calium:123",
                parentMetaType = "movie",
                contentType = "movie",
            ),
        )

        assertNotNull(runtime.claimCaliumRoomAction())
        runtime.releaseCaliumRoomAction()
        assertFalse(runtime.caliumRoomActionInFlight)
        assertNotNull(runtime.claimCaliumRoomAction())
    }

    @Test
    fun roomScopedPlaybackDoesNotOfferCreate() {
        // This player was launched to watch a joined room. Starting a second room from inside it
        // would split the party, so the create action must be absent for the whole session.
        val runtime = PlayerScreenRuntime(
            playerArgs(
                parentMetaId = "calium:123",
                parentMetaType = "series",
                contentType = "series",
                videoId = "calium:123:1:4",
                seasonNumber = 1,
                episodeNumber = 4,
                episodeTitle = "Episode 4",
                roomSession = stubRoomSession(),
            ),
        )

        assertNull(runtime.caliumRoomCreateSource())
        assertNull(runtime.claimCaliumRoomAction())
        assertFalse(runtime.caliumRoomActionInFlight)
    }

    @Test
    fun aSelectionWithoutASourceDoesNotClaimTheAction() {
        val runtime = PlayerScreenRuntime(
            playerArgs(
                parentMetaId = "tt1234567",
                parentMetaType = "movie",
                contentType = "movie",
            ),
        )

        assertNull(runtime.claimCaliumRoomAction())
        assertFalse(runtime.caliumRoomActionInFlight)
    }

    private fun roomSource(
        contentId: String? = "calium:123",
        contentTitle: String? = "Frieren",
        contentType: String? = "series",
        videoId: String? = null,
        seasonNumber: Int? = 1,
        episodeNumber: Int? = 2,
        episodeTitle: String? = null,
        poster: String? = null,
    ) = caliumRoomPlaybackSource(
        contentId = contentId,
        contentTitle = contentTitle,
        contentType = contentType,
        videoId = videoId,
        seasonNumber = seasonNumber,
        episodeNumber = episodeNumber,
        episodeTitle = episodeTitle,
        poster = poster,
    )

    private fun playerArgs(
        parentMetaId: String,
        parentMetaType: String,
        contentType: String?,
        videoId: String? = null,
        seasonNumber: Int? = null,
        episodeNumber: Int? = null,
        episodeTitle: String? = null,
        roomSession: PlayerRoomSession? = null,
    ) = PlayerScreenArgs(
        profileId = 1,
        title = "Frieren",
        sourceUrl = "https://example.com/video.mp4",
        sourceAudioUrl = null,
        sourceHeaders = emptyMap(),
        sourceResponseHeaders = emptyMap(),
        streamType = null,
        providerName = "Calium",
        streamTitle = "Source",
        streamSubtitle = null,
        initialBingeGroup = null,
        pauseDescription = null,
        onBack = {},
        onOpenInExternalPlayer = null,
        onOpenExternalUrl = null,
        modifier = Modifier,
        logo = null,
        poster = "https://cdn.example/poster.jpg",
        background = null,
        seasonNumber = seasonNumber,
        episodeNumber = episodeNumber,
        episodeTitle = episodeTitle,
        episodeThumbnail = null,
        contentType = contentType,
        videoId = videoId,
        parentMetaId = parentMetaId,
        parentMetaType = parentMetaType,
        providerAddonId = null,
        torrentInfoHash = null,
        torrentFileIdx = null,
        torrentFilename = null,
        torrentTrackers = emptyList(),
        initialPositionMs = 0L,
        initialProgressFraction = null,
        roomSession = roomSession,
    )

    private fun stubRoomSession(): PlayerRoomSession = object : PlayerRoomSession {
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
}
