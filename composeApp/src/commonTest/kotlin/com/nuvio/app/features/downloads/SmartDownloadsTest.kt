package com.nuvio.app.features.downloads

import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SmartDownloadsTest {
    private val finished = WatchProgressEntry(
        contentType = "series", parentMetaId = "calium:1", parentMetaType = "series",
        videoId = "calium:1:1:1", title = "Anime", seasonNumber = 1, episodeNumber = 1,
        lastPositionMs = 100, durationMs = 100, lastUpdatedEpochMs = 10, isCompleted = true,
    )

    private fun episode(season: Int, number: Int, released: String = "2026-01-01") =
        MetaVideo("calium:1:$season:$number", "Episode", season = season, episode = number, released = released)

    @Test
    fun storyModeOnlySkipsFlaggedFillersAndWaitsForTheNextRelease() {
        val filler = episode(1, 2).copy(filler = true)
        val story = episode(1, 3)
        val videos = listOf(story, filler)
        assertEquals(filler, nextSmartDownloadEpisode(videos, finished, "2026-12-03") { false })
        assertEquals(story, nextSmartDownloadEpisode(videos, finished, "2026-12-03", true) { false })
        assertNull(nextSmartDownloadEpisode(listOf(filler), finished, "2026-12-03", true) { false })
        val unreleased = listOf(filler, episode(1, 3, "2099-01-01"), episode(1, 4))
        assertNull(nextSmartDownloadEpisode(unreleased, finished, "2026-12-03", true) { false })
    }

    @Test
    fun advancesInEpisodeOrderAndSkipsWatchedEpisodes() {
        val watched = episode(1, 2)
        val next = episode(2, 1)
        val videos = listOf(next, episode(1, 3, "2027-01-01"), watched, episode(1, 1))
        assertEquals(next, nextSmartDownloadEpisode(videos, finished, "2026-12-03") { it == watched })
    }

    @Test
    fun neverSelectsExcludedOrUnavailableEpisodes() {
        val videos = listOf(episode(1, 2).copy(available = false), episode(2, 1))
        assertNull(nextSmartDownloadEpisode(videos, finished.copy(excludedNextUpSeasons = setOf(2)), "2026-12-03") { false })
    }
}
