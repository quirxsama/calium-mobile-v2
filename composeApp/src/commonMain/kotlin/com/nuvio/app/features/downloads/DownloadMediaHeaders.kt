package com.nuvio.app.features.downloads

/**
 * Header policy for Calium media requests.
 *
 * Calium's content transport authenticates with its own session (API bearer /
 * cookie), but media URLs are self-authenticating. Nothing credential-like may
 * therefore travel from the provider or the persisted item to a media URL.
 *
 * Only a small, explicit media allowlist survives. When a refreshed URL moves
 * to another origin, origin-bound headers (Referer/Origin) are dropped as well.
 * Requests to the same origin keep the approved headers unchanged.
 */
internal object DownloadMediaHeaders {
    private val approvedMediaHeaders = setOf(
        "user-agent",
        "accept",
        "accept-language",
        "referer",
        "origin",
    )

    private val originBoundHeaders = setOf("referer", "origin")

    fun forCalium(headers: Map<String, String>, crossOrigin: Boolean): Map<String, String> {
        if (headers.isEmpty()) return headers
        return headers.filterKeys { rawKey ->
            val key = rawKey.trim().lowercase()
            key in approvedMediaHeaders && (!crossOrigin || key !in originBoundHeaders)
        }
    }

    fun sameOrigin(first: String, second: String): Boolean {
        val firstOrigin = originOf(first) ?: return false
        val secondOrigin = originOf(second) ?: return false
        return firstOrigin == secondOrigin
    }

    /**
     * Origin without relying on a platform URL parser: scheme + host + port,
     * with default ports normalized. Null means "unknown", which callers must
     * treat as cross-origin.
     */
    fun originOf(url: String): String? {
        val trimmed = url.trim()
        val schemeEnd = trimmed.indexOf("://")
        if (schemeEnd <= 0) return null
        val scheme = trimmed.substring(0, schemeEnd).lowercase()
        if (scheme != "http" && scheme != "https") return null

        val authority = trimmed.substring(schemeEnd + 3)
            .substringBefore('/')
            .substringBefore('?')
            .substringBefore('#')
            .substringAfterLast('@')
        if (authority.isBlank()) return null

        val host: String
        val rawPort: String?
        if (authority.startsWith("[")) {
            val closing = authority.indexOf(']')
            if (closing < 0) return null
            host = authority.substring(0, closing + 1)
            rawPort = authority.substring(closing + 1).removePrefix(":").takeIf { it.isNotEmpty() }
        } else {
            host = authority.substringBefore(':')
            rawPort = authority.substringAfter(':', missingDelimiterValue = "").takeIf { it.isNotEmpty() }
        }
        if (host.isBlank() || host == "]") return null

        val port = rawPort ?: if (scheme == "https") "443" else "80"
        if (port.any { !it.isDigit() }) return null
        return "$scheme://${host.lowercase()}:$port"
    }
}
