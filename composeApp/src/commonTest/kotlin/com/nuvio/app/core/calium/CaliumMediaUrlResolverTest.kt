package com.nuvio.app.core.calium

import io.ktor.http.encodeURLParameter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * Contract fence for [CaliumMediaUrlResolver].
 *
 * The Calium backend (`src/lib/anizium/asset-proxy.ts` and `src/lib/anizium/endpoints.ts`)
 * returns artwork, subtitle and MP4 links as origin-relative `/api/anizium/asset?url=` paths, and
 * the Flutter client (`Calium-mobile/lib/core/utils/image_utils.dart`) resolves those against the
 * configured backend. These tests pin the same behaviour without touching the network.
 */
class CaliumMediaUrlResolverTest {
    private val release = CaliumMediaUrlResolver(CaliumEnvironment.release("https://calium.fun"))
    private val fixture = CaliumMediaUrlResolver(CaliumEnvironment.debugFixtureForEmulator())

    @Test
    fun `release resolves backend relative asset paths on the verified origin`() {
        assertEquals(
            "https://calium.fun/api/anizium/asset?url=https%3A%2F%2Fanizium.co%2Fimg%2Fposter.webp",
            release.resolve("/api/anizium/asset?url=https%3A%2F%2Fanizium.co%2Fimg%2Fposter.webp"),
        )
        assertEquals(
            "https://calium.fun/media/ep1.mp4",
            release.resolve("media/ep1.mp4"),
        )
        assertEquals(
            "https://calium.fun/api/anime/intro-song?animeId=1001",
            release.resolve("/api/anime/intro-song?animeId=1001"),
        )
    }

    @Test
    fun `release routes allowlisted anizium assets through the backend proxy`() {
        listOf(
            "https://anizium.co/poster.jpg",
            "https://anizium.com/poster.jpg",
            "https://anizium.net/poster.jpg",
            "https://anizium.org/poster.jpg",
            "https://aniziumserver.sbs/poster.jpg",
            "https://aniziumserver.site/poster.jpg",
            "https://cdn.anizium.co/images/poster.jpg",
        ).forEach { asset ->
            assertEquals(
                "https://calium.fun/api/anizium/asset?url=${asset.encodeURLParameter(spaceToPlus = false)}",
                release.resolve(asset),
                "unexpected resolution for $asset",
            )
        }
    }

    @Test
    fun `plain http anizium assets are proxied so the resolved url is https`() {
        assertEquals(
            "https://calium.fun/api/anizium/asset?url=http%3A%2F%2Fanizium.co%2Fposter.jpg",
            release.resolve("http://anizium.co/poster.jpg"),
        )
    }

    @Test
    fun `signed provider and non anizium urls are preserved byte for byte`() {
        val signedHls =
            "https://cdn.example/anime/ep1/master.m3u8?token=abc&expires=1700000000&signature=deadbeef"
        assertEquals(signedHls, release.resolve(signedHls))

        val signedMp4 = "https://cdn.example/anime/ep1.mp4?jwt=abc&api_key=k"
        assertEquals(signedMp4, release.resolve(signedMp4))

        assertEquals(
            "https://image.tmdb.org/t/p/w500/poster.jpg",
            release.resolve("https://image.tmdb.org/t/p/w500/poster.jpg"),
        )
    }

    @Test
    fun `playback manifests and segments on anizium hosts are never proxied`() {
        listOf(
            "https://aniziumserver.site/hls/ep1/master.m3u8?token=abc",
            "https://aniziumserver.site/hls/ep1/manifest.mpd",
            "https://aniziumserver.site/hls/ep1/seg-1.ts",
            "https://aniziumserver.site/hls/ep1/seg-1.m4s",
            "https://aniziumserver.site/hls/ep1/enc.key",
        ).forEach { playback ->
            assertEquals(playback, release.resolve(playback), "playback url was rewritten: $playback")
        }
    }

    @Test
    fun `proxied urls are not proxied twice`() {
        val proxied =
            "https://calium.fun/api/anizium/asset?url=https%3A%2F%2Fanizium.co%2Fposter.jpg"
        assertEquals(proxied, release.resolve(proxied))
        assertEquals(proxied, release.resolve(release.resolve(proxied)))

        // `ANIZIUM_VIDEO_ORIGIN` makes the backend return an absolute proxy URL on another host.
        val absoluteProxy =
            "https://video.aniziumserver.sbs/api/anizium/asset?url=https%3A%2F%2Fanizium.co%2Fx.mp4"
        assertEquals(absoluteProxy, release.resolve(absoluteProxy))
    }

    @Test
    fun `unknown hosts and lookalike domains are never proxied`() {
        listOf(
            "https://anizium.example.com/poster.jpg",
            "https://notanizium.co/poster.jpg",
            "https://anizium.co.evil.example/poster.jpg",
            "https://anizium.org.example/poster.jpg",
        ).forEach { foreign ->
            assertEquals(foreign, release.resolve(foreign), "foreign host was proxied: $foreign")
        }
    }

    @Test
    fun `absolute urls with user info are rejected, not forwarded`() {
        assertFailsWith<IllegalArgumentException> {
            release.resolve("https://user:secret@anizium.co/poster.jpg")
        }
        assertFailsWith<IllegalArgumentException> {
            release.resolve("https://user@cdn.example/ep1.mp4")
        }
    }

