package com.nuvio.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Route-bound room creation and Calium social route validation.
 *
 * These pin the shell's contract with the feature owners: only canonical Calium ids become raw
 * room ids, the backend's field limits are applied before navigation, and the guest/launch
 * payload is one-shot.
 */
class CaliumRoomCreateTargetTest {

    @Test
    fun canonicalContentIdYieldsTheRawAniziumAnimeId() {
        assertEquals("123", caliumRoomRawAnimeId("calium:123"))
        assertEquals("123", caliumRoomRawAnimeId("  calium:123:1:4  "))
    }

    @Test
    fun foreignOrBlankContentIdIsRejected() {
        assertNull(caliumRoomRawAnimeId(null))
        assertNull(caliumRoomRawAnimeId(""))
        assertNull(caliumRoomRawAnimeId("tt1234567"))
        assertNull(caliumRoomRawAnimeId("calium:"))
    }

    @Test
    fun rawEpisodeAndTitleAreKept() {
        val target = buildCaliumRoomCreateTarget(
            source = source(
                contentTitle = "Frieren",
                episodeTitle = "The Journey's End",
                poster = "https://cdn.example/poster.jpg",
                isPublic = true,
            ),
            rawEpisodeId = "ep-42",
        )

        assertNotNull(target)
        assertEquals("123", target.animeId)
        assertEquals("Frieren", target.animeName)
        assertEquals("ep-42", target.episodeId)
        assertEquals("The Journey's End", target.episodeName)
        assertEquals("https://cdn.example/poster.jpg", target.poster)
        assertTrue(target.isPublic)
    }

    @Test
    fun blankTitleOrEpisodeIsRejected() {
        assertNull(buildCaliumRoomCreateTarget(source(contentTitle = "   "), "ep-1"))
        assertNull(buildCaliumRoomCreateTarget(source(), ""))
        assertNull(buildCaliumRoomCreateTarget(source(), "  "))
    }

    @Test
    fun backendLimitsAreApplied() {
        val target = buildCaliumRoomCreateTarget(
            source = source(
                contentTitle = "t".repeat(250),
                episodeTitle = "e".repeat(250),
                poster = "p".repeat(600),
            ),
            rawEpisodeId = "ep-1",
        )

        assertNotNull(target)
        assertEquals(200, target.animeName.length)
        assertEquals(200, target.episodeName?.length)
        assertEquals(500, target.poster?.length)
    }

    @Test
    fun blankOptionalFieldsBecomeNull() {
        val target = buildCaliumRoomCreateTarget(
            source = source(episodeTitle = " ", poster = " "),
            rawEpisodeId = "film",
        )

        assertNotNull(target)
        assertNull(target.episodeName)
        assertNull(target.poster)
        assertEquals(CaliumMovieEpisodeId, target.episodeId)
    }

    @Test
    fun canonicalVideoUsesTheDetailMapper() {
        val canonical = caliumRoomCanonicalVideoId(
            contentId = "calium:123",
            videoId = "calium:123:1:4",
            seasonNumber = 1,
            episodeNumber = 4,
        )
        val raw = caliumRoomRawEpisodeId(
            canonicalVideoId = canonical,
            videoId = "calium:123:1:4",
            isMovie = false,
            resolvedCanonicalEpisodeId = "ep-raw",
        )

        assertEquals("calium:123:1:4", canonical)
        assertEquals("ep-raw", raw)
    }

    @Test
    fun seasonAndEpisodeBuildTheCanonicalVideoId() {
        val canonical = caliumRoomCanonicalVideoId(
            contentId = "calium:123",
            videoId = null,
            seasonNumber = 2,
            episodeNumber = 7,
        )
        val raw = caliumRoomRawEpisodeId(
            canonicalVideoId = canonical,
            videoId = null,
            isMovie = false,
            resolvedCanonicalEpisodeId = "ep-raw",
        )

        assertEquals("calium:123:2:7", canonical)
        assertEquals("ep-raw", raw)
    }

    @Test
    fun movieFallsBackToFilmWhenTheDetailHasNoEpisode() {
        assertEquals(
            CaliumMovieEpisodeId,
            caliumRoomRawEpisodeId(
                canonicalVideoId = null,
                videoId = null,
                isMovie = true,
                resolvedCanonicalEpisodeId = null,
            ),
        )
        assertNull(
            caliumRoomRawEpisodeId(
                canonicalVideoId = null,
                videoId = null,
                isMovie = false,
                resolvedCanonicalEpisodeId = null,
            ),
        )
    }

    /**
     * The Watch action resolves the room's raw episode against the detail. A movie room stores
     * the `film` sentinel, which no episode carries; only that authoritative sentinel maps to the
     * single feature. Any other unmatched raw id must stay unresolved so a series shows Details
     * instead of a guessed episode.
     */
    @Test
    fun onlyTheFilmSentinelResolvesAnUnmatchedRoomEpisode() {
        assertEquals(1 to 1, caliumRoomSentinelEpisode("film"))
        assertEquals(1 to 1, caliumRoomSentinelEpisode("  film  "))
        assertNull(caliumRoomSentinelEpisode("ep-404"))
        assertNull(caliumRoomSentinelEpisode("calium:123:1:1"))
        assertNull(caliumRoomSentinelEpisode(""))
        assertNull(caliumRoomSentinelEpisode(null))
    }

