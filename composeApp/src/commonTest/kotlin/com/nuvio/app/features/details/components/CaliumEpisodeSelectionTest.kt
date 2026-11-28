package com.nuvio.app.features.details.components

import com.nuvio.app.features.details.MetaVideo
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CaliumEpisodeSelectionTest {

    @Test
    fun `canonical season episode of the same title is eligible`() {
        assertTrue(video(id = "calium:1001:1:2").isCaliumDownloadEligible("calium:1001"))
    }

    @Test
    fun `missing season or episode is not eligible`() {
        assertFalse(
            video(id = "calium:1001:1:2", season = null).isCaliumDownloadEligible("calium:1001"),
        )
        assertFalse(
            video(id = "calium:1001:1:2", episode = null).isCaliumDownloadEligible("calium:1001"),
        )
    }

    @Test
    fun `unavailable episode is not eligible`() {
        assertFalse(
            video(id = "calium:1001:1:2", available = false).isCaliumDownloadEligible("calium:1001"),
        )
    }

    @Test
    fun `foreign or non canonical ids are not eligible`() {
        assertFalse(video(id = "tt1234567").isCaliumDownloadEligible("calium:1001"))
        assertFalse(video(id = "raw-episode-id").isCaliumDownloadEligible("calium:1001"))
        assertFalse(video(id = "calium:1002:1:2").isCaliumDownloadEligible("calium:1001"))
        assertFalse(video(id = "calium:1001:1:3").isCaliumDownloadEligible("calium:1001"))
    }

    private fun video(
        id: String,
        season: Int? = 1,
        episode: Int? = 2,
        available: Boolean = true,
    ) = MetaVideo(
        id = id,
        title = "Fixture Episode",
        season = season,
        episode = episode,
        available = available,
    )
}
