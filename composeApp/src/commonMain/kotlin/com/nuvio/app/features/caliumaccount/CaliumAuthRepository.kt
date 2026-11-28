package com.nuvio.app.features.caliumaccount

import com.nuvio.app.features.caliumtracking.CaliumOAuthSession
import kotlinx.atomicfu.atomic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Calium account session owner: login, register, `/me`, logout and session restore.
 *
 * Offline behaviour: a cached account is restored immediately as `SignedIn(offline = true)`
 * and validated against `/me` when reachable. A rejected token (401) moves to
 * [CaliumSessionStatus.Expired] while keeping the cached account context and the local
 * library/history data; only an explicit [signOut] removes them. Nothing here calls the
 * hosted Nuvio/Supabase auth path.
 *
 * The shared CALIUM transport reports 401 through `CaliumSessionProvider.onUnauthorized`,
 * including while login/restore/logout are in flight, so:
 * - no state lock is held across a network call (the callback never waits on the request),
 * - [onUnauthorized] is ignored while this repository itself is calling `/api/auth/…`.
 */
internal data class CaliumAuthSessionSnapshot(
    val session: CaliumAccountSession?,
    val sessionGeneration: Long,
    val credentialGeneration: Long,
)

internal class CaliumAuthRepository(
    private val api: CaliumAuthApi,
    private val storage: CaliumAccountStorage,
) {
    private data class RestoreStart(
        val token: String?,
        val cachedUser: CaliumAccountUser?,
    )

    private val _state = MutableStateFlow(CaliumAccountState(status = CaliumSessionStatus.Loading))
    val state: StateFlow<CaliumAccountState> = _state.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val stateMutex = Mutex()
    private val authRequestMutex = Mutex()
    private val authRequestInFlight = atomic(false)
    private val credentialGeneration = atomic(0L)

    private var session: CaliumAccountSession? = null
    private var sessionGeneration = 0L
    private var cachedUser: CaliumAccountUser? = null
    private var initialized = false
    private var acceptedOAuthAttempt: Long? = null

    fun currentSession(): CaliumAccountSession? = session

    /**
     * Consistent session/generation snapshot read under [stateMutex].
     *
     * Notification/download side effects that outlive a suspension must capture this instead of
     * [currentSession], which is an unsynchronized field read and can observe a session that
     * another coroutine is replacing. [sessionGeneration] is the credential generation the session
     * was established under; [credentialGeneration] is the live intent generation (diagnostic).
     */
    suspend fun currentSessionSnapshot(): CaliumAuthSessionSnapshot =
        stateMutex.withLock {
            CaliumAuthSessionSnapshot(
                session = session,
                sessionGeneration = sessionGeneration,
                credentialGeneration = credentialGeneration.value,
            )
        }

    /**
     * True while a login, register, logout, delete or `/me` refresh is in flight. Notification
     * polling treats this as "no usable session": logout increments the generation before its
     * remote call, and a switch must not let the old poll run while credentials are changing.
     */
    fun isAuthRequestInFlight(): Boolean = authRequestInFlight.value

    fun currentToken(): String? = session?.token

    fun currentUser(): CaliumAccountUser? = session?.user ?: cachedUser

    suspend fun initialize(): CaliumAccountState {
        val start = stateMutex.withLock {
            if (initialized) return state.value
            initialized = true
            val accountId = runCatching {
                storage.loadValue(CaliumAccountStorageKeys.LAST_ACCOUNT_ID)
            }.getOrNull()
            cachedUser = accountId?.let { CaliumAccountCache.loadUser(storage, it) }
            val token = runCatching { storage.loadSecureToken() }.getOrNull()
            if (token.isNullOrBlank()) {
                session = null
                sessionGeneration = 0L
                _state.value = CaliumAccountState(status = CaliumSessionStatus.SignedOut)
            } else if (cachedUser != null) {
                session = CaliumAccountSession(token = token, user = cachedUser!!)
                sessionGeneration = credentialGeneration.value
                _state.value = CaliumAccountState(
                    status = CaliumSessionStatus.SignedIn,
                    user = cachedUser,
                    offline = true,
                )
            }
            RestoreStart(token, cachedUser)
        }

        val token = start.token ?: return _state.value
        val validation = runAuthRequest { api.me(token) }
        return stateMutex.withLock {
            validation.fold(
                onSuccess = { user ->
                    persistLocked(CaliumAccountSession(token = token, user = user))
                    _state.value
                },
                onFailure = { error ->
                    when (error) {
                        is CaliumAccountException.Unauthorized -> expireLocked(error.message)
                        else -> if (start.cachedUser != null) {
                            markOfflineLocked(error.caliumAccountMessage("Çevrimdışı hesap bağlamı kullanılıyor."))
                        } else {
                            session = null
                            _state.value = CaliumAccountState(
                                status = CaliumSessionStatus.SignedOut,
                                message = error.caliumAccountMessage("Calium hesabı doğrulanamadı."),
                            )
                        }
                    }
                    _state.value
                },
            )
        }
    }

    fun beginOAuthAttempt(): Long = credentialGeneration.incrementAndGet()

    suspend fun signIn(email: String, password: String): Result<Unit> {
        val originGeneration = credentialGeneration.incrementAndGet()
        _error.value = null
        val result = runAuthRequest { api.login(email, password) }
        return stateMutex.withLock {
            if (credentialGeneration.value != originGeneration) {
                _error.value = "Calium oturumu bu sırada değişti."
                return@withLock Result.failure(
                    CaliumAccountException.StaleAuth(
                        "Password login was superseded by another credential intent.",
                    ),
                )
            }
            result.fold(
                onSuccess = { newSession ->
                    persistLocked(newSession)
                    acceptedOAuthAttempt = null
                    Result.success(Unit)
                },
                onFailure = { error ->
                    _error.value = error.caliumAccountMessage("Calium girişi başarısız.")
                    Result.failure(error)
                },
            )
        }
    }

    suspend fun register(email: String, username: String, password: String): Result<Unit> {
        val originGeneration = credentialGeneration.incrementAndGet()
        _error.value = null
        val result = runAuthRequest { api.register(email, username, password) }
        return stateMutex.withLock {
            if (credentialGeneration.value != originGeneration) {
                _error.value = "Calium oturumu bu sırada değişti."
                return@withLock Result.failure(
                    CaliumAccountException.StaleAuth(
                        "Registration was superseded by another credential intent.",
                    ),
                )
            }
            result.fold(
                onSuccess = { newSession ->
                    persistLocked(newSession)
                    acceptedOAuthAttempt = null
                    Result.success(Unit)
                },
                onFailure = { error ->
                    _error.value = error.caliumAccountMessage("Calium kaydı başarısız.")
                    Result.failure(error)
                },
            )
        }
    }

    /**
     * Accepts an OAuth session from the tracking lane and persists it through the same secure
     * token/cached-user path as password login. The exchange user omits `isPrivate`, so callers
     * should follow with [refreshCurrentUser] when online.
     */
    suspend fun acceptOAuthSession(
        session: CaliumOAuthSession,
        attemptGeneration: Long,
    ): Result<Unit> =
        stateMutex.withLock {
            if (credentialGeneration.value != attemptGeneration) {
                return@withLock Result.failure(
                    CaliumAccountException.StaleAuth(
                        "Calium authentication changed before OAuth completed.",
                    ),
                )
            }
            if (
                _state.value.status == CaliumSessionStatus.SignedIn &&
                acceptedOAuthAttempt == attemptGeneration
            ) {
                return@withLock Result.failure(
                    CaliumAccountException.StaleAuth(
                        "This OAuth attempt was already accepted.",
                    ),
                )
            }
            try {
                persistLocked(
                    CaliumAccountSession(
                        token = session.token,
                        user = CaliumAccountUser(
                            id = session.user.id,
                            username = session.user.username,
                            email = session.user.email,
                            displayName = session.user.displayName,
                            avatarUrl = session.user.avatarUrl,
                        ),
                    ),
                )
                acceptedOAuthAttempt = attemptGeneration
                Result.success(Unit)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Throwable) {
                _error.value = error.caliumAccountMessage(
                    "Calium OAuth girişi kaydedilemedi.",
                )
                Result.failure(error)
            }
        }

    /** Re-validates the current session; keeps the cached account when offline. */
    suspend fun refreshCurrentUser(): Result<CaliumAccountUser> {
        val token = stateMutex.withLock { session?.token }
            ?: return Result.failure(CaliumAccountException.Unauthorized("Calium oturumu yok."))
        val result = runAuthRequest { api.me(token) }
        return stateMutex.withLock {
            result.fold(
                onSuccess = { user ->
                    persistLocked(CaliumAccountSession(token = token, user = user))
                    Result.success(user)
                },
                onFailure = { error ->
                    when (error) {
                        is CaliumAccountException.Unauthorized -> expireLocked(error.message)
                        else -> markOfflineLocked(error.caliumAccountMessage("Calium hesabı doğrulanamadı."))
                    }
                    Result.failure(error)
                },
            )
        }
    }

    /**
     * Best-effort remote sign-out, always followed by local cleanup for the account:
     * secure token, cached profile and account sync state.
     */
    suspend fun signOut(): Result<Unit> {
        credentialGeneration.incrementAndGet()
        val token = stateMutex.withLock {
            session?.token ?: runCatching { storage.loadSecureToken() }.getOrNull()
        }
        val accountId = stateMutex.withLock {
            session?.user?.id
                ?: cachedUser?.id
                ?: runCatching { storage.loadValue(CaliumAccountStorageKeys.LAST_ACCOUNT_ID) }.getOrNull()
        }
        if (!token.isNullOrBlank()) {
            runAuthRequest { api.logout(token) }
        }
        return stateMutex.withLock {
            session = null
            cachedUser = null
            runCatching { storage.clearSecureToken() }
            if (accountId != null) {
                CaliumAccountCache.clearUser(storage, accountId)
                CaliumAccountSyncPersistence.clear(storage, accountId)
            }
            acceptedOAuthAttempt = null
            _error.value = null
            _state.value = CaliumAccountState(status = CaliumSessionStatus.SignedOut)
            Result.success(Unit)
        }
    }

    /** Lane-owned 401 handling for a request that already captured its active token. */
    suspend fun onUnauthorized(message: String? = null) {
        if (authRequestInFlight.value) return
        stateMutex.withLock { expireLocked(message) }
    }

    /**
     * Transport 401 for the exact [dispatchToken] attached to the rejected request.
     *
     * Checked under the state lock so a stale request (old account, signed-out token) or an
     * anonymous request can never expire a session that has since become active. The local
     * [onUnauthorized] remains for lane-owned requests that already captured their token.
     */
    suspend fun onTransportUnauthorized(dispatchToken: String?) {
        if (authRequestInFlight.value) return
        stateMutex.withLock {
            val active = session?.token
            if (dispatchToken == null || active == null || active != dispatchToken) {
                return@withLock
            }
            expireLocked(message = null)
        }
    }

    /** `PATCH /api/account`; updates the cached account on success. */
    suspend fun updateProfile(update: CaliumProfileUpdate): Result<CaliumAccountUser> {
        _error.value = null
        val originGeneration = credentialGeneration.value
        val token = stateMutex.withLock { session?.token }
            ?: return Result.failure(CaliumAccountException.Unauthorized("Calium oturumu yok."))
        val result = runAuthRequest { api.updateProfile(token, update) }
        return stateMutex.withLock {
            if (credentialGeneration.value != originGeneration || session?.token != token) {
                return@withLock Result.failure(
                    CaliumAccountException.StaleAuth(
                        "The Calium account changed while the profile update was in flight.",
                    ),
                )
            }
            result.fold(
                onSuccess = { user ->
                    persistLocked(CaliumAccountSession(token = token, user = user))
                    Result.success(user)
                },
                onFailure = { error ->
                    when (error) {
                        is CaliumAccountException.Unauthorized -> expireLocked(error.message)
                        else -> _error.value = error.caliumAccountMessage("Calium profili güncellenemedi.")
                    }
                    Result.failure(error)
                },
            )
        }
    }

    /** `PATCH /api/account/password`; the session stays valid on success. */
    suspend fun changePassword(currentPassword: String, newPassword: String): Result<Unit> {
        _error.value = null
        val token = stateMutex.withLock { session?.token }
            ?: return Result.failure(CaliumAccountException.Unauthorized("Calium oturumu yok."))
        val result = runAuthRequest { api.changePassword(token, currentPassword, newPassword) }
        return stateMutex.withLock {
            result.fold(
                onSuccess = {
                    _error.value = null
                    Result.success(Unit)
                },
                onFailure = { error ->
                    when (error) {
                        is CaliumAccountException.Unauthorized -> expireLocked(error.message)
                        else -> _error.value = error.caliumAccountMessage("Calium şifresi değiştirilemedi.")
                    }
                    Result.failure(error)
                },
            )
        }
    }

    /**
     * `POST /api/account/delete` with the current password. On success the account no longer
     * exists, so the secure token, cached profile and account sync state are removed.
     * Library/watch-progress payloads are cleared by [CaliumAccountRuntime.deleteAccount]
     * with the captured storage scope.
     */
    suspend fun deleteAccount(password: String): Result<Unit> {
        credentialGeneration.incrementAndGet()
        _error.value = null
        val token = stateMutex.withLock { session?.token }
            ?: return Result.failure(CaliumAccountException.Unauthorized("Calium oturumu yok."))
        val accountId = stateMutex.withLock { session?.user?.id ?: cachedUser?.id }
        val result = runAuthRequest { api.deleteAccount(token, password) }
        return stateMutex.withLock {
            result.fold(
                onSuccess = {
                    session = null
                    cachedUser = null
                    runCatching { storage.clearSecureToken() }
                    if (accountId != null) {
                        CaliumAccountCache.clearUser(storage, accountId)
                        CaliumAccountSyncPersistence.clear(storage, accountId)
                    }
                    acceptedOAuthAttempt = null
                    _state.value = CaliumAccountState(status = CaliumSessionStatus.SignedOut)
                    Result.success(Unit)
                },
                onFailure = { error ->
                    _error.value = error.caliumAccountMessage("Calium hesabı silinemedi.")
                    Result.failure(error)
                },
            )
        }
    }

    fun clearError() {
        _error.value = null
    }

    private suspend fun <T> runAuthRequest(block: suspend () -> T): Result<T> =
        authRequestMutex.withLock {
            authRequestInFlight.value = true
            try {
                Result.success(block())
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Throwable) {
                Result.failure(error)
            } finally {
                authRequestInFlight.value = false
            }
        }

    private fun persistLocked(newSession: CaliumAccountSession) {
        session = newSession
        sessionGeneration = credentialGeneration.value
        cachedUser = newSession.user
        runCatching { storage.saveSecureToken(newSession.token) }
        CaliumAccountCache.saveUser(storage, newSession.user)
        _error.value = null
        _state.value = CaliumAccountState(
            status = CaliumSessionStatus.SignedIn,
            user = newSession.user,
            offline = false,
        )
    }

    private fun expireLocked(message: String?) {
        val user = session?.user ?: cachedUser
        session = null
        cachedUser = user
        runCatching { storage.clearSecureToken() }
        _state.value = CaliumAccountState(
            status = CaliumSessionStatus.Expired,
            user = user,
            offline = true,
            message = message?.takeIf { it.isNotBlank() },
        )
    }

    private fun markOfflineLocked(message: String) {
        val user = session?.user ?: cachedUser
        _state.value = CaliumAccountState(
            status = CaliumSessionStatus.SignedIn,
            user = user,
            offline = true,
            message = message,
        )
    }
}
