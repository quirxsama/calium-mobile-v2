package com.nuvio.app.core.calium

import io.ktor.http.URLProtocol
import io.ktor.http.Url
import io.ktor.http.encodeURLParameter

/**
 * Client side of the Calium backend asset proxy (`/api/anizium/asset?url=`).
 *
 * The host allowlist and the accepted URL shape mirror
 * `Calium/src/lib/anizium/asset-proxy.ts`; the proxy re-validates each request, so this only
 * builds URLs the backend already accepts. Anything outside that allowlist is left alone: a
 * provider signed URL or a foreign CDN must never be funnelled through the proxy.
 */
internal object CaliumAniziumAssetProxy {
    const val PATH: String = "/api/anizium/asset"

    /**
     * Exact backend allowlist. Subdomains of these hosts are accepted by the backend too, which
     * is why [isAllowedHost] matches on the dotted suffix.
     */
    private val allowedHosts = setOf(
        "anizium.co",
        "anizium.com",
        "anizium.net",
        "anizium.org",
        "aniziumserver.sbs",
        "aniziumserver.site",
    )

    /**
     * Playback manifests and segments are never proxied. The asset proxy streams raw bytes and
     * does not rewrite playlist entries, so proxying them would break playback
     * (`episode/route.ts` applies the same limit server side).
     */
    private val playbackExtensions = setOf("m3u8", "mpd", "ts", "m4s", "key")

    /**
     * The origin-relative proxy URL for [raw], or null when [raw] is not a known Anizium asset.
     *
     * Returns null for anything already proxied, so resolving twice cannot nest proxies.
     */
    fun proxyPathOrNull(raw: String): String? {
        val url = runCatching { Url(raw) }.getOrNull() ?: return null
        if (url.protocol != URLProtocol.HTTP && url.protocol != URLProtocol.HTTPS) return null
        if (!url.user.isNullOrEmpty() || !url.password.isNullOrEmpty()) return null
        if (!isAllowedHost(url.host)) return null
        if (url.encodedPath == PATH) return null
        if (isPlaybackAsset(url.encodedPath)) return null
        return "$PATH?url=${raw.encodeURLParameter(spaceToPlus = false)}"
    }

    fun isAllowedHost(host: String): Boolean {
        val candidate = host.lowercase()
        return allowedHosts.any { allowed ->
            candidate == allowed || candidate.endsWith(".$allowed")
        }
    }

    private fun isPlaybackAsset(path: String): Boolean {
        val segment = path.substringAfterLast('/')
        val extension = segment.substringAfterLast('.', missingDelimiterValue = "").lowercase()
        return extension in playbackExtensions
    }
}
