package com.nuvio.app.features.library.sync

import com.nuvio.app.features.library.LibraryLocalSnapshot
import com.nuvio.app.features.library.LibraryLocalState
import com.nuvio.app.features.library.LibraryServerItemsApplyResult

/**
 * Applies one full server snapshot for [adapter]. A snapshot-only adapter never asks for a delta
 * cursor and leaves the delta lane uninitialized, so its next pull snapshots again instead of
 * waiting for delta events it cannot produce. Delta adapters capture the cursor before the
 * snapshot, so the first delta pull cannot replay rows the snapshot already contains.
 */
internal suspend fun LibraryLocalState.pullServerSnapshot(
    adapter: LibrarySyncAdapter,
    pullSnapshot: LibraryLocalSnapshot,
    profileId: Int,
): LibraryServerItemsApplyResult? {
    val cursorEventId = if (adapter.supportsDelta) {
        adapter.getDeltaCursor(profileId)
    } else {
        pullSnapshot.deltaCursorEventId
    }
    val serverItems = adapter.pullSnapshot(
        profileId = profileId,
        pageSize = librarySnapshotPageSize,
    )
    return applyServerItems(
        pullSnapshot = pullSnapshot,
        serverItems = serverItems,
        cursorEventId = cursorEventId,
        markDeltaInitialized = adapter.supportsDelta,
    )
}
