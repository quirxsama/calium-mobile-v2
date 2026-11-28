package com.nuvio.app.features.caliumaccount

/** A row that takes part in Calium last-write-wins sync. */
internal interface CaliumSyncRecord {
    val syncId: String
    val syncVersion: Long
}

internal enum class CaliumSyncEntity {
    History,
    Favorites,
}

/** What the pending local deletes still owe the server. */
internal data class CaliumSyncDeleteIntent(
    val animeIds: List<String>,
    val all: Boolean,
)

/**
 * A local delete. The entry outlives its acknowledgement so a late snapshot taken before
 * the server applied the delete cannot resurrect the row; it is dropped once the server
 * shows a strictly newer row or a current snapshot proves the row is gone.
 */
internal data class CaliumSyncTombstone(
    val deletedAt: Long,
    val acknowledged: Boolean = false,
)

/**
 * Versions captured when a push/delete request is issued, so a late acknowledgement can
 * only retire the exact state it was sent for.
 */
internal data class CaliumSyncPushTicket(
    val accountId: String,
    val entity: CaliumSyncEntity,
    val upserts: Map<String, Long>,
    val deletes: Map<String, Long>,
    val clearAt: Long?,
)

/**
 * Freshness token for `GET /api/sync/{history,favorites}`. The generation is taken when the
 * request is issued and must still match when the response arrives, which drops responses
 * that were overtaken by a local write, by another applied snapshot, or by a sign-in/out.
 */
internal data class CaliumSyncSnapshotTicket(
    val accountId: String,
    val entity: CaliumSyncEntity,
    val generation: Long,
)

/**
 * Per-account history/favorites sync state.
 *
 * [items] is the local view, [pendingUpsertIds] are rows the server has not acknowledged,
 * [tombstones] are local deletes (`animeId` -> [CaliumSyncTombstone]), [pendingClearAt] is a
 * queued `{"all":true}` delete and [generation] is the local state version used to reject
 * stale snapshots. Nothing here touches storage or transport, so every rule below is
 * unit-testable.
 *
 * Row provenance invariant: a row is either pending (local write not yet acknowledged) or
 * server-known (acknowledged locally or adopted from a snapshot). Integration code that
 * restores a local cache must restore those rows as pending writes.
 */
