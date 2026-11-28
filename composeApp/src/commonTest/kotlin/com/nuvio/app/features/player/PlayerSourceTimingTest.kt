package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PlayerSourceTimingTest {

    @Test
    fun introWindowBecomesProviderPriorityInterval() {
        val interval = PlayerSourceTiming(
            introStartMs = 10_000L,
            introEndMs = 40_000L,
            provider = "calium",
        ).introSkipInterval()

        assertEquals(10.0, interval?.startTime)
        assertEquals(40.0, interval?.endTime)
        assertEquals("intro", interval?.type)
        assertEquals("calium", interval?.provider)
    }

    @Test
    fun incompleteOrInvertedIntroWindowIsIgnored() {
        assertNull(PlayerSourceTiming(introStartMs = 10_000L).introSkipInterval())
        assertNull(PlayerSourceTiming(introEndMs = 40_000L).introSkipInterval())
        assertNull(PlayerSourceTiming(introStartMs = 40_000L, introEndMs = 10_000L).introSkipInterval())
        assertNull(PlayerSourceTiming(introStartMs = -1L, introEndMs = 10L).introSkipInterval())
    }

    @Test
    fun nextPromptBecomesDistanceFromTheEnd() {
        assertEquals(
            10_000L,
            nextEpisodePromptLeadFromSource(promptAtMs = 170_000L, durationMs = 180_000L),
        )
        // Episode-number-like markers must not trigger an early prompt.
        assertNull(nextEpisodePromptLeadFromSource(promptAtMs = 2_000L, durationMs = 180_000L))
        assertNull(nextEpisodePromptLeadFromSource(promptAtMs = 180_000L, durationMs = 180_000L))
        assertNull(nextEpisodePromptLeadFromSource(promptAtMs = 170_000L, durationMs = 0L))
        assertNull(nextEpisodePromptLeadFromSource(promptAtMs = null, durationMs = 180_000L))
    }

    @Test
    fun providerClockStringsBecomeTiming() {
        val timing = PlayerSourceTiming.fromClockStrings(
            introStart = "00:00:10",
            introEnd = "00:00:40",
            nextEpisodePrompt = "00:02:50",
            provider = "calium",
        )
        assertEquals(10_000L, timing?.introStartMs)
        assertEquals(40_000L, timing?.introEndMs)
        assertEquals(170_000L, timing?.nextEpisodePromptAtMs)
        assertEquals("calium", timing?.provider)

        assertEquals(90_000L, parsePlayerClockMs("01:30"))
        assertEquals(95_000L, parsePlayerClockMs("95"))
        assertNull(parsePlayerClockMs(""))
        assertNull(parsePlayerClockMs("nope"))
        assertNull(PlayerSourceTiming.fromClockStrings(null, null, null))
    }
}
