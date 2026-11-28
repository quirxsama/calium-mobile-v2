package com.nuvio.app.features.caliumaccount

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal sealed interface CaliumListsState {
    data object SignedOut : CaliumListsState
    data object Loading : CaliumListsState
    data class Loaded(val lists: List<CaliumListSummary>) : CaliumListsState
    data class Error(val message: String) : CaliumListsState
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

    private val mutex = Mutex()
    private var accountId: String? = null

    /** Loads my lists; keeps the cached snapshot unless [force] or the account changed. */
    suspend fun refresh(force: Boolean = false) = mutex.withLock {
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
            accountId = user.id
            _state.value = CaliumListsState.Loaded(lists)
        } catch (error: CaliumAccountException.Unauthorized) {
            auth.onUnauthorized(error.message)
            clearLocked()
        } catch (error: Throwable) {
            _state.value = CaliumListsState.Error(
                error.caliumAccountMessage("Calium listeleri yüklenemedi."),
            )
        }
    }

    suspend fun detail(listId: String): Result<CaliumListDetail> = withSession { token ->
        api.detail(token, listId)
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
        accountId = null
        _state.value = CaliumListsState.SignedOut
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
