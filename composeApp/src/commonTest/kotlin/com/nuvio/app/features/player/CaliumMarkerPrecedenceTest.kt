package com.nuvio.app.features.player

import com.nuvio.app.features.player.skip.SkipInterval
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Calium's own episode markers outrank chapters and remote providers for the category they
 * describe. Nuvio's remote recap/outro entries must survive, because Calium does not publish an
 * outro marker.
 */
class CaliumMarkerPrecedenceTest {

    private fun interval(type: String, start: Double, end: Double, provider: String) =
        SkipInterval(startTime = start, endTime = end, type = type, provider = provider)

    @Test
    fun caliumIntroWinsWhileNuvioRecapAndOutroStay() {
        val api = listOf(
            interval("recap", 5.0, 60.0, "introdb"),
            interval("intro", 85.0, 175.0, "introdb"),
            interval("outro", 1300.0, 1350.0, "introdb"),
        )
        val chapters = listOf(interval("intro", 90.0, 180.0, "chapters"))
        val calium = listOf(interval("intro", 10.0, 40.0, "calium"))

        val merged = mergeSkipIntervals(api, chapters, sourceIntervals = calium)

        assertEquals(3, merged.size)
        assertEquals("calium", merged.find { it.type == "intro" }?.provider)
        assertEquals(10.0, merged.find { it.type == "intro" }?.startTime)
        assertEquals("introdb", merged.find { it.type == "recap" }?.provider)
        assertEquals("introdb", merged.find { it.type == "outro" }?.provider)
    }

    @Test
    fun caliumDoesNotFabricateAnOutroMarker() {
        val timing = PlayerSourceTiming.fromClockStrings(
            introStart = "00:10",
            introEnd = "00:40",
            nextEpisodePrompt = "22:00",
            provider = "calium",
        )
        val source = listOfNotNull(timing?.introSkipInterval())

        val merged = mergeSkipIntervals(emptyList(), emptyList(), sourceIntervals = source)

        assertEquals(1, merged.size)
        assertEquals("intro", merged.single().type)
        assertTrue(merged.none { it.type == "outro" })
    }

    @Test
    fun nuvioRecapSearchSurvivesWhenCaliumHasNoIntroWindow() {
        val api = listOf(interval("recap", 0.0, 60.0, "introdb"))
        val timing = PlayerSourceTiming.fromClockStrings(
            introStart = null,
            introEnd = null,
            nextEpisodePrompt = null,
            provider = "calium",
        )

        assertNull(timing)
        assertEquals(api, mergeSkipIntervals(api, emptyList(), sourceIntervals = emptyList()))
    }

    @Test
    fun anIncompleteCaliumWindowIsIgnoredInsteadOfSeeking() {
        val timing = PlayerSourceTiming.fromClockStrings(
            introStart = "00:40",
            introEnd = "00:10",
            nextEpisodePrompt = null,
            provider = "calium",
        )

        assertNull(timing?.introSkipInterval())
    }

    @Test
    fun nextEpisodeMarkerInTheFirstHalfIsRejected() {
        assertNull(nextEpisodePromptLeadFromSource(promptAtMs = 60_000L, durationMs = 1_440_000L))
        assertEquals(
            120_000L,
            nextEpisodePromptLeadFromSource(promptAtMs = 1_320_000L, durationMs = 1_440_000L),
        )
    }

    @Test
    fun imdbLookupUsesTheVideoIdThenTheResolvedContentId() {
        // A provider that already embeds an IMDb id keeps it.
        assertEquals("tt1234567", skipLookupImdbId("tt1234567:1:2", "tt9999999"))
        // Calium's video id is not IMDb; the exact resolved content id is the fallback.
        assertEquals("tt1234567", skipLookupImdbId("calium:123:1:2", "tt1234567"))
        // No exact id -> no remote lookup, never a guessed title match.
        assertNull(skipLookupImdbId("calium:123:1:2", null))
    }
}
