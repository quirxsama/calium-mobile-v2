package com.nuvio.app.features.caliumtracking

import kotlinx.atomicfu.atomic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Typed AniList / MyAnimeList connection + entry service for the Calium account.
 *
 * One instance is expected per installed Calium runtime. [sessionChanged] must be called when
 * the Calium account signs out or switches; in-flight reads carry a revision and their results
 * are dropped after the reset, so a previous account's entries can never land in the new state.
 *
 * No token, verifier or OAuth transaction secret is stored in [state].
 */
internal data class CaliumTrackingState(
    val loading: Boolean = false,
    val syncing: Boolean = false,
    val loaded: Boolean = false,
    val connections: List<CaliumTrackingConnection> = emptyList(),
    val entries: List<CaliumTrackingEntry> = emptyList(),
    val conflicts: List<CaliumTrackingConflict> = emptyList(),
    val busyEntryIds: Set<String> = emptySet(),
    val lastFailure: CaliumTrackingFailure? = null,
) {
    fun connection(provider: CaliumTrackingProvider): CaliumTrackingConnection? =
        connections.firstOrNull { it.provider == provider }

    fun isConnected(provider: CaliumTrackingProvider): Boolean =
        connection(provider)?.isUsable == true

    fun entryById(entryId: String): CaliumTrackingEntry? =
        entries.firstOrNull { it.id == entryId && !it.deleted }

    fun entryFor(sourceId: String?, title: String): CaliumTrackingEntry? {
        if (!sourceId.isNullOrBlank()) {
            entries.firstOrNull { it.sourceId == sourceId && !it.deleted }?.let { return it }
        }
        val normalized = title.trim().lowercase()
        if (normalized.isEmpty()) return null
        return entries.firstOrNull { !it.deleted && it.title.trim().lowercase() == normalized }
    }

    fun conflictsFor(entryId: String): List<CaliumTrackingConflict> =
        conflicts.filter { it.entryId == entryId }

    fun entriesWithStatus(status: CaliumTrackingStatus): List<CaliumTrackingEntry> =
        entries.filter { !it.deleted && it.value.status == status }
}

