package com.nuvio.app.features.caliumaccount

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.concurrent.Volatile

internal sealed interface CaliumListsState {
    data object SignedOut : CaliumListsState
    data object Loading : CaliumListsState
    data class Loaded(val lists: List<CaliumListSummary>) : CaliumListsState
    data class Error(val message: String) : CaliumListsState
}

/**
 * Liked-list feed. Kept separate from [CaliumListsState] so an owned-list mutation can never
 * clobber the liked rows (and the reverse). [Unavailable] is the explicit "older server" state
 * for a 404/405 on `/api/lists/liked`, not an empty result.
 */
internal sealed interface CaliumLikedListsState {
    data object SignedOut : CaliumLikedListsState
    data object Loading : CaliumLikedListsState
    data object Unavailable : CaliumLikedListsState
    data class Loaded(
        val lists: List<CaliumListSummary>,
        val busyListId: String? = null,
    ) : CaliumLikedListsState
    data class Error(val message: String) : CaliumLikedListsState
}

/**
 * Exact-session identity of the liked feed: account, credential and auth generation.
 *
 * The token is compared but never written into UI state, error messages or [toString], so the
 * liked cache and its 401 handling cannot be paired with a different session.
 */
private data class CaliumLikedSessionKey(
    val accountId: String,
    val token: String,
    val sessionGeneration: Long,
) {
    override fun toString(): String =
        "CaliumLikedSessionKey(accountId=$accountId, sessionGeneration=$sessionGeneration)"
}

/**
 * Account-bound Calium lists cache. The server is the only store: this repository keeps the
 * last "my lists" snapshot for the UI and always asks for the current session token from
 * [CaliumAuthRepository]. No per-profile duplication and no persistence.
 */
