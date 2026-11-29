package com.nuvio.app.features.details

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EpisodeSearchTest {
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
    private val special = episode(0, 3, "Special: Nami's voyage")

    private val videos = listOf(gearFive, eastBlue, special, reverseMountain)

    @Test
    fun bareNumberMatchesTheEpisodeInEverySeason() {
        val matches = parseEpisodeSearchQuery("10").let { query ->
            videos.filter { it.matchesEpisodeSearch(query) }
        }

        assertEquals(listOf("calium:1:1:10", "calium:1:2:10"), matches.map(MetaVideo::id))
    }

    @Test
    fun bareNumberFindsLongRunningCatalogEpisode() {
        val query = parseEpisodeSearchQuery("1050")
        assertTrue(gearFive.matchesEpisodeSearch(query))
        assertTrue(videos.none { it !== gearFive && it.matchesEpisodeSearch(query) })
    }

    @Test
    fun explicitSeasonAndEpisodeCodesAreSupported() {
        val queries = listOf(
            "S21E1050" to 21,
            "s21 e1050" to 21,
            "21x1050" to 21,
            "e1050" to null,
            "EP 1050" to null,
            "episode 1050" to null,
            "bölüm 1050" to null,
        )

        queries.forEach { (raw, expectedSeason) ->
            val query = parseEpisodeSearchQuery(raw)
            assertEquals(expectedSeason, query.seasonNumber, raw)
            assertTrue(gearFive.matchesEpisodeSearch(query), raw)
            assertTrue(videos.none { it !== gearFive && it.matchesEpisodeSearch(query) }, raw)
        }
    }

    @Test
    fun seasonOnlyQueryFiltersThatSeason() {
        val query = parseEpisodeSearchQuery("s2")
        assertEquals(2, query.seasonNumber)
        assertEquals(listOf("calium:1:2:10"), videos.filter { it.matchesEpisodeSearch(query) }.map(MetaVideo::id))
    }

    @Test
    fun specialsCanBeSearchedAsSeasonZero() {
        val query = parseEpisodeSearchQuery("s0")
        assertEquals(listOf("calium:1:0:3"), videos.filter { it.matchesEpisodeSearch(query) }.map(MetaVideo::id))
    }

    @Test
    fun titleSearchFoldsCaseAndTurkishCharacters() {
        val turkishEpisode = episode(5, 1, "Kılıç Ustası")
        assertTrue(turkishEpisode.matchesEpisodeSearch(parseEpisodeSearchQuery("kilic")))
        assertTrue(turkishEpisode.matchesEpisodeSearch(parseEpisodeSearchQuery("KILIÇ")))
        assertTrue(episode(5, 2, "İstanbul").matchesEpisodeSearch(parseEpisodeSearchQuery("istanbul")))
    }

    @Test
    fun titleWithBareNumberMatchesAtAnotherEpisodeAsFallback() {
        val hundredYears = episode(5, 5, "100 Years")
        val titleQuery = parseEpisodeSearchQuery("100 Years")

        assertEquals(100, titleQuery.episodeNumber)
        assertEquals(listOf("years"), titleQuery.titleTokens)
        assertEquals(listOf("100", "years"), titleQuery.titleOnlyTokens)
        assertTrue(hundredYears.matchesEpisodeSearch(titleQuery))

        assertTrue(!hundredYears.matchesEpisodeSearch(parseEpisodeSearchQuery("100")))
        assertTrue(!hundredYears.matchesEpisodeSearch(parseEpisodeSearchQuery("e100")))
        assertTrue(!hundredYears.matchesEpisodeSearch(parseEpisodeSearchQuery("S5E100")))
    }

    @Test
    fun titleOnlyFallbackStillHonorsExplicitSeason() {
        val hundredYears = episode(5, 5, "100 Years")
        assertTrue(hundredYears.matchesEpisodeSearch(parseEpisodeSearchQuery("s5 100 Years")))
        assertTrue(!hundredYears.matchesEpisodeSearch(parseEpisodeSearchQuery("s4 100 Years")))
    }

    @Test
    fun cacheSeparatesBareNumberFromExplicitSeasonAndTitleFallback() {
        val cache = EpisodeSearchCache()
        cache.search(videos, "1050")
        cache.search(videos, "21x1050")
        assertEquals(2, cache.matcherPasses)

        val titledVideos = listOf(episode(5, 5, "100 Years"))
        cache.search(titledVideos, "100")
        cache.search(titledVideos, "100 Years")
        assertEquals(4, cache.matcherPasses)
    }

    @Test
    fun trailingPunctuationAndApostrophesDoNotBreakMatching() {
        val query = parseEpisodeSearchQuery("S21E1050.")
        assertEquals(1050, query.episodeNumber)
        assertTrue(query.titleTokens.isEmpty())
        assertTrue(gearFive.matchesEpisodeSearch(query))

        val apostropheEpisode = episode(5, 4, "Luffy's hat")
        assertTrue(apostropheEpisode.matchesEpisodeSearch(parseEpisodeSearchQuery("luffys hat")))
    }

    @Test
    fun titleWordsAndEpisodeNumberMustBothMatch() {
        val query = parseEpisodeSearchQuery("luffy 1050")
        assertEquals(1050, query.episodeNumber)
        assertTrue(gearFive.matchesEpisodeSearch(query))
        assertTrue(!eastBlue.matchesEpisodeSearch(query))
    }

    @Test
    fun multipleTitleWordsUseAndSemantics() {
        val query = parseEpisodeSearchQuery("luffy gear")
        assertTrue(gearFive.matchesEpisodeSearch(query))
        assertTrue(!eastBlue.matchesEpisodeSearch(query))
    }

    @Test
    fun blankQueryHasNoCriteria() {
        assertTrue(!parseEpisodeSearchQuery("   ").hasCriteria)
        assertEquals(emptyList(), EpisodeSearchCache().search(videos, "   "))
    }

    @Test
    fun resultsAreOrderedBySeasonAndEpisode() {
        val cache = EpisodeSearchCache()
        val matches = cache.search(videos, "luffy")
            .map { "${it.season}:${it.episode}" }

        assertEquals(listOf("1:10", "21:1050"), matches)
    }

    @Test
    fun cacheReusesEquivalentQueriesAndInvalidatesOnNewSource() {
        val cache = EpisodeSearchCache()
        cache.search(videos, "1050")
        assertEquals(1, cache.matcherPasses)

        cache.search(videos, "1050")
        cache.search(videos, "e1050")
        assertEquals(1, cache.matcherPasses)

        cache.search(videos, "luffy")
        assertEquals(2, cache.matcherPasses)

        val refreshedVideos = videos.toMutableList()
        cache.search(refreshedVideos, "1050")
        assertEquals(3, cache.matcherPasses)
    }

    @Test
    fun cacheDoesNotGrowPastItsEntryLimit() {
        val cache = EpisodeSearchCache(maxEntries = 2)
        cache.search(videos, "luffy")
        cache.search(videos, "reverse")
        cache.search(videos, "special")
        cache.search(videos, "luffy")

        assertTrue(cache.matcherPasses <= 4)
        assertEquals(1, cache.search(videos, "special").size)
    }
}
