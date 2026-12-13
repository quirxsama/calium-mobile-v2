package com.nuvio.app.features.player.skip

import com.nuvio.app.features.details.MetaVideo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MainStoryTest {
    private fun video(season: Int, episode: Int, filler: Boolean = false) =
        MetaVideo("calium:1:$season:$episode", "Test", season = season, episode = episode, filler = filler)

    @Test
    fun skipsOnlyConsecutiveFillersAcrossSeasonsAndKeepsAManualChoice() {
        val start = video(1, 12)
        val first = video(1, 13, true)
        val second = video(1, 14, true)
        val story = video(2, 1)
        val videos = listOf(story, first, start, second)
        assertEquals(first, PlayerNextEpisodeRules.nextEpisodePlan(videos, 1, 12, false)?.target)
        val plan = checkNotNull(PlayerNextEpisodeRules.nextEpisodePlan(videos, 1, 12, true))
        assertEquals(story, plan.target)
        assertEquals(first, plan.firstSkipped)
        assertEquals(2, plan.skippedCount)
        assertEquals(story, PlayerNextEpisodeRules.nextEpisodePlan(videos, 1, 13, true)?.target)
        assertNull(PlayerNextEpisodeRules.nextEpisodePlan(videos - story, 1, 12, true))
        assertNull(PlayerNextEpisodeRules.nextEpisodePlan(videos, 1, 99, true))
    }
}
