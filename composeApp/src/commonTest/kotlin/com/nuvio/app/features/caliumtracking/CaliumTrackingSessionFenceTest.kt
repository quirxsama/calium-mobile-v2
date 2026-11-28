package com.nuvio.app.features.caliumtracking

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class CaliumTrackingSessionFenceTest {
    @Test
    fun `fenced request uses the captured token`() = runBlocking<Unit> {
        var current = CaliumTrackingSessionFence("a", "token-a")
        val seen = mutableListOf<String?>()
        val transport = object : CaliumTrackingTransport {
            override suspend fun execute(
                method: CaliumTrackingHttpMethod,
                path: String,
                body: String?,
            ): CaliumTrackingHttpResponse = error("unfenced call")

            override suspend fun executeFenced(
                method: CaliumTrackingHttpMethod,
                path: String,
                body: String?,
                fence: CaliumTrackingSessionFence?,
            ): CaliumTrackingHttpResponse {
                seen += fence?.token
                return CaliumTrackingHttpResponse(
                    200,
                    """{"connections":[],"entries":[],"conflicts":[]}""",
                )
            }
        }
        val api = CaliumTrackingApi(
            transport = transport,
            sessionSource = CaliumTrackingSessionSource { current },
        )
        val fence = current

        assertIs<CaliumTrackingSnapshot>(api.snapshot(fence))
        assertEquals(listOf<String?>("token-a"), seen)
    }

    @Test
    fun `account switch after capture is dropped before dispatch`() = runBlocking<Unit> {
        var current: CaliumTrackingSessionFence? = CaliumTrackingSessionFence("a", "token-a")
        val calls = mutableListOf<String?>()
        val transport = object : CaliumTrackingTransport {
            override suspend fun execute(
                method: CaliumTrackingHttpMethod,
                path: String,
                body: String?,
            ): CaliumTrackingHttpResponse = error("unfenced call")

            override suspend fun executeFenced(
                method: CaliumTrackingHttpMethod,
                path: String,
                body: String?,
                fence: CaliumTrackingSessionFence?,
            ): CaliumTrackingHttpResponse {
                calls += fence?.token
                return CaliumTrackingHttpResponse(
                    200,
                    """{"connections":[],"entries":[],"conflicts":[]}""",
                )
            }
        }
        val api = CaliumTrackingApi(
            transport = transport,
            sessionSource = CaliumTrackingSessionSource { current },
        )
        val fence = current!!
        current = CaliumTrackingSessionFence("b", "token-b")

        val error = try {
            api.snapshot(fence)
            null
        } catch (error: CaliumTrackingException) {
            error
        }

        assertEquals(CaliumTrackingErrorCode.CANCELLED, error?.code)
        assertTrue(calls.isEmpty())
    }


    @Test
    fun `switch during dispatch drops the response`() = runBlocking<Unit> {
        var current: CaliumTrackingSessionFence? = CaliumTrackingSessionFence("a", "token-a")
        val transport = object : CaliumTrackingTransport {
            override suspend fun execute(
                method: CaliumTrackingHttpMethod,
                path: String,
                body: String?,
            ): CaliumTrackingHttpResponse = error("unfenced call")

            override suspend fun executeFenced(
                method: CaliumTrackingHttpMethod,
                path: String,
                body: String?,
                fence: CaliumTrackingSessionFence?,
            ): CaliumTrackingHttpResponse {
                current = CaliumTrackingSessionFence("b", "token-b")
                return CaliumTrackingHttpResponse(
                    200,
                    """{"connections":[],"entries":[],"conflicts":[]}""",
                )
            }
        }
        val api = CaliumTrackingApi(
            transport = transport,
            sessionSource = CaliumTrackingSessionSource { current },
        )
        val fence = current!!

        val error = try {
            api.snapshot(fence)
            null
        } catch (error: CaliumTrackingException) {
            error
        }

        assertEquals(CaliumTrackingErrorCode.CANCELLED, error?.code)
    }

    @Test
    fun `session fence hides the token in toString`() {
        val fence = CaliumTrackingSessionFence("a", "secret-token")
        assertEquals(false, "secret-token" in fence.toString())
    }
}
