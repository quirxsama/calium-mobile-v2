package com.nuvio.app.features.library.sync

import com.nuvio.app.features.library.LibraryItem
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class LibrarySyncKey(
    @SerialName("content_id") val contentId: String,
    @SerialName("content_type") val contentType: String,
)

data class LibraryDeltaEvent(
    val eventId: Long,
    val operation: String,
    val item: LibraryItem,
)

interface LibrarySyncAdapter {
    /**
     * False when [pullSnapshot] is the only pull the backend can serve: there is no event
     * cursor, so every pull has to reconcile the full snapshot. Adapters that implement
     * [pullDelta] keep the default.
     */
    val supportsDelta: Boolean get() = true

    suspend fun pullSnapshot(
        profileId: Int,
        pageSize: Int,
    ): List<LibraryItem>

    suspend fun getDeltaCursor(profileId: Int): Long

    suspend fun pullDelta(
        profileId: Int,
        sinceEventId: Long,
        limit: Int,
    ): List<LibraryDeltaEvent>

    suspend fun pushItems(
        profileId: Int,
        items: Collection<LibraryItem>,
    )

    suspend fun deleteItems(
        profileId: Int,
        keys: Collection<LibrarySyncKey>,
    )
}

fun LibraryItem.toLibrarySyncKey(): LibrarySyncKey =
    LibrarySyncKey(
        contentId = id,
        contentType = type,
    )

/**
 * True when the next pull must start from a full snapshot. Snapshot-only backends have no
 * cursor to resume from, so they re-snapshot even after the stored payload reports an
 * initialized delta lane.
 */
internal fun LibrarySyncAdapter.shouldPullSnapshot(deltaInitialized: Boolean): Boolean =
    !supportsDelta || !deltaInitialized
