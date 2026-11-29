package com.nuvio.app.features.caliumcontent

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pins the progressive home contract that first paint relies on: the complete catalog snapshot is
 * published before any hero enrichment starts, and the enriched feed keeps the same hero
 * identities in the same order, so the host renders one stable hero list with filled-in fields
 * instead of a reordered or reset pager.
 */
class CaliumProgressiveHomeHostTest {

    private val seeds = listOf(
        CaliumAnimeSummary(id = "741", name = "Alpha", poster = "/api/anizium/asset?url=a"),
        CaliumAnimeSummary(id = "742", name = "Beta", poster = "/api/anizium/asset?url=b"),
        CaliumAnimeSummary(id = "743", name = "Gamma", poster = "/api/anizium/asset?url=c"),
    )

    private val rows = listOf(
        CaliumHomeRow(key = CaliumHomeRowKey.TOP_RANKED, title = "Top", items = seeds),
    )

    @Test
    fun `catalog snapshot is published before enrichment starts`() = runBlocking {
        val events = mutableListOf<String>()
        var publishedPreview: CaliumHomeFeed? = null

        CaliumHomeFeed(hero = seeds, rows = rows).publishPreviewThenEnrich(
            publishPreview = { preview ->
                events += "preview"
                publishedPreview = preview
                assertTrue("preview must arrive before any enrichment", events.none { it.startsWith("enrich") })
            },
            enrich = { summary ->
                events += "enrich:${summary.id}"
                summary.copy(name = "${summary.name} enriched")
            },
        )

        assertEquals(
            setOf("preview", "enrich:741", "enrich:742", "enrich:743"),
            events.toSet(),
        )
        assertEquals(4, events.size)
        assertEquals("preview", events.first())
        assertEquals(seeds.map(CaliumAnimeSummary::id), publishedPreview?.hero?.map(CaliumAnimeSummary::id))
        assertEquals(rows, publishedPreview?.rows)
    }

    @Test
    fun `enriched feed keeps hero identity and order and only fills fields`() = runBlocking {
        val feed = CaliumHomeFeed(hero = seeds, rows = rows)

        val result = feed.publishPreviewThenEnrich(
            publishPreview = {},
            enrich = { summary ->
                summary.copy(
                    banner = "/api/anizium/asset?url=banner-${summary.id}",
                    overview = "enriched overview",
                )
            },
        )

        assertEquals(seeds.map(CaliumAnimeSummary::id), result.hero.map(CaliumAnimeSummary::id))
        assertEquals(rows, result.rows)
        result.hero.forEach { summary ->
            assertEquals("enriched overview", summary.overview)
            assertEquals("/api/anizium/asset?url=banner-${summary.id}", summary.banner)
        }
        // Poster/name carried by the summary are preserved, not replaced by enrichment.
        assertEquals(seeds.map(CaliumAnimeSummary::name), result.hero.map(CaliumAnimeSummary::name))
        assertEquals(seeds.map(CaliumAnimeSummary::poster), result.hero.map(CaliumAnimeSummary::poster))
    }

    @Test
    fun `feed without hero seeds publishes once and does not enrich`() = runBlocking {
        var published = 0
        var enriched = 0

        val result = CaliumHomeFeed(hero = emptyList(), rows = rows).publishPreviewThenEnrich(
            publishPreview = { published += 1 },
            enrich = {
                enriched += 1
                it
            },
        )

        assertEquals(1, published)
        assertEquals(0, enriched)
        assertEquals(rows, result.rows)
        assertTrue(result.hero.isEmpty())
    }
}
