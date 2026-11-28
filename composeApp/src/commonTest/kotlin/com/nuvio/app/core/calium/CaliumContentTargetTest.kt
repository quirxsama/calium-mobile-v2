package com.nuvio.app.core.calium

import com.nuvio.app.features.caliumcontent.CaliumContentTransport
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/**
 * Regression fence for the content GET target: fixtures stay on `:8123` with no Calium
 * credentials, release stays on the configured API origin, and nothing ever contacts the real
 * network because every request is served by [MockEngine].
 */
class CaliumContentTargetTest {
    private class Recorder {
        val requests = mutableListOf<HttpRequestData>()
    }

    private fun dataClient(
        environment: CaliumEnvironment,
        recorder: Recorder,
        token: String? = "fixture-token",
    ): CaliumDataClient {
        val ktor = HttpClient(
            MockEngine { request ->
                recorder.requests += request
                respond(
                    content = """{"success":true}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        ) {
            expectSuccess = false
            followRedirects = false
        }
        return CaliumDataClient(
            CaliumHttpClient(
                client = ktor,
                environment = environment,
                session = object : CaliumSessionProvider {
                    override suspend fun currentToken(): String? = token

                    override suspend fun onUnauthorized(dispatchToken: String?) = Unit
                },
                retryPolicy = CaliumRetryPolicy(maxAttempts = 1, baseDelayMs = 0, maxDelayMs = 0),
            ),
        )
    }

    @Test
    fun `fixture content uses the media origin without Calium credentials`() = runBlocking {
        val recorder = Recorder()
        val transport: CaliumContentTransport = dataClient(
            CaliumEnvironment.debugFixtureForEmulator(),
            recorder,
        ).asContentTransport()

        transport.get("/api/anizium/catalog", mapOf("kind" to "series", "page" to "2"))

        val request = recorder.requests.single()
        assertEquals(
            "http://10.0.2.2:8123/api/anizium/catalog?kind=series&page=2",
            request.url.toString(),
        )
        assertNull(request.headers[HttpHeaders.Authorization])
        assertNull(request.headers[HttpHeaders.Cookie])
        assertNull(request.headers[HttpHeaders.Origin])
        assertNull(request.headers["Referer"])
    }

    @Test
    fun `fixture intro-song uses the media origin without Calium credentials`() = runBlocking {
        val recorder = Recorder()
        val transport = dataClient(
            CaliumEnvironment.debugFixtureForEmulator(),
            recorder,
        ).asContentTransport()

        transport.get(
            "/api/anime/intro-song",
            mapOf("animeId" to "1001", "episodeId" to "ep-1"),
        )

        val request = recorder.requests.single()
        assertEquals(
            "http://10.0.2.2:8123/api/anime/intro-song?animeId=1001&episodeId=ep-1",
            request.url.toString(),
        )
        assertNull(request.headers[HttpHeaders.Authorization])
        assertNull(request.headers[HttpHeaders.Cookie])
    }

    @Test
    fun `release content uses the configured API origin with the session`() = runBlocking {
        val recorder = Recorder()
        val transport = dataClient(
            CaliumEnvironment.release("https://calium.fun"),
            recorder,
        ).asContentTransport()

        transport.get("/api/anizium/catalog", mapOf("kind" to "series", "page" to "1"))

        val request = recorder.requests.single()
        assertEquals(
            "https://calium.fun/api/anizium/catalog?kind=series&page=1",
            request.url.toString(),
        )
        assertEquals("Bearer fixture-token", request.headers[HttpHeaders.Authorization])
        assertEquals("calium_session=fixture-token", request.headers[HttpHeaders.Cookie])
        assertEquals("https://calium.fun", request.headers[HttpHeaders.Origin])
        assertEquals("https://calium.fun/", request.headers["Referer"])
    }

    @Test
    fun `backend data stays on the API origin in debug fixtures`() = runBlocking {
        val recorder = Recorder()
        dataClient(
            CaliumEnvironment.debugFixtureForEmulator(),
            recorder,
        ).get("/api/auth/me")

        val request = recorder.requests.single()
        assertEquals("http://10.0.2.2:3131/api/auth/me", request.url.toString())
        assertEquals("Bearer fixture-token", request.headers[HttpHeaders.Authorization])
    }

    @Test
    fun `content paths reject absolute urls queries fragments and credentials`() {
        listOf(
            "http://10.0.2.2:8123/api/anizium/top",
            "//evil.example/api/anizium/top",
            "api/anizium/top",
            "/api/anizium/top?page=1",
            "/api/anizium/top#fragment",
            "/api/anizium/top?calium_session=secret",
        ).forEach { path ->
            assertFailsWith<IllegalArgumentException>(path) {
                CaliumContentPath.parse(path)
            }
        }
        assertEquals("/api/anizium/top", CaliumContentPath.parse("/api/anizium/top").value)
        assertTrue(CaliumContentPath.parse("/api/anime/intro-song").value.isNotBlank())
    }
}
