package com.nuvio.app.features.caliumaccount

import com.nuvio.app.features.caliumcontent.CaliumAnimeDetail
import com.nuvio.app.features.caliumcontent.CaliumEpisode
import com.nuvio.app.features.caliumcontent.CaliumSeason
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Raw episode-id resolution and the history adapter's write queue.
 *
 * The server's `episodeId` is the raw Anizium id (or the web player's `film` convention), while
 * the app plays `calium:<anime>:<season>:<episode>`. These tests pin the translation and the
 * "never fabricate, retry instead" contract.
 */
class CaliumHistoryEpisodeIdsTest {

    private fun episode(id: String, number: Int) = CaliumEpisode(id = id, name = "Episode $number", number = number)

    private fun season(number: Int, episodes: List<CaliumEpisode>) = CaliumSeason(
        id = "season-$number",
        name = "Season $number",
        number = number,
        episodes = episodes,
    )

    private fun detail(type: String?, seasons: List<CaliumSeason>) = CaliumAnimeDetail(
        id = "anime-1",
        name = "Anime 1",
        type = type,
        seasons = seasons,
    )

    @Test
    fun `resolves the raw id by season and episode numbers`() = runBlocking {
        val resolver = CaliumContentHistoryEpisodeIds { contentId ->
            assertEquals("calium:anime-1", contentId)
            detail(
                type = "series",
                seasons = listOf(
                    season(1, listOf(episode("771", 1), episode("772", 2))),
                    season(2, listOf(episode("773", 1))),
                ),
            )
        }

        assertEquals("772", resolver.rawEpisodeId("calium:anime-1", 1, 2))
        assertEquals("773", resolver.rawEpisodeId("calium:anime-1", 2, 1))
    }

    @Test
    fun `falls back to the list position when numbers are missing`() = runBlocking {
        val resolver = CaliumContentHistoryEpisodeIds {
            detail(
                type = "series",
                seasons = listOf(
                    CaliumSeason(
                        id = "season-1",
                        name = "Season 1",
                        number = null,
                        episodes = listOf(
                            CaliumEpisode(id = "801", name = "First", number = null),
                            CaliumEpisode(id = "802", name = "Second", number = null),
                        ),
                    ),
                ),
            )
        }

        assertEquals("802", resolver.rawEpisodeId("calium:anime-1", 1, 2))
    }

    @Test
    fun `single feature title uses the film convention`() = runBlocking {
        val resolver = CaliumContentHistoryEpisodeIds {
            detail(type = "movie", seasons = emptyList())
        }

        assertEquals(CALIUM_MOVIE_EPISODE_ID, resolver.rawEpisodeId("calium:anime-1", 1, 1))
    }

    @Test
    fun `movie with real episodes resolves the episode instead of film`() = runBlocking {
        val resolver = CaliumContentHistoryEpisodeIds {
            detail(type = "movie", seasons = listOf(season(1, listOf(episode("901", 1)))))
        }

        assertEquals("901", resolver.rawEpisodeId("calium:anime-1", 1, 1))
    }

    @Test
    fun `unknown episode and foreign ids stay unresolved`() = runBlocking {
        val resolver = CaliumContentHistoryEpisodeIds {
            detail(type = "series", seasons = listOf(season(1, listOf(episode("771", 1)))))
        }

        assertNull(resolver.rawEpisodeId("calium:anime-1", 3, 4))
        assertNull(resolver.rawEpisodeId("tt1234", 1, 1))
        assertNull(resolver.rawEpisodeId("calium:anime-1", null, null))
    }

    @Test
    fun `detail is fetched once per title`() = runBlocking {
        var calls = 0
        val resolver = CaliumContentHistoryEpisodeIds {
            calls += 1
            detail(type = "series", seasons = listOf(season(1, listOf(episode("771", 1)))))
        }

        resolver.rawEpisodeId("calium:anime-1", 1, 1)
        resolver.rawEpisodeId("calium:anime-1", 1, 1)
        resolver.rawEpisodeId("calium:anime-1", 1, 2)

        assertEquals(1, calls)
    }

    @Test
    fun `pending composite row is rewritten to the raw id or kept queued`() = runBlocking {
        val row = CaliumHistoryWire(
            animeId = "anime-1",
            animeName = "Anime 1",
            episodeId = "calium:anime-1:1:2",
            episodeName = "Episode 2",
            episodeNumber = 2,
            seasonNumber = 1,
            progress = 0.4,
            duration = 180.0,
            updatedAt = 1_000L,
        )
        val resolvable = CaliumHistoryEpisodeIds { _, _, _ -> "772" }
        val unresolved = CaliumHistoryEpisodeIds { _, _, _ -> null }

        assertEquals("772", assertNotNull(caliumRawEpisodeHistoryRow(row, resolvable)).episodeId)
        assertNull(caliumRawEpisodeHistoryRow(row, unresolved))

        val rawRow = row.copy(episodeId = "772")
        assertEquals(rawRow, caliumRawEpisodeHistoryRow(rawRow, unresolved))
    }
}

class CaliumProgressSyncAdapterTest {

    private class FakeSink : CaliumHistorySyncSink {
        val upserts = mutableListOf<CaliumHistoryWire>()
        val deletes = mutableListOf<String>()
        var rows = mutableListOf<CaliumHistoryWire>()
        var accountId: String? = "acct-a"

        override suspend fun historySnapshot(): List<CaliumHistoryWire> = rows.toList()

        override suspend fun upsertHistory(entry: CaliumHistoryWire) {
            upserts += entry
            rows = (rows.filterNot { it.animeId == entry.animeId } + entry).toMutableList()
        }

        override suspend fun deleteHistory(animeId: String) {
            deletes += animeId
        }

