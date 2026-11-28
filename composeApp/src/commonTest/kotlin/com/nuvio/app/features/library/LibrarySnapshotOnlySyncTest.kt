package com.nuvio.app.features.library

import com.nuvio.app.features.library.sync.LibraryDeltaEvent
import com.nuvio.app.features.library.sync.LibrarySyncAdapter
import com.nuvio.app.features.library.sync.LibrarySyncKey
import com.nuvio.app.features.library.sync.pullServerSnapshot
import com.nuvio.app.features.library.sync.shouldPullSnapshot
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Regression for the favorite-snapshot lane: a backend without delta events must reconcile its
 * full snapshot on every pull, even when the stored payload says the delta lane is initialized.
 * The Calium mirror is such a backend, so a remote favorite added or removed after bootstrap has
 * to reach the library the next time the sync cycle asks for a pull.
 */
class LibrarySnapshotOnlySyncTest {

    @Test
    fun `snapshot-only backend re-snapshots after the stored payload looks initialized`() = runBlocking {
        val remote = mutableListOf(libraryItem("anime-1"))
        val adapter = SnapshotOnlyAdapter(remote)
        val state = initializedState(items = listOf(libraryItem("anime-1")), deltaInitialized = true)

        val bootstrapped = assertNotNull(
            state.pullServerSnapshot(adapter, state.snapshot(), profileId = 1),
        )
        assertEquals(setOf("anime-1"), bootstrapped.snapshot.itemIds())

        remote += libraryItem("anime-2")
        val added = assertNotNull(
            state.pullServerSnapshot(adapter, state.snapshot(), profileId = 1),
        )
        assertEquals(setOf("anime-1", "anime-2"), added.snapshot.itemIds())

        remote.removeAll { it.id == "anime-1" }
        val deleted = assertNotNull(
            state.pullServerSnapshot(adapter, state.snapshot(), profileId = 1),
        )
        assertEquals(setOf("anime-2"), deleted.snapshot.itemIds())
        assertFalse(deleted.snapshot.deltaInitialized)
        assertEquals(3, adapter.snapshotPulls)
    }

    @Test
    fun `snapshot pull decision ignores an initialized delta lane only for snapshot backends`() {
        assertTrue(SnapshotOnlyAdapter(mutableListOf()).shouldPullSnapshot(deltaInitialized = true))

        val deltaAdapter = DeltaAdapter(remote = emptyList(), cursor = 0L)
        assertFalse(deltaAdapter.shouldPullSnapshot(deltaInitialized = true))
        assertTrue(deltaAdapter.shouldPullSnapshot(deltaInitialized = false))
    }

    @Test
    fun `snapshot pull preserves pending local upserts and deletes`() = runBlocking {
        val remote = mutableListOf(libraryItem("removed-remotely"), libraryItem("server"))
        val adapter = SnapshotOnlyAdapter(remote)
        val state = initializedState(items = listOf(libraryItem("removed-remotely")), deltaInitialized = true)
        state.upsert(libraryItem("local-only"))
        val removed = state.remove(id = "removed-remotely", type = "movie")

        val applied = assertNotNull(
            state.pullServerSnapshot(adapter, removed.snapshot, profileId = 1),
        )

        assertEquals(setOf("server", "local-only"), applied.snapshot.itemIds())
        assertTrue(applied.preservedLocalItems)
        assertEquals(listOf("local-only"), applied.snapshot.pendingUpsertKeys.map { it.contentId })
        assertEquals(listOf("removed-remotely"), applied.snapshot.pendingDeleteKeys.map { it.contentId })
    }

    @Test
    fun `snapshot pull is dropped after a profile generation change`() = runBlocking {
        val adapter = SnapshotOnlyAdapter(mutableListOf(libraryItem("remote")))
        val state = initializedState(items = listOf(libraryItem("kept")), deltaInitialized = true)
        val stalePull = state.snapshot()

        state.beginProfileLoad(profileId = 2)

        assertNull(state.pullServerSnapshot(adapter, stalePull, profileId = 2))
    }

    @Test
    fun `delta backend still captures the cursor before the snapshot`() = runBlocking {
        val adapter = DeltaAdapter(remote = listOf(libraryItem("remote")), cursor = 42L)
        val state = initializedState(items = emptyList(), deltaInitialized = false)

        val applied = assertNotNull(
            state.pullServerSnapshot(adapter, state.snapshot(), profileId = 1),
        )

        assertEquals(42L, applied.snapshot.deltaCursorEventId)
        assertTrue(applied.snapshot.deltaInitialized)
        assertEquals(setOf("remote"), applied.snapshot.itemIds())
    }

    private class SnapshotOnlyAdapter(
        private val remote: MutableList<LibraryItem>,
    ) : LibrarySyncAdapter {
        override val supportsDelta: Boolean get() = false

        var snapshotPulls: Int = 0
            private set

        override suspend fun pullSnapshot(profileId: Int, pageSize: Int): List<LibraryItem> {
            snapshotPulls += 1
            return remote.toList()
        }

        override suspend fun getDeltaCursor(profileId: Int): Long =
            error("snapshot-only backend must not be asked for a delta cursor")

        override suspend fun pullDelta(
            profileId: Int,
            sinceEventId: Long,
            limit: Int,
        ): List<LibraryDeltaEvent> =
            error("snapshot-only backend must not be asked for deltas")

        override suspend fun pushItems(profileId: Int, items: Collection<LibraryItem>) = Unit

        override suspend fun deleteItems(profileId: Int, keys: Collection<LibrarySyncKey>) = Unit
    }

    private class DeltaAdapter(
        private val remote: List<LibraryItem>,
        private val cursor: Long,
    ) : LibrarySyncAdapter {
        override suspend fun pullSnapshot(profileId: Int, pageSize: Int): List<LibraryItem> = remote

        override suspend fun getDeltaCursor(profileId: Int): Long = cursor

        override suspend fun pullDelta(
            profileId: Int,
            sinceEventId: Long,
            limit: Int,
        ): List<LibraryDeltaEvent> = emptyList()

        override suspend fun pushItems(profileId: Int, items: Collection<LibraryItem>) = Unit

        override suspend fun deleteItems(profileId: Int, keys: Collection<LibrarySyncKey>) = Unit
    }

    private fun initializedState(
        items: List<LibraryItem>,
        deltaInitialized: Boolean,
    ): LibraryLocalState {
        val state = LibraryLocalState()
        val token = state.beginProfileLoad(profileId = 1).snapshot.token
        state.completeProfileLoad(
            token = token,
            activeProfileId = 1,
            items = items,
            deltaInitialized = deltaInitialized,
        )
        return state
    }

    private fun LibraryLocalSnapshot.itemIds(): Set<String> = items.mapTo(mutableSetOf(), LibraryItem::id)

    private fun libraryItem(id: String): LibraryItem =
        LibraryItem(
            id = id,
            type = "movie",
            name = id,
            savedAtEpochMs = 1L,
        )
}
