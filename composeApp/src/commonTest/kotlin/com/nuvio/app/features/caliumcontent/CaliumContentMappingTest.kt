package com.nuvio.app.features.caliumcontent

import com.nuvio.app.features.catalog.CaliumCatalogFeed
import com.nuvio.app.features.catalog.CatalogTarget
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CaliumContentMappingTest {

    @Test
    fun `content ids keep raw anizium ids at the boundary`() {
        val contentId = CaliumContentIds.contentId("1001")

        assertEquals("calium:1001", contentId)
        assertEquals("1001", CaliumContentIds.animeId(contentId))
        assertTrue(CaliumContentIds.isCaliumId(contentId))
        assertFalse(CaliumContentIds.isCaliumId("tt1234567"))
        assertNull(CaliumContentIds.animeId("tt1234567"))
    }

    @Test
    fun `movie playback resolves the single feature episode`() {
        val ref = CaliumContentIds.resolvePlayback(
            videoId = "calium:1001",
            parentMetaId = "calium:1001",
            season = null,
            episode = null,
        )

        assertEquals("calium:1001", ref?.contentId)
        assertEquals("1001", ref?.animeId)
        assertEquals(1, ref?.season)
        assertEquals(1, ref?.episode)
    }

    @Test
    fun `series playback keeps canonical season and episode`() {
        val ref = CaliumContentIds.resolvePlayback(
            videoId = "calium:1001:2:7",
            parentMetaId = "calium:1001",
            season = null,
            episode = null,
        )

        assertEquals(2, ref?.season)
        assertEquals(7, ref?.episode)
    }

    @Test
    fun `detail mapping builds canonical episode video ids`() {
        val meta = detail().toMetaDetails(similar = emptyList())

        assertEquals("calium:1001", meta.id)
        assertEquals("series", meta.type)
        assertEquals("2024", meta.releaseInfo)
        assertEquals("8.4", meta.imdbRating)
        assertEquals(listOf("Aksiyon"), meta.genres)
        assertEquals(2, meta.videos.size)
        assertEquals("calium:1001:1:1", meta.videos[0].id)
        assertEquals("calium:1001:1:2", meta.videos[1].id)
        assertEquals(24, meta.videos[0].runtime)
        assertFalse(meta.videos[0].filler)
        assertTrue(meta.videos[1].filler)
        assertEquals("calium:1001:1:1", meta.defaultVideoId)
        assertTrue(meta.cast.isEmpty())
    }

    @Test
    fun `cast mapping keeps actor character and tmdb portrait without navigation`() {
        val meta = detail().toMetaDetails(
            similar = emptyList(),
            cast = listOf(
                CaliumCastMember(
                    id = 12345,
                    name = "Fixture Actor",
                    character = "Fixture Character",
                    profilePath = "/fixture-actor.jpg",
                ),
                CaliumCastMember(
                    id = 678,
                    name = "Second Actor",
                    character = " ",
                    profilePath = null,
                ),
            ),
        )

        assertEquals(2, meta.cast.size)
        assertEquals("Fixture Actor", meta.cast[0].name)
        assertEquals("Fixture Character", meta.cast[0].role)
        assertEquals(
            "https://image.tmdb.org/t/p/w185/fixture-actor.jpg",
            meta.cast[0].photo,
        )
        assertNull(meta.cast[0].tmdbId)
        assertNull(meta.cast[1].role)
        assertNull(meta.cast[1].photo)
    }

    @Test
    fun `movie detail exposes runtime without inventing episodes`() {
        val meta = detail(
            type = "movie",
            seasons = emptyList(),
        ).toMetaDetails(similar = emptyList())

        assertEquals("movie", meta.type)
        assertTrue(meta.videos.isEmpty())
        assertNull(meta.defaultVideoId)
    }

    @Test
    fun `summary mapping keeps canonical ids and media urls`() {
        val preview = summary().toMetaPreview()

        assertEquals("calium:1001", preview.id)
        assertEquals("Fixture Show", preview.name)
        assertEquals("2024", preview.releaseInfo)
        assertEquals("https://media.test/poster.jpg", preview.poster)
    }

    @Test
    fun `source mapping keeps audio groups and subtitles in stream items`() {
        val streams = sources().toStreamItems()

        assertEquals(3, streams.size)
        assertTrue(streams.all { it.addonId == CaliumContentIds.PROVIDER_ID })
        assertTrue(streams.any { it.sourceName == "Orijinal" && it.name == "1080p" })
        assertTrue(streams.any { it.sourceName == "Türkçe Dublaj" && it.name == "1080p" })
        assertEquals("tr", streams.first().externalSubtitles.single().language)
        assertEquals("Türkçe", streams.first().externalSubtitles.single().name)
        assertEquals("https://media.test/ep.tr.vtt", streams.first().externalSubtitles.single().url)
        assertTrue(streams.none { it.url?.contains("calium:") == true })
    }

    @Test
    fun `source timing normalizes clocks and preserves next episode data`() {
        val sources = sources().copy(
            content = CaliumSourceContent(
                opening = CaliumOpening(start = " 00:01:10 ", end = "00:02:40"),
                nextEpisode = " 00:23:40 ",
                nextEpisodeData = CaliumNextEpisodeData(season = 1, episode = 2),
            ),
        )

        val metadata = sources.toPlaybackMetadata()

        assertEquals("00:01:10", metadata?.introStart)
        assertEquals("00:02:40", metadata?.introEnd)
        assertEquals("00:23:40", metadata?.nextEpisodePromptAt)
        assertEquals(1, metadata?.nextSeason)
        assertEquals(2, metadata?.nextEpisode)

        CaliumPlaybackMetadataStore.put("calium:1001:1:1", metadata)
        assertEquals(metadata, CaliumPlaybackMetadataStore.timingFor("calium:1001:1:1"))
        CaliumPlaybackMetadataStore.clear()
        assertNull(CaliumPlaybackMetadataStore.timingFor("calium:1001:1:1"))
    }

    @Test
    fun `home rows expose calium catalog targets`() {
        val feed = CaliumHomeFeed(
            hero = listOf(summary()),
            rows = listOf(
                CaliumHomeRow(CaliumHomeRowKey.TOP_RANKED, "Top Ranked", listOf(summary())),
                CaliumHomeRow(CaliumHomeRowKey.MOVIES, "Movies", listOf(summary(type = "movie"))),
            ),
        )

        val sections = feed.toHomeSections()

        assertEquals(2, sections.size)
        assertEquals("calium:top_ranked", sections[0].key)
        assertEquals(CaliumCatalogFeed.TOP, (sections[0].target as CatalogTarget.Calium).feed)
        assertEquals("movie", (sections[1].target as CatalogTarget.Calium).contentType)
        assertEquals("calium:1001", feed.heroPreviews().single().id)
    }

    private fun summary(type: String = "series") = CaliumAnimeSummary(
        id = "1001",
        name = "Fixture Show",
        type = type,
        poster = "https://media.test/poster.jpg",
        overview = "Fixture overview",
        imdbPoint = 8.4,
        genres = listOf(CaliumGenre("62263", "Aksiyon")),
        releaseYear = 2024,
    )

    private fun detail(
        type: String = "series",
        seasons: List<CaliumSeason> = listOf(
            CaliumSeason(
                id = "season-1",
                name = "Sezon 1",
                number = 1,
                episodes = listOf(
                    CaliumEpisode(
                        id = "ep-1",
                        name = "Bölüm 1",
                        number = 1,
                        duration = 1440,
                        releaseDate = "2024-01-07",
                    ),
                    CaliumEpisode(
                        id = "ep-2",
                        name = "Bölüm 2",
                        number = 2,
                        duration = 1440,
                        releaseDate = "2024-01-14",
                        filler = true,
                    ),
                ),
            ),
        ),
    ) = CaliumAnimeDetail(
        id = "1001",
        name = "Fixture Show",
        type = type,
        poster = "https://media.test/poster.jpg",
        banner = "https://media.test/banner.jpg",
        overview = "Fixture overview",
        releaseYear = 2024,
        genres = listOf(CaliumGenre("62263", "Aksiyon")),
        imdbPoint = 8.4,
        seasons = seasons,
        status = "Airing",
    )

    private fun sources() = CaliumEpisodeSources(
        subtitles = listOf(
            CaliumSubtitle(
                group = "tr",
                name = "Türkçe",
                link = "https://media.test/ep.tr.vtt",
            ),
        ),
        groups = listOf(
            CaliumSourceGroup(
                group = "original",
                name = "Orijinal",
                items = listOf(
                    CaliumSourceItem(
                        quality = "720",
                        link = "https://media.test/ep-720.mp4",
                        type = "mp4",
                    ),
                    CaliumSourceItem(
                        quality = "1080",
                        link = "https://media.test/ep-1080.mp4",
                        type = "mp4",
                    ),
                ),
            ),
            CaliumSourceGroup(
                group = "tr",
                name = "Türkçe Dublaj",
                items = listOf(
                    CaliumSourceItem(
                        quality = "1080",
                        link = "https://media.test/ep-tr-1080.mp4",
                        type = "mp4",
                    ),
                ),
            ),
        ),
    )
}