    @Test
    fun rawEpisodePassesThroughWithoutCanonicalResolution() {
        assertNull(
            caliumRoomCanonicalVideoId(
                contentId = "calium:123",
                videoId = "ep-raw",
                seasonNumber = null,
                episodeNumber = null,
            ),
        )
        assertEquals(
            "ep-raw",
            caliumRoomRawEpisodeId(
                canonicalVideoId = null,
                videoId = "ep-raw",
                isMovie = false,
                resolvedCanonicalEpisodeId = null,
            ),
        )
    }

    @Test
    fun playerStartPositionSurvivesTargetAndGuestStore() {
        val target = buildCaliumRoomCreateTarget(
            source(startPositionMs = 42_500L),
            "ep-1",
        )!!

        assertEquals(42_500L, target.startPositionMs)
        CaliumRoomCreateStore.remember(target)
        assertEquals(42_500L, CaliumRoomCreateStore.peek()?.startPositionMs)
        CaliumRoomCreateStore.clear()
    }

    @Test
    fun zeroOrNegativePlayerStartPositionIsDropped() {
        assertNull(buildCaliumRoomCreateTarget(source(startPositionMs = 0L), "ep-1")?.startPositionMs)
        assertNull(buildCaliumRoomCreateTarget(source(startPositionMs = -1L), "ep-1")?.startPositionMs)
    }

    @Test
    fun startPositionIsRoomAndAccountBoundAndOneShot() {
        CaliumRoomStartPositionStore.clear()
        CaliumRoomStartPositionStore.remember("room-a", "account-a", 42_000L)

        assertNull(CaliumRoomStartPositionStore.take("room-b", "account-a"))
        assertNull(CaliumRoomStartPositionStore.take("room-a", "account-b"))
        assertEquals(42_000L, CaliumRoomStartPositionStore.take("room-a", "account-a"))
        assertNull(CaliumRoomStartPositionStore.take("room-a", "account-a"))

        CaliumRoomStartPositionStore.remember("room-b", "account-a", 0L)
        assertNull(CaliumRoomStartPositionStore.take("room-b", "account-a"))
        CaliumRoomStartPositionStore.remember("room-b", null, 42_000L)
        assertNull(CaliumRoomStartPositionStore.take("room-b", "account-a"))
    }

    @Test
    fun pendingCreateIsOneShot() {
        val target = buildCaliumRoomCreateTarget(source(), "ep-1")!!
        CaliumRoomCreateStore.remember(target)

        assertEquals(target, CaliumRoomCreateStore.peek())
        CaliumRoomCreateStore.clear()
        assertNull(CaliumRoomCreateStore.peek())
    }

    @Test
    fun launchStoreIsRouteBoundAndOneShot() {
        CaliumRoomCreateLaunchStore.clear()
        val first = buildCaliumRoomCreateTarget(source(), "ep-1")!!
        val second = buildCaliumRoomCreateTarget(
            source(contentTitle = "Other"),
            "ep-2",
        )!!

        val firstId = CaliumRoomCreateLaunchStore.put(first)
        val secondId = CaliumRoomCreateLaunchStore.put(second)

        assertEquals(first, CaliumRoomCreateLaunchStore.get(firstId))
        assertEquals(second, CaliumRoomCreateLaunchStore.take(secondId))
        assertNull(CaliumRoomCreateLaunchStore.take(secondId))

        CaliumRoomCreateLaunchStore.remove(firstId)
        assertNull(CaliumRoomCreateLaunchStore.get(firstId))
    }

    @Test
    fun profileUsernamesAreValidated() {
        assertEquals("", caliumProfileUsername(""))
        assertEquals("me", caliumProfileUsername(" me "))
        assertEquals("@me", caliumProfileUsername("@me"))
        assertEquals("quirx_kaan", caliumProfileUsername("quirx_kaan"))
        assertNull(caliumProfileUsername("bad name"))
        assertNull(caliumProfileUsername("bad/name"))
        assertNull(caliumProfileUsername("x".repeat(33)))
    }

    @Test
    fun listAndAnimeIdsAreValidated() {
        assertEquals("cm123_abc-DEF", caliumListId(" cm123_abc-DEF "))
        assertNull(caliumListId(""))
        assertNull(caliumListId("bad/id"))
        assertNull(caliumListId("x".repeat(65)))

        assertEquals("calium:42", caliumAnimeContentId("42"))
        assertEquals("calium:42", caliumAnimeContentId("calium:42"))
        assertNull(caliumAnimeContentId(" "))
    }

    private fun source(
        contentTitle: String = "Frieren",
        episodeTitle: String? = null,
        poster: String? = null,
        isPublic: Boolean = false,
        startPositionMs: Long? = null,
    ): CaliumRoomCreateSource = CaliumRoomCreateSource(
        contentId = "calium:123",
        contentTitle = contentTitle,
        contentType = "series",
        videoId = "calium:123:1:4",
        seasonNumber = 1,
        episodeNumber = 4,
        episodeTitle = episodeTitle,
        poster = poster,
        isPublic = isPublic,
        startPositionMs = startPositionMs,
    )
}
