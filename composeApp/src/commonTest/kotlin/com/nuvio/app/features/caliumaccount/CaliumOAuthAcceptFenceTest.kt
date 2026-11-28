package com.nuvio.app.features.caliumaccount

import com.nuvio.app.features.caliumtracking.CaliumOAuthSession
import com.nuvio.app.features.caliumtracking.CaliumOAuthUser
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CaliumOAuthAcceptFenceTest {
    @Test
    fun `sign-out invalidates a pending OAuth attempt`() = runBlocking<Unit> {
        val storage = FakeStorage()
        val auth = repository(storage)
        val attempt = auth.beginOAuthAttempt()

        auth.signOut()
        val result = auth.acceptOAuthSession(session("a", "token-a"), attempt)

        assertTrue(result.isFailure)
        assertNull(auth.currentSession())
        assertNull(storage.secureToken)
    }




    @Test
    fun `newer OAuth attempt replaces an earlier committed session`() = runBlocking<Unit> {
        val storage = FakeStorage()
        val auth = repository(storage)
        val older = auth.beginOAuthAttempt()
        assertTrue(auth.acceptOAuthSession(session("a", "token-a"), older).isSuccess)

        val newer = auth.beginOAuthAttempt()
        assertTrue(auth.acceptOAuthSession(session("b", "token-b"), newer).isSuccess)

        assertEquals("token-b", auth.currentSession()?.token)
        assertEquals("b", auth.currentSession()?.user?.id)
        assertTrue(auth.acceptOAuthSession(session("a", "token-a"), older).isFailure)
    }

    @Test
    fun `only the latest OAuth attempt can persist`() = runBlocking<Unit> {
        val storage = FakeStorage()
        val auth = repository(storage)
        val older = auth.beginOAuthAttempt()
        val newer = auth.beginOAuthAttempt()

        assertTrue(auth.acceptOAuthSession(session("a", "token-a"), older).isFailure)
        assertTrue(auth.acceptOAuthSession(session("b", "token-b"), newer).isSuccess)
        assertEquals("token-b", auth.currentSession()?.token)
        assertEquals("b", auth.currentSession()?.user?.id)
    }

    @Test
    fun `OAuth attempt during password login prevents the password commit`() = runBlocking<Unit> {
        val storage = FakeStorage()
        val loginStarted = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<CaliumResponse>()
        val auth = CaliumAuthRepository(
            api = CaliumAuthApi(
                CaliumRequestExecutor {
                    loginStarted.complete(Unit)
                    gate.await()
                },
            ),
            storage = storage,
        )
        val login = async { auth.signIn("user@example.com", "secret1") }
        loginStarted.await()
        val oauthAttempt = auth.beginOAuthAttempt()
        gate.complete(
            CaliumResponse(
                200,
                """{"success":true,"token":"password-token","user":{"id":"p","username":"password-user"}}""",
            ),
        )

        assertTrue(login.await().isFailure)
        assertNull(auth.currentSession())
        assertTrue(auth.acceptOAuthSession(session("a", "token-a"), oauthAttempt).isSuccess)
        assertEquals("token-a", auth.currentSession()?.token)
    }

    @Test
    fun `password login invalidates a pending OAuth attempt`() = runBlocking<Unit> {
        val storage = FakeStorage()
        val auth = CaliumAuthRepository(
            api = CaliumAuthApi(
                CaliumRequestExecutor { request ->
                    CaliumResponse(
                        200,
                        """{"success":true,"token":"password-token","user":{"id":"p","username":"password-user"}}""",
                    )
                },
            ),
            storage = storage,
        )
        val attempt = auth.beginOAuthAttempt()

        assertTrue(auth.signIn("user@example.com", "secret1").isSuccess)
        val result = auth.acceptOAuthSession(session("a", "token-a"), attempt)

        assertTrue(result.isFailure)
        assertEquals("password-token", auth.currentSession()?.token)
        assertEquals("p", auth.currentSession()?.user?.id)
    }

    @Test
    fun `current OAuth attempt persists through the secure slots`() = runBlocking<Unit> {
        val storage = FakeStorage()
        val auth = repository(storage)
        val attempt = auth.beginOAuthAttempt()

        val result = auth.acceptOAuthSession(session("a", "token-a"), attempt)

        assertTrue(result.isSuccess)
        assertEquals("token-a", storage.secureToken)
        assertEquals(CaliumSessionStatus.SignedIn, auth.state.value.status)
        assertEquals("a", auth.currentSession()?.user?.id)
    }

    @Test
    fun `second OAuth result cannot replace the first`() = runBlocking<Unit> {
        val storage = FakeStorage()
        val auth = repository(storage)
        val attempt = auth.beginOAuthAttempt()

        assertTrue(auth.acceptOAuthSession(session("a", "token-a"), attempt).isSuccess)
        val second = auth.acceptOAuthSession(session("b", "token-b"), attempt)

        assertTrue(second.isFailure)
        assertEquals("token-a", auth.currentSession()?.token)
        assertEquals("a", auth.currentSession()?.user?.id)
    }

    private fun repository(storage: FakeStorage): CaliumAuthRepository = CaliumAuthRepository(
        api = CaliumAuthApi(CaliumRequestExecutor { error("unexpected network call") }),
        storage = storage,
    )

    private fun session(id: String, token: String): CaliumOAuthSession = CaliumOAuthSession(
        token = token,
        user = CaliumOAuthUser(id = id, username = "user-$id"),
    )

    private class FakeStorage : CaliumAccountStorage {
        var secureToken: String? = null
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
}
