package com.nuvio.app.core.calium

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class CaliumEnvironmentHostTest {
    @Test
    fun `release origin is explicit https calium`() {
        val env = CaliumEnvironment.release("https://calium.fun")
        assertEquals("https://calium.fun", env.apiOrigin)
        assertEquals("wss://calium.fun", env.wsOrigin)
        assertNull(env.mediaOrigin)
        assertTrue(env.isReleased)
        assertTrue(env.isApiOrigin("https://calium.fun/api/auth/me"))
        assertFalse(env.isApiOrigin("https://anizium.co/api/auth/me"))
    }

    @Test
    fun `release rejects missing invalid or upstream origins`() {
        listOf(
            "",
            "http://calium.fun",
            "https://anizium.co",
            "https://supabase.co",
            "https://stremio.com",
            "https://calium.fun@evil.example",
            "https://calium.fun/path",
            "https://calium.fun?token=x",
            "https://localhost",
        ).forEach { origin ->
            try {
                CaliumEnvironment.release(origin)
                fail("release must reject: $origin")
            } catch (_: IllegalArgumentException) {
                // expected
            }
        }
    }

    @Test
    fun `debug fixture keeps backend and media origins separate`() {
        val env = CaliumEnvironment.debugFixtureForEmulator()
        assertEquals("http://10.0.2.2:3131", env.apiOrigin)
        assertEquals("ws://10.0.2.2:3131", env.wsOrigin)
        assertEquals("http://10.0.2.2:8123", env.mediaOrigin)
        assertTrue(env.isApiOrigin("http://10.0.2.2:3131/api/anizium/latest"))
        assertTrue(env.isMediaOrigin("http://10.0.2.2:8123/media/ep1.mp4"))
        assertFalse(env.isApiOrigin("http://10.0.2.2:8123/media/ep1.mp4"))
        assertFalse(env.isMediaOrigin("http://10.0.2.2:3131/api/auth/me"))
    }

    @Test
    fun `debug fixture rejects non-fixture ports and hosts`() {
        try {
            CaliumEnvironment.debugFixture(
                apiOrigin = "http://127.0.0.1:9999",
                mediaOrigin = "http://127.0.0.1:8123",
            )
            fail("unexpected port must be rejected")
        } catch (_: IllegalArgumentException) {
        }

        try {
            CaliumEnvironment.debugFixture(
                apiOrigin = "http://192.168.1.5:3131",
                mediaOrigin = "http://127.0.0.1:8123",
            )
            fail("non fixture host must be rejected")
        } catch (_: IllegalArgumentException) {
        }
    }

    @Test
    fun `media resolver joins fixture paths without adding credentials`() {
        val env = CaliumEnvironment.debugFixtureForEmulator()
        val resolver = CaliumMediaUrlResolver(env)
        assertEquals("http://10.0.2.2:8123/media/ep1.mp4", resolver.resolve("/media/ep1.mp4"))
        assertEquals("http://10.0.2.2:8123/media/ep1.mp4", resolver.resolve("media/ep1.mp4"))
        assertEquals(
            "http://10.0.2.2:8123/media/ep1.mp4",
            resolver.resolve("http://10.0.2.2:8123/media/ep1.mp4"),
        )
        try {
            resolver.resolve("https://cdn.example/ep1.mp4")
            fail("debug fixtures must stay on the fixture media origin")
        } catch (_: IllegalArgumentException) {
        }
    }

    @Test
    fun `media resolver rejects Calium credentials in a media URL`() {
        val resolver = CaliumMediaUrlResolver(CaliumEnvironment.debugFixtureForEmulator())
        try {
            resolver.resolve("http://10.0.2.2:8123/media/ep1.mp4?calium_session=secret")
            fail("credential query must be rejected")
        } catch (_: IllegalArgumentException) {
        }
    }

    @Test
    fun `release resolves relative media on the configured origin and requires https media`() {
        val resolver = CaliumMediaUrlResolver(CaliumEnvironment.release("https://calium.fun"))
        assertEquals(
            "https://calium.fun/api/anizium/asset?url=https%3A%2F%2Fanizium.co%2Fposter.jpg",
            resolver.resolve("/api/anizium/asset?url=https%3A%2F%2Fanizium.co%2Fposter.jpg"),
        )
        assertEquals("https://calium.fun/media/ep1.mp4", resolver.resolve("/media/ep1.mp4"))
        assertEquals(
            "https://cdn.example/ep1.mp4",
            resolver.resolve("https://cdn.example/ep1.mp4"),
        )
        try {
            resolver.resolve("http://cdn.example/ep1.mp4")
            fail("release media must use HTTPS")
        } catch (_: IllegalArgumentException) {
        }
    }
}
