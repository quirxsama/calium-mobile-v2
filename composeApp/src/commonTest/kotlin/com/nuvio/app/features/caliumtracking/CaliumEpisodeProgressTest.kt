package com.nuvio.app.features.caliumtracking

import com.nuvio.app.features.caliumcontent.CaliumAnimeDetail
import com.nuvio.app.features.caliumcontent.CaliumEpisode
import com.nuvio.app.features.caliumcontent.CaliumSeason
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CaliumEpisodeProgressTest {
    @Test
    fun `second season progress is cumulative across the series`() {
        val detail = detail(totalEpisodes = 22, season(1, 12), season(2, 10))

        val progress = caliumEpisodeProgress(detail, seasonNumber = 2, episodeNumber = 2)

        assertEquals(CaliumEpisodeProgress(completedEpisodes = 14, totalEpisodes = 22), progress)
    }

    @Test
    fun `catalog total is the provider total even when seasons are short`() {
        val detail = detail(totalEpisodes = 30, season(1, 12), season(2, 10))

        assertEquals(22, caliumEpisodeProgress(detail, 2, 10)?.completedEpisodes)
        assertEquals(30, caliumEpisodeProgress(detail, 2, 10)?.totalEpisodes)
    }

    @Test
    fun `missing catalog total falls back to the season episode count`() {
        val detail = detail(totalEpisodes = null, season(1, 12), season(2, 10))

        assertEquals(22, caliumEpisodeProgress(detail, 2, 10)?.totalEpisodes)
    }

    @Test
    fun `ambiguous season numbers are skipped`() {
        val detail = detail(totalEpisodes = 24, season(1, 12), season(1, 12))

        assertNull(caliumEpisodeProgress(detail, 1, 1))
    }

    @Test
    fun `unknown episode is skipped`() {
        val detail = detail(totalEpisodes = 22, season(1, 12))

        assertNull(caliumEpisodeProgress(detail, 1, 13))
        assertNull(caliumEpisodeProgress(detail, 2, 1))
    }

    @Test
    fun `progress above the catalog total is skipped`() {
        val detail = detail(totalEpisodes = 5, season(1, 12))

        assertNull(caliumEpisodeProgress(detail, 1, 6))
    }

    @Test
    fun `missing numbers use the mapper fallback and reject duplicates`() {
        val fallback = detail(
            totalEpisodes = null,
            CaliumSeason(
                id = "s1",
                name = "Season 1",
                episodes = listOf(
                    CaliumEpisode(id = "e1", name = "One"),
                    CaliumEpisode(id = "e2", name = "Two"),
                ),
            ),
        )
        assertEquals(2, caliumEpisodeProgress(fallback, 1, 2)?.completedEpisodes)

        val duplicate = detail(
            totalEpisodes = null,
            CaliumSeason(
                id = "s1",
                name = "Season 1",
                episodes = listOf(
                    CaliumEpisode(id = "e1", name = "One", number = 1),
                    CaliumEpisode(id = "e2", name = "Two", number = 1),
                ),
            ),
        )
        assertNull(caliumEpisodeProgress(duplicate, 1, 1))
    }

    private fun detail(
        totalEpisodes: Int?,
        vararg seasons: CaliumSeason,
    ): CaliumAnimeDetail = CaliumAnimeDetail(
        id = "anime-1",
        name = "Anime",
        seasons = seasons.toList(),
        totalEpisodes = totalEpisodes,
    )

    private fun season(number: Int, episodes: Int): CaliumSeason = CaliumSeason(
        id = "s$number",
        name = "Season $number",
        number = number,
        episodes = (1..episodes).map { episode ->
            CaliumEpisode(id = "e$number-$episode", name = "Episode $episode", number = episode)
        },
    )
}
