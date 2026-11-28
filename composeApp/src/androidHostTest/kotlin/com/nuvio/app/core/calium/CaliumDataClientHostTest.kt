package com.nuvio.app.core.calium

import com.nuvio.app.core.network.createApiHttpClient
import com.nuvio.app.features.caliumaccount.CaliumHttpMethod
import com.nuvio.app.features.caliumaccount.CaliumRequest
import com.nuvio.app.features.caliumcontent.CaliumContentTransport
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class CaliumDataClientHostTest {
    private lateinit var server: HttpServer
    private lateinit var mediaServer: HttpServer
    private lateinit var executor: java.util.concurrent.ExecutorService
    private lateinit var mediaExecutor: java.util.concurrent.ExecutorService
    private lateinit var ktor: HttpClient
    private lateinit var environment: CaliumEnvironment.DebugFixture
    private val retryCount = AtomicInteger(0)

    @Volatile
    private var lastAuthorization: String? = null

    @Volatile
    private var lastCookie: String? = null

    @Volatile
    private var lastOrigin: String? = null

    @Volatile
    private var lastReferer: String? = null

    @Volatile
    private var lastPath: String? = null

    @Volatile
    private var lastRemotePort: Int = -1

    @Volatile
    private var lastQuery: String? = null

    @Volatile
    private var lastBody: String? = null

    @Volatile
    private var mediaAuthorization: String? = null

    @Volatile
    private var mediaCookie: String? = null

    @Volatile
    private var mediaOrigin: String? = null

    @Volatile
    private var mediaReferer: String? = null

    @Volatile
    private var mediaLastPath: String? = null

    @Volatile
    private var mediaLastQuery: String? = null

    @Before
    fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        executor = Executors.newSingleThreadExecutor()
        server.executor = executor
        server.createContext("/") { exchange ->
            capture(exchange)
            route(exchange)
        }
        server.start()

        mediaServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        mediaExecutor = Executors.newSingleThreadExecutor()
        mediaServer.executor = mediaExecutor
        mediaServer.createContext("/media/ep1.mp4") { mediaExchange(it) }
        mediaServer.createContext("/api/anizium/catalog") { mediaExchange(it) }
        mediaServer.createContext("/api/anime/intro-song") { mediaExchange(it) }
        mediaServer.start()

        environment = CaliumEnvironment.debugFixtureForTest(
            apiOrigin = "http://127.0.0.1:${server.address.port}",
            mediaOrigin = "http://127.0.0.1:${mediaServer.address.port}",
        )
        ktor = HttpClient(OkHttp) {
            followRedirects = false
            expectSuccess = false
            engine { config { retryOnConnectionFailure(false) } }
        }
    }

    @After
    fun tearDown() {
        ktor.close()
        server.stop(0)
        mediaServer.stop(0)
        executor.shutdownNow()
        mediaExecutor.shutdownNow()
    }

    private fun capture(exchange: HttpExchange) {
        lastAuthorization = exchange.requestHeaders.getFirst("Authorization")
        lastCookie = exchange.requestHeaders.getFirst("Cookie")
        lastOrigin = exchange.requestHeaders.getFirst("Origin")
        lastReferer = exchange.requestHeaders.getFirst("Referer")
        lastPath = exchange.requestURI.path
        lastQuery = exchange.requestURI.query
        lastBody = exchange.requestBody.readBytes().decodeToString()
        lastRemotePort = exchange.remoteAddress.port
    }

    private fun mediaExchange(exchange: HttpExchange) {
        mediaAuthorization = exchange.requestHeaders.getFirst("Authorization")
        mediaCookie = exchange.requestHeaders.getFirst("Cookie")
        mediaOrigin = exchange.requestHeaders.getFirst("Origin")
        mediaReferer = exchange.requestHeaders.getFirst("Referer")
        mediaLastPath = exchange.requestURI.path
        mediaLastQuery = exchange.requestURI.query
        exchange.requestBody.readBytes()
        respond(exchange, 200, """{"success":true}""")
    }

    private fun route(exchange: HttpExchange) {
        val path = exchange.requestURI.path
        when {
            path == "/api/test/retry" -> {
                if (retryCount.incrementAndGet() == 1) {
                    exchange.responseHeaders.add("Retry-After", "0")
                    respond(exchange, 429, """{"success":false}""")
                } else {
                    respond(exchange, 200, """{"success":true}""")
                }
            }
            path == "/api/test/unauthorized" -> respond(exchange, 401, """{"success":false}""")
            path == "/api/test/redirect" -> {
                exchange.responseHeaders.add("Location", "https://evil.example/steal")
                exchange.sendResponseHeaders(302, -1)
                exchange.close()
            }
            path == "/api/test/oversize" -> respond(exchange, 200, """{"value":"0123456789"}""")
            else -> respond(exchange, 200, """{"success":true}""")
        }
    }

    private fun respond(exchange: HttpExchange, status: Int, body: String) {
        val bytes = body.toByteArray()
        exchange.responseHeaders.add("Content-Type", "application/json")
        exchange.sendResponseHeaders(status, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }

    private fun dataClient(
        session: CaliumSessionProvider = FakeSession(),
        maxBodyBytes: Int = 8 * 1024 * 1024,
        delays: MutableList<Long> = mutableListOf(),
    ): CaliumDataClient = CaliumDataClient(
        CaliumHttpClient(
            client = ktor,
            environment = environment,
            session = session,
            retryPolicy = CaliumRetryPolicy(maxAttempts = 3, baseDelayMs = 0, maxDelayMs = 0),
            maxBodyBytes = maxBodyBytes,
            delayForRetry = { delays += it },
        ),
    )

    @Test
    fun `data boundary attaches bearer cookie and middleware headers`() = runBlocking {
        val response = dataClient().get("/api/test/auth")
        assertEquals(200, response.status)
        assertEquals("Bearer fixture-token", lastAuthorization)
        assertEquals("calium_session=fixture-token", lastCookie)
        assertEquals(environment.apiOrigin, lastOrigin)
        assertEquals("${environment.apiOrigin}/", lastReferer)
        assertEquals("/api/test/auth", lastPath)
    }

    @Test
    fun `calium api client expires idle sockets before server keep alive`() = runBlocking {
        val client = createApiHttpClient(
            connectionPoolKeepAliveSeconds = CALIUM_API_CONNECTION_POOL_KEEP_ALIVE_SECONDS,
        )
        try {
            val first = client.get("${environment.apiOrigin}/api/test/auth")
            assertEquals(200, first.status.value)
            first.bodyAsText()
            val firstPort = lastRemotePort

            val immediate = client.get("${environment.apiOrigin}/api/test/auth")
            assertEquals(200, immediate.status.value)
            immediate.bodyAsText()
            assertEquals(firstPort, lastRemotePort)

            delay(6_000)

            val afterIdle = client.get("${environment.apiOrigin}/api/test/auth")
            assertEquals(200, afterIdle.status.value)
            afterIdle.bodyAsText()
            assertNotEquals(firstPort, lastRemotePort)
        } finally {
            client.close()
        }
    }

    @Test
    fun `content adapter targets fixture media origin without Calium auth`() = runBlocking {
        val transport: CaliumContentTransport = dataClient().asContentTransport()
        val response = transport.get("/api/anizium/catalog", mapOf("kind" to "series", "page" to "2"))
        assertEquals(200, response.status)
        assertEquals("""{"success":true}""", response.body)
        assertEquals("/api/anizium/catalog", mediaLastPath)
        assertTrue(mediaLastQuery.orEmpty().contains("kind=series"))
        assertTrue(mediaLastQuery.orEmpty().contains("page=2"))
        assertNull(mediaAuthorization)
        assertNull(mediaCookie)
        assertNull(mediaOrigin)
        assertNull(mediaReferer)

        val intro = transport.get(
            "/api/anime/intro-song",
            mapOf("animeId" to "1001", "episodeId" to "ep-1"),
        )
        assertEquals(200, intro.status)
        assertEquals("/api/anime/intro-song", mediaLastPath)
        assertTrue(mediaLastQuery.orEmpty().contains("animeId=1001"))
        assertTrue(mediaLastQuery.orEmpty().contains("episodeId=ep-1"))
        assertNull(mediaAuthorization)
        assertNull(mediaCookie)
    }

    @Test
    fun `account adapter keeps the lane interface and supports explicit bearer`() = runBlocking {
        val executor = dataClient().asAccountRequestExecutor()
        val response = executor.execute(
            CaliumRequest(
                method = CaliumHttpMethod.Post,
                path = "/api/auth/me",
                body = """{"value":1}""",
                bearerToken = "explicit-token",
            ),
        )
        assertEquals(200, response.status)
        assertEquals("Bearer explicit-token", lastAuthorization)
        assertEquals("calium_session=explicit-token", lastCookie)
        assertEquals("""{"value":1}""", lastBody)
    }

    @Test
    fun `401 invokes the session invalidation hook`() = runBlocking {
        val session = FakeSession()
        val response = dataClient(session = session).get("/api/test/unauthorized")
        assertEquals(401, response.status)
        assertEquals(1, session.unauthorizedCount)
    }

    @Test
    fun `credential query parameters and absolute URLs are refused`() = runBlocking {
        try {
            dataClient().get("/api/test/auth", mapOf("calium_session" to "fixture-token"))
            fail("credential query must be refused")
        } catch (_: IllegalArgumentException) {
        }

        val mediaUrl = CaliumMediaUrlResolver(environment).resolve("/media/ep1.mp4")
        try {
            dataClient().get(mediaUrl)
            fail("absolute media URL must not go through the API client")
        } catch (_: IllegalArgumentException) {
        }
    }

    @Test
    fun `redirects and oversized bodies are refused`() = runBlocking {
        try {
            dataClient().get("/api/test/redirect")
            fail("redirect must be refused")
        } catch (error: CaliumHttpException) {
            assertEquals(CaliumHttpException.Kind.REDIRECT_REFUSED, error.kind)
            assertTrue(!error.message.orEmpty().contains("fixture-token"))
        }

        try {
            dataClient(maxBodyBytes = 8).get("/api/test/oversize")
            fail("oversize body must be refused")
        } catch (error: CaliumHttpException) {
            assertEquals(CaliumHttpException.Kind.BODY_TOO_LARGE, error.kind)
        }
    }

    @Test
    fun `media origin never receives Calium auth`() = runBlocking {
        val mediaUrl = CaliumMediaUrlResolver(environment).resolve("/media/ep1.mp4")
        val response = ktor.get(mediaUrl)
        assertEquals(200, response.status.value)
        assertNull(mediaAuthorization)
        assertNull(mediaCookie)
    }

    @Test
    fun `429 retries are bounded and use the injected delay`() = runBlocking {
        retryCount.set(0)
        val delays = mutableListOf<Long>()
        val response = dataClient(delays = delays).get("/api/test/retry")
        assertEquals(200, response.status)
        assertEquals(2, retryCount.get())
        assertEquals(listOf(0L), delays)
    }

    @Test
    fun `401 reports the exact dispatched token and ignores anonymous requests`() = runBlocking {
        val session = FakeSession(token = "fixture-token")
        dataClient(session = session).get("/api/test/unauthorized")
        assertEquals(listOf("fixture-token"), session.dispatchTokens)

        val anonymous = FakeSession(token = null)
        dataClient(session = anonymous).get("/api/test/unauthorized")
        assertTrue(anonymous.dispatchTokens.isEmpty())
    }

    private class FakeSession(
        private val token: String? = "fixture-token",
    ) : CaliumSessionProvider {
        var unauthorizedCount: Int = 0
        val dispatchTokens = mutableListOf<String?>()

        override suspend fun currentToken(): String? = token

        override suspend fun onUnauthorized(dispatchToken: String?) {
            unauthorizedCount += 1
            dispatchTokens += dispatchToken
        }
    }
}
