package com.nuvio.app.features.library

import com.nuvio.app.features.watchprogress.WatchProgressEntry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CaliumLibraryHistoryTest {

    @Test
    fun `history keeps the newest episode per title and sorts by playback time`() {
        val entries = listOf(
            entry(
                parent = "anime-a",
                title = "Anime A",
                season = 1,
                episode = 1,
                positionMs = 100L,
                durationMs = 1_000L,
                updatedAt = 100L,
            ),
            entry(
                parent = "anime-b",
                title = "Anime B",
                season = 2,
                episode = 4,
                positionMs = 500L,
                durationMs = 1_000L,
                updatedAt = 200L,
            ),
            entry(
                parent = "anime-a",
                title = "Anime A",
                season = 1,
                episode = 3,
                positionMs = 900L,
                durationMs = 1_000L,
                updatedAt = 300L,
            ),
        )

        val history = buildCaliumHistory(entries)

        assertEquals(listOf("anime-a", "anime-b"), history.map { item -> item.parentMetaId })
        assertEquals(3, history.first().episodeNumber)
        assertEquals(0.9f, history.first().progressFraction)
        assertEquals(2, history.last().seasonNumber)
        assertEquals(4, history.last().episodeNumber)
    }

    @Test
    fun `history drops blank identifiers and titles`() {
        val history = buildCaliumHistory(
            listOf(
                entry(parent = "", title = "No id", updatedAt = 1L),
                entry(parent = "no-title", title = "   ", updatedAt = 2L),
                entry(parent = "kept", title = "Kept", updatedAt = 3L),
            ),
        )

        assertEquals(listOf("kept"), history.map { item -> item.parentMetaId })
    }

    @Test
    fun `completed entries are kept but not resumable`() {
        val history = buildCaliumHistory(
            listOf(
                entry(
                    parent = "finished",
                    title = "Finished",
                    positionMs = 1_000L,
                    durationMs = 1_000L,
                    updatedAt = 10L,
                    isCompleted = true,
                ),
            ),
        )

        assertEquals(1, history.size)
        assertFalse(history.single().isResumable)
    }

    @Test
    fun `clear targets every distinct video id`() {
        val entries = listOf(
            entry(parent = "a", title = "A", episode = 1, updatedAt = 10L),
            entry(parent = "a", title = "A", episode = 2, updatedAt = 20L),
            entry(parent = "b", title = "B", episode = 1, updatedAt = 30L),
        )
        val history = buildCaliumHistory(entries)

        assertEquals(2, history.size)
        assertEquals(
            listOf("a:1:1", "a:1:2", "b:1:1"),
            caliumHistoryClearVideoIds(entries),
        )
    }

    @Test
    fun `calium shell removes hosted cloud and server library modes`() {
        assertEquals(
            listOf(LibraryViewMode.Saved),
            caliumLibraryViewModes(caliumShell = true, showServers = true),
        )
        assertEquals(
            listOf(LibraryViewMode.Saved, LibraryViewMode.Cloud, LibraryViewMode.Servers),
            caliumLibraryViewModes(caliumShell = false, showServers = true),
        )
        assertEquals(
            listOf(LibraryViewMode.Saved, LibraryViewMode.Cloud),
            caliumLibraryViewModes(caliumShell = false, showServers = false),
        )
        assertEquals(
            LibraryViewMode.Saved,
            caliumEffectiveLibraryViewMode(
                caliumShell = true,
                stored = LibraryViewMode.Cloud,
                showServers = true,
            ),
        )
        assertEquals(
            LibraryViewMode.Saved,
            caliumEffectiveLibraryViewMode(
                caliumShell = true,
                stored = LibraryViewMode.Servers,
                showServers = true,
            ),
        )
    }

    @Test
    fun `unknown saved tab names fall back to saved`() {
        assertTrue(caliumLibraryTabFromName("History") == CaliumLibraryTab.History)
        assertTrue(caliumLibraryTabFromName("tracking") == CaliumLibraryTab.Tracking)
        assertTrue(caliumLibraryTabFromName("lists") == CaliumLibraryTab.Lists)
        assertEquals(CaliumLibraryTab.Saved, caliumLibraryTabFromName("removed-mode"))
    }

    private fun entry(
        parent: String,
        title: String,
        season: Int? = 1,
        episode: Int? = 1,
        positionMs: Long = 500L,
        durationMs: Long = 1_000L,
        updatedAt: Long = 0L,
        isCompleted: Boolean = false,
    ): WatchProgressEntry = WatchProgressEntry(
        contentType = "series",
        parentMetaId = parent,
        parentMetaType = "series",
        videoId = "$parent:${season ?: 1}:${episode ?: 1}",
        title = title,
        seasonNumber = season,
        episodeNumber = episode,
        lastPositionMs = positionMs,
        durationMs = durationMs,
        lastUpdatedEpochMs = updatedAt,
        isCompleted = isCompleted,
    )
}
