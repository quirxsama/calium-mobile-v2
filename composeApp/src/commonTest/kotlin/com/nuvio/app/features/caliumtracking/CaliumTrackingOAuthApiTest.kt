package com.nuvio.app.features.caliumtracking

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class CaliumTrackingOAuthApiTest {
    @Test
    fun `link start uses platform mobile and the S256 challenge only`() = runBlocking {
        val transport = startTransport()
        val api = CaliumOAuthApi(transport)
        val start = api.start(
            provider = CaliumTrackingProvider.ANILIST,
            intent = CaliumTrackingIntent.LINK,
            challenge = deterministicPkce.challenge,
        )

        val request = transport.requests.single()
        assertEquals(CaliumTrackingHttpMethod.Post, request.method)
        assertEquals("/api/auth/oauth/anilist/start", request.path)
        assertEquals("link", request.json["intent"]?.jsonPrimitive?.content)
        assertEquals("mobile", request.json["platform"]?.jsonPrimitive?.content)
        assertEquals(deterministicPkce.challenge, request.json["challenge"]?.jsonPrimitive?.content)
        assertFalse(deterministicPkce.verifier in (request.body ?: ""))
        assertEquals("t1", start.transactionId)
        assertEquals("https://anilist.co/api/v2/oauth/authorize?state=abc", start.authorizationUrl)
        assertFalse(deterministicPkce.verifier in start.toString())
    }

    @Test
    fun `link flow polls pending then returns linked`() = runBlocking {
        var exchanges = 0
        val delays = mutableListOf<Long>()
        val transport = RecordingTransport { _, path, _ ->
            when (path) {
                "/api/auth/oauth/anilist/start" -> startResponse()
                "/api/auth/oauth/exchange" -> {
                    exchanges += 1
                    if (exchanges < 3) {
                        CaliumTrackingHttpResponse(200, """{"pending":true}""")
                    } else {
                        CaliumTrackingHttpResponse(200, """{"linked":true}""")
                    }
                }
                else -> error("unexpected $path")
            }
        }
        val flow = CaliumOAuthFlow(
            api = CaliumOAuthApi(transport),
            pollPolicy = CaliumOAuthPollPolicy(maxAttempts = 3, intervalMs = 25),
            delayForPoll = { delays += it },
            pkce = { deterministicPkce },
        )
        val opened = mutableListOf<String>()
        val result = flow.link(CaliumTrackingProvider.ANILIST) { url ->
            opened += url
            true
        }

        assertIs<CaliumTrackingResult.Success<Unit>>(result)
        assertEquals(listOf("https://anilist.co/api/v2/oauth/authorize?state=abc"), opened)
        assertEquals(listOf(25L, 25L), delays)
        assertEquals(3, transport.requests.count { it.path == "/api/auth/oauth/exchange" })
        transport.requests.filter { it.path == "/api/auth/oauth/exchange" }.forEach { request ->
            assertEquals("t1", request.json["transactionId"]?.jsonPrimitive?.content)
            assertEquals(deterministicPkce.verifier, request.json["verifier"]?.jsonPrimitive?.content)
        }
    }

    @Test
    fun `login exchange returns a redacted session`() = runBlocking {
        var exchanges = 0
        val transport = RecordingTransport { _, path, _ ->
            when (path) {
                "/api/auth/oauth/mal/start" -> startResponse(provider = "mal")
                "/api/auth/oauth/exchange" -> {
                    exchanges += 1
                    if (exchanges == 1) {
                        CaliumTrackingHttpResponse(200, """{"pending":true}""")
                    } else {
                        CaliumTrackingHttpResponse(
                            200,
                            """{"success":true,"token":"secret-token","user":{"id":"u1","username":"ed","displayName":"Edward"}}""",
                        )
                    }
                }
                else -> error("unexpected $path")
            }
        }
        val flow = CaliumOAuthFlow(
            api = CaliumOAuthApi(transport),
            pollPolicy = CaliumOAuthPollPolicy(maxAttempts = 3, intervalMs = 1),
            delayForPoll = {},
            pkce = { deterministicPkce },
        )

        val result = flow.login(CaliumTrackingProvider.MAL) { true }

        val session = assertIs<CaliumTrackingResult.Success<CaliumOAuthSession>>(result).value
        assertEquals("secret-token", session.token)
        assertEquals("ed", session.user.username)
        assertFalse("secret-token" in session.toString())
    }

    @Test
    fun `start failure maps the server error code`() = runBlocking {
        val transport = RecordingTransport { _, _, _ ->
            CaliumTrackingHttpResponse(503, """{"error":"integration_not_configured"}""")
        }
        val flow = CaliumOAuthFlow(
            api = CaliumOAuthApi(transport),
            pkce = { deterministicPkce },
        )

        val result = assertIs<CaliumTrackingResult.Failure>(
            flow.link(CaliumTrackingProvider.ANILIST) { true },
        )
        assertEquals(CaliumTrackingErrorCode.NOT_CONFIGURED, result.error.code)
        assertEquals(503, result.error.status)
    }

    @Test
    fun `authorization URL must stay on the provider or loopback host`() = runBlocking {
        val transport = RecordingTransport { _, _, _ ->
            CaliumTrackingHttpResponse(
                200,
                """{"authorizationUrl":"https://evil.example/oauth?state=x","transactionId":"t1"}""",
            )
        }
        val api = CaliumOAuthApi(transport)
        val error = try {
            api.start(
                provider = CaliumTrackingProvider.ANILIST,
                intent = CaliumTrackingIntent.LINK,
                challenge = deterministicPkce.challenge,
            )
            null
        } catch (error: CaliumTrackingException) {
            error
        }
        assertEquals(CaliumTrackingErrorCode.INVALID_RESPONSE, error?.code)
    }


    @Test
    fun `authorization URL userinfo cannot spoof the provider host`() = runBlocking {
        val transport = RecordingTransport { _, _, _ ->
            CaliumTrackingHttpResponse(
                200,
                """{"authorizationUrl":"https://anilist.co@evil.example/oauth?state=x","transactionId":"t1"}""",
            )
        }
        val api = CaliumOAuthApi(transport)
        val error = try {
            api.start(
                provider = CaliumTrackingProvider.ANILIST,
                intent = CaliumTrackingIntent.LINK,
                challenge = deterministicPkce.challenge,
            )
            null
        } catch (error: CaliumTrackingException) {
            error
        }
        assertEquals(CaliumTrackingErrorCode.INVALID_RESPONSE, error?.code)
    }

    @Test
    fun `loopback http authorization URL is accepted for the local fixture`() = runBlocking {
        val transport = RecordingTransport { _, _, _ ->
            CaliumTrackingHttpResponse(
                200,
                """{"authorizationUrl":"http://localhost:3000/api/auth/oauth/mal/authorize?state=x","transactionId":"t2"}""",
            )
        }
        val api = CaliumOAuthApi(transport)
        val start = api.start(
            provider = CaliumTrackingProvider.MAL,
            intent = CaliumTrackingIntent.LINK,
            challenge = deterministicPkce.challenge,
        )
        assertEquals("t2", start.transactionId)
    }

    @Test
    fun `failed browser open cancels the transaction`() = runBlocking {
        val transport = RecordingTransport { _, path, _ ->
            when (path) {
                "/api/auth/oauth/anilist/start" -> startResponse()
                "/api/auth/oauth/exchange" -> CaliumTrackingHttpResponse(200, """{"cancelled":true}""")
                else -> error("unexpected $path")
            }
        }
        val flow = CaliumOAuthFlow(
            api = CaliumOAuthApi(transport),
            pkce = { deterministicPkce },
        )

        val result = assertIs<CaliumTrackingResult.Failure>(
            flow.link(CaliumTrackingProvider.ANILIST) { false },
        )
        assertEquals(CaliumTrackingErrorCode.NETWORK, result.error.code)
        val cancel = transport.requests.last()
        assertEquals("true", cancel.json["cancel"]?.jsonPrimitive?.boolean?.toString())
    }

    @Test
    fun `mapping requires explicit confirmation before any request`() = runBlocking {
        val transport = RecordingTransport { _, _, _ -> error("no request expected") }
        val api = CaliumTrackingApi(transport)
        val error = try {
            api.saveEntry(
                CaliumTrackingEntryCreate(
                    title = "One Piece",
                    sourceId = "anime-1",
                    malId = 21,
                ),
            )
            null
        } catch (error: CaliumTrackingException) {
            error
        }

        assertEquals(CaliumTrackingErrorCode.MAPPING_CONFIRMATION_REQUIRED, error?.code)
        assertTrue(transport.requests.isEmpty())
    }

    @Test
    fun `transaction toString hides the verifier`() {
        val transaction = CaliumOAuthTransaction(
            start = CaliumOAuthStart(
                provider = CaliumTrackingProvider.MAL,
                intent = CaliumTrackingIntent.LINK,
                authorizationUrl = "https://myanimelist.net/v1/oauth2/authorize?state=x",
                transactionId = "t9",
            ),
            verifier = "V".repeat(43),
        )

        assertFalse("V".repeat(43) in transaction.toString())
        assertTrue("<redacted>" in transaction.toString())
    }

    private fun startTransport(): RecordingTransport = RecordingTransport { _, path, _ ->
        if (path == "/api/auth/oauth/anilist/start") {
            startResponse()
        } else {
            error("unexpected $path")
        }
    }

    private fun startResponse(provider: String = "anilist"): CaliumTrackingHttpResponse =
        CaliumTrackingHttpResponse(
            200,
            """{"authorizationUrl":"https://${if (provider == "mal") "myanimelist.net" else "anilist.co"}/api/v2/oauth/authorize?state=abc","transactionId":"t1","expiresAt":"2026-11-27T12:00:00.000Z"}""",
        )
}
