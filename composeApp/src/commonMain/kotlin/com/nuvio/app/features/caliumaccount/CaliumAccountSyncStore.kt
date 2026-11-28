package com.nuvio.app.features.caliumaccount

/**
 * Sync state of a single Calium account.
 *
 * Persistence should key the store by [accountId]; switching accounts must load a different
 * store instead of reusing the current one, and every acknowledgement or snapshot carries the
 * account id and generation of the ledger that produced it.
 */
internal data class CaliumAccountSyncStore(
    val accountId: String,
    val history: CaliumSyncLedger<CaliumHistoryWire> =
        CaliumSyncLedger(accountId, CaliumSyncEntity.History),
    val favorites: CaliumSyncLedger<CaliumFavoriteWire> =
        CaliumSyncLedger(accountId, CaliumSyncEntity.Favorites),
) {
    init {
        require(history.accountId == accountId && favorites.accountId == accountId) {
            "Ledger account mismatch"
        }
    }

    fun historySnapshotTicket(): CaliumSyncSnapshotTicket = history.snapshotTicket()

    fun favoritesSnapshotTicket(): CaliumSyncSnapshotTicket = favorites.snapshotTicket()

    /**
     * Applies a successful `GET /api/sync/history`; the 100-row window decides which absent
     * rows count as remote deletions. A failed envelope or a stale ticket leaves the store
     * untouched, so a `success:false` body can never wipe local rows.
     */
    fun withHistoryResponse(
        response: CaliumHistoryResponse,
        ticket: CaliumSyncSnapshotTicket,
    ): CaliumAccountSyncStore = when {
        !response.success -> this
        else -> copy(history = history.applyRemoteSnapshot(response.history, ticket, CALIUM_HISTORY_CAP))
    }

    /**
     * Applies a successful `GET /api/sync/favorites`; a current response is the complete
     * membership and clean rows missing from it are removed. A failed envelope or a stale
     * ticket leaves the store untouched.
     */
    fun withFavoritesResponse(
        response: CaliumFavoritesResponse,
        ticket: CaliumSyncSnapshotTicket,
    ): CaliumAccountSyncStore = when {
        !response.success -> this
        else -> copy(favorites = favorites.applyRemoteSnapshot(response.favorites, ticket))
    }

    fun historyPushRequest(): CaliumHistoryPushRequest? =
        history.pendingPushRecords()
            .takeIf { it.isNotEmpty() }
            ?.let(::CaliumHistoryPushRequest)

    fun favoritesPushRequest(): CaliumFavoritesPushRequest? =
        favorites.pendingPushRecords()
            .takeIf { it.isNotEmpty() }
            ?.let(::CaliumFavoritesPushRequest)

    fun historyDeleteRequest(): CaliumSyncDeleteRequest? =
        history.pendingDeleteIntent().let(::deleteRequestOrNull)

    fun favoritesDeleteRequest(): CaliumSyncDeleteRequest? =
        favorites.pendingDeleteIntent().let(::deleteRequestOrNull)
}

private fun deleteRequestOrNull(intent: CaliumSyncDeleteIntent): CaliumSyncDeleteRequest? = when {
    intent.all -> CaliumSyncDeleteRequest(all = true)
    intent.animeIds.isEmpty() -> null
    else -> CaliumSyncDeleteRequest(animeIds = intent.animeIds)
}

/**
 * In-memory account registry for one process. Reviewers of the staged lane wire this to the
 * existing secure/local storage; it deliberately holds no tokens and performs no I/O.
 *
 * [activate] and [signOut] advance the generation of the account's ledgers, so pulls issued
 * in a previous session are rejected instead of reconciling the new session's state.
 */
internal class CaliumAccountSyncRegistry {
    private val stores = mutableMapOf<String, CaliumAccountSyncStore>()
    private var activeAccountId: String? = null

    val activeAccount: String? get() = activeAccountId

    fun activate(accountId: String): CaliumAccountSyncStore {
        activeAccountId = accountId
        val existing = stores[accountId] ?: CaliumAccountSyncStore(accountId)
        return save(
            existing.copy(
                history = existing.history.withGenerationAdvance(),
                favorites = existing.favorites.withGenerationAdvance(),
            ),
        )
    }

    fun signOut() {
        activeAccountId?.let { accountId ->
            stores[accountId]?.let { store ->
                stores[accountId] = store.copy(
                    history = store.history.withGenerationAdvance(),
                    favorites = store.favorites.withGenerationAdvance(),
                )
            }
        }
        activeAccountId = null
    }

    fun current(): CaliumAccountSyncStore? = activeAccountId?.let(stores::get)

    fun storeFor(accountId: String): CaliumAccountSyncStore? = stores[accountId]

    fun save(store: CaliumAccountSyncStore): CaliumAccountSyncStore {
        stores[store.accountId] = store
        return store
    }

    fun forget(accountId: String) {
        stores.remove(accountId)
        if (activeAccountId == accountId) activeAccountId = null
    }
}
