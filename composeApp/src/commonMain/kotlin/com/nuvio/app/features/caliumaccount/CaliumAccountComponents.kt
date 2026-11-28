package com.nuvio.app.features.caliumaccount

import com.nuvio.app.features.caliumnotifications.CaliumNotificationsRepository
import com.nuvio.app.features.caliumnotifications.createCaliumNotificationsRepository
import kotlinx.coroutines.CoroutineScope

internal class CaliumAccountComponents(
    val auth: CaliumAuthRepository,
    val sync: CaliumAccountSyncCoordinator,
    val notifications: CaliumNotificationsRepository,
    val lists: CaliumListsRepository,
    val avatars: CaliumAvatarRepository,
    val storage: CaliumAccountStorage,
    val scope: CoroutineScope,
    val historyEpisodeIds: CaliumHistoryEpisodeIds,
)

internal fun createCaliumAccountComponents(
    executor: CaliumRequestExecutor,
    storage: CaliumAccountStorage,
    scope: CoroutineScope,
    nowEpochMs: () -> Long,
    patchExecutor: CaliumPatchExecutor = CaliumRuntimePatchExecutor,
    historyEpisodeIds: CaliumHistoryEpisodeIds = CaliumContentHistoryEpisodeIds(),
): CaliumAccountComponents {
    val auth = CaliumAuthRepository(
        api = CaliumAuthApi(executor = executor, patchExecutor = patchExecutor),
        storage = storage,
    )
    val sync = CaliumAccountSyncCoordinator(
        auth = auth,
        api = CaliumSyncApi(executor),
        storage = storage,
        scope = scope,
        nowEpochMs = nowEpochMs,
        normalizeHistoryRow = CaliumHistoryRowNormalizer { row ->
            caliumRawEpisodeHistoryRow(row, historyEpisodeIds)
        },
    )
    val notifications = createCaliumNotificationsRepository(
        executor = executor,
        auth = auth,
        storage = storage,
        scope = scope,
        favorites = { accountId ->
            sync.favoriteSnapshot(accountId).map(CaliumFavoriteWire::id)
        },
        nowEpochMs = nowEpochMs,
    )
    sync.onSyncCompleted = notifications::onSyncCompleted
    return CaliumAccountComponents(
        auth = auth,
        sync = sync,
        notifications = notifications,
        lists = CaliumListsRepository(
            auth = auth,
            api = CaliumListsApi(executor = executor, patchExecutor = patchExecutor),
        ),
        avatars = CaliumAvatarRepository(
            api = CaliumAvatarPresetsApi(executor = executor),
        ),
        storage = storage,
        scope = scope,
        historyEpisodeIds = historyEpisodeIds,
    )
}
