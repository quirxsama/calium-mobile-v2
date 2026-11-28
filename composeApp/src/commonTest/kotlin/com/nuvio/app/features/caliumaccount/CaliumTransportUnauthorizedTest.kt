package com.nuvio.app.features.caliumaccount

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.runBlocking

/**
 * A transport 401 must only expire the session it was dispatched with. Tracking captures an
 * explicit bearer, so an old account's late 401 must not sign out a newer session.
 */
class CaliumTransportUnauthorizedTest {
    private class Storage : CaliumAccountStorage {
        private var token: String? = null
        private val values = mutableMapOf<String, String>()

        override fun loadSecureToken(): String? = token
        override fun saveSecureToken(token: String) {
            this.token = token
        }

        override fun clearSecureToken() {
            token = null
        }

        override fun loadValue(key: String): String? = values[key]
        override fun saveValue(key: String, value: String) {
            values[key] = value
        }

        override fun removeValue(key: String) {
            values.remove(key)
        }
    }

    private class AuthServer : CaliumRequestExecutor {
        override suspend fun execute(request: CaliumRequest): CaliumResponse = when (request.path) {
            CaliumPaths.LOGIN -> CaliumResponse(
                200,
                """{"success":true,"token":"new-token","user":{"id":"user-1","username":"new"}}""",
            )
            CaliumPaths.ME -> CaliumResponse(
                200,
                """{"success":true,"user":{"id":"user-1","username":"new"}}""",
            )
            else -> CaliumResponse(200, """{"success":true}""")
        }
    }

    @Test
    fun `stale and anonymous 401s keep the active session`() = runBlocking {
        val storage = Storage()
        val auth = CaliumAuthRepository(CaliumAuthApi(AuthServer()), storage)
        auth.signIn("new@example.test", "secret")

        assertEquals("new-token", auth.currentToken())
        assertEquals(CaliumSessionStatus.SignedIn, auth.state.value.status)

        auth.onTransportUnauthorized("old-account-token")
        assertEquals("new-token", auth.currentToken())
        assertEquals(CaliumSessionStatus.SignedIn, auth.state.value.status)

        auth.onTransportUnauthorized(null)
        assertEquals("new-token", auth.currentToken())
        assertEquals(CaliumSessionStatus.SignedIn, auth.state.value.status)
    }

    @Test
    fun `matching dispatched 401 expires the active session`() = runBlocking {
        val storage = Storage()
        val auth = CaliumAuthRepository(CaliumAuthApi(AuthServer()), storage)
        auth.signIn("new@example.test", "secret")

        auth.onTransportUnauthorized("new-token")

        assertNull(auth.currentToken())
        assertNull(storage.loadSecureToken())
        assertEquals(CaliumSessionStatus.Expired, auth.state.value.status)
    }
}
