package com.nuvio.app.features.caliumaccount

import kotlinx.serialization.Serializable

/**
 * Durable storage contract for the Calium account feature.
 *
 * The token has its own secure slot: platform implementations use the Android Keystore
 * (AES/GCM, mirroring `PlatformMdbListAuthPersistence`) and the iOS Keychain. Non-sensitive
 * values (cached profile, per-account sync state) go to ordinary app storage. If the secure
 * slot cannot be used, implementations must not fall back to plain storage for the token.
 */
internal interface CaliumAccountStorage {
    fun loadSecureToken(): String?
    fun saveSecureToken(token: String)
    fun clearSecureToken()

    fun loadValue(key: String): String?
    fun saveValue(key: String, value: String)
    fun removeValue(key: String)
}

internal object CaliumAccountStorageKeys {
    const val LAST_ACCOUNT_ID = "calium.account.last"

    fun user(accountId: String): String = "calium.account.$accountId.user"

    fun sync(accountId: String): String = "calium.account.$accountId.sync"
}

internal object CaliumAccountCache {
    fun loadUser(storage: CaliumAccountStorage, accountId: String): CaliumAccountUser? =
        runCatching {
            storage.loadValue(CaliumAccountStorageKeys.user(accountId))
                ?.let { caliumSyncJson.decodeFromString<CaliumAccountUser>(it) }
        }.getOrNull()

    fun saveUser(storage: CaliumAccountStorage, user: CaliumAccountUser) {
        runCatching {
            storage.saveValue(
                CaliumAccountStorageKeys.user(user.id),
                caliumSyncJson.encodeToString(CaliumAccountUser.serializer(), user),
            )
            storage.saveValue(CaliumAccountStorageKeys.LAST_ACCOUNT_ID, user.id)
        }
    }

    fun clearUser(storage: CaliumAccountStorage, accountId: String) {
        runCatching {
            storage.removeValue(CaliumAccountStorageKeys.user(accountId))
            if (storage.loadValue(CaliumAccountStorageKeys.LAST_ACCOUNT_ID) == accountId) {
                storage.removeValue(CaliumAccountStorageKeys.LAST_ACCOUNT_ID)
            }
        }
    }
}

@Serializable
internal data class CaliumTombstoneSnapshot(
    val deletedAt: Long,
    val acknowledged: Boolean = false,
)

@Serializable
internal data class CaliumHistoryLedgerSnapshot(
    val items: List<CaliumHistoryWire> = emptyList(),
    val pendingUpsertIds: Set<String> = emptySet(),
    val tombstones: Map<String, CaliumTombstoneSnapshot> = emptyMap(),
    val pendingClearAt: Long? = null,
    val generation: Long = 0,
)

@Serializable
internal data class CaliumFavoritesLedgerSnapshot(
    val items: List<CaliumFavoriteWire> = emptyList(),
    val pendingUpsertIds: Set<String> = emptySet(),
    val tombstones: Map<String, CaliumTombstoneSnapshot> = emptyMap(),
    val pendingClearAt: Long? = null,
    val generation: Long = 0,
)

@Serializable
internal data class CaliumStoredSyncState(
    val version: Int = 1,
    val history: CaliumHistoryLedgerSnapshot = CaliumHistoryLedgerSnapshot(),
    val favorites: CaliumFavoritesLedgerSnapshot = CaliumFavoritesLedgerSnapshot(),
    val lastSyncedAtEpochMs: Long? = null,
)

internal fun CaliumHistoryLedgerSnapshot.toLedger(accountId: String): CaliumSyncLedger<CaliumHistoryWire> =
    CaliumSyncLedger(
        accountId = accountId,
        entity = CaliumSyncEntity.History,
        items = items.associateBy(CaliumHistoryWire::animeId),
        pendingUpsertIds = pendingUpsertIds,
        tombstones = tombstones.mapValues { (_, tombstone) ->
            CaliumSyncTombstone(deletedAt = tombstone.deletedAt, acknowledged = tombstone.acknowledged)
        },
        pendingClearAt = pendingClearAt,
        generation = generation,
    )

internal fun CaliumFavoritesLedgerSnapshot.toLedger(accountId: String): CaliumSyncLedger<CaliumFavoriteWire> =
    CaliumSyncLedger(
        accountId = accountId,
        entity = CaliumSyncEntity.Favorites,
        items = items.associateBy(CaliumFavoriteWire::id),
        pendingUpsertIds = pendingUpsertIds,
        tombstones = tombstones.mapValues { (_, tombstone) ->
            CaliumSyncTombstone(deletedAt = tombstone.deletedAt, acknowledged = tombstone.acknowledged)
        },
        pendingClearAt = pendingClearAt,
        generation = generation,
    )

internal fun CaliumStoredSyncState.toStore(accountId: String): CaliumAccountSyncStore =
    CaliumAccountSyncStore(
        accountId = accountId,
        history = history.toLedger(accountId),
        favorites = favorites.toLedger(accountId),
    )

internal fun CaliumAccountSyncStore.toStoredSyncState(lastSyncedAtEpochMs: Long?): CaliumStoredSyncState =
    CaliumStoredSyncState(
        history = CaliumHistoryLedgerSnapshot(
            items = history.items.values.toList(),
            pendingUpsertIds = history.pendingUpsertIds,
            tombstones = history.tombstones.mapValues { (_, tombstone) ->
                CaliumTombstoneSnapshot(tombstone.deletedAt, tombstone.acknowledged)
            },
            pendingClearAt = history.pendingClearAt,
            generation = history.generation,
        ),
        favorites = CaliumFavoritesLedgerSnapshot(
            items = favorites.items.values.toList(),
            pendingUpsertIds = favorites.pendingUpsertIds,
            tombstones = favorites.tombstones.mapValues { (_, tombstone) ->
                CaliumTombstoneSnapshot(tombstone.deletedAt, tombstone.acknowledged)
            },
            pendingClearAt = favorites.pendingClearAt,
            generation = favorites.generation,
        ),
        lastSyncedAtEpochMs = lastSyncedAtEpochMs,
    )

internal object CaliumAccountSyncPersistence {
    fun load(storage: CaliumAccountStorage, accountId: String): CaliumStoredSyncState? =
        runCatching {
            storage.loadValue(CaliumAccountStorageKeys.sync(accountId))
                ?.let { caliumSyncJson.decodeFromString<CaliumStoredSyncState>(it) }
        }.getOrNull()

    fun save(
        storage: CaliumAccountStorage,
        accountId: String,
        store: CaliumAccountSyncStore,
        lastSyncedAtEpochMs: Long?,
    ) {
        runCatching {
            storage.saveValue(
                CaliumAccountStorageKeys.sync(accountId),
                caliumSyncJson.encodeToString(
                    CaliumStoredSyncState.serializer(),
                    store.toStoredSyncState(lastSyncedAtEpochMs),
                ),
            )
        }
    }

    fun clear(storage: CaliumAccountStorage, accountId: String) {
        runCatching { storage.removeValue(CaliumAccountStorageKeys.sync(accountId)) }
    }
}
