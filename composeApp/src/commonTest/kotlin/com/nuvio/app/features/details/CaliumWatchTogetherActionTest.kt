package com.nuvio.app.features.details

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CaliumWatchTogetherActionTest {

    @Test
    fun `series room source uses the resolved play episode`() {
        val source = caliumWatchTogetherSource(
            meta = meta(type = "series"),
            seriesAction = episodeAction(),
            seriesStreamVideoId = "calium:1001:1:2",
        )

        assertEquals("calium:1001", source?.contentId)
        assertEquals("Fixture Show", source?.contentTitle)
        assertEquals("series", source?.contentType)
        assertEquals("calium:1001:1:2", source?.videoId)
        assertEquals(1, source?.seasonNumber)
        assertEquals(2, source?.episodeNumber)
        assertEquals("Bölüm 2", source?.episodeTitle)
        assertEquals("https://media.test/poster.jpg", source?.poster)
        assertEquals(false, source?.isPublic)
    }

    @Test
    fun `blank resolved video id falls back to the action video id`() {
        val source = caliumWatchTogetherSource(
            meta = meta(type = "series"),
            seriesAction = episodeAction(),
            seriesStreamVideoId = " ",
        )

        assertEquals("calium:1001:1:2", source?.videoId)
    }

    @Test
    fun `series without a resolved episode has no room action`() {
        val source = caliumWatchTogetherSource(
            meta = meta(type = "series"),
            seriesAction = null,
            seriesStreamVideoId = null,
        )

        assertNull(source)
    }

    @Test
    fun `movie leaves episode fields to the film convention`() {
        val source = caliumWatchTogetherSource(
            meta = meta(type = "movie"),
            seriesAction = episodeAction(),
            seriesStreamVideoId = "calium:1001:1:2",
        )

        assertEquals("calium:1001", source?.contentId)
        assertEquals("movie", source?.contentType)
        assertNull(source?.videoId)
        assertNull(source?.seasonNumber)
        assertNull(source?.episodeNumber)
        assertNull(source?.episodeTitle)
    }

    @Test
    fun `foreign content has no room action`() {
        val source = caliumWatchTogetherSource(
            meta = meta(type = "series", id = "tt1234567"),
            seriesAction = episodeAction(),
            seriesStreamVideoId = null,
        )

        assertNull(source)
        assertTrue(!source?.contentId.orEmpty().startsWith("calium:"))
    }

    private fun meta(
        type: String,
        id: String = "calium:1001",
    ) = MetaDetails(
        id = id,
        type = type,
        name = "Fixture Show",
        poster = "https://media.test/poster.jpg",
    )

    private fun episodeAction() = SeriesPrimaryAction(
        label = "S1:E2",
        videoId = "calium:1001:1:2",
        seasonNumber = 1,
        episodeNumber = 2,
        episodeTitle = "Bölüm 2",
        episodeThumbnail = null,
        resumePositionMs = null,
    )
}
