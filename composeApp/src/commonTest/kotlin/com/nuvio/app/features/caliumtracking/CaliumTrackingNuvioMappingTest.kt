package com.nuvio.app.features.caliumtracking

import com.nuvio.app.features.tracking.TrackingExternalIds
import com.nuvio.app.features.tracking.TrackingListStatus
import com.nuvio.app.features.tracking.TrackingMediaKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class CaliumTrackingNuvioMappingTest {
    @Test
    fun `tracking statuses map both ways without losing a state`() {
        CaliumTrackingStatus.entries.forEach { status ->
            assertEquals(status, status.toNuvioListStatus().toCaliumTrackingStatus())
        }
        TrackingListStatus.entries.forEach { status ->
            assertEquals(status, status.toCaliumTrackingStatus().toNuvioListStatus())
        }
    }

    @Test
    fun `entry maps to the Nuvio media seam with calium content id`() {
        val entry = CaliumTrackingEntry(
            id = "e1",
            sourceId = "anime-1",
            malId = 21,
            anilistId = 21,
            title = "One Piece",
            totalEpisodes = 1000,
            value = CaliumTrackingValue(
                status = CaliumTrackingStatus.WATCHING,
                poster = "https://cdn.example/poster.jpg",
            ),
            version = 2,
        )

        val media = entry.toTrackingMediaReference()

        assertEquals(TrackingMediaKind.ANIME, media.kind)
        assertEquals("One Piece", media.title)
        assertEquals(21L, media.ids.mal)
        assertEquals(21L, media.ids.anilist)
        assertEquals("calium:anime-1", media.catalog?.contentId)
        assertEquals("series", media.catalog?.contentType)
        assertEquals("https://cdn.example/poster.jpg", media.posterUrl)
    }

    @Test
    fun `content ids round trip and keep an existing prefix`() {
        assertEquals("calium:anime-1", caliumTrackingContentId("anime-1"))
        assertEquals("calium:anime-1", caliumTrackingContentId("calium:anime-1"))
        assertEquals("anime-1", caliumTrackingRawSourceId("calium:anime-1"))
    }

    @Test
    fun `entry without a source id has no catalog reference`() {
        val entry = CaliumTrackingEntry(
            id = "e2",
            title = "Mapped only",
            anilistId = 7,
        )

        val media = entry.toTrackingMediaReference()

        assertEquals(null, media.catalog)
        assertEquals(TrackingExternalIds(anilist = 7L), media.ids)
        assertNotNull(entry.id)
    }
}
