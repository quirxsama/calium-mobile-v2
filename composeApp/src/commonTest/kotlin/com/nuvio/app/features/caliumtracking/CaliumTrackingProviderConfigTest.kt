package com.nuvio.app.features.caliumtracking

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class CaliumTrackingProviderConfigTest {
    @Test
    fun `providerConnections reads configured flags without mutating tracking state`() = runBlocking<Unit> {
        val transport = RecordingTransport { _, path, _ ->
            assertEquals("/api/integrations", path)
            CaliumTrackingHttpResponse(
                200,
                """
                {"connections":[
                  {"provider":"anilist","connected":false,"configured":true,"status":"disconnected"},
                  {"provider":"mal","connected":false,"configured":false,"status":"disconnected"}
                ],"entries":[],"conflicts":[]}
                """.trimIndent(),
            )
        }
        val repository = testRepository(transport)

        val result = repository.providerConnections()

        val connections = assertIs<CaliumTrackingResult.Success<List<CaliumTrackingConnection>>>(result).value
        assertEquals(2, connections.size)
        assertTrue(connections.single { it.provider == CaliumTrackingProvider.ANILIST }.configured)
        assertTrue(!connections.single { it.provider == CaliumTrackingProvider.MAL }.configured)
        assertTrue(repository.state.value.connections.isEmpty())
    }

    @Test
    fun `signIn returns the session and leaves account persistence to the caller`() = runBlocking<Unit> {
        val transport = RecordingTransport { _, path, _ ->
            when (path) {
                "/api/auth/oauth/anilist/start" -> CaliumTrackingHttpResponse(
                    200,
                    """{"authorizationUrl":"https://anilist.co/api/v2/oauth/authorize?state=abc","transactionId":"t1"}""",
                )
                "/api/auth/oauth/exchange" -> CaliumTrackingHttpResponse(
                    200,
                    """{"success":true,"token":"secret-token","user":{"id":"u1","username":"ed"}}""",
                )
                else -> error("unexpected $path")
            }
        }
        val repository = testRepository(transport)

        val result = repository.signIn(CaliumTrackingProvider.ANILIST) { true }

        val session = assertIs<CaliumTrackingResult.Success<CaliumOAuthSession>>(result).value
        assertEquals("secret-token", session.token)
        assertEquals("u1", session.user.id)
        assertTrue(repository.state.value.connections.isEmpty())
    }
}
