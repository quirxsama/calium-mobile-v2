package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The filler marker is informational and belongs to the opening of an episode: it may only be
 * raised for an episode the provider flagged as filler, and only while the playhead is still at
 * the start of the item. An [EpisodeFillerState.Unknown] payload is not "not filler" - the
 * runtime keeps that episode pending instead of spending the one-shot marker on missing metadata.
 */
class FillerBannerTest {

    @Test
    fun fillerEpisodeAtTheStartApplies() {
        assertTrue(
            fillerBannerApplies(
                fillerState = EpisodeFillerState.Filler,
                isPlaying = true,
                positionMs = 0L,
            ),
        )
        assertTrue(
            fillerBannerApplies(
                fillerState = EpisodeFillerState.Filler,
                isPlaying = true,
                positionMs = FillerBannerStartWindowMs,
            ),
        )
    }

    @Test
    fun unknownPayloadIsNeverTreatedAsFiller() {
        assertFalse(
            fillerBannerApplies(
                fillerState = EpisodeFillerState.Unknown,
                isPlaying = true,
                positionMs = 0L,
            ),
        )
    }

    @Test
    fun resumeInsideTheEpisodeDoesNotApply() {
        assertFalse(
            fillerBannerApplies(
                fillerState = EpisodeFillerState.Filler,
                isPlaying = true,
                positionMs = FillerBannerStartWindowMs + 1L,
            ),
        )
        assertFalse(
            fillerBannerApplies(
                fillerState = EpisodeFillerState.Filler,
                isPlaying = true,
                positionMs = 20 * 60_000L,
            ),
        )
    }

    @Test
    fun nonFillerEpisodeNeverApplies() {
        assertFalse(
            fillerBannerApplies(
                fillerState = EpisodeFillerState.NotFiller,
                isPlaying = true,
                positionMs = 0L,
            ),
        )
    }

    @Test
    fun pausedOrNotStartedPlaybackDoesNotApply() {
        assertFalse(
            fillerBannerApplies(
                fillerState = EpisodeFillerState.Filler,
                isPlaying = false,
                positionMs = 0L,
            ),
        )
        assertFalse(
            fillerBannerApplies(
                fillerState = EpisodeFillerState.Filler,
                isPlaying = true,
                positionMs = -1L,
            ),
        )
    }
}
