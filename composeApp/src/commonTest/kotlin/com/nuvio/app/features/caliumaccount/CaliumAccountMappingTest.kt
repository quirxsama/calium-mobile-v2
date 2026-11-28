package com.nuvio.app.features.caliumaccount

import com.nuvio.app.features.library.LibraryItem
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Mapping coverage with the real Nuvio models (`LibraryItem`, `WatchProgressEntry`) and the real
 * `calium:` id convention, independent of the transport.
 */
class CaliumAccountMappingTest {

    @Test
    fun `favorite maps to a prefixed library item and back`() {
        val favorite = CaliumFavoriteWire(
            id = "anime-7",
            name = "Anime 7",
            poster = "https://example.invalid/7.jpg",
            addedAt = 42L,
        )

        val item = favorite.toLibraryItem()

        assertEquals("calium:anime-7", item.id)
        assertEquals("series", item.type)
        assertEquals("Anime 7", item.name)
        assertEquals(42L, item.savedAtEpochMs)

        val roundTrip = item.toCaliumFavorite()
        assertEquals("anime-7", roundTrip.id)
        assertEquals(favorite, roundTrip)
    }

    @Test
    fun `library item without the prefix is normalised once`() {
        val item = LibraryItem(
            id = "calium:anime-7",
            type = "series",
            name = "Anime 7",
            savedAtEpochMs = 42L,
        )

        assertEquals("anime-7", item.toCaliumFavorite().id)
        assertEquals("calium:anime-7", CaliumContentIds.libraryId("calium:anime-7"))
        assertEquals("calium:anime-7", CaliumContentIds.libraryId("anime-7"))
    }

    @Test
    fun `raw history row maps to the native canonical key`() {
        val row = CaliumHistoryWire(
            animeId = "anime-1",
            animeName = "Anime 1",
            poster = "poster",
            episodeId = "55929678139",
            episodeName = "Episode 2",
            episodeNumber = 2,
            seasonNumber = 1,
            progress = 60.0,
            duration = 180.0,
            updatedAt = 1_000L,
        )

        val entry = row.toWatchProgressEntry()!!

        assertEquals("calium:anime-1", entry.parentMetaId)
        assertEquals("calium:anime-1:1:2", entry.videoId)
        assertEquals("calium:anime-1_s1e2", entry.progressKey)
        assertEquals(60_000L, entry.lastPositionMs)
        assertEquals(180_000L, entry.durationMs)
        assertEquals(1_000L, entry.lastUpdatedEpochMs)
        assertEquals(1, entry.seasonNumber)
        assertEquals(2, entry.episodeNumber)
        assertEquals(33.3333, assertNotNull(entry.progressPercent).toDouble(), 0.001)
    }

    @Test
    fun `web seconds row keeps its exact position`() {
        val row = CaliumHistoryWire(
            animeId = "anime-1",
            animeName = "Anime 1",
            episodeId = "anime-1-ep1",
            episodeName = "Episode 1",
            seasonNumber = 1,
            episodeNumber = 1,
            progress = 600.0,
            duration = 1440.0,
            updatedAt = 1_000L,
        )

        val entry = row.toWatchProgressEntry()!!

        assertEquals(600_000L, entry.lastPositionMs)
        assertEquals(1_440_000L, entry.durationMs)
        assertEquals("calium:anime-1:1:1", entry.videoId)
        assertEquals("calium:anime-1_s1e1", entry.progressKey)
    }

    @Test
    fun `legacy composite fraction is preserved for its own episode`() {
        val row = CaliumHistoryWire(
            animeId = "anime-1",
            animeName = "Anime 1",
            episodeId = "calium:anime-1:1:2",
            episodeName = "Episode 2",
            seasonNumber = 1,
            episodeNumber = 2,
            progress = 0.4,
            duration = 180.0,
            updatedAt = 1_000L,
        )

        val entry = row.toWatchProgressEntry()!!

        assertEquals(72_000L, entry.lastPositionMs)
        assertEquals("calium:anime-1:1:2", entry.videoId)
    }

