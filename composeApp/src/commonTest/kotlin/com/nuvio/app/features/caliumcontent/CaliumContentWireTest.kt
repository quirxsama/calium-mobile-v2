package com.nuvio.app.features.caliumcontent

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CaliumContentWireTest {

    @Test
    fun `catalog response decodes into canonical summaries`() = runTest {
        val source = sourceReturning(
            path = "/api/anizium/catalog",
            body = """
                {
                  "success": true,
                  "page": {
                    "page": 1,
                    "next_page": 2,
                    "total_pages": 2,
                    "data": [
                      {
                        "ID": "1001",
                        "type": "series",
                        "name": "Fixture Show",
                        "poster": "/media/poster.jpg",
                        "imdb_point": "8.4",
                        "release_year": "2024",
                        "genre": [{ "ID": "62263", "name": "Aksiyon" }]
                      }
                    ]
                  }
                }
            """.trimIndent(),
        )

        val page = source.discover(CaliumContentKind.SERIES, genreId = null, page = 1)

        assertEquals(1, page.page)
        assertTrue(page.hasNext)
        assertEquals("1001", page.items.single().id)
        assertEquals(8.4, page.items.single().imdbPoint)
        assertEquals(2024, page.items.single().releaseYear)
        assertEquals("Aksiyon", page.items.single().genres.single().name)
    }

    @Test
    fun `episode response decodes groups and subtitles`() = runTest {
        val source = sourceReturning(
            path = "/api/anizium/episode",
            body = """
                {
                  "success": true,
                  "content": {
                    "opening": { "start": "00:01:10", "end": "00:02:40" },
                    "next_episode": "00:23:40",
                    "next_episode_data": { "season": "1", "episode": "2" }
                  },
                  "subtitles": [
                    { "group": "tr", "name": "Türkçe", "link": "/media/ep.tr.vtt" }
                  ],
                  "groups": [
                    {
                      "group": "original",
                      "name": "Orijinal",
                      "items": [
                        { "quality": 1080, "link": "/media/ep.mp4", "type": "mp4" }
                      ]
                    }
                  ]
                }
            """.trimIndent(),
        )

        val sources = source.episodeSources("calium:1001", season = 1, episode = 1)

        assertEquals("00:01:10", sources.content?.opening?.start)
        assertEquals("00:23:40", sources.content?.nextEpisode)
        assertEquals(2, sources.content?.nextEpisodeData?.episode)
        assertEquals("Orijinal", sources.groups.single().name)
        assertEquals("1080", sources.groups.single().items.single().quality)
        assertEquals("Türkçe", sources.subtitles.single().name)
    }

    @Test
    fun `calendar response maps day rows and real release dates`() = runTest {
        val source = sourceReturning(
            path = "/api/anizium/calendar",
            body = """
                {
                  "success": true,
                  "data": [
                    {
                      "id": "day-2026-01-07",
                      "title": "7 Ocak",
                      "month_name": "Ocak",
                      "day_name": "Çarşamba",
                      "contents": [
                        {
                          "_id": "calendar-1",
                          "ID": "1001",
                          "content_id": "1001",
                          "content_type": "series",
                          "season": "1",
                          "episode": 3,
                          "active": true,
                          "category": ["seasonal_anime"],
                          "on_air": true,
                          "release_date": "2026-01-07",
                          "content": {
                            "name": "Fixture Show",
                            "poster": "/media/poster.jpg",
                            "banner": "/media/banner.jpg"
                          }
                        },
                        {
                          "_id": "calendar-2",
                          "ID": 1002,
                          "content_id": 1002,
                          "content_type": "movie",
                          "season": 2,
                          "episode": 1,
                          "active": true,
                          "on_air": false,
                          "release_date": 1767744000,
                          "content": {
                            "name": "Second Fixture Show",
                            "poster": "/media/poster-1002.jpg"
                          }
                        }
                      ]
                    }
                  ]
                }
            """.trimIndent(),
        )

        val calendar = source.calendar()

        val day = calendar.days.single()
        assertEquals("day-2026-01-07", day.id)
        assertEquals("Çarşamba", day.dayName)
        assertEquals(2, day.items.size)
        val first = day.items[0]
        assertEquals("1001", first.animeId)
        assertEquals("Fixture Show", first.title)
        assertEquals(1, first.season)
        assertEquals(3, first.episode)
        assertEquals("2026-01-07", first.releaseDate)
        assertEquals("/media/poster.jpg", first.poster)
        assertTrue(first.isOnAir)
        val numeric = day.items[1]
        assertEquals(1_767_744_000_000L, numeric.releaseEpochMs)
        assertEquals("movie", numeric.contentType)
    }

    @Test
    fun `intro song uses the exact proxy path and DTO`() = runTest {
        var requestedPath: String? = null
        var requestedParameters: Map<String, String>? = null
        val transport = CaliumContentTransport { path, parameters ->
            requestedPath = path
            requestedParameters = parameters
            CaliumTransportResponse(
                status = 200,
                body = """
                    {
                      "success": true,
                      "found": true,
                      "song": {
                        "title": "Fixture OP",
                        "artist": "Fixture Artist",
                        "coverUrl": "https://media.test/op.jpg",
                        "spotifyUrl": "https://open.spotify.test/op"
                      }
                    }
                """.trimIndent(),
            )
        }
        val source = CaliumContentSourceImpl(api = CaliumWireApi(transport))

        val song = source.introSong(
            contentId = "calium:1001",
            season = 1,
            episode = 2,
            episodeId = "ep-1-2",
        )

        assertEquals("/api/anime/intro-song", requestedPath)
        assertEquals("1001", requestedParameters?.get("animeId"))
        assertEquals("ep-1-2", requestedParameters?.get("episodeId"))
        assertEquals("1", requestedParameters?.get("season"))
        assertEquals("2", requestedParameters?.get("episode"))
        assertEquals("Fixture OP", song?.title)
        assertEquals("Fixture Artist", song?.artist)
    }

    @Test
    fun `detail payload carries the numeric tmdb id`() = runTest {
        val source = sourceReturning(
            path = "/api/anizium/anime/1001",
            body = """
                {
                  "success": true,
                  "data": {
                    "ID": "1001",
                    "name": "Fixture Show",
                    "tmdb_id": "95269"
                  }
                }
            """.trimIndent(),
        )

        val detail = source.details("calium:1001")

        assertEquals(95269, detail.tmdbId)
    }

    @Test
    fun `credits request uses the backend tmdb_id parameter and numeric ids`() = runTest {
        var requestedPath: String? = null
        var requestedParameters: Map<String, String>? = null
        val transport = CaliumContentTransport { path, parameters ->
            requestedPath = path
            requestedParameters = parameters
            CaliumTransportResponse(
                status = 200,
                body = """
                    {
                      "success": true,
                      "cast": [
                        {
                          "id": 12345,
                          "name": "Fixture Actor",
                          "character": "Fixture Character",
                          "profile_path": "/fixture-actor.jpg",
                          "order": 0
                        },
                        {
                          "id": "678",
                          "name": "Second Actor",
                          "character": "",
                          "profile_path": null
                        }
                      ]
                    }
                """.trimIndent(),
            )
        }
        val source = CaliumContentSourceImpl(api = CaliumWireApi(transport))

        val cast = source.cast(95269)

        assertEquals("/api/anizium/tmdb-credits", requestedPath)
        assertEquals("95269", requestedParameters?.get("tmdb_id"))
        assertEquals(listOf(12345, 678), cast.map(CaliumCastMember::id))
        assertEquals("Fixture Actor", cast[0].name)
        assertEquals("Fixture Character", cast[0].character)
        assertEquals("/fixture-actor.jpg", cast[0].profilePath)
        assertNull(cast[1].character)
        assertNull(cast[1].profilePath)
    }

    @Test
    fun `credits failure yields no cast instead of failing`() = runTest {
        val transport = CaliumContentTransport { _, _ ->
            CaliumTransportResponse(
                status = 502,
                body = """{"success":false,"error":"TMDB HTTP 404","cast":[]}""",
            )
        }
        val source = CaliumContentSourceImpl(api = CaliumWireApi(transport))

        assertTrue(source.cast(95269).isEmpty())
    }

    @Test
    fun `credits cancellation is never swallowed`() = runTest {
        val transport = CaliumContentTransport { _, _ ->
            throw CancellationException("cancelled by caller")
        }
        val source = CaliumContentSourceImpl(api = CaliumWireApi(transport))

        val thrown = try {
            source.cast(95269)
            null
        } catch (error: CancellationException) {
            error
        }

        assertTrue(thrown != null, "credits cancellation must propagate")
    }

    private fun sourceReturning(
        path: String,
        body: String,
    ): CaliumContentSourceImpl {
        val transport = CaliumContentTransport { requestedPath, _ ->
            if (requestedPath != path) {
                error("Unexpected Calium path $requestedPath")
            }
            CaliumTransportResponse(status = 200, body = body)
        }
        return CaliumContentSourceImpl(api = CaliumWireApi(transport))
    }
}
