package com.nuvio.app.core.calium

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.websocket.WebSockets
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class CaliumRealtimeHostTest {
    private lateinit var server: TestWebSocketServer
    private lateinit var client: HttpClient
    private lateinit var environment: CaliumEnvironment.DebugFixture

    @Before
    fun setUp() {
        server = TestWebSocketServer()
        environment = CaliumEnvironment.debugFixtureForTest(
            apiOrigin = server.origin,
            mediaOrigin = "http://127.0.0.1:8123",
        )
        client = HttpClient(OkHttp) {
            followRedirects = false
            expectSuccess = false
            install(WebSockets)
            engine { config { retryOnConnectionFailure(false) } }
        }
    }

    @After
    fun tearDown() {
        client.close()
        server.close()
    }

    @Test
    fun `handshake is cookie only and uses the configured backend`() = runBlocking {
        val received = CompletableDeferred<String>()
        val states = CopyOnWriteArrayList<CaliumRealtimeState>()
        val transport = CaliumRealtimeTransport(
            environment = environment,
            session = FakeSession("fixture-token"),
            client = client,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            onText = { received.complete(it) },
            onState = { states += it },
            reconnectPolicy = CaliumReconnectPolicy(initialDelayMs = 5, maxDelayMs = 5),
        )

        transport.start()
        val text = withTimeout(15_000) { received.await() }
        withTimeout(15_000) { server.handshake.await() }

        assertEquals("""{"t":"hello","userId":"fixture-user"}""", text)
        assertEquals("calium_session=fixture-token", server.cookie)
        assertNull(server.authorization)
        assertEquals(environment.apiOrigin, server.requestOrigin)
        assertEquals("/ws", server.path)
        assertTrue(states.any { it is CaliumRealtimeState.Connected })
        assertFalse(states.toString().contains("fixture-token"))
        assertFalse(server.cookie.orEmpty().contains("Bearer"))

        transport.stop()
    }

    @Test
    fun `missing session reports unauthenticated without opening a socket`() = runBlocking {
        val states = CopyOnWriteArrayList<CaliumRealtimeState>()
        val transport = CaliumRealtimeTransport(
            environment = environment,
            session = FakeSession(null),
            client = client,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            onText = {},
            onState = { states += it },
        )

        transport.start()
        withTimeout(2_000) {
            while (states.none { it == CaliumRealtimeState.Unauthenticated }) {
                kotlinx.coroutines.delay(10)
            }
        }
        assertNull(server.cookie)
        transport.stop()
    }

    @Test
    fun `closed socket becomes a reconnect state and never leaks the token`() = runBlocking {
        val reconnecting = CompletableDeferred<Unit>()
        val hello = CompletableDeferred<Unit>()
        val states = CopyOnWriteArrayList<CaliumRealtimeState>()
        val transport = CaliumRealtimeTransport(
            environment = environment,
            session = FakeSession("fixture-token"),
            client = client,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            onText = { hello.complete(Unit) },
            onState = { state ->
                states += state
                if (state is CaliumRealtimeState.Reconnecting) reconnecting.complete(Unit)
            },
            reconnectPolicy = CaliumReconnectPolicy(initialDelayMs = 5, maxDelayMs = 5),
        )

        transport.start()
        withTimeout(5_000) { hello.await() }
        withTimeout(5_000) { reconnecting.await() }
        assertTrue(states.any { it is CaliumRealtimeState.Reconnecting })
        assertFalse(states.toString().contains("fixture-token"))
        transport.stop()
    }

    private class FakeSession(
        private val token: String?,
    ) : CaliumSessionProvider {
        override suspend fun currentToken(): String? = token

        override suspend fun onUnauthorized(dispatchToken: String?) = Unit
    }
}
