package com.nuvio.app.core.calium

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Contract fence for [CaliumPublicImageCachePolicy].
 *
 * Provenance source: `Calium/next.config.ts` → `images.remotePatterns` describes the public
 * image CDNs the Calium backend itself allows. Only those hosts are eligible for the bounded
 * default cache; Anizium artwork stays behind `/api/anizium/asset`, which owns the upstream
 * access headers, and video/manifest URLs are never touched.
 *
 * The suite also pins the "public exchange only" gates: authenticated/personalised requests and
 * responses, restrictive caller directives, unsafe `Vary`, signed URLs and unverifiable
 * redirects must all fall back to the provider's own headers.
 *
 * These tests make no network call.
 */
class CaliumPublicImageCachePolicyTest {

    private fun seconds(
        url: String,
        statusCode: Int = 200,
        callerHeaders: Map<String, List<String>> = emptyMap(),
        responseHeaders: Map<String, List<String>> = mapOf(
            "Content-Type" to listOf("image/webp"),
        ),
        redirectVerified: Boolean = true,
    ): Long? = CaliumPublicImageCachePolicy.cacheSecondsFor(
        url = url,
        statusCode = statusCode,
        callerHeaders = callerHeaders,
        responseHeaders = responseHeaders,
        redirectVerified = redirectVerified,
    )

    private fun withResponse(
        url: String,
        vararg headers: Pair<String, String>,
        statusCode: Int = 200,
        callerHeaders: Map<String, List<String>> = emptyMap(),
        redirectVerified: Boolean = true,
    ): Long? = seconds(
        url = url,
        statusCode = statusCode,
        callerHeaders = callerHeaders,
        responseHeaders = buildMap {
            put("Content-Type", listOf("image/webp"))
            headers.forEach { (name, value) -> put(name, listOf(value)) }
        },
        redirectVerified = redirectVerified,
    )

    @Test
    fun `verified public image hosts get a bounded default when the provider sends no headers`() {
        val urls = listOf(
            "https://image.tmdb.org/t/p/w500/poster.jpg",
            "https://i.imgur.com/abc123.png",
            "https://cdn-images.dzcdn.net/images/cover/abc/1000x1000.jpg",
            "https://e-cdns-images.dzcdn.net/images/artist/abc/500x500.jpg",
            "https://is1-ssl.mzstatic.com/image/thumb/abc/500x500bb.webp",
            "https://cdn.animethemes.moe/video/abc.webp",
            "https://s4.anilist.co/file/anilistcdn/media/anime/cover/large/abc.jpg",
            "https://cdn.myanimelist.net/images/anime/1/1.webp",
        )
        urls.forEach { url ->
            assertEquals(
                CaliumPublicImageCachePolicy.DEFAULT_MAX_AGE_SECONDS,
                seconds(url),
                "no bounded default for $url",
            )
        }
    }

    @Test
    fun `anizium artwork is never cached by this policy`() {
        listOf(
            "https://anizium.co/poster.jpg",
            "https://cdn.anizium.co/images/poster.jpg",
            "https://aniziumserver.sbs/poster.webp",
            // The backend proxy path is Calium traffic, not a public provider asset.
            "https://calium.fun/api/anizium/asset?url=https%3A%2F%2Fanizium.co%2Fposter.jpg",
        ).forEach { url ->
            assertNull(seconds(url), "protected asset was re-cached: $url")
        }
    }

    @Test
    fun `explicit provider freshness always wins`() {
        val url = "https://image.tmdb.org/t/p/w500/poster.jpg"
        listOf(
            "public, max-age=3600",
            "max-age=0, must-revalidate",
            "public, max-age=60, s-maxage=60",
            "public, s-maxage=120",
            "no-store",
            "no-cache",
            "private, max-age=600",
        ).forEach { header ->
            assertNull(withResponse(url, "Cache-Control" to header), "header was overridden: $header")
        }
        assertNull(withResponse(url, "Expires" to "Wed, 21 Oct 2037 07:28:00 GMT"))
        assertNull(withResponse(url, "Pragma" to "no-cache"))
    }

