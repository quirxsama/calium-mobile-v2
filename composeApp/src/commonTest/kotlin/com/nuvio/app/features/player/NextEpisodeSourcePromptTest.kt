package com.nuvio.app.features.player

import com.nuvio.app.features.player.skip.NextEpisodeThresholdMode
import com.nuvio.app.features.player.skip.PlayerNextEpisodeRules
import com.nuvio.app.features.player.skip.SkipInterval
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NextEpisodeSourcePromptTest {

    private fun shouldShow(
        positionMs: Long,
        durationMs: Long = 180_000L,
        sourcePromptLeadMs: Long? = null,
        skipIntervals: List<SkipInterval> = emptyList(),
        caliumLastSecondsFallbackMs: Long? = null,
    ) = PlayerNextEpisodeRules.shouldShowNextEpisodeCard(
        positionMs = positionMs,
        durationMs = durationMs,
        skipIntervals = skipIntervals,
        thresholdMode = NextEpisodeThresholdMode.PERCENTAGE,
        thresholdPercent = 99f,
        thresholdMinutesBeforeEnd = 2f,
        sourcePromptLeadMs = sourcePromptLeadMs,
        caliumLastSecondsFallbackMs = caliumLastSecondsFallbackMs,
    )

    @Test
    fun providerLeadReplacesThePercentageThreshold() {
        // The default 99% threshold would wait until 178.2s of a 180s item.
        assertFalse(shouldShow(positionMs = 169_000L))
        assertFalse(shouldShow(positionMs = 169_000L, sourcePromptLeadMs = 10_000L))
        assertTrue(shouldShow(positionMs = 170_000L, sourcePromptLeadMs = 10_000L))
        assertTrue(shouldShow(positionMs = 175_000L, sourcePromptLeadMs = 10_000L))
    }

    @Test
    fun leadIsCappedSoABrokenMarkerCannotPromptEarly() {
        assertFalse(shouldShow(positionMs = 20_000L, sourcePromptLeadMs = 100_000L))
        assertTrue(shouldShow(positionMs = 90_000L, sourcePromptLeadMs = 100_000L))
    }

    @Test
    fun withoutProviderLeadTheExistingThresholdIsUnchanged() {
        assertFalse(shouldShow(positionMs = 170_000L))
        assertTrue(shouldShow(positionMs = 179_000L))
    }

    @Test
    fun providerMarkerWinsOverAnOutroThatHasNotStartedYet() {
        // Calium's original Flutter player shows the card at the provider's next-episode clock,
        // which is before the outro window: a marker at 165s must fire at 165s even though an
        // outro interval only starts at 175s.
        val outro = SkipInterval(startTime = 175.0, endTime = 180.0, type = "outro", provider = "aniskip")

        assertFalse(shouldShow(positionMs = 164_000L, sourcePromptLeadMs = 15_000L, skipIntervals = listOf(outro)))
        assertTrue(shouldShow(positionMs = 165_000L, sourcePromptLeadMs = 15_000L, skipIntervals = listOf(outro)))
        assertTrue(shouldShow(positionMs = 176_000L, sourcePromptLeadMs = 15_000L, skipIntervals = listOf(outro)))
    }

    @Test
    fun markerAtExactlyHalfTheDurationIsRejectedLikeTheFlutterPlayer() {
        // Flutter's _isNearEnd requires nextEpTime > totalSec * 0.5 && nextEpTime < totalSec.
        assertTrue(nextEpisodePromptLeadFromSource(promptAtMs = 30_000L, durationMs = 60_000L) == null)
        // Just inside the second half is accepted, staying within the last-half cap.
        assertTrue(nextEpisodePromptLeadFromSource(promptAtMs = 30_001L, durationMs = 60_000L) == 29_999L)
    }

    @Test
    fun markerInTheLastSecondStillAppears() {
        assertTrue(shouldShow(positionMs = 179_000L, sourcePromptLeadMs = 1_000L))
        assertFalse(shouldShow(positionMs = 178_999L, sourcePromptLeadMs = 1_000L))
    }

    @Test
    fun sharedMarkerOnTheOutroStartCannotBeEarlierThanTheOutro() {
        // Calium publishes one marker. When that marker is also the outro start (170 s), the
        // card appears at 170 s, not before it; making it earlier would need a separate verified
        // outro field that neither original client reads.
        val outro = SkipInterval(startTime = 170.0, endTime = 180.0, type = "outro", provider = "calium")

        assertFalse(shouldShow(positionMs = 169_000L, sourcePromptLeadMs = 10_000L, skipIntervals = listOf(outro)))
        assertTrue(shouldShow(positionMs = 170_000L, sourcePromptLeadMs = 10_000L, skipIntervals = listOf(outro)))
    }

    @Test
    fun caliumWithoutMarkerFallsBackToTheLastEightSeconds() {
        // Original Flutter player: no usable next_episode marker (including no timing at all)
        // shows the card in the last 8 seconds of the item.
        assertFalse(shouldShow(positionMs = 171_999L, caliumLastSecondsFallbackMs = 8_000L))
        assertTrue(shouldShow(positionMs = 172_000L, caliumLastSecondsFallbackMs = 8_000L))
        assertTrue(shouldShow(positionMs = 179_999L, caliumLastSecondsFallbackMs = 8_000L))
    }

    @Test
    fun lastSecondsFallbackIsCaliumOnly() {
        // Nuvio playback keeps its configured 99% threshold: 171.999 s is still too early.
        assertFalse(shouldShow(positionMs = 171_999L))
        assertTrue(shouldShow(positionMs = 178_200L))
    }

    @Test
    fun verifiedOutroOutranksTheLastSecondsFallback() {
        // A verified outro window ending near the file end still triggers at its start (160 s),
        // not only in the final 8 seconds.
        val outro = SkipInterval(startTime = 160.0, endTime = 179.5, type = "outro", provider = "chapters")

        assertFalse(
            shouldShow(
                positionMs = 159_000L,
                skipIntervals = listOf(outro),
                caliumLastSecondsFallbackMs = 8_000L,
            ),
        )
        assertTrue(
            shouldShow(
                positionMs = 160_000L,
                skipIntervals = listOf(outro),
                caliumLastSecondsFallbackMs = 8_000L,
            ),
        )
    }

    @Test
    fun providerMarkerOutranksTheLastSecondsFallback() {
        // The shared marker fires at 170 s even though the 8 s fallback would wait until 172 s.
        assertTrue(
            shouldShow(
                positionMs = 170_000L,
                sourcePromptLeadMs = 10_000L,
                caliumLastSecondsFallbackMs = 8_000L,
            ),
        )
        assertFalse(
            shouldShow(
                positionMs = 169_999L,
                sourcePromptLeadMs = 10_000L,
                caliumLastSecondsFallbackMs = 8_000L,
            ),
        )
    }
}