    @Test
    fun `unmarked raw id below one is seconds, not a fraction`() {
        val row = CaliumHistoryWire(
            animeId = "anime-1",
            animeName = "Anime 1",
            episodeId = "55929678139",
            episodeName = "Episode 2",
            seasonNumber = 1,
            episodeNumber = 2,
            progress = 0.4,
            duration = 180.0,
            updatedAt = 1_000L,
        )

        assertEquals(400L, row.toWatchProgressEntry()!!.lastPositionMs)
    }

    @Test
    fun `row without season and episode keeps the raw id and a raw key`() {
        val row = CaliumHistoryWire(
            animeId = "anime-1",
            animeName = "Anime 1",
            episodeId = "55929678139",
            episodeName = "Episode 2",
            progress = 60.0,
            duration = 180.0,
            updatedAt = 1_000L,
        )

        val entry = row.toWatchProgressEntry()!!

        assertEquals("55929678139", entry.videoId)
        assertEquals("calium:anime-1:55929678139", entry.progressKey)
    }

    @Test
    fun `unusable progress is skipped instead of guessed`() {
        val row = CaliumHistoryWire(
            animeId = "anime-1",
            animeName = "Anime 1",
            episodeId = "anime-1-ep1",
            episodeName = "Episode 1",
            progress = Double.NaN,
            duration = 1440.0,
            updatedAt = 1_000L,
        )

        assertNull(row.toWatchProgressEntry())
    }

    @Test
    fun `resume entry becomes a seconds history row with the resolved raw id`() {
        val entry = WatchProgressEntry(
            contentType = "series",
            parentMetaId = "calium:anime-1",
            parentMetaType = "series",
            videoId = "calium:anime-1:1:2",
            title = "Anime 1",
            poster = "poster",
            seasonNumber = 1,
            episodeNumber = 2,
            episodeTitle = "Episode 2",
            lastPositionMs = 60_000L,
            durationMs = 180_000L,
            lastUpdatedEpochMs = 1_000L,
        )

        val row = entry.toCaliumHistoryWire("55929678139")

        assertEquals("anime-1", row.animeId)
        assertEquals("55929678139", row.episodeId)
        assertEquals(60.0, row.progress)
        assertEquals(180.0, row.duration)
        assertEquals("Episode 2", row.episodeName)
        assertEquals(2, row.episodeNumber)
        assertEquals(1, row.seasonNumber)
        assertEquals(1_000L, row.updatedAt)
    }

    @Test
    fun `movie entry uses the film convention only when the resolver says so`() {
        val entry = WatchProgressEntry(
            contentType = "movie",
            parentMetaId = "calium:anime-9",
            parentMetaType = "movie",
            videoId = "calium:anime-9:1:1",
            title = "Film 9",
            seasonNumber = 1,
            episodeNumber = 1,
            lastPositionMs = 90_000L,
            durationMs = 600_000L,
            lastUpdatedEpochMs = 2_000L,
        )

        val row = entry.toCaliumHistoryWire(CALIUM_MOVIE_EPISODE_ID)

        assertEquals("anime-9", row.animeId)
        assertEquals("film", row.episodeId)
        assertEquals(90.0, row.progress)
        assertEquals(600.0, row.duration)
    }

    @Test
    fun `progress record keeps the canonical video id and milliseconds`() {
        val row = CaliumHistoryWire(
            animeId = "anime-1",
            animeName = "Anime 1",
            episodeId = "55929678139",
            episodeName = "Episode 1",
            seasonNumber = 1,
            episodeNumber = 1,
            progress = 60.0,
            duration = 180.0,
            updatedAt = 1_000L,
        )

        val record = row.toProgressSyncRecord()

        assertEquals("calium:anime-1", record.contentId)
        assertEquals("calium:anime-1:1:1", record.videoId)
        assertEquals(60_000L, record.position)
        assertEquals(180_000L, record.duration)
        assertEquals(1_000L, record.lastWatched)
        assertEquals("calium:anime-1_s1e1", record.progressKey)
        assertTrue(record.progressKey.startsWith("calium:"))
    }
}