    @Test
    fun `bare directives without a lifetime still receive the bounded default`() {
        val url = "https://image.tmdb.org/t/p/w500/poster.jpg"
        assertEquals(
            CaliumPublicImageCachePolicy.DEFAULT_MAX_AGE_SECONDS,
            withResponse(url, "Cache-Control" to "public"),
        )
        assertEquals(
            CaliumPublicImageCachePolicy.DEFAULT_MAX_AGE_SECONDS,
            withResponse(url, "Cache-Control" to "public, must-revalidate"),
        )
    }

    @Test
    fun `authenticated requests are never given a synthetic lifetime`() {
        val url = "https://image.tmdb.org/t/p/w500/poster.jpg"
        listOf(
            "Authorization",
            "authorization",
            "Cookie",
            "Proxy-Authorization",
            "Proxy-Authenticate",
            "X-Api-Key",
            "Api-Key",
        ).forEach { name ->
            assertNull(
                seconds(url, callerHeaders = mapOf(name to listOf("secret"))),
                "credential header was ignored: $name",
            )
        }
    }

    @Test
    fun `caller cache restrictions are respected`() {
        val url = "https://image.tmdb.org/t/p/w500/poster.jpg"
        listOf(
            "no-store",
            "no-cache",
            "private",
            "max-age=0",
            "public, max-age=0",
        ).forEach { directive ->
            assertNull(
                seconds(url, callerHeaders = mapOf("Cache-Control" to listOf(directive))),
                "request directive was ignored: $directive",
            )
        }
        assertNull(
            seconds(url, callerHeaders = mapOf("Pragma" to listOf("no-cache"))),
        )
    }

    @Test
    fun `personalised responses are never cached`() {
        val url = "https://image.tmdb.org/t/p/w500/poster.jpg"
        listOf(
            "Set-Cookie",
            "Authentication-Info",
            "Proxy-Authenticate",
            "WWW-Authenticate",
        ).forEach { name ->
            assertNull(
                withResponse(url, name to "x"),
                "personal response header was ignored: $name",
            )
        }
    }

    @Test
    fun `only negotiation-safe Vary values are accepted`() {
        val url = "https://image.tmdb.org/t/p/w500/poster.jpg"
        assertEquals(
            CaliumPublicImageCachePolicy.DEFAULT_MAX_AGE_SECONDS,
            withResponse(url, "Vary" to "Accept-Encoding"),
        )
        assertEquals(
            CaliumPublicImageCachePolicy.DEFAULT_MAX_AGE_SECONDS,
            withResponse(url, "Vary" to "Accept-Encoding, Accept"),
        )
        listOf(
            "*",
            "Cookie",
            "Authorization",
            "Origin",
            "User-Agent",
            "Accept-Encoding, Cookie",
            "Accept, *",
        ).forEach { vary ->
            assertNull(withResponse(url, "Vary" to vary), "unsafe Vary accepted: $vary")
        }
    }

    @Test
    fun `a response whose final URL is not proven is never cached`() {
        val url = "https://image.tmdb.org/t/p/w500/poster.jpg"
        assertNull(seconds(url, redirectVerified = false))
    }

    @Test
    fun `signed or credential bearing query strings are never cached`() {
        val url = "https://image.tmdb.org/t/p/w500/poster.jpg"
        listOf(
            "?token=abc",
            "?access_token=abc",
            "?refresh_token=abc",
            "?calium_session=abc",
            "?authorization=abc",
            "?jwt=abc",
            "?api_key=abc",
            "?apikey=abc",
            "?signature=abc",
            "?sig=abc",
            "?expires=1700000000",
            "?policy=abc",
            "?key-pair-id=abc",
            "?x-amz-signature=abc",
            "?x-amz-credential=abc",
        ).forEach { query ->
            assertNull(seconds("$url$query"), "credential query was cached: $query")
        }
        // A non-credential tracking query still names a plain public image.
        assertEquals(
            CaliumPublicImageCachePolicy.DEFAULT_MAX_AGE_SECONDS,
            seconds("$url?width=500"),
        )
    }