        override fun activeAccountId(): String? = accountId
    }

    private fun entry(
        parentMetaId: String = "calium:anime-1",
        contentType: String = "series",
        season: Int = 1,
        episode: Int = 2,
        positionMs: Long = 60_000L,
        durationMs: Long = 180_000L,
    ) = WatchProgressEntry(
        contentType = contentType,
        parentMetaId = parentMetaId,
        parentMetaType = contentType,
        videoId = "$parentMetaId:$season:$episode",
        title = "Anime 1",
        seasonNumber = season,
        episodeNumber = episode,
        episodeTitle = "Episode $episode",
        lastPositionMs = positionMs,
        durationMs = durationMs,
        lastUpdatedEpochMs = 1_000L,
    )

    @Test
    fun `push writes seconds with the resolved raw episode id`() = runBlocking {
        val sink = FakeSink()
        val adapter = CaliumProgressSyncAdapter(
            sink = sink,
            episodeIds = CaliumHistoryEpisodeIds { _, season, episode ->
                "raw-$season-$episode"
            },
        )

        adapter.push(profileId = 1, entries = listOf(entry()))

        val wire = sink.upserts.single()
        assertEquals("anime-1", wire.animeId)
        assertEquals("raw-1-2", wire.episodeId)
        assertEquals(60.0, wire.progress)
        assertEquals(180.0, wire.duration)
        assertEquals(2, wire.episodeNumber)
        assertEquals(1, wire.seasonNumber)
        assertEquals(0, adapter.deferredCount())
    }

    @Test
    fun `movie entry writes the film id resolved by the content map`() = runBlocking {
        val sink = FakeSink()
        val adapter = CaliumProgressSyncAdapter(
            sink = sink,
            episodeIds = CaliumHistoryEpisodeIds { _, _, _ -> CALIUM_MOVIE_EPISODE_ID },
        )

        adapter.push(profileId = 1, entries = listOf(entry(contentType = "movie")))

        assertEquals("film", sink.upserts.single().episodeId)
    }

    @Test
    fun `unresolved raw id fails the push and is retried on the next cycle`() = runBlocking {
        val sink = FakeSink()
        var rawEpisodeId: String? = null
        val adapter = CaliumProgressSyncAdapter(
            sink = sink,
            episodeIds = CaliumHistoryEpisodeIds { _, _, _ -> rawEpisodeId },
        )

        assertFailsWith<CaliumHistoryEpisodeIdUnavailableException> {
            adapter.push(profileId = 1, entries = listOf(entry()))
        }
        assertTrue(sink.upserts.isEmpty())
        assertEquals(1, adapter.deferredCount())

        rawEpisodeId = "772"
        adapter.pull(profileId = 1)

        assertEquals("772", sink.upserts.single().episodeId)
        assertEquals(60.0, sink.upserts.single().progress)
        assertEquals(0, adapter.deferredCount())
    }

    @Test
    fun `a deferred write is fenced to the account that queued it`() = runBlocking {
        val sink = FakeSink()
        var rawEpisodeId: String? = null
        val adapter = CaliumProgressSyncAdapter(
            sink = sink,
            episodeIds = CaliumHistoryEpisodeIds { _, _, _ -> rawEpisodeId },
        )

        assertFailsWith<CaliumHistoryEpisodeIdUnavailableException> {
            adapter.push(profileId = 1, entries = listOf(entry()))
        }
        assertEquals(1, adapter.deferredCount())

        sink.accountId = "acct-b"
        rawEpisodeId = "772"
        adapter.pull(profileId = 1)

        assertTrue(sink.upserts.isEmpty())
        assertEquals(0, adapter.deferredCount())
    }

    @Test
    fun `fresh account with an empty queue pulls nothing and writes nothing`() = runBlocking {
        val sink = FakeSink().apply { accountId = null }
        val adapter = CaliumProgressSyncAdapter(
            sink = sink,
            episodeIds = CaliumHistoryEpisodeIds { _, _, _ -> "772" },
        )

        val records = adapter.pull(profileId = 1)

        assertTrue(records.isEmpty())
        assertTrue(sink.upserts.isEmpty())
        assertEquals(0, adapter.deferredCount())
    }

    @Test
    fun `content outside the calium lane is never pushed or deleted`() = runBlocking {
        val sink = FakeSink()
        val adapter = CaliumProgressSyncAdapter(
            sink = sink,
            episodeIds = CaliumHistoryEpisodeIds { _, _, _ -> "772" },
        )
        val foreign = entry(parentMetaId = "tt1234")

        adapter.push(profileId = 1, entries = listOf(foreign))
        adapter.delete(profileId = 1, entries = listOf(foreign))

        assertTrue(sink.upserts.isEmpty())
        assertTrue(sink.deletes.isEmpty())
        assertEquals(0, adapter.deferredCount())
    }

    @Test
    fun `pull maps the server row to one canonical native progress record`() = runBlocking {
        val sink = FakeSink()
        sink.rows = mutableListOf(
            CaliumHistoryWire(
                animeId = "anime-1",
                animeName = "Anime 1",
                episodeId = "772",
                episodeName = "Episode 2",
                episodeNumber = 2,
                seasonNumber = 1,
                progress = 60.0,
                duration = 180.0,
                updatedAt = 1_000L,
            ),
        )
        val adapter = CaliumProgressSyncAdapter(
            sink = sink,
            episodeIds = CaliumHistoryEpisodeIds { _, _, _ -> "772" },
        )

        val record = adapter.pull(profileId = 1).single()

        assertEquals("calium:anime-1:1:2", record.videoId)
        assertEquals("calium:anime-1_s1e2", record.progressKey)
        assertEquals(60_000L, record.position)
        assertEquals(180_000L, record.duration)
    }
}
