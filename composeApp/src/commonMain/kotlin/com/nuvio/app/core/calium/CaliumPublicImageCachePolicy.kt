package com.nuvio.app.core.calium

import io.ktor.http.URLProtocol
import io.ktor.http.Url

/**
 * Bounded client cache policy for the public image CDNs that Calium already publishes
 * directly to clients.
 *
 * The Calium backend names these hosts in its own image allowlist
 * (`Calium/next.config.ts` → `images.remotePatterns`), so they are the provenance set: a URL on
 * one of them is a public HTTPS image that the device already loads without the Calium origin,
 * the `calium_session` cookie or any upstream access header.
 *
 * Provenance is only accepted when the whole exchange is public:
 * - the caller's request headers (`Options.httpHeaders`, before Coil adds its own offline
 *   `Cache-Control` orchestration) carry no `Authorization`/`Cookie`/`Proxy-Authorization`/API-key
 *   header and no caller `Cache-Control`/`Pragma` restriction (`no-store`, `no-cache`, `private`,
 *   `max-age=0`);
 * - the response is a plain `200` image with no `Set-Cookie`, no authentication challenge and no
 *   personalising `Vary` (only `Accept` / `Accept-Encoding` variation is allowed);
 * - the final response URL is provably the requested URL, checked by the Coil adapter against the
 *   Ktor call after redirects.
 *
 * Everything else keeps its existing route and caching:
 * - Anizium artwork stays on `/api/anizium/asset`, which centralises the upstream access headers;
 *   it is never made direct or re-cached here.
 * - Video manifests/segments, subtitle files and unknown/foreign hosts are left untouched.
 *
 * The policy never overrides explicit provider freshness. It only supplies a bounded default
 * when the response carries neither `Cache-Control: max-age`/`s-maxage` nor `Expires`, so a CDN
 * that omits caching metadata does not force every launch to re-download the same poster. The
 * default is capped at [MAX_MAX_AGE_SECONDS] so a missing header can never pin artwork forever.
 */
internal object CaliumPublicImageCachePolicy {
    /** One day: long enough to survive normal relaunches, short enough to notice artwork fixes. */
    const val DEFAULT_MAX_AGE_SECONDS: Long = 24L * 60 * 60

    /** Hard ceiling for the defaulted freshness window (seven days). */
    const val MAX_MAX_AGE_SECONDS: Long = 7L * 24 * 60 * 60

    /**
     * Exact hosts from the Calium image allowlist that serve public read-only artwork.
     * `i.imgur.com` covers user-provided avatars; the Deezer hosts cover intro-song artwork.
     * Query-driven resize proxies (for example `wsrv.nl/?url=…`) are deliberately excluded:
     * their path does not name an image, so they stay on the provider's own headers.
     */
    private val exactHosts = setOf(
        "image.tmdb.org",
        "i.imgur.com",
        "cdn-images.dzcdn.net",
        "e-cdns-images.dzcdn.net",
    )

    /** Allowlisted hosts that serve artwork from regional/CDN subdomains. */
    private val suffixHosts = setOf(
        "mzstatic.com",
        "animethemes.moe",
        "anilist.co",
        "myanimelist.net",
    )

    /** Only real image paths are eligible; JSON, playlists and subtitle text are not. */
    private val imageExtensions = setOf("jpg", "jpeg", "png", "webp", "avif", "gif", "svg")

    /** Request headers that prove an authenticated or personalised request. */
    private val requestCredentialHeaders = setOf(
        "authorization",
        "cookie",
        "proxy-authorization",
        "proxy-authenticate",
        "x-api-key",
        "api-key",
    )

    /** Response headers that prove a per-client response. */
    private val responsePersonalHeaders = setOf(
        "set-cookie",
        "authentication-info",
        "proxy-authenticate",
        "www-authenticate",
    )

    /**
     * `Vary` values that describe the same public image for every device. Anything else
     * (`*`, `Cookie`, `Authorization`, `Origin`, `User-Agent`, …) means the stored body may be
     * personalised or negotiated, so no synthetic lifetime is written.
     */
    private val safeVaryTokens = setOf("accept", "accept-encoding")

    /** Signed-URL query names: a lifetime belongs to the signature, not to this policy. */
    private val credentialQueryNames = setOf(
        "calium_session",
        "access_token",
        "refresh_token",
        "authorization",
        "token",
        "jwt",
        "api_key",
        "apikey",
        "secret",
        "password",
        "signature",
        "sig",
        "expires",
        "policy",
        "key-pair-id",
        "x-amz-signature",
        "x-amz-credential",
    )

    private val explicitMaxAge = Regex("""(^|[\s,;])max-age\s*=""", RegexOption.IGNORE_CASE)

