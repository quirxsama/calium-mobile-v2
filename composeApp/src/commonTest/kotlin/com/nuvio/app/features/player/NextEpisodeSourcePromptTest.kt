package com.nuvio.app.features.player

import com.nuvio.app.features.player.skip.NextEpisodeThresholdMode
import com.nuvio.app.features.player.skip.PlayerNextEpisodeRules
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NextEpisodeSourcePromptTest {

    private fun shouldShow(
        positionMs: Long,
        durationMs: Long = 180_000L,
        sourcePromptLeadMs: Long? = null,
    ) = PlayerNextEpisodeRules.shouldShowNextEpisodeCard(
        positionMs = positionMs,
        durationMs = durationMs,
        skipIntervals = emptyList(),
        thresholdMode = NextEpisodeThresholdMode.PERCENTAGE,
        thresholdPercent = 99f,
        thresholdMinutesBeforeEnd = 2f,
        sourcePromptLeadMs = sourcePromptLeadMs,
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
}
