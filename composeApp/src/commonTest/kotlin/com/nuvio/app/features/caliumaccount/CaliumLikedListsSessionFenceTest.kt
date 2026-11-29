package com.nuvio.app.features.caliumaccount

import com.nuvio.app.features.caliumtracking.CaliumOAuthSession
import com.nuvio.app.features.caliumtracking.CaliumOAuthUser
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * The liked feed must be bound to the exact session that loaded it: account id, token and auth
 * generation. A same-id token rotation is a different session, and a 401 is only valid for the
 * token that dispatched it.
 */
class CaliumLikedListsSessionFenceTest {

    @Test
    fun `liked load from the previous token does not overwrite the rotated session`() = runBlocking<Unit> {
        val auth = signedInAuth("account-a", "token-account-a1")
        val server = GatedLikedServer(likedStatus = 200)
        val repository = CaliumListsRepository(auth, CaliumListsApi(server))

        val load = launch { repository.refreshLiked(force = true) }
        server.started.await()
        rotateToken(auth, "token-account-a2")
        server.release.complete(Unit)
        load.join()

        assertEquals("token-account-a2", auth.currentToken())
        assertEquals(CaliumSessionStatus.SignedIn, auth.state.value.status)
        // The old token's 200 is fenced out; the new session has not loaded its own feed yet.
        assertIs<CaliumLikedListsState.Loading>(repository.likedState.value)
    }

    @Test
    fun `stale 401 from the previous token keeps the rotated session signed in`() = runBlocking<Unit> {
        val auth = signedInAuth("account-a", "token-account-a1")
        val server = GatedLikedServer(likedStatus = 401)
        val repository = CaliumListsRepository(auth, CaliumListsApi(server))

        val load = launch { repository.refreshLiked(force = true) }
        server.started.await()
        rotateToken(auth, "token-account-a2")
        server.release.complete(Unit)
        load.join()

        assertEquals("token-account-a2", auth.currentToken())
        assertEquals(CaliumSessionStatus.SignedIn, auth.state.value.status)
        assertIs<CaliumLikedListsState.Loading>(repository.likedState.value)
    }

    @Test
    fun `unlike rejects a liked snapshot loaded under a rotated token`() = runBlocking<Unit> {
        val auth = signedInAuth("account-a", "token-account-a1")
        val server = FakeServer()
        val repository = CaliumListsRepository(auth, CaliumListsApi(server))

        repository.refreshLiked(force = true)
        assertIs<CaliumLikedListsState.Loaded>(repository.likedState.value)

        rotateToken(auth, "token-account-a2")
        val result = repository.unlikeLikedList("liked-1")

        assertTrue(result.isFailure)
        assertTrue(server.requests.none { it.method == CaliumHttpMethod.Delete })
        assertEquals("token-account-a2", auth.currentToken())
        assertEquals(CaliumSessionStatus.SignedIn, auth.state.value.status)
    }

    @Test
    fun `stale 401 from an unlike cannot expire the replacement session`() = runBlocking<Unit> {
        val auth = signedInAuth("account-a", "token-account-a1")
        val server = GatedUnlikeServer()
        val repository = CaliumListsRepository(auth, CaliumListsApi(server))

        repository.refreshLiked(force = true)
        assertIs<CaliumLikedListsState.Loaded>(repository.likedState.value)

        val unlike = launch { repository.unlikeLikedList("liked-1") }
        server.unlikeStarted.await()
        rotateToken(auth, "token-account-a2")
        server.releaseUnlike.complete(Unit)
        unlike.join()

        assertEquals("token-account-a2", auth.currentToken())
        assertEquals(CaliumSessionStatus.SignedIn, auth.state.value.status)
        assertEquals(
            "token-account-a1",
            server.requests.last { it.method == CaliumHttpMethod.Delete }.bearerToken,
        )
        // Only the rejected session's snapshot is dropped; owned-list state is untouched.
        assertIs<CaliumLikedListsState.Loading>(repository.likedState.value)
    }

    private suspend fun signedInAuth(accountId: String, token: String): CaliumAuthRepository {
        val auth = CaliumAuthRepository(
            api = CaliumAuthApi(CaliumRequestExecutor { error("unexpected auth request") }),
            storage = FakeStorage(),
        )
        rotateToken(auth, token, accountId)
        return auth
    }

    private suspend fun rotateToken(
        auth: CaliumAuthRepository,
        token: String,
        accountId: String = "account-a",
    ) {
        val accepted = auth.acceptOAuthSession(
            session = CaliumOAuthSession(
                token = token,
                user = CaliumOAuthUser(id = accountId, username = "user-$accountId"),
            ),
            attemptGeneration = auth.beginOAuthAttempt(),
        )
        check(accepted.isSuccess) { "could not seed the Calium session" }
    }

    /** Liked GET waits at [started] and then answers with [likedStatus]. */
    private class GatedLikedServer(private val likedStatus: Int) : CaliumRequestExecutor {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()

        override suspend fun execute(request: CaliumRequest): CaliumResponse {
            return when (request.path) {
                CaliumPaths.LIKED_LISTS -> {
                    started.complete(Unit)
                    release.await()
                    CaliumResponse(
                        likedStatus,
                        if (likedStatus == 200) LIKED_LISTS else """{"success":false}""",
                    )
                }

                else -> error("unexpected Calium request ${request.method} ${request.path}")
            }
        }
    }

    /** Liked GET succeeds immediately; unlike waits at [unlikeStarted] and answers 401. */
    private class GatedUnlikeServer : CaliumRequestExecutor {
        val requests = mutableListOf<CaliumRequest>()
        val unlikeStarted = CompletableDeferred<Unit>()
        val releaseUnlike = CompletableDeferred<Unit>()

        override suspend fun execute(request: CaliumRequest): CaliumResponse {
            requests += request
            return when {
                request.path == CaliumPaths.LIKED_LISTS &&
                    request.method == CaliumHttpMethod.Get ->
                    CaliumResponse(200, LIKED_LISTS)

                request.path.endsWith("/like") &&
                    request.method == CaliumHttpMethod.Delete -> {
                    unlikeStarted.complete(Unit)
                    releaseUnlike.await()
                    CaliumResponse(401, """{"success":false,"error":"expired"}""")
                }

                else -> error("unexpected Calium request ${request.method} ${request.path}")
            }
        }
    }

    private class FakeServer : CaliumRequestExecutor {
        val requests = mutableListOf<CaliumRequest>()

        override suspend fun execute(request: CaliumRequest): CaliumResponse {
            requests += request
            return when {
                request.path == CaliumPaths.LIKED_LISTS &&
                    request.method == CaliumHttpMethod.Get ->
                    CaliumResponse(200, LIKED_LISTS)

                else -> error("unexpected Calium request ${request.method} ${request.path}")
            }
        }
    }

    private class FakeStorage : CaliumAccountStorage {
        private var secureToken: String? = null
        private val values = mutableMapOf<String, String>()

        override fun loadSecureToken(): String? = secureToken

        override fun saveSecureToken(token: String) {
            secureToken = token
        }

        override fun clearSecureToken() {
            secureToken = null
        }

        override fun loadValue(key: String): String? = values[key]

        override fun saveValue(key: String, value: String) {
            values[key] = value
        }

        override fun removeValue(key: String) {
            values.remove(key)
        }
    }

    private companion object {
        const val LIKED_LISTS =
            """{"success":true,"lists":[{"id":"liked-1","name":"Liked one","description":null,"user":{"username":"ada","displayName":"Ada","avatarUrl":null},"_count":{"items":3,"likes":5}}]}"""
    }
}