internal class CaliumTrackingRepository(
    private val api: CaliumTrackingApi,
    private val oauth: CaliumOAuthFlow,
    private val sessionSource: CaliumTrackingSessionSource = CaliumTrackingSessionSource { null },
) {
    constructor(
        transport: CaliumTrackingTransport,
        pollPolicy: CaliumOAuthPollPolicy = CaliumOAuthPollPolicy(),
        delayForPoll: suspend (Long) -> Unit = { delay(it) },
        pkce: () -> CaliumPkceMaterial = ::generateCaliumPkceMaterial,
        sessionSource: CaliumTrackingSessionSource = CaliumTrackingSessionSource { null },
    ) : this(
        api = CaliumTrackingApi(transport, sessionSource),
        oauth = CaliumOAuthFlow(
            api = CaliumOAuthApi(transport),
            pollPolicy = pollPolicy,
            delayForPoll = delayForPoll,
            pkce = pkce,
        ),
        sessionSource = sessionSource,
    )

    private val _state = MutableStateFlow(CaliumTrackingState())
    val state: StateFlow<CaliumTrackingState> = _state.asStateFlow()

    private val revision = atomic(0L)
    private val mutationMutex = Mutex()

    /** Invalidates in-flight reads and clears account-scoped state on sign-out/switch. */
    fun sessionChanged() {
        revision.incrementAndGet()
        _state.value = CaliumTrackingState()
    }

    fun clearFailure() {
        _state.update { it.copy(lastFailure = null) }
    }

    /** Fence captured by the player before its catalog lookup; never persisted. */
    fun currentSessionFence(): CaliumTrackingSessionFence? = sessionSource.current()

    suspend fun refresh(): CaliumTrackingResult<Unit> {
        val ticket = revision.incrementAndGet()
        val fence = sessionSource.current()
        _state.update { it.copy(loading = true) }
        return try {
            val snapshot = api.snapshot(fence)
            if (revision.value != ticket) {
                CaliumTrackingResult.Success(Unit)
            } else if (fence != null && sessionSource.current() != fence) {
                _state.update {
                    it.copy(loading = false, lastFailure = staleSession().toFailure())
                }
                staleSession().asFailure()
            } else {
                _state.update {
                    it.copy(
                        loading = false,
                        loaded = true,
                        connections = snapshot.connections,
                        entries = snapshot.entries,
                        conflicts = snapshot.conflicts,
                        lastFailure = null,
                    )
                }
                CaliumTrackingResult.Success(Unit)
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: CaliumTrackingException) {
            if (revision.value == ticket) {
                _state.update { it.copy(loading = false, lastFailure = error.toFailure()) }
            }
            error.asFailure()
        } catch (error: Throwable) {
            val failure = CaliumTrackingException(
                code = CaliumTrackingErrorCode.NETWORK,
                message = error.message?.takeIf { it.isNotBlank() }
                    ?: "Calium tracking request failed.",
                cause = error,
            )
            if (revision.value == ticket) {
                _state.update { it.copy(loading = false, lastFailure = failure.toFailure()) }
            }
            failure.asFailure()
        }
    }

    /**
     * Signed-out provider configuration. This does not mutate the tracking state and is safe
     * before a Calium session exists; `GET /api/integrations` exposes `configured` publicly.
     */
    suspend fun providerConnections(): CaliumTrackingResult<List<CaliumTrackingConnection>> =
        try {
            CaliumTrackingResult.Success(api.connections())
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: CaliumTrackingException) {
            CaliumTrackingResult.Failure(error)
        } catch (error: Throwable) {
            CaliumTrackingResult.Failure(
                CaliumTrackingException(
                    code = CaliumTrackingErrorCode.NETWORK,
                    message = error.message?.takeIf { it.isNotBlank() }
                        ?: "Calium tracking request failed.",
                    cause = error,
                ),
            )
        }

    /**
     * Existing-account provider login. The account lane persists the returned session; this
     * repository only owns the OAuth transaction.
     */
    suspend fun signIn(
        provider: CaliumTrackingProvider,
        openAuthorizationUrl: suspend (String) -> Boolean,
    ): CaliumTrackingResult<CaliumOAuthSession> =
        when (val result = oauth.login(provider, openAuthorizationUrl)) {
            is CaliumTrackingResult.Success -> result
            is CaliumTrackingResult.Failure -> recordFailure(result.error)
        }

    /**
     * Full mobile link flow: start (PKCE S256, `platform=mobile`), open the authorization URL,
     * poll the verifier-bound exchange, then refresh and request a sync.
     */
    suspend fun link(
        provider: CaliumTrackingProvider,
        openAuthorizationUrl: suspend (String) -> Boolean,
    ): CaliumTrackingResult<Unit> {
        val fence = sessionSource.current()
        return when (
            val linked = oauth.link(
                provider = provider,
                fence = fence,
                openAuthorizationUrl = openAuthorizationUrl,
            )
        ) {
            is CaliumTrackingResult.Failure -> recordFailure(linked.error)
            is CaliumTrackingResult.Success -> {
                if (fence != null && sessionSource.current() != fence) {
                    return recordFailure(staleSession())
                }
                refresh()
                requestSync()
                CaliumTrackingResult.Success(Unit)
            }
        }
    }

    suspend fun requestSync(): CaliumTrackingResult<Unit> {
        val fence = sessionSource.current()
        _state.update { it.copy(syncing = true) }
        return try {
            api.requestSync(fence)
            if (fence != null && sessionSource.current() != fence) {
                return recordFailure(staleSession())
            }
            refresh()
            CaliumTrackingResult.Success(Unit)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: CaliumTrackingException) {
            recordFailure(error)
        } catch (error: Throwable) {
            recordFailure(
                CaliumTrackingException(
                    code = CaliumTrackingErrorCode.NETWORK,
                    message = error.message?.takeIf { it.isNotBlank() }
                        ?: "Calium sync could not be started.",
                    cause = error,
                ),
            )
        } finally {
            _state.update { it.copy(syncing = false) }
        }
    }

    /** Disconnect with the Calium account password. Passwordless accounts get ReauthRequired. */
    suspend fun disconnect(
        provider: CaliumTrackingProvider,
        password: String? = null,
    ): CaliumTrackingResult<Unit> = mutate(fence = sessionSource.current()) { fence ->
        api.disconnect(provider = provider, password = password, fence = fence)
        if (!fenceMatches(fence)) return@mutate staleSession().asFailure()
        refresh()
        CaliumTrackingResult.Success(Unit)
    }

    /**
     * Passwordless disconnect: completes a `reauth` OAuth transaction, then uses its
     * single-use proof for `DELETE /api/integrations/{provider}`.
     */
    suspend fun reauthenticateAndDisconnect(
        provider: CaliumTrackingProvider,
        openAuthorizationUrl: suspend (String) -> Boolean,
    ): CaliumTrackingResult<Unit> {
        val fence = sessionSource.current()
        val proof = when (
            val reauth = oauth.reauthenticate(
                provider = provider,
                fence = fence,
                openAuthorizationUrl = openAuthorizationUrl,
            )
        ) {
            is CaliumTrackingResult.Failure -> return recordFailure(reauth.error)
            is CaliumTrackingResult.Success -> reauth.value
        }
        return mutate(fence = fence) { operationFence ->
            api.disconnect(
                provider = provider,
                reauthToken = proof.reauthToken,
                fence = operationFence,
            )
            if (!fenceMatches(operationFence)) return@mutate staleSession().asFailure()
            refresh()
            CaliumTrackingResult.Success(Unit)
        }
    }

    suspend fun addEntry(create: CaliumTrackingEntryCreate): CaliumTrackingResult<CaliumTrackingEntry> =
        mutate(fence = sessionSource.current()) { fence ->
            val entry = api.saveEntry(create, fence)
            if (!fenceMatches(fence)) return@mutate staleSession().asFailure()
            mergeEntry(entry)
            CaliumTrackingResult.Success(entry)
        }

    suspend fun setStatus(
        entryId: String,
        status: CaliumTrackingStatus,
    ): CaliumTrackingResult<CaliumTrackingEntry> = updateValue(
        entryId = entryId,
        patch = CaliumTrackingValuePatch(status = status),
    )

    suspend fun setScore(
        entryId: String,
        score: Int,
    ): CaliumTrackingResult<CaliumTrackingEntry> = updateValue(
        entryId = entryId,
        patch = CaliumTrackingValuePatch(score = score),
    )

    suspend fun setProgress(
        entryId: String,
        completedEpisodes: Int,
    ): CaliumTrackingResult<CaliumTrackingEntry> {
        if (completedEpisodes !in 0..100_000) {
            return invalid("completedEpisodes must be between 0 and 100000")
        }
        return mutate(entryId, fence = sessionSource.current()) { fence ->
            val entry = _state.value.entryById(entryId)
                ?: return@mutate notFound(entryId)
            val updated = api.updateProgress(
                entryId = entry.id,
                version = entry.version,
                completedEpisodes = completedEpisodes,
                fence = fence,
            )
            if (!fenceMatches(fence)) return@mutate staleSession().asFailure()
            mergeEntry(updated)
            CaliumTrackingResult.Success(updated)
        }
    }

    suspend fun updateValue(
        entryId: String,
        patch: CaliumTrackingValuePatch,
    ): CaliumTrackingResult<CaliumTrackingEntry> {
        if (patch.isEmpty()) return invalid("entry update is empty")
        return mutate(entryId, fence = sessionSource.current()) { fence ->
            val entry = _state.value.entryById(entryId)
                ?: return@mutate notFound(entryId)
            val updated = api.saveEntry(
                CaliumTrackingEntryUpdate(
                    id = entry.id,
                    version = entry.version,
                    value = patch,
                ),
                fence,
            )
            if (!fenceMatches(fence)) return@mutate staleSession().asFailure()
            mergeEntry(updated)
            CaliumTrackingResult.Success(updated)
        }
    }

    /**
     * Library/player callback: writes a completed-episode count. Uses the existing sourceId row
     * with its version, or creates the row (`watching` / `completed`) when it is absent.
     */
    suspend fun reportProgress(
        sourceId: String,
        title: String,
        completedEpisodes: Int,
        totalEpisodes: Int? = null,
        fence: CaliumTrackingSessionFence? = null,
    ): CaliumTrackingResult<CaliumTrackingEntry> {
        if (sourceId.isBlank()) return invalid("sourceId must not be blank")
        if (title.isBlank()) return invalid("title must not be blank")
        if (completedEpisodes !in 0..100_000) {
            return invalid("completedEpisodes must be between 0 and 100000")
        }
        if (totalEpisodes != null && totalEpisodes !in 1..100_000) {
            return invalid("totalEpisodes must be between 1 and 100000")
        }
        val operationFence = fence ?: sessionSource.current()
        if (!_state.value.loaded) {
            when (val snapshot = refresh()) {
                is CaliumTrackingResult.Failure -> return snapshot
                is CaliumTrackingResult.Success -> Unit
            }
        }
        if (!fenceMatches(operationFence)) return staleSession().asFailure()
        return mutate(sourceId, fence = operationFence) { activeFence ->
            val matches = _state.value.entries.filter { it.sourceId == sourceId && !it.deleted }
            if (matches.size > 1) {
                return@mutate CaliumTrackingResult.Failure(
                    CaliumTrackingException(
                        code = CaliumTrackingErrorCode.CONFLICT,
                        message = "Ambiguous source mapping",
                    ),
                )
            }
            val existing = matches.singleOrNull()
            if (existing != null) {
                val updated = api.updateProgress(
                    entryId = existing.id,
                    version = existing.version,
                    completedEpisodes = completedEpisodes,
                    fence = activeFence,
                )
                if (!fenceMatches(activeFence)) return@mutate staleSession().asFailure()
                mergeEntry(updated)
                CaliumTrackingResult.Success(updated)
            } else {
                val status = if (totalEpisodes != null && completedEpisodes >= totalEpisodes) {
                    CaliumTrackingStatus.COMPLETED
                } else {
                    CaliumTrackingStatus.WATCHING
                }
                val created = api.saveEntry(
                    CaliumTrackingEntryCreate(
                        title = title,
                        sourceId = sourceId,
                        totalEpisodes = totalEpisodes,
                        value = CaliumTrackingValuePatch(
                            status = status,
                            progress = completedEpisodes,
                        ),
                    ),
                    activeFence,
                )
                if (!fenceMatches(activeFence)) return@mutate staleSession().asFailure()
                mergeEntry(created)
                CaliumTrackingResult.Success(created)
            }
        }
    }

    suspend fun removeEntry(entryId: String): CaliumTrackingResult<Unit> =
        mutate(entryId, fence = sessionSource.current()) { fence ->
            val entry = _state.value.entryById(entryId)
                ?: return@mutate notFound(entryId)
            api.deleteEntry(entryId = entry.id, version = entry.version, fence = fence)
            if (!fenceMatches(fence)) return@mutate staleSession().asFailure()
            _state.update { current ->
                current.copy(
                    entries = current.entries.filterNot { it.id == entry.id },
                    conflicts = current.conflicts.filterNot { it.entryId == entry.id },
                )
            }
            CaliumTrackingResult.Success(Unit)
        }

    suspend fun resolveConflict(
        entryId: String,
        provider: CaliumTrackingProvider,
        choice: CaliumTrackingChoice,
        confirmDeletion: Boolean = false,
    ): CaliumTrackingResult<Unit> {
        val conflict = _state.value.conflicts.firstOrNull {
            it.entryId == entryId && it.provider == provider
        } ?: return notFound(entryId)
        if (choice == CaliumTrackingChoice.REMOTE && conflict.remote == null && !confirmDeletion) {
            return CaliumTrackingResult.Failure(
                CaliumTrackingException(CaliumTrackingErrorCode.DELETION_CONFIRMATION_REQUIRED),
            )
        }
        return mutate(entryId, fence = sessionSource.current()) { fence ->
            val entry = _state.value.entryById(entryId)
                ?: return@mutate notFound(entryId)
            api.resolveConflict(
                entryId = entry.id,
                provider = provider,
                conflictVersion = conflict.version,
                entryVersion = entry.version,
                choice = choice,
                confirmDeletion = confirmDeletion,
                fence = fence,
            )
            if (!fenceMatches(fence)) return@mutate staleSession().asFailure()
            refresh()
            CaliumTrackingResult.Success(Unit)
        }
    }

    private suspend fun <T> mutate(
        busyKey: String? = null,
        fence: CaliumTrackingSessionFence? = null,
        block: suspend (CaliumTrackingSessionFence?) -> CaliumTrackingResult<T>,
    ): CaliumTrackingResult<T> = mutationMutex.withLock {
        if (!fenceMatches(fence)) return@withLock recordFailure(staleSession())
        if (busyKey != null) {
            _state.update { it.copy(busyEntryIds = it.busyEntryIds + busyKey) }
        }
        try {
            when (val result = block(fence)) {
                is CaliumTrackingResult.Success -> {
                    if (!fenceMatches(fence)) {
                        recordFailure(staleSession())
                    } else {
                        _state.update { it.copy(lastFailure = null) }
                        result
                    }
                }
                is CaliumTrackingResult.Failure -> {
                    if (result.error.code == CaliumTrackingErrorCode.VERSION_CONFLICT) {
                        refresh()
                    }
                    recordFailure(result.error)
                }
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: CaliumTrackingException) {
            if (error.code == CaliumTrackingErrorCode.VERSION_CONFLICT) {
                refresh()
            }
            recordFailure(error)
        } catch (error: Throwable) {
            recordFailure(
                CaliumTrackingException(
                    code = CaliumTrackingErrorCode.NETWORK,
                    message = error.message?.takeIf { it.isNotBlank() }
                        ?: "Calium tracking request failed.",
                    cause = error,
                ),
            )
        } finally {
            if (busyKey != null) {
                _state.update { it.copy(busyEntryIds = it.busyEntryIds - busyKey) }
            }
        }
    }

    private fun fenceMatches(fence: CaliumTrackingSessionFence?): Boolean =
        fence == null || sessionSource.current() == fence

    private fun staleSession(): CaliumTrackingException = CaliumTrackingException(
        code = CaliumTrackingErrorCode.CANCELLED,
        message = "Calium session changed during the tracking request.",
    )

    private fun mergeEntry(entry: CaliumTrackingEntry) {
        _state.update { current ->
            val entries = current.entries.filterNot { it.id == entry.id } + entry
            current.copy(entries = entries)
        }
    }

    private fun recordFailure(error: CaliumTrackingException): CaliumTrackingResult.Failure {
        _state.update { it.copy(lastFailure = error.toFailure()) }
        return error.asFailure()
    }

    private fun invalid(message: String): CaliumTrackingResult.Failure =
        recordFailure(invalidTrackingRequest(message))

    private fun notFound(entryId: String): CaliumTrackingResult.Failure =
        recordFailure(
            CaliumTrackingException(
                code = CaliumTrackingErrorCode.NOT_FOUND,
                message = "Tracking entry $entryId is not loaded.",
            ),
        )
}
