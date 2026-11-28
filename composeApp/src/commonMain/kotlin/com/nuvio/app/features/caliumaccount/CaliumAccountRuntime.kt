package com.nuvio.app.features.caliumaccount

import com.nuvio.app.features.caliumtracking.CaliumTrackingRuntimeHolder
import com.nuvio.app.features.library.LibraryRepository
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Composition root for the Calium account feature.
 *
 * Gate 0 installs it from `CaliumAndroidBootstrap` / `CaliumIosBootstrap` through
 * `CaliumAppSetup`, so this lane never builds a second HTTP client. Installing:
 * - restores the stored session and starts the single periodic sync loop,
 * - attaches the Calium library/progress sync adapters as the defaults (the hosted adapters
 *   are restored on uninstall),
 * - publishes the session gate for the shell,
 * - switches the library/watch-progress/watched storage scope when the account changes and
 *   reloads those repositories from the new scope.
 */
internal object CaliumAccountRuntime {
    private var installed: CaliumAccountComponents? = null
    private var bootstrapJob: Job? = null

    val components: CaliumAccountComponents? get() = installed

    fun isInstalled(): Boolean = installed != null

    fun install(components: CaliumAccountComponents) {
        uninstall()
        installed = components
        LibraryRepository.attachCaliumSync(CaliumLibrarySyncAdapter(components.sync))
        val historySink = object : CaliumHistorySyncSink {
            override suspend fun historySnapshot(): List<CaliumHistoryWire> =
                components.sync.historySnapshot()

            override suspend fun upsertHistory(entry: CaliumHistoryWire) =
                components.sync.upsertHistory(entry)

            override suspend fun deleteHistory(animeId: String) =
                components.sync.deleteHistory(animeId)

            override fun activeAccountId(): String? = components.auth.currentUser()?.id
        }
        WatchProgressRepository.attachCaliumSync(
            CaliumProgressSyncAdapter(
                sink = historySink,
                episodeIds = components.historyEpisodeIds,
            ),
        )
        CaliumAccountShell.installSessionGate()
        bootstrapJob = components.scope.launch {
            val state = components.auth.initialize()
            val identityChanged = CaliumLocalDataScope.updateFrom(state)
            components.sync.start()
            if (identityChanged) {
                reloadLocalRepositories()
            }
            launch {
                components.auth.state.collect { authState ->
                    if (CaliumLocalDataScope.updateFrom(authState)) {
                        components.lists.clear()
                        reloadLocalRepositories()
                        CaliumTrackingRuntimeHolder.current?.sessionChanged()
                    }
                    if (authState.status != CaliumSessionStatus.SignedIn) {
                        components.lists.clear()
                    }
                }
            }
            launch {
                components.sync.state
                    .map { it.lastSyncedAtEpochMs }
                    .distinctUntilChanged()
                    .collect { syncedAt ->
                        if (syncedAt != null) refreshRepositoriesFromMirror()
                    }
            }
        }
    }

    fun uninstall() {
        bootstrapJob?.cancel()
        bootstrapJob = null
        installed?.sync?.stop()
        installed?.notifications?.stop()
        installed?.lists?.clear()
        installed = null
        LibraryRepository.detachCaliumSync()
        WatchProgressRepository.detachCaliumSync()
        CaliumTrackingRuntimeHolder.uninstall()
        CaliumLocalDataScope.reset()
    }

    fun requireComponents(): CaliumAccountComponents =
        installed ?: error("Calium account transport is not installed")

    /** Restores the session and starts regular sync; idempotent. */
    suspend fun initialize(): CaliumAccountState? {
        val components = installed ?: return null
        val state = components.auth.initialize()
        components.sync.start()
        return state
    }

    /**
     * Deletes the Calium account with its password, then clears the captured account storage
     * scope and local repository state. The auth state flip reloads the guest scope.
     */
    suspend fun deleteAccount(password: String): Result<Unit> {
        val components = installed
            ?: return Result.failure(CaliumAccountException.Unauthorized("Calium transport is not installed."))
        val scopePrefix = CaliumLocalDataScope.prefix()
        val result = components.auth.deleteAccount(password)
        if (result.isSuccess) {
            LibraryRepository.clearStoredPayloads(scopePrefix)
            WatchProgressRepository.clearStoredPayloads(scopePrefix)
            WatchedRepository.clearStoredPayloads(scopePrefix)
            LibraryRepository.clearLocalState()
            WatchProgressRepository.clearLocalState()
            WatchedRepository.clearLocalState()
        }
        return result
    }

    private fun reloadLocalRepositories() {
        LibraryRepository.onLocalIdentityChanged()
        WatchProgressRepository.onLocalIdentityChanged()
        WatchedRepository.onLocalIdentityChanged()
    }

    private suspend fun refreshRepositoriesFromMirror() {
        val profileId = ProfileRepository.activeProfileId
        runCatching { LibraryRepository.pullFromServer(profileId) }
        runCatching { WatchProgressRepository.pullFromServer(profileId) }
    }
}
