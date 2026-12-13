package com.nuvio.app.features.details

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class EpisodeControlsTest {
    private fun episode(season: Int, number: Int, id: String = "calium:1:$season:$number") =
        MetaVideo(
            id = id,
            title = "Episode $number",
            season = season,
            episode = number,
        )

    @Test
    fun seasonLimitKeepsManualChoicesAndDoesNotCountOtherSeasons() {
        val other = episode(2, 1).id
        for (count in 49..51) {
            val ids = selectableEpisodeIds((1..count).map { episode(1, it) }, 1)
            val selected = toggleEpisodeSelection(setOf(other, ids.last()), ids, selectAll = true)
            assertEquals(minOf(50, count), selected.count { it in ids })
            assertEquals(true, ids.last() in selected)
            assertEquals(setOf(other), toggleEpisodeSelection(selected, ids, selectAll = false))
        }
    }

    @Test
    fun selectAllIsScopedToTheRequestedSeasonAndDeduplicates() {
        val videos = listOf(
            episode(1, 1),
            episode(1, 2),
            episode(2, 1),
            episode(1, 1),
        )

        assertEquals(
            setOf("calium:1:1:1", "calium:1:1:2"),
            selectableEpisodeIds(videos, season = 1),
        )
        assertEquals(
            setOf("calium:1:2:1"),
            selectableEpisodeIds(videos, season = 2),
        )
    }

    @Test
    fun toggleOnlyAddsOrRemovesTheExplicitScope() {
        val selected = setOf("calium:1:1:1", "calium:1:2:1")
        val scope = setOf("calium:1:1:1", "calium:1:1:2")

        assertEquals(
            setOf("calium:1:1:1", "calium:1:2:1", "calium:1:1:2"),
            toggleEpisodeSelection(selected, scope, selectAll = true),
        )
        assertEquals(
            setOf("calium:1:2:1"),
            toggleEpisodeSelection(selected, scope, selectAll = false),
        )
    }

    @Test
    fun confirmedBatchKeepsSourceOrderAndDeduplicates() {
        val first = episode(1, 1)
        val second = episode(1, 2)
        val otherSeason = episode(2, 1)
        val source = listOf(first, otherSeason, second, first)

        assertEquals(
            listOf(first, second),
            selectedEpisodesForConfirm(
                eligibleEpisodes = source,
                selectedIds = setOf(first.id, second.id),
            ),
        )
    }

    @Test
    fun reversingIsADisplayViewAndLeavesTheSourceOrderUntouched() {
        val source = listOf("first", "second", "third")

        assertEquals(listOf("third", "second", "first"), source.inEpisodeOrder(reversed = true))
        assertEquals(listOf("first", "second", "third"), source)
        assertSame(source, source.inEpisodeOrder(reversed = false))
    }
}