internal data class CaliumSyncLedger<R : CaliumSyncRecord>(
    val accountId: String,
    val entity: CaliumSyncEntity,
    val items: Map<String, R> = emptyMap(),
    val pendingUpsertIds: Set<String> = emptySet(),
    val tombstones: Map<String, CaliumSyncTombstone> = emptyMap(),
    val pendingClearAt: Long? = null,
    val generation: Long = 0,
) {
    /** Records a locally changed row. A local re-add also clears its tombstone. */
    fun upsertLocal(record: R): CaliumSyncLedger<R> = changed(
        copy(
            items = items + (record.syncId to record),
            pendingUpsertIds = pendingUpsertIds + record.syncId,
            tombstones = tombstones - record.syncId,
        ),
    )

    /**
     * Deletes a row locally and queues the delete. While a delete-all is still pending the
     * per-id tombstone is redundant, matching the Calium web client.
     */
    fun deleteLocal(animeId: String, deletedAt: Long): CaliumSyncLedger<R> = changed(
        copy(
            items = items - animeId,
            pendingUpsertIds = pendingUpsertIds - animeId,
            tombstones = if (pendingClearAt != null) {
                tombstones
            } else {
                tombstones + (animeId to CaliumSyncTombstone(deletedAt = deletedAt))
            },
        ),
    )

    /** Delete-all keeps the local list empty until the server acknowledges it. */
    fun clearLocal(clearedAt: Long): CaliumSyncLedger<R> = changed(
        copy(
            items = emptyMap(),
            pendingUpsertIds = emptySet(),
            tombstones = emptyMap(),
            pendingClearAt = clearedAt,
        ),
    )

    /**
     * Rows to POST, newest first and capped at the server limit. A queued delete-all always
     * goes first, so nothing is pushed while [pendingClearAt] is set.
     */
    fun pendingPushRecords(limit: Int = CALIUM_SYNC_PUSH_LIMIT): List<R> {
        if (pendingClearAt != null) return emptyList()
        return pendingUpsertIds
            .asSequence()
            .mapNotNull(items::get)
            .filter { it.syncId !in tombstones }
            .sortedWith(compareByDescending<R> { it.syncVersion }.thenBy { it.syncId })
            .take(limit)
            .toList()
    }

    fun pendingDeleteIntent(limit: Int = CALIUM_SYNC_PUSH_LIMIT): CaliumSyncDeleteIntent =
        if (pendingClearAt != null) {
            CaliumSyncDeleteIntent(animeIds = emptyList(), all = true)
        } else {
            val unacknowledged = tombstones.filterValues { !it.acknowledged }.keys
            CaliumSyncDeleteIntent(animeIds = unacknowledged.sorted().take(limit), all = false)
        }

    fun pushTicket(): CaliumSyncPushTicket {
        val deleteIntent = pendingDeleteIntent()
        return CaliumSyncPushTicket(
            accountId = accountId,
            entity = entity,
            upserts = pendingPushRecords().associate { it.syncId to it.syncVersion },
            deletes = deleteIntent.animeIds.associateWith { tombstones.getValue(it).deletedAt },
            clearAt = pendingClearAt,
        )
    }

    /** Freshness token to send with a pull request; pass it back to [applyRemoteSnapshot]. */
    fun snapshotTicket(): CaliumSyncSnapshotTicket =
        CaliumSyncSnapshotTicket(accountId = accountId, entity = entity, generation = generation)

    /** Invalidates every pull ticket issued so far; used on sign-in and sign-out. */
    fun withGenerationAdvance(): CaliumSyncLedger<R> = copy(generation = generation + 1)

    /**
     * Retires only the rows the ticket actually carried. A ticket from another account or
     * entity is ignored, and a locally changed row keeps its newer version pending.
     * Acknowledged tombstones stay as resurrection guards until a snapshot resolves them.
     */
    fun acknowledge(ticket: CaliumSyncPushTicket): CaliumSyncLedger<R> {
        if (ticket.accountId != accountId || ticket.entity != entity) return this
        val acceptedUpserts = ticket.upserts
            .filter { (id, version) -> items[id]?.syncVersion == version }
            .keys
        val acceptedDeletes = ticket.deletes.filter { (id, version) ->
            val tombstone = tombstones[id]
            tombstone != null && !tombstone.acknowledged && tombstone.deletedAt == version
        }
        return changed(
            copy(
                pendingUpsertIds = pendingUpsertIds - acceptedUpserts,
                tombstones = tombstones.mapValues { (id, tombstone) ->
                    if (id in acceptedDeletes) tombstone.copy(acknowledged = true) else tombstone
                },
                pendingClearAt = if (ticket.clearAt != null && pendingClearAt == ticket.clearAt) {
                    null
                } else {
                    pendingClearAt
                },
            ),
        )
    }

    /**
     * Applies a `GET` snapshot and reconciles local rows the server no longer has.
     *
     * Freshness: a ticket from another account/entity, or one whose generation no longer
     * matches, is dropped entirely. That covers out-of-order responses, responses overtaken
     * by a local write, a competing applied pull, and a sign-in/out in between, so an older
     * response can neither revive a row nor drop a tombstone.
     *
     * Merge: a tombstone blocks equal or older rows (also after its delete was acknowledged)
     * and is dropped when the server shows a strictly newer row; unacknowledged local writes
     * win until their version is accepted; otherwise the newer version wins.
     *
     * Remote deletions (current snapshot only): clean server-known rows missing from the
     * response were deleted on another device and are removed locally.
     * - Favorites: the response is the complete membership.
     * - History: the response is capped at [CALIUM_HISTORY_CAP]. A response shorter than the
     *   cap is the complete history; at the cap, only rows newer than the oldest returned
     *   row are known to fit the window, so older local rows are kept because a remote
     *   delete cannot be distinguished from the unchanged 100-row window. Rows tying the
     *   oldest timestamp are also kept, because the server does not define the tie order.
     *
     * Finally [maxItems] trims the window (history), keeping unacknowledged rows so a
     * pending push is never lost.
     */
    fun applyRemoteSnapshot(
        remote: List<R>,
        ticket: CaliumSyncSnapshotTicket,
        maxItems: Int? = null,
    ): CaliumSyncLedger<R> {
        if (ticket.accountId != accountId || ticket.entity != entity) return this
        if (ticket.generation != generation) return this
        if (pendingClearAt != null) return this

        var items = items
        var tombstones = tombstones
        val remoteIds = remote.mapTo(mutableSetOf(), CaliumSyncRecord::syncId)
        for (record in remote) {
            val id = record.syncId
            val tombstone = tombstones[id]
            if (tombstone != null) {
                if (record.syncVersion > tombstone.deletedAt) {
                    tombstones = tombstones - id
                } else {
                    continue
                }
            }
            if (id in pendingUpsertIds) continue
            val local = items[id]
            if (local != null && local.syncVersion >= record.syncVersion) continue
            items = items + (id to record)
        }

        tombstones = tombstones.filterKeys { id -> id in remoteIds || !tombstones.getValue(id).acknowledged }

        val remotelyDeleted = remotelyDeletedIds(items, remote, remoteIds)
        if (remotelyDeleted.isNotEmpty()) items = items - remotelyDeleted
        if (maxItems != null) items = capItems(items, pendingUpsertIds, maxItems)

        // Any applied response advances the generation, even when the content is unchanged:
        // a later-arriving response issued before this one must not be applied afterwards.
        return copy(items = items, tombstones = tombstones, generation = generation + 1)
    }

    private fun remotelyDeletedIds(
        items: Map<String, R>,
        remote: List<R>,
        remoteIds: Set<String>,
    ): Set<String> {
        val cleanIds = items.keys - pendingUpsertIds - tombstones.keys
        if (cleanIds.isEmpty()) return emptySet()
        if (entity == CaliumSyncEntity.Favorites) {
            return cleanIds.filterTo(mutableSetOf()) { it !in remoteIds }
        }
        if (remote.size < CALIUM_HISTORY_CAP) {
            return cleanIds.filterTo(mutableSetOf()) { it !in remoteIds }
        }
        val oldestVisible = remote.minOf(CaliumSyncRecord::syncVersion)
        return cleanIds.filterTo(mutableSetOf()) { id ->
            id !in remoteIds && items.getValue(id).syncVersion > oldestVisible
        }
    }

    private fun changed(next: CaliumSyncLedger<R>): CaliumSyncLedger<R> =
        if (next == this) this else next.copy(generation = generation + 1)
}

private fun <R : CaliumSyncRecord> capItems(
    items: Map<String, R>,
    pendingUpsertIds: Set<String>,
    maxItems: Int,
): Map<String, R> {
    if (items.size <= maxItems) return items
    val newest = items.values
        .sortedWith(compareByDescending<R> { it.syncVersion }.thenBy { it.syncId })
        .take(maxItems)
        .associateBy { it.syncId }
    val unacknowledged = items.values.filter { it.syncId in pendingUpsertIds && it.syncId !in newest }
    return newest + unacknowledged.associateBy { it.syncId }
}