    /**
     * Freshness to persist for one response, or null when the response must keep its own
     * headers exactly as received (delegate to the provider and Coil's header-driven strategy).
     *
     * [redirectVerified] must be true only when the adapter proved the body came from [url]
     * itself; an unverifiable redirect keeps the provider's own headers.
     */
    fun cacheSecondsFor(
        url: String,
        statusCode: Int,
        callerHeaders: Map<String, List<String>>,
        responseHeaders: Map<String, List<String>>,
        redirectVerified: Boolean,
    ): Long? {
        if (!redirectVerified) return null
        if (statusCode != 200) return null
        if (!isEligibleUrl(url)) return null
        if (hasAnyHeader(callerHeaders, requestCredentialHeaders)) return null
        if (hasRestrictiveRequestDirective(callerHeaders)) return null
        if (hasAnyHeader(responseHeaders, responsePersonalHeaders)) return null
        if (!hasSafeVary(responseHeaders)) return null

        val contentType = responseHeaders.firstValue("Content-Type")
        if (contentType != null && !contentType.trim().startsWith("image/", ignoreCase = true)) {
            return null
        }

        val cacheControl = responseHeaders.firstValue("Cache-Control")
        if (cacheControl != null) {
            val lowered = cacheControl.lowercase()
            if ("no-store" in lowered || "no-cache" in lowered || "private" in lowered) return null
            // An explicit lifetime, shared or private, is the provider's decision.
            if (explicitMaxAge.containsMatchIn(cacheControl) || "s-maxage" in lowered) return null
        }
        if (containsNoCache(responseHeaders.firstValue("Pragma"))) return null
        if (!responseHeaders.firstValue("Expires").isNullOrBlank()) return null

        return DEFAULT_MAX_AGE_SECONDS.coerceAtMost(MAX_MAX_AGE_SECONDS)
    }

    /**
     * The bounded default merged into any non-lifetime directives the provider already sent, so
     * hints such as `stale-while-revalidate` or `must-revalidate` are preserved instead of being
     * dropped by the synthesized header.
     */
    fun cacheControlValueFor(existing: String?, seconds: Long): String {
        val base = existing?.trim().orEmpty()
        if (base.isEmpty()) return "public, max-age=$seconds"
        val prefix = if ("public" in base.lowercase()) base else "public, $base"
        return "$prefix, max-age=$seconds"
    }

    /**
     * True only for an absolute HTTPS URL on a verified public image CDN whose path names an
     * image file and whose query carries no credential or signed-URL parameter.
     */
    fun isEligibleUrl(raw: String): Boolean {
        val url = parseVerified(raw) ?: return false
        if (!isVerifiedHost(url.host)) return false
        if (url.parameters.names().any { it.lowercase() in credentialQueryNames }) return false
        return imageExtensionOf(url.encodedPath) in imageExtensions
    }

    private fun hasAnyHeader(
        headers: Map<String, List<String>>,
        names: Set<String>,
    ): Boolean = headers.keys.any { it.lowercase() in names }

    private fun hasRestrictiveRequestDirective(headers: Map<String, List<String>>): Boolean {
        val cacheControl = headers.firstValue("Cache-Control")
        if (cacheControl != null) {
            val lowered = cacheControl.lowercase()
            if ("no-store" in lowered || "no-cache" in lowered || "private" in lowered) return true
            if ("max-age=0" in lowered) return true
        }
        return containsNoCache(headers.firstValue("Pragma"))
    }

    private fun hasSafeVary(headers: Map<String, List<String>>): Boolean {
        val values = headers.valuesFor("Vary")
        if (values.isEmpty()) return true
        val tokens = values.flatMap { value -> value.split(',') }
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
        return tokens.isNotEmpty() && tokens.all { it in safeVaryTokens }
    }

    private fun containsNoCache(value: String?): Boolean =
        value?.lowercase()?.contains("no-cache") == true

    private fun isVerifiedHost(host: String): Boolean {
        val candidate = host.lowercase()
        if (candidate in exactHosts) return true
        return suffixHosts.any { allowed ->
            candidate == allowed || candidate.endsWith(".$allowed")
        }
    }

    private fun imageExtensionOf(path: String): String =
        path.substringAfterLast('/')
            .substringAfterLast('.', missingDelimiterValue = "")
            .lowercase()

    private fun Map<String, List<String>>.valuesFor(name: String): List<String> =
        entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value.orEmpty()

    private fun Map<String, List<String>>.firstValue(name: String): String? =
        valuesFor(name).firstOrNull()

    /**
     * Strict absolute-URL parse. Rejects anything a loader must never forward: non-HTTPS
     * schemes, a non-default port, user info, a written authority that disagrees with the parsed
     * host (Ktor turns `https:///a.jpg` into host `a.jpg`), backslashes, raw control characters
     * and Calium session query names.
     */
    private fun parseVerified(raw: String): Url? {
        val value = raw.trim()
        if (value.isEmpty()) return null
        if ('\\' in value) return null
        if (value.any { it < ' ' || it == '\u007F' }) return null
        if (CaliumUrlSafety.hasCaliumSessionQuery(value)) return null

        val url = runCatching { Url(value) }.getOrNull() ?: return null
        if (url.protocol != URLProtocol.HTTPS) return null
        if (url.specifiedPort != 0 && url.specifiedPort != 443) return null
        if (!url.user.isNullOrEmpty() || !url.password.isNullOrEmpty()) return null
        if (url.host.isBlank()) return null

        val authority = value.substringAfter("://", missingDelimiterValue = "")
            .takeWhile { it != '/' && it != '?' && it != '#' }
        if (authority.isBlank()) return null
        if (!authority.substringBefore(':').equals(url.host, ignoreCase = true)) return null
        return url
    }
}
