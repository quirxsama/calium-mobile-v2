package com.nuvio.app.features.caliumcontent

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The installed media resolver is strict. These fixtures prove that one
 * rejected optional field, subtitle or rendition does not fail the payload it
 * belongs to, while the resolver keeps rejecting invalid URLs.
 */
class CaliumContentMediaSafetyTest {

    @Test
    fun `invalid feed artwork becomes null and the item is kept`() = runTest {
        val source = sourceReturning(
            "/api/anizium/top" to """
                {
                  "success": true,
                  "page": {
                    "page": 1,
                    "data": [
                      { "ID": "1001", "name": "Good", "poster": "/media/poster.jpg" },
                      { "ID": "1002", "name": "Bad", "poster": "/media/broken.jpg", "banner": "/media/broken-banner.jpg" }
                    ]
                  }
                }
            """.trimIndent(),
        )

        val page = source.top(page = 1)

        assertEquals(2, page.items.size)
        assertEquals("resolved:/media/poster.jpg", page.items[0].poster)
        assertNull(page.items[1].poster)
        assertNull(page.items[1].banner)
    }

    @Test
    fun `invalid detail and episode artwork keeps the detail usable`() = runTest {
        val source = sourceReturning(
            "/api/anizium/anime/1001" to """
                {
                  "success": true,
                  "data": {
                    "ID": "1001",
                    "name": "Fixture Show",
                    "poster": "/media/broken-poster.jpg",
                    "banner": "/media/banner.jpg",
                    "studios": [
                      { "ID": "s1", "name": "Good Studio", "logo": "/media/broken-logo.png" }
                    ],
                    "seasons": [
                      {
                        "ID": "season-1",
                        "name": "Season 1",
                        "number": 1,
                        "episodes": [
                          { "ID": "ep-1", "name": "Episode 1", "banner_link": "/media/broken-episode.jpg" }
                        ]
                      }
                    ]
                  }
                }
            """.trimIndent(),
        )

        val detail = source.details("calium:1001")

        assertNull(detail.poster)
        assertEquals("resolved:/media/banner.jpg", detail.banner)
        assertNull(detail.studios.single().logo)
        assertNull(detail.seasons.single().episodes.single().bannerLink)
        assertEquals(1, detail.seasons.single().episodes.size)
    }

    @Test
    fun `invalid subtitles and renditions are dropped one by one`() = runTest {
        val source = sourceReturning(
            "/api/anizium/episode" to """
                {
                  "success": true,
                  "subtitles": [
                    { "group": "tr", "name": "Türkçe", "link": "/media/broken.tr.vtt" },
                    { "group": "en", "name": "English", "link": "/media/ep.en.vtt" }
                  ],
                  "groups": [
                    {
                      "group": "original",
                      "name": "Orijinal",
                      "items": [
                        { "quality": 1080, "link": "/media/ep-1080.mp4" },
                        { "quality": 720, "link": "/media/broken-720.mp4" }
                      ]
                    },
                    {
                      "group": "tr",
                      "name": "Türkçe Dublaj",
                      "items": [
                        { "quality": 1080, "link": "/media/broken-tr.mp4" }
                      ]
                    }
                  ]
                }
            """.trimIndent(),
        )

        val sources = source.episodeSources("calium:1001", season = 1, episode = 1)

        assertEquals(1, sources.subtitles.size)
        assertEquals("English", sources.subtitles.single().name)
        assertEquals(1, sources.groups.size)
        val group = sources.groups.single()
        assertEquals("original", group.group)
        assertEquals(1, group.items.size)
        assertEquals("resolved:/media/ep-1080.mp4", group.items.single().link)
    }

    @Test
    fun `an all-invalid source resolves to no streams instead of throwing`() = runTest {
        val source = sourceReturning(
            "/api/anizium/episode" to """
                {
                  "success": true,
                  "subtitles": [],
                  "groups": [
                    {
                      "group": "original",
                      "name": "Orijinal",
                      "items": [
                        { "quality": 1080, "link": "/media/broken.mp4" }
                      ]
                    }
                  ]
                }
            """.trimIndent(),
        )

        val sources = source.episodeSources("calium:1001", season = 1, episode = 1)

        assertTrue(sources.groups.isEmpty())
        assertTrue(sources.toStreamItems(rejectingResolver).isEmpty())
    }

    @Test
    fun `invalid calendar artwork becomes null and the entry is kept`() = runTest {
        val source = sourceReturning(
            "/api/anizium/calendar" to """
                {
                  "success": true,
                  "data": [
                    {
                      "id": "day-1",
                      "title": "1 Ocak",
                      "contents": [
                        {
                          "_id": "calendar-1",
                          "content_id": "1001",
                          "release_date": "2026-01-01",
                          "content": {
                            "name": "Fixture Show",
                            "poster": "/media/broken-poster.jpg",
                            "banner": "/media/banner.jpg"
                          }
                        }
                      ]
                    }
                  ]
                }
            """.trimIndent(),
        )

        val calendar = source.calendar()

        val item = calendar.days.single().items.single()
        assertEquals("Fixture Show", item.title)
        assertNull(item.poster)
        assertEquals("resolved:/media/banner.jpg", item.banner)
    }

    @Test
    fun `stream mapping drops one rejected rendition and one rejected subtitle`() {
        val sources = CaliumEpisodeSources(
            subtitles = listOf(
                CaliumSubtitle(group = "tr", name = "Türkçe", link = "/media/broken.tr.vtt"),
                CaliumSubtitle(group = "en", name = "English", link = "/media/ep.en.vtt"),
            ),
            groups = listOf(
                CaliumSourceGroup(
                    group = "original",
                    name = "Orijinal",
                    items = listOf(
                        CaliumSourceItem(quality = "1080", link = "/media/ep-1080.mp4"),
                        CaliumSourceItem(quality = "720", link = "/media/broken-720.mp4"),
                    ),
                ),
            ),
        )

        val streams = sources.toStreamItems(rejectingResolver)

        assertEquals(1, streams.size)
        assertEquals("resolved:/media/ep-1080.mp4", streams.single().url)
        assertEquals(1, streams.single().externalSubtitles.size)
        assertEquals("resolved:/media/ep.en.vtt", streams.single().externalSubtitles.single().url)
    }

    private fun sourceReturning(
        vararg bodies: Pair<String, String>,
    ): CaliumContentSourceImpl {
        val bodiesByPath = bodies.toMap()
        val transport = CaliumContentTransport { path, _ ->
            val body = bodiesByPath[path] ?: error("Unexpected Calium path $path")
            CaliumTransportResponse(status = 200, body = body)
        }
        return CaliumContentSourceImpl(
            api = CaliumWireApi(transport),
            resolveMediaUrl = rejectingResolver,
        )
    }

    private companion object {
        val rejectingResolver: (String) -> String = { url ->
            require("broken" !in url) { "rejected media URL" }
            "resolved:$url"
        }
    }
}
