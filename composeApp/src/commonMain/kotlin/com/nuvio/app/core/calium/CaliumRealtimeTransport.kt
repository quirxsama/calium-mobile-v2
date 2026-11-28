package com.nuvio.app.core.calium

import io.ktor.client.HttpClient
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import io.ktor.websocket.send
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

open class CaliumRealtimeException(message: String) : Exception(message)

class CaliumRealtimeUnauthenticatedException :
    CaliumRealtimeException("Calium session is required for /ws")

/**
 * One cookie-only Calium `/ws` connection. Frames are raw text; the social lane
 * owns the JSON schema and application behavior.
 */
class CaliumRealtimeConnection internal constructor(
    private val socket: DefaultClientWebSocketSession,
) {
    val frames: Flow<String> = socket.incoming.receiveAsFlow().mapNotNull { frame ->
        (frame as? Frame.Text)?.readText()
    }

    suspend fun send(raw: String): Boolean = try {
        socket.send(Frame.Text(raw))
        true
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (_: Throwable) {
        false
    }

    suspend fun close() {
        runCatching { socket.close() }
    }

    fun cancel() {
        socket.cancel()
    }
}

/**
 * Opens Calium `/ws` connections. The origin is always the configured backend;
 * authentication is the `calium_session` cookie only, never a bearer header.
 */
class CaliumRealtimeClient(
    private val environment: CaliumEnvironment,
    private val session: CaliumSessionProvider,
    private val client: HttpClient,
) {
    suspend fun connect(): CaliumRealtimeConnection {
        val token = session.currentToken()?.takeIf { it.isNotBlank() }
            ?: throw CaliumRealtimeUnauthenticatedException()
        require(
            token.none { it.isWhitespace() || it == '\n' || it == '\r' || it == ';' || it == ',' },
        ) {
            "Calium session token contains an invalid character"
        }

        val socket = client.webSocketSession(
            urlString = "${environment.wsOrigin}/ws",
        ) {
            header(HttpHeaders.Cookie, "calium_session=$token")
            header(HttpHeaders.Origin, environment.apiOrigin)
            header("Referer", "${environment.apiOrigin}/")
        }
        return CaliumRealtimeConnection(socket)
    }
}

sealed interface CaliumRealtimeState {
    data object Connecting : CaliumRealtimeState

    data class Connected(val attempt: Int) : CaliumRealtimeState

    data class Reconnecting(val attempt: Int, val delayMs: Long) : CaliumRealtimeState

    /** No Calium session is available; the caller should resume after sign-in. */
    data object Unauthenticated : CaliumRealtimeState

    data object Stopped : CaliumRealtimeState
}

data class CaliumReconnectPolicy(
    val initialDelayMs: Long = 500L,
    val maxDelayMs: Long = 15_000L,
    val multiplier: Int = 2,
) {
    init {
        require(initialDelayMs >= 0L) { "initialDelayMs must not be negative" }
        require(maxDelayMs >= initialDelayMs) { "maxDelayMs must be at least initialDelayMs" }
        require(multiplier >= 1) { "multiplier must be at least 1" }
    }

    fun delayFor(attempt: Int): Long {
        var value = initialDelayMs
        repeat((attempt - 1).coerceAtLeast(0)) {
            value = (value * multiplier).coerceAtMost(maxDelayMs)
        }
        return value.coerceAtMost(maxDelayMs)
    }
}

/**
 * Reconnecting callback wrapper around [CaliumRealtimeClient]. The social lane
 * may use either this or a one-shot [CaliumRealtimeClient.connect] through its
 * gateway adapter; neither path encodes or decodes room messages.
 */
class CaliumRealtimeTransport(
    environment: CaliumEnvironment,
    session: CaliumSessionProvider,
    client: HttpClient,
    private val scope: CoroutineScope,
    private val onText: suspend (String) -> Unit,
    private val onState: (CaliumRealtimeState) -> Unit = {},
    private val reconnectPolicy: CaliumReconnectPolicy = CaliumReconnectPolicy(),
) {
    private val realtime = CaliumRealtimeClient(environment, session, client)
    private var job: Job? = null

    @Volatile
    private var connection: CaliumRealtimeConnection? = null

    @Volatile
    private var connected: Boolean = false

    val isConnected: Boolean get() = connected

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch { runConnectionLoop() }
    }

    fun stop() {
        job?.cancel()
        job = null
        connection?.cancel()
        connection = null
        connected = false
        onState(CaliumRealtimeState.Stopped)
    }

    suspend fun send(text: String): Boolean = connection?.send(text) == true

    private suspend fun runConnectionLoop() {
        var attempt = 0
        while (scope.isActive) {
            onState(CaliumRealtimeState.Connecting)
            try {
                val active = realtime.connect()
                connection = active
                connected = true
                onState(CaliumRealtimeState.Connected(attempt))
                attempt = 0
                active.frames.collect { text -> onText(text) }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: CaliumRealtimeUnauthenticatedException) {
                onState(CaliumRealtimeState.Unauthenticated)
                return
            } catch (_: Throwable) {
                // Transport failure stays opaque: never surface headers or token material.
            } finally {
                connected = false
                connection = null
            }

            attempt += 1
            val delayMs = reconnectPolicy.delayFor(attempt)
            onState(CaliumRealtimeState.Reconnecting(attempt, delayMs))
            delay(delayMs)
        }
        onState(CaliumRealtimeState.Stopped)
    }
}