    @Test
    fun `absolute urls must parse with a host and no raw controls or backslash`() {
        listOf(
            "https://",
            "https:///poster.jpg",
            "https://?url=x",
            "https://cdn.example/a\\b.mp4",
            "https://cdn.example/a\u0000b.mp4",
            "https://cdn.example/a\u001Fb.mp4",
        ).forEach { malformed ->
            assertFailsWith<IllegalArgumentException>("malformed url was accepted: $malformed") {
                release.resolve(malformed)
            }
        }
    }

    @Test
    fun `well formed absolute urls with a port query or fragment are preserved`() {
        listOf(
            "https://CDN.Example:8443/ep1.mp4",
            "https://cdn.example/ep1.mp4?token=abc#t=10",
            "https://cdn.example/hls/master.m3u8?policy=p&signature=s",
        ).forEach { wellFormed ->
            assertEquals(wellFormed, release.resolve(wellFormed), "well formed url was rejected")
        }
    }

    @Test
    fun `release refuses plain http media that has no anizium proxy`() {
        assertFailsWith<IllegalArgumentException> {
            release.resolve("http://cdn.example/ep1.mp4")
        }
    }

    @Test
    fun `relative media cannot leave the configured origin`() {
        assertFailsWith<IllegalArgumentException> {
            release.resolve("//evil.example/poster.jpg")
        }
        assertFailsWith<IllegalArgumentException> {
            release.resolve("/\\evil.example/poster.jpg")
        }
        assertFailsWith<IllegalArgumentException> {
            release.resolve("/images/poster copy.jpg")
        }
        assertFailsWith<IllegalArgumentException> {
            release.resolve("/images/poster\u0000.jpg")
        }
    }

    @Test
    fun `relative paths reject encoded separators and dot segments in the path`() {
        listOf(
            "/api%2Fanizium/asset",
            "/api%2fanizium/asset",
            "/media%5Cep1.mp4",
            "/media%5cep1.mp4",
            "/api/../evil.example/poster.jpg",
            "/api/./poster.jpg",
            "/api/%2e%2e/evil.example/poster.jpg",
            "/api/.%2E/poster.jpg",
        ).forEach { traversal ->
            assertFailsWith<IllegalArgumentException>("path was accepted: $traversal") {
                release.resolve(traversal)
            }
        }
    }

    @Test
    fun `relative asset proxy paths keep the nested signed query intact`() {
        // The encoded provider URL owns its own separators, dot segments and signature.
        val path = "/api/anizium/asset?url=https%3A%2F%2Fanizium.co%2Fseason%2F..%2Fep1.mp4%3Ftoken%3Dabc%26expires%3D1700000000"
        assertEquals(
            "https://calium.fun$path",
            release.resolve(path),
        )
        assertEquals(
            "https://calium.fun/media/video/original/1080p.mp4?token=abc",
            release.resolve("/media/video/original/1080p.mp4?token=abc"),
        )
    }

    @Test
    fun `calium session query parameters are refused on media urls`() {
        listOf(
            "https://cdn.example/ep1.mp4?calium_session=secret",
            "https://cdn.example/ep1.mp4?access_token=secret",
            "https://cdn.example/ep1.mp4?refresh_token=secret",
            "https://cdn.example/ep1.mp4?authorization=secret",
        ).forEach { leaked ->
            assertFailsWith<IllegalArgumentException>("session query was accepted: $leaked") {
                release.resolve(leaked)
            }
        }
    }

    @Test
    fun `data image payloads pass through untouched`() {
        val avatar = "data:image/png;base64,iVBORw0KGgo="
        assertEquals(avatar, release.resolve(avatar))
        assertEquals(avatar, fixture.resolve(avatar))
    }

    @Test
    fun `debug fixture keeps media on the fixture origin`() {
        assertEquals(
            "http://10.0.2.2:8123/images/poster.png",
            fixture.resolve("http://10.0.2.2:8123/images/poster.png"),
        )
        assertEquals(
            "http://10.0.2.2:8123/api/anizium/asset?url=https%3A%2F%2Fanizium.co%2Fposter.jpg",
            fixture.resolve("/api/anizium/asset?url=https%3A%2F%2Fanizium.co%2Fposter.jpg"),
        )
        assertEquals(
            "http://10.0.2.2:8123/media/ep1.mp4?token=abc",
            fixture.resolve("/media/ep1.mp4?token=abc"),
        )
        // Fixtures never proxy: a real Anizium origin is not a fixture origin.
        assertFailsWith<IllegalArgumentException> {
            fixture.resolve("https://anizium.co/poster.jpg")
        }
        assertFailsWith<IllegalArgumentException> {
            fixture.resolve("https://cdn.example/ep1.mp4")
        }
    }

    @Test
    fun `release media resolution is idempotent for backend payloads`() {
        val backendPaths = listOf(
            "/api/anizium/asset?url=https%3A%2F%2Fanizium.co%2Fimg%2Fposter.webp",
            "/api/anizium/asset?url=https%3A%2F%2Faniziumserver.site%2Fvideo%2Fep1.mp4",
            "/media/video/original/1080p.mp4",
        )
        backendPaths.forEach { path ->
            val once = release.resolve(path)
            assertEquals(once, release.resolve(once), "second pass changed $path")
        }
    }
}