    @Test
    fun `non image assets and non image responses are skipped`() {
        assertNull(seconds("https://image.tmdb.org/t/p/w500/poster.json"))
        assertNull(seconds("https://image.tmdb.org/t/p/w500/subtitle.vtt"))
        assertNull(seconds("https://cdn.myanimelist.net/video/ep1.m3u8"))
        assertNull(
            seconds(
                "https://image.tmdb.org/t/p/w500/poster.jpg",
                responseHeaders = mapOf("Content-Type" to listOf("text/html")),
            ),
        )
        assertNull(
            seconds(
                "https://image.tmdb.org/t/p/w500/poster.jpg",
                responseHeaders = mapOf("Content-Type" to listOf("application/json")),
            ),
        )
        // A missing content type is tolerated: several CDNs omit it for images.
        assertEquals(
            CaliumPublicImageCachePolicy.DEFAULT_MAX_AGE_SECONDS,
            seconds(
                "https://image.tmdb.org/t/p/w500/poster.jpg",
                responseHeaders = emptyMap(),
            ),
        )
    }

    @Test
    fun `unknown and lookalike hosts are not eligible`() {
        listOf(
            "https://evil.example/poster.jpg",
            "https://image.tmdb.org.evil.example/poster.jpg",
            "https://notimage.tmdb.org/poster.jpg",
            "https://anilist.co.evil.example/poster.jpg",
            "https://mzstatic.com.evil.example/poster.jpg",
        ).forEach { url ->
            assertNull(seconds(url), "foreign host was eligible: $url")
        }
    }

    @Test
    fun `insecure and malformed urls are not eligible`() {
        listOf(
            "http://image.tmdb.org/t/p/w500/poster.jpg",
            "//image.tmdb.org/t/p/w500/poster.jpg",
            "https://user:secret@image.tmdb.org/t/p/w500/poster.jpg",
            "https://user@image.tmdb.org/t/p/w500/poster.jpg",
            "https:///t/p/w500/poster.jpg",
            "https://image.tmdb.org/t/p/w500/a\\b.jpg",
            "https://image.tmdb.org/t/p/w500/a\nb.jpg",
            "https://image.tmdb.org:8443/t/p/w500/poster.jpg",
            "https://image.tmdb.org:8443.evil/t/p/w500/poster.jpg",
        ).forEach { url ->
            assertNull(seconds(url), "malformed url was eligible: $url")
        }
    }

    @Test
    fun `only a full successful response is cacheable`() {
        val url = "https://image.tmdb.org/t/p/w500/poster.jpg"
        listOf(201, 204, 206, 301, 304, 400, 403, 404, 429, 500, 502, 503, 504).forEach { status ->
            assertNull(seconds(url, statusCode = status), "status $status was cached")
        }
    }

    @Test
    fun `synthesized header preserves non lifetime provider directives`() {
        val seconds = CaliumPublicImageCachePolicy.DEFAULT_MAX_AGE_SECONDS
        assertEquals(
            "public, max-age=$seconds",
            CaliumPublicImageCachePolicy.cacheControlValueFor(null, seconds),
        )
        assertEquals(
            "public, max-age=$seconds",
            CaliumPublicImageCachePolicy.cacheControlValueFor("   ", seconds),
        )
        assertEquals(
            "public, stale-while-revalidate=600, max-age=$seconds",
            CaliumPublicImageCachePolicy.cacheControlValueFor(
                "public, stale-while-revalidate=600",
                seconds,
            ),
        )
        assertEquals(
            "public, must-revalidate, max-age=$seconds",
            CaliumPublicImageCachePolicy.cacheControlValueFor("must-revalidate", seconds),
        )
    }

    @Test
    fun `default freshness is bounded`() {
        assertTrue(
            CaliumPublicImageCachePolicy.DEFAULT_MAX_AGE_SECONDS in
                1..CaliumPublicImageCachePolicy.MAX_MAX_AGE_SECONDS,
        )
        assertEquals(86_400L, CaliumPublicImageCachePolicy.DEFAULT_MAX_AGE_SECONDS)
        assertEquals(604_800L, CaliumPublicImageCachePolicy.MAX_MAX_AGE_SECONDS)
    }

    @Test
    fun `eligibility matches the route decision used by the cache strategy`() {
        assertTrue(
            CaliumPublicImageCachePolicy.isEligibleUrl(
                "https://image.tmdb.org/t/p/w185/profile.jpg",
            ),
        )
        assertTrue(
            !CaliumPublicImageCachePolicy.isEligibleUrl(
                "https://anizium.co/poster.jpg",
            ),
        )
    }
}
