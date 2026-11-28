package com.nuvio.app.features.downloads

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DownloadMediaHeadersTest {
    @Test
    fun `origin normalizes scheme host and default port`() {
        assertEquals("https://cdn.example:443", DownloadMediaHeaders.originOf("https://cdn.example/a/b?x=1"))
        assertEquals("http://127.0.0.1:8123", DownloadMediaHeaders.originOf("HTTP://127.0.0.1:8123/media/a.mp4"))
        assertEquals("https://cdn.example:8443", DownloadMediaHeaders.originOf("https://user:pass@cdn.example:8443/x"))
        assertEquals("https://[::1]:443", DownloadMediaHeaders.originOf("https://[::1]/x"))
        assertNull(DownloadMediaHeaders.originOf("/relative/path"))
        assertNull(DownloadMediaHeaders.originOf("ftp://cdn.example/x"))
    }

    @Test
    fun `same origin ignores path and query but not scheme or port`() {
        assertTrue(DownloadMediaHeaders.sameOrigin("https://cdn.example/a?t=1", "https://cdn.example/b?t=2"))
        assertFalse(DownloadMediaHeaders.sameOrigin("https://cdn.example/a", "http://cdn.example/a"))
        assertFalse(DownloadMediaHeaders.sameOrigin("https://cdn.example/a", "https://cdn.example:8443/a"))
        assertFalse(DownloadMediaHeaders.sameOrigin("https://cdn.example/a", "not a url"))
    }

    @Test
    fun `same origin keeps only approved media headers`() {
        val headers = mapOf(
            "User-Agent" to "nuvio",
            "Accept" to "*/*",
            "Accept-Language" to "tr",
            "Referer" to "https://calium.fun/",
            "Origin" to "https://calium.fun",
            "Authorization" to "Bearer calium-api",
            "Cookie" to "calium_session=secret",
            "user-session" to "api-session",
            "X-Api-Key" to "key",
        )

        assertEquals(
            mapOf(
                "User-Agent" to "nuvio",
                "Accept" to "*/*",
                "Accept-Language" to "tr",
                "Referer" to "https://calium.fun/",
                "Origin" to "https://calium.fun",
            ),
            DownloadMediaHeaders.forCalium(headers, crossOrigin = false),
        )
    }

    @Test
    fun `cross origin also drops origin bound headers`() {
        val headers = mapOf(
            "User-Agent" to "nuvio",
            "Accept" to "*/*",
            "Referer" to "https://calium.fun/",
            "Origin" to "https://calium.fun",
            "Authorization" to "Bearer calium-api",
            "Cookie" to "calium_session=secret",
        )

        assertEquals(
            mapOf("User-Agent" to "nuvio", "Accept" to "*/*"),
            DownloadMediaHeaders.forCalium(headers, crossOrigin = true),
        )
    }
}