internal class CaliumListsRepository(
    private val auth: CaliumAuthRepository,
    private val api: CaliumListsApi,
) {
    private val _state = MutableStateFlow<CaliumListsState>(CaliumListsState.SignedOut)
    val state: StateFlow<CaliumListsState> = _state.asStateFlow()

    private val _likedState = MutableStateFlow<CaliumLikedListsState>(CaliumLikedListsState.SignedOut)
    val likedState: StateFlow<CaliumLikedListsState> = _likedState.asStateFlow()

    private val mutex = Mutex()
    private var accountId: String? = null

    /**
     * Exact session the liked snapshot belongs to. The liked feed no longer rides on the
     * owned-list [accountId]: a token rotation for the same account must invalidate the
     * pairing just like an account switch does.
     */
    @Volatile
    private var likedSessionKey: CaliumLikedSessionKey? = null

    /**
     * Incremented whenever the account context is cleared. A network result may only be written
     * when the generation it started under is still current, so a sign-out/account switch cannot
     * be overwritten by a slow response from the previous account.
     */
    @Volatile
    private var generation = 0L

    /** Loads my lists; keeps the cached snapshot unless [force] or the account changed. */
    suspend fun refresh(force: Boolean = false) = mutex.withLock {
        val requestGeneration = generation
        val user = auth.currentUser()
        val token = auth.currentToken()
        if (user == null || token == null) {
            clearLocked()
            return@withLock
        }
        if (!force && accountId == user.id && _state.value is CaliumListsState.Loaded) {
            return@withLock
        }
        if (_state.value !is CaliumListsState.Loaded) {
            _state.value = CaliumListsState.Loading
        }
        try {
            val lists = api.myLists(token)
            if (generation != requestGeneration ||
                auth.currentToken() == null ||
                auth.currentUser()?.id != user.id
            ) {
                return@withLock
            }
            accountId = user.id
            _state.value = CaliumListsState.Loaded(lists)
        } catch (error: CaliumAccountException.Unauthorized) {
            if (generation != requestGeneration) return@withLock
            auth.onUnauthorized(error.message)
            clearLocked()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            if (generation != requestGeneration) return@withLock
            _state.value = CaliumListsState.Error(
                error.caliumAccountMessage("Calium listeleri yüklenemedi."),
            )
        }
    }

    suspend fun detail(listId: String): Result<CaliumListDetail> = withSession { token ->
        api.detail(token, listId)
    }

    /**
     * Loads the viewer's liked lists. Missing route (404/405) becomes
     * [CaliumLikedListsState.Unavailable]; other failures stay retryable
     * [CaliumLikedListsState.Error].
     */
    suspend fun refreshLiked(force: Boolean = false) = mutex.withLock {
        val requestGeneration = generation
        val snapshot = auth.currentSessionSnapshot()
        val session = snapshot.session
        if (session == null) {
            clearLocked()
            return@withLock
        }
        // Read the account and token from one locked snapshot: pairing `currentUser()` with
        // `currentToken()` across two reads can bind account A's cache to account B's token.
        val key = CaliumLikedSessionKey(
            accountId = session.user.id,
            token = session.token,
            sessionGeneration = snapshot.sessionGeneration,
        )
        if (!force && likedSessionKey == key && _likedState.value is CaliumLikedListsState.Loaded) {
            return@withLock
        }
        if (_likedState.value !is CaliumLikedListsState.Loaded || likedSessionKey != key) {
            // Never show (or let an unlike act on) a Loaded snapshot from another session while
            // its replacement is loading.
            likedSessionKey = null
            _likedState.value = CaliumLikedListsState.Loading
        }
        try {
            val lists = api.likedLists(key.token)
                .filterNot { summary ->
                    session.user.username.isNotBlank() &&
                        summary.ownerUsername == session.user.username
                }
            if (generation != requestGeneration || !isLikedSessionCurrent(key)) {
                return@withLock
            }
            likedSessionKey = key
            _likedState.value = CaliumLikedListsState.Loaded(lists)
        } catch (error: CaliumAccountException.Unauthorized) {
            onLikedUnauthorized(key)
        } catch (error: CaliumAccountException.Http) {
            if (generation != requestGeneration || !isLikedSessionCurrent(key)) return@withLock
            likedSessionKey = key
            _likedState.value = if (error.status == 404 || error.status == 405) {
                CaliumLikedListsState.Unavailable
            } else {
                CaliumLikedListsState.Error(
                    error.caliumAccountMessage("Beğenilen listeler yüklenemedi."),
                )
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            if (generation != requestGeneration || !isLikedSessionCurrent(key)) return@withLock
            likedSessionKey = key
            _likedState.value = CaliumLikedListsState.Error(
                error.caliumAccountMessage("Beğenilen listeler yüklenemedi."),
            )
        }
    }

    /**
     * Removes only the viewer's like and only from the liked feed. The owned-list state is never
     * touched, so an in-flight owned mutation cannot be overwritten by this action (or vice versa).
     */
    suspend fun unlikeLikedList(listId: String): Result<Unit> = mutex.withLock {
        val requestGeneration = generation
        val snapshot = auth.currentSessionSnapshot()
        val session = snapshot.session
        val key = session?.let {
            CaliumLikedSessionKey(
                accountId = it.user.id,
                token = it.token,
                sessionGeneration = snapshot.sessionGeneration,
            )
        } ?: return@withLock Result.failure(
            CaliumAccountException.Unauthorized("Calium oturumu yok."),
        )
        val current = _likedState.value as? CaliumLikedListsState.Loaded
            ?: return@withLock Result.failure(
                CaliumAccountException.InvalidResponse("Beğenilen liste bulunamadı."),
            )
        // The Loaded snapshot must come from the exact session holding the token. Without this,
        // a stale account-A snapshot could be unliked with account B's (or a rotated) token.
        if (likedSessionKey != key || !isLikedSessionCurrent(key)) {
            return@withLock Result.failure(
                CaliumAccountException.Unauthorized("Calium oturumu değişti."),
            )
        }
        if (current.busyListId != null) {
            return@withLock Result.failure(
                CaliumAccountException.InvalidResponse("Başka bir liste işlemi sürüyor."),
            )
        }
        _likedState.value = current.copy(busyListId = listId)
        try {
            val unliked = api.unlike(key.token, listId)
            if (generation != requestGeneration || !isLikedSessionCurrent(key)) {
                return@withLock Result.failure(
                    CaliumAccountException.Unauthorized("Calium oturumu değişti."),
                )
            }
            if (!unliked) {
                throw CaliumAccountException.InvalidResponse("Liste beğenisi kaldırılamadı.")
            }
            val latest = _likedState.value as? CaliumLikedListsState.Loaded
            if (likedSessionKey != key || latest == null) {
                return@withLock Result.failure(
                    CaliumAccountException.Unauthorized("Calium oturumu değişti."),
                )
            }
            _likedState.value = latest.copy(
                lists = latest.lists.filterNot { it.id == listId },
                busyListId = null,
            )
            Result.success(Unit)
        } catch (error: CaliumAccountException.Unauthorized) {
            onLikedUnauthorized(key)
            Result.failure(error)
        } catch (cancellation: CancellationException) {
            clearLikedBusy(key, requestGeneration, listId)
            throw cancellation
        } catch (error: Throwable) {
            clearLikedBusy(key, requestGeneration, listId)
            Result.failure(error)
        }
    }

    suspend fun updateList(
        listId: String,
        name: String,
        description: String?,
        isPublic: Boolean,
    ): Result<CaliumListSummary> {
        val result = withSession { token ->
            api.updateList(token, listId, name, description, isPublic)
        }
        if (result.isSuccess) refresh(force = true)
        return result
    }

    suspend fun createList(
        name: String,
        description: String?,
        isPublic: Boolean,
    ): Result<CaliumListSummary> {
        val result = withSession { token -> api.create(token, name, description, isPublic) }
        if (result.isSuccess) refresh(force = true)
        return result
    }

    suspend fun addItem(
        listId: String,
        animeId: String,
        name: String,
        poster: String?,
    ): Result<Unit> {
        val result = withSession { token -> api.addItem(token, listId, animeId, name, poster) }
        if (result.isSuccess) refresh(force = true)
        return result
    }

    suspend fun removeItem(listId: String, animeId: String): Result<Unit> {
        val result = withSession { token -> api.removeItem(token, listId, animeId) }
        if (result.isSuccess) refresh(force = true)
        return result
    }

    suspend fun deleteList(listId: String): Result<Unit> {
        val result = withSession { token -> api.deleteList(token, listId) }
        if (result.isSuccess) refresh(force = true)
        return result
    }

    /** Resets the cache on sign-out, account switch or expiry. */
    fun clear() = clearLocked()

    private fun clearLocked() {
        generation += 1
        accountId = null
        likedSessionKey = null
        _state.value = CaliumListsState.SignedOut
        _likedState.value = CaliumLikedListsState.SignedOut
    }

    private suspend fun isLikedSessionCurrent(key: CaliumLikedSessionKey): Boolean {
        val snapshot = auth.currentSessionSnapshot()
        val session = snapshot.session ?: return false
        return session.user.id == key.accountId &&
            session.token == key.token &&
            snapshot.sessionGeneration == key.sessionGeneration
    }

    /**
     * A 401 only belongs to the token that dispatched the request. `onTransportUnauthorized`
     * expires the active session solely when that token is still current, so a slow rejection
     * from the previous account (or a rotated token for the same account) cannot sign out its
     * replacement. The liked cache is likewise cleared only when it still belongs to the
     * rejected session; a replacement session's cache is left alone.
     */
    private suspend fun onLikedUnauthorized(key: CaliumLikedSessionKey) {
        auth.onTransportUnauthorized(key.token)
        val snapshot = auth.currentSessionSnapshot()
        val current = snapshot.session
        when {
            current == null -> clearLocked()
            current.user.id == key.accountId && current.token == key.token -> clearLocked()
            likedSessionKey == key -> {
                // The rejected snapshot is the only stale one; drop it without touching a
                // replacement session's owned-list state.
                likedSessionKey = null
                _likedState.value = CaliumLikedListsState.Loading
            }
        }
    }

    private fun clearLikedBusy(
        key: CaliumLikedSessionKey,
        requestGeneration: Long,
        listId: String,
    ) {
        if (generation != requestGeneration || likedSessionKey != key) return
        val current = _likedState.value as? CaliumLikedListsState.Loaded ?: return
        if (current.busyListId != listId) return
        _likedState.value = current.copy(busyListId = null)
    }

    private suspend fun <T> withSession(block: suspend (String) -> T): Result<T> {
        val token = auth.currentToken()
            ?: return Result.failure(CaliumAccountException.Unauthorized("Calium oturumu yok."))
        return try {
            Result.success(block(token))
        } catch (error: CaliumAccountException.Unauthorized) {
            auth.onUnauthorized(error.message)
            clearLocked()
            Result.failure(error)
        } catch (error: Throwable) {
            Result.failure(error)
        }
    }
}
