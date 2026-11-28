package com.nuvio.app.features.caliumaccount

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class CaliumAccountSyncStatus(
    val isSyncing: Boolean = false,
    val historyCount: Int = 0,
    val favoriteCount: Int = 0,
    val pendingUpserts: Int = 0,
    val pendingDeletes: Int = 0,
    val lastSyncedAtEpochMs: Long? = null,
    val error: String? = null,
)

/**
 * Owns the account-scoped history/favorites mirror and runs the Calium sync cycle:
 * push pending rows, send queued deletes, then pull and reconcile with generation retries.
 *
 * Store access and network waits use separate locks: a player pause writes a resume entry
 * locally (and persists it) immediately, even while a sync request is in flight. The pull
 * ticket then becomes stale and the cycle retries with a fresh ticket, which is exactly the
 * generation contract implemented by [CaliumSyncLedger].
 *
 * One account at a time: [CaliumAuthRepository] supplies the account id and token, and the
 * store is re-loaded whenever the account changes.
 */
internal class CaliumAccountSyncCoordinator(
    private val auth: CaliumAuthRepository,
    private val api: CaliumSyncApi,
    private val storage: CaliumAccountStorage,
    private val scope: CoroutineScope,
    private val nowEpochMs: () -> Long,
    private val syncIntervalMs: Long = DEFAULT_SYNC_INTERVAL_MS,
    private val normalizeHistoryRow: CaliumHistoryRowNormalizer = CaliumHistoryRowNormalizer { it },
) {
    private val _state = MutableStateFlow(CaliumAccountSyncStatus())
    val state: StateFlow<CaliumAccountSyncStatus> = _state.asStateFlow()

    private val storeMutex = Mutex()
    private val cycleMutex = Mutex()
    private var loopJob: Job? = null
    private var debounceJob: Job? = null
    private var store: CaliumAccountSyncStore? = null
    private var storeAccountId: String? = null
    private var lastSyncedAtEpochMs: Long? = null

    /**
     * Runs after a successful cycle, on the sync coroutine. Calium local notification polling
     * attaches here so it shares the existing 45 s heartbeat instead of starting a second timer.
     * Failures are swallowed: a notification problem must never turn a successful sync into a
     * failed one.
     */
    var onSyncCompleted: (suspend (String) -> Unit)? = null

    fun start() {
        if (loopJob?.isActive == true) return
        loopJob = scope.launch {
            while (isActive) {
                if (auth.state.value.status == CaliumSessionStatus.SignedIn) {
                    syncNow()
                }
                delay(syncIntervalMs)
            }
        }
    }

    fun stop() {
        loopJob?.cancel()
        loopJob = null
        debounceJob?.cancel()
        debounceJob = null
    }

    /** Debounced sync request for local library/history changes. */
    fun requestSync() {
        if (auth.state.value.status != CaliumSessionStatus.SignedIn) return
        debounceJob?.cancel()
        debounceJob = scope.launch {
            delay(LOCAL_CHANGE_DEBOUNCE_MS)
            syncNow()
        }
    }

    suspend fun historySnapshot(): List<CaliumHistoryWire> =
        withLoadedStore { it.history.items.values.toList() } ?: emptyList()

    suspend fun favoriteSnapshot(): List<CaliumFavoriteWire> =
        withLoadedStore { it.favorites.items.values.toList() } ?: emptyList()

    /**
     * Reads one account's persisted favorites without touching the coordinator's single cached
     * store or the currently signed-in account. Notification polling uses this so a late poll for
     * A can never read B's favorites.
     */
    suspend fun favoriteSnapshot(accountId: String): List<CaliumFavoriteWire> =
        storeMutex.withLock {
            CaliumAccountSyncPersistence.load(storage, accountId)
                ?.favorites
                ?.items
                .orEmpty()
        }

    suspend fun upsertHistory(entry: CaliumHistoryWire) = mutateStore { current ->
        current.copy(history = current.history.upsertLocal(entry))
    }

    suspend fun deleteHistory(animeId: String, deletedAtEpochMs: Long = nowEpochMs()) = mutateStore { current ->
        current.copy(history = current.history.deleteLocal(animeId, deletedAtEpochMs))
    }

    suspend fun clearHistory() = mutateStore { current ->
        current.copy(history = current.history.clearLocal(nowEpochMs()))
    }

    suspend fun upsertFavorite(favorite: CaliumFavoriteWire) = mutateStore { current ->
        current.copy(favorites = current.favorites.upsertLocal(favorite))
    }

    suspend fun removeFavorite(animeId: String, deletedAtEpochMs: Long = nowEpochMs()) = mutateStore { current ->
        current.copy(favorites = current.favorites.deleteLocal(animeId, deletedAtEpochMs))
    }

    suspend fun clearFavorites() = mutateStore { current ->
        current.copy(favorites = current.favorites.clearLocal(nowEpochMs()))
    }

    suspend fun syncNow(): Result<Unit> = cycleMutex.withLock {
        val session = auth.currentSession()
            ?: return@withLock Result.failure(
                CaliumAccountException.Unauthorized("Calium oturumu yok."),
            )
        val accountId = session.user.id
        _state.value = _state.value.copy(isSyncing = true, error = null)

        try {
            pushHistory(accountId, session.token)
            deleteHistoryOnServer(accountId, session.token)
            pullHistory(accountId, session.token)
            pushFavorites(accountId, session.token)
            deleteFavoritesOnServer(accountId, session.token)
            pullFavorites(accountId, session.token)

            val syncedAt = nowEpochMs()
            val current = storeMutex.withLock {
                lastSyncedAtEpochMs = syncedAt
                loadAccountStoreLocked(accountId).also { persistLocked(accountId, it, syncedAt) }
            }
            publish(current, syncedAt, syncing = false, error = null)
            try {
                onSyncCompleted?.invoke(accountId)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Throwable) {
                // Notification refresh is best effort; an ordinary failure must not fail the sync.
            }
            Result.success(Unit)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: CaliumAccountException.Unauthorized) {
            val current = storeMutex.withLock {
                val store = loadAccountStoreLocked(accountId)
                persistLocked(accountId, store, lastSyncedAtEpochMs)
                store
            }
            publish(current, lastSyncedAtEpochMs, syncing = false, error = error.message)
            auth.onUnauthorized(error.message)
            Result.failure(error)
        } catch (error: Throwable) {
            val message = error.caliumAccountMessage("Calium senkronizasyonu başarısız.")
            val current = storeMutex.withLock {
                val store = loadAccountStoreLocked(accountId)
                persistLocked(accountId, store, lastSyncedAtEpochMs)
                store
            }
            publish(current, lastSyncedAtEpochMs, syncing = false, error = message)
            Result.failure(error)
        }
    }

    private suspend fun pushHistory(accountId: String, token: String) {
        val (rows, ticket) = storeMutex.withLock {
            val current = loadAccountStoreLocked(accountId)
            current.history.pendingPushRecords() to current.history.pushTicket()
        }
        if (rows.isEmpty()) return
        // A pending row written by an older build can still carry this client's composite
        // episode id. Rewrite it to the raw backend id; an unresolved row stays queued (it is
        // not acknowledged) and is retried on the next cycle instead of reaching the server.
        val sendable = rows.mapNotNull { row -> normalizeHistoryRow.normalize(row) }
        if (sendable.isEmpty()) return
        val sentIds = sendable.mapTo(mutableSetOf(), CaliumHistoryWire::animeId)
        api.pushHistory(token, CaliumHistoryPushRequest(sendable))
        val sentTicket = ticket.copy(
            upserts = ticket.upserts.filterKeys { it in sentIds },
        )
        acknowledge(accountId) { it.copy(history = it.history.acknowledge(sentTicket)) }
    }

    private suspend fun deleteHistoryOnServer(accountId: String, token: String) {
        val (intent, ticket) = storeMutex.withLock {
            val current = loadAccountStoreLocked(accountId)
            current.history.pendingDeleteIntent() to current.history.pushTicket()
        }
        if (!intent.all && intent.animeIds.isEmpty()) return
        api.deleteHistory(token, CaliumSyncDeleteRequest(animeIds = intent.animeIds, all = intent.all))
        acknowledge(accountId) { it.copy(history = it.history.acknowledge(ticket)) }
    }

    private suspend fun pullHistory(accountId: String, token: String) {
        repeat(PULL_RETRY_LIMIT) {
            val ticket = storeMutex.withLock {
                loadAccountStoreLocked(accountId).historySnapshotTicket()
            }
            val response = api.pullHistory(token)
            val applied = storeMutex.withLock {
                val current = loadAccountStoreLocked(accountId)
                val next = current.withHistoryResponse(response, ticket)
                val accepted = next.history.generation != current.history.generation
                if (next != current) persistLocked(accountId, next, lastSyncedAtEpochMs)
                accepted
            }
            if (applied) return
            // A local write or another applied pull advanced the generation; retry fresh.
        }
    }

    private suspend fun pushFavorites(accountId: String, token: String) {
        val (rows, ticket) = storeMutex.withLock {
            val current = loadAccountStoreLocked(accountId)
            current.favorites.pendingPushRecords() to current.favorites.pushTicket()
        }
        if (rows.isEmpty()) return
        api.pushFavorites(token, CaliumFavoritesPushRequest(rows))
        acknowledge(accountId) { it.copy(favorites = it.favorites.acknowledge(ticket)) }
    }

    private suspend fun deleteFavoritesOnServer(accountId: String, token: String) {
        val (intent, ticket) = storeMutex.withLock {
            val current = loadAccountStoreLocked(accountId)
            current.favorites.pendingDeleteIntent() to current.favorites.pushTicket()
        }
        if (!intent.all && intent.animeIds.isEmpty()) return
        api.deleteFavorites(token, CaliumSyncDeleteRequest(animeIds = intent.animeIds, all = intent.all))
        acknowledge(accountId) { it.copy(favorites = it.favorites.acknowledge(ticket)) }
    }

    private suspend fun pullFavorites(accountId: String, token: String) {
        repeat(PULL_RETRY_LIMIT) {
            val ticket = storeMutex.withLock {
                loadAccountStoreLocked(accountId).favoritesSnapshotTicket()
            }
            val response = api.pullFavorites(token)
            val applied = storeMutex.withLock {
                val current = loadAccountStoreLocked(accountId)
                val next = current.withFavoritesResponse(response, ticket)
                val accepted = next.favorites.generation != current.favorites.generation
                if (next != current) persistLocked(accountId, next, lastSyncedAtEpochMs)
                accepted
            }
            if (applied) return
        }
    }

    private suspend fun acknowledge(
        accountId: String,
        transform: (CaliumAccountSyncStore) -> CaliumAccountSyncStore,
    ) {
        storeMutex.withLock {
            val current = loadAccountStoreLocked(accountId)
            val next = transform(current)
            if (next != current) {
                persistLocked(accountId, next, lastSyncedAtEpochMs)
                publish(next, lastSyncedAtEpochMs, syncing = _state.value.isSyncing, error = _state.value.error)
            }
        }
    }

    private suspend fun mutateStore(transform: (CaliumAccountSyncStore) -> CaliumAccountSyncStore) {
        val accountId = auth.currentUser()?.id ?: return
        val changed = storeMutex.withLock {
            val current = loadAccountStoreLocked(accountId)
            val next = transform(current)
            if (next != current) {
                persistLocked(accountId, next, lastSyncedAtEpochMs)
                publish(next, lastSyncedAtEpochMs, syncing = _state.value.isSyncing, error = _state.value.error)
            }
            next != current
        }
        if (changed) requestSync()
    }

    private suspend fun <T> withLoadedStore(block: (CaliumAccountSyncStore) -> T): T? {
        val accountId = auth.currentUser()?.id ?: return null
        return storeMutex.withLock { block(loadAccountStoreLocked(accountId)) }
    }

    private fun loadAccountStoreLocked(accountId: String): CaliumAccountSyncStore {
        val cached = store
        if (cached != null && storeAccountId == accountId) return cached
        val restored = CaliumAccountSyncPersistence.load(storage, accountId)
        val loaded = restored?.toStore(accountId) ?: CaliumAccountSyncStore(accountId)
        lastSyncedAtEpochMs = restored?.lastSyncedAtEpochMs
        store = loaded
        storeAccountId = accountId
        publish(loaded, lastSyncedAtEpochMs, syncing = false, error = null)
        return loaded
    }

    private fun persistLocked(
        accountId: String,
        value: CaliumAccountSyncStore,
        syncedAtEpochMs: Long?,
    ) {
        store = value
        storeAccountId = accountId
        CaliumAccountSyncPersistence.save(storage, accountId, value, syncedAtEpochMs)
    }

    private fun publish(
        value: CaliumAccountSyncStore,
        syncedAtEpochMs: Long?,
        syncing: Boolean,
        error: String?,
    ) {
        val pendingDeletes = value.history.tombstones.count { !it.value.acknowledged } +
            value.favorites.tombstones.count { !it.value.acknowledged } +
            (if (value.history.pendingClearAt != null) 1 else 0) +
            (if (value.favorites.pendingClearAt != null) 1 else 0)
        _state.value = CaliumAccountSyncStatus(
            isSyncing = syncing,
            historyCount = value.history.items.size,
            favoriteCount = value.favorites.items.size,
            pendingUpserts = value.history.pendingUpsertIds.size + value.favorites.pendingUpsertIds.size,
            pendingDeletes = pendingDeletes,
            lastSyncedAtEpochMs = syncedAtEpochMs,
            error = error,
        )
    }

    companion object {
        const val DEFAULT_SYNC_INTERVAL_MS = 45_000L
        private const val LOCAL_CHANGE_DEBOUNCE_MS = 1_200L
        private const val PULL_RETRY_LIMIT = 3
    }
}
