package com.nuvio.app.features.player

import com.nuvio.app.features.details.EpisodeSearchCache
import com.nuvio.app.features.details.MetaVideo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * In-player episode panel search. Matching itself is owned and tested by
 * `features/details/EpisodeSearchTest`; these cases pin the panel contract:
 * search spans every season, stays inside the panel's selectable set, keeps one
 * stable cache per panel session and hands the untouched [MetaVideo] back to the
 * playback callback.
 */
class PlayerEpisodesPanelSearchTest {
    private fun episode(
        season: Int?,
        number: Int?,
        title: String,
        id: String = "calium:1:${season ?: 0}:${number ?: 0}",
    ) = MetaVideo(
        id = id,
        title = title,
        season = season,
        episode = number,
    )

    private val eastBlue = episode(1, 10, "Luffy and the East Blue")
    private val reverseMountain = episode(2, 10, "Reverse Mountain")
    private val gearFive = episode(21, 1050, "Luffy reaches Gear Five")
    private val special = episode(0, 3, "Special: Nami and Luffy")
    private val panelEpisodes = playerPanelEpisodes(
        listOf(gearFive, eastBlue, special, reverseMountain),
    )
    private val cache = EpisodeSearchCache()

    private fun search(
        rawQuery: String,
        episodes: List<MetaVideo> = panelEpisodes,
    ) = playerPanelEpisodeSearchResults(
        episodes = episodes,
        rawQuery = rawQuery,
        cache = cache,
    )

    @Test
    fun `search spans every season instead of the selected one`() {
        val matches = search("10").map { "${it.season}:${it.episode}" }

        assertEquals(listOf("1:10", "2:10"), matches)
    }

    @Test
    fun `episode number finds a long running catalog episode`() {
        assertEquals(listOf(gearFive.id), search("1050").map(MetaVideo::id))
    }

    @Test
    fun `title search folds case and Turkish characters`() {
        val turkishPanel = playerPanelEpisodes(
            listOf(
                episode(5, 1, "Kılıç Ustası"),
                episode(5, 2, "İstanbul"),
            ),
        )

        assertEquals(
            listOf("Kılıç Ustası"),
            search("kilic", turkishPanel).map { it.title },
        )
        assertEquals(
            listOf("İstanbul"),
            search("ISTANBUL", turkishPanel).map { it.title },
        )
    }

    @Test
    fun `season and episode codes narrow the cross season pass`() {
        assertEquals(listOf(gearFive.id), search("s21e1050").map(MetaVideo::id))
        assertEquals(listOf(reverseMountain.id), search("s2").map(MetaVideo::id))
    }

    @Test
    fun `results stay ordered by season with specials last`() {
        val matches = search("luffy").map { "${it.season}:${it.episode}" }

        assertEquals(listOf("1:10", "21:1050", "0:3"), matches)
    }

    @Test
    fun `blank query keeps the season list untouched`() {
        assertTrue(search("   ").isEmpty())
        assertTrue(search("").isEmpty())
    }

    @Test
    fun `an episode without season or number is never searchable`() {
        val unnumbered = episode(null, null, "Luffy featurette", id = "calium:extras:0")
        val panel = playerPanelEpisodes(listOf(unnumbered, eastBlue))

        assertEquals(listOf(eastBlue), panel)
        assertEquals(listOf(eastBlue.id), search("luffy", panel).map(MetaVideo::id))
    }

    @Test
    fun `the same panel list reuses the cached result`() {
        val first = search("luffy")
        val second = search("luffy")

        assertSame(first, second)
        assertEquals(1, cache.matcherPasses)
    }

    @Test
    fun `a refreshed episode list is searched again`() {
        search("luffy")
        val refreshed = playerPanelEpisodes(panelEpisodes.toMutableList())
        search("luffy", refreshed)

        assertEquals(2, cache.matcherPasses)
    }

    @Test
    fun `a match is the same video the season list would play`() {
        assertSame(reverseMountain, search("reverse").single())
    }
}
