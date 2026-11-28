package com.nuvio.app.core.calium

import io.ktor.http.URLBuilder
import io.ktor.http.URLProtocol
import io.ktor.http.Url

/**
 * Calium origin policy.
 *
 * Release builds must pass an explicit Calium HTTPS origin. There is no
 * upstream, Anizium, Supabase or Stremio fallback. Debug fixtures are the only
 * place where plain HTTP is allowed, and they keep the API and media origins
 * separate: the API carries the Calium session, the media origin never does.
 */
sealed interface CaliumEnvironment {
    val mode: Mode
    val apiOrigin: String
    val wsOrigin: String
    val mediaOrigin: String?

    /**
     * Explicit target for content GETs (the anizium endpoints, `/api/anime/intro-song`).
     *
     * Release serves content from the configured API origin. Debug fixtures serve the catalog
     * from the media origin because the fixture backend on 3131 does not proxy it.
     */
    val contentOrigin: String

    /** Only the API origin receives the Calium session; fixture content never does. */
    val contentCarriesSession: Boolean

    val isReleased: Boolean get() = mode == Mode.RELEASE

    fun isApiOrigin(candidate: String): Boolean

    fun isMediaOrigin(candidate: String): Boolean

    enum class Mode { RELEASE, DEBUG_FIXTURE }

    data class Release(
        override val apiOrigin: String,
        override val wsOrigin: String,
    ) : CaliumEnvironment {
        override val mode: Mode = Mode.RELEASE
        override val mediaOrigin: String? = null
        override val contentOrigin: String get() = apiOrigin
        override val contentCarriesSession: Boolean get() = true

        override fun isApiOrigin(candidate: String): Boolean =
            CaliumOriginPolicy.sameOrigin(apiOrigin, candidate)

        override fun isMediaOrigin(candidate: String): Boolean = false
    }

    data class DebugFixture(
        override val apiOrigin: String,
        override val wsOrigin: String,
        override val mediaOrigin: String,
    ) : CaliumEnvironment {
        override val mode: Mode = Mode.DEBUG_FIXTURE
        override val contentOrigin: String get() = mediaOrigin
        override val contentCarriesSession: Boolean get() = false

        override fun isApiOrigin(candidate: String): Boolean =
            CaliumOriginPolicy.sameOrigin(apiOrigin, candidate)

        override fun isMediaOrigin(candidate: String): Boolean =
            CaliumOriginPolicy.sameOrigin(mediaOrigin, candidate)
    }

    companion object {
        const val DEBUG_BACKEND_PORT = 3131
        const val DEBUG_MEDIA_PORT = 8123

        const val EMULATOR_HOST = "10.0.2.2"
        const val LOOPBACK_HOST = "127.0.0.1"

        const val DEBUG_EMULATOR_BACKEND_ORIGIN = "http://$EMULATOR_HOST:$DEBUG_BACKEND_PORT"
        const val DEBUG_EMULATOR_MEDIA_ORIGIN = "http://$EMULATOR_HOST:$DEBUG_MEDIA_PORT"
        const val DEBUG_LOOPBACK_BACKEND_ORIGIN = "http://$LOOPBACK_HOST:$DEBUG_BACKEND_PORT"
        const val DEBUG_LOOPBACK_MEDIA_ORIGIN = "http://$LOOPBACK_HOST:$DEBUG_MEDIA_PORT"

        /** Explicit release origin; throws instead of falling back to a default. */
        fun release(apiOrigin: String): Release {
            val url = CaliumOriginPolicy.requireOrigin(
                raw = apiOrigin,
                protocol = URLProtocol.HTTPS,
                requireCaliumHost = true,
            )
            return Release(
                apiOrigin = url.toString().trimEnd('/'),
                wsOrigin = CaliumOriginPolicy.deriveWsOrigin(url),
            )
        }

        fun debugFixture(
            apiOrigin: String = DEBUG_EMULATOR_BACKEND_ORIGIN,
            mediaOrigin: String = DEBUG_EMULATOR_MEDIA_ORIGIN,
        ): DebugFixture {
            val api = CaliumOriginPolicy.requireOrigin(
                raw = apiOrigin,
                protocol = URLProtocol.HTTP,
                fixturePort = DEBUG_BACKEND_PORT,
            )
            val media = CaliumOriginPolicy.requireOrigin(
                raw = mediaOrigin,
                protocol = URLProtocol.HTTP,
                fixturePort = DEBUG_MEDIA_PORT,
            )
            return DebugFixture(
                apiOrigin = api.toString().trimEnd('/'),
                wsOrigin = CaliumOriginPolicy.deriveWsOrigin(api),
                mediaOrigin = media.toString().trimEnd('/'),
            )
        }

        fun debugFixtureForEmulator(): DebugFixture = debugFixture(
            DEBUG_EMULATOR_BACKEND_ORIGIN,
            DEBUG_EMULATOR_MEDIA_ORIGIN,
        )

        fun debugFixtureForLoopback(): DebugFixture = debugFixture(
            DEBUG_LOOPBACK_BACKEND_ORIGIN,
            DEBUG_LOOPBACK_MEDIA_ORIGIN,
        )

        /** Ephemeral-port fixture for host tests; never used by app code. */
        internal fun debugFixtureForTest(
            apiOrigin: String,
            mediaOrigin: String,
        ): DebugFixture {
            val api = CaliumOriginPolicy.requireOrigin(
                raw = apiOrigin,
                protocol = URLProtocol.HTTP,
                fixtureHost = true,
            )
            val media = CaliumOriginPolicy.requireOrigin(
                raw = mediaOrigin,
                protocol = URLProtocol.HTTP,
                fixtureHost = true,
            )
            return DebugFixture(
                apiOrigin = api.toString().trimEnd('/'),
                wsOrigin = CaliumOriginPolicy.deriveWsOrigin(api),
                mediaOrigin = media.toString().trimEnd('/'),
            )
        }
    }
}

internal object CaliumOriginPolicy {
    private val fixtureHosts = setOf(
        CaliumEnvironment.LOOPBACK_HOST,
        CaliumEnvironment.EMULATOR_HOST,
        "localhost",
    )

    fun requireOrigin(
        raw: String,
        protocol: URLProtocol,
        requireCaliumHost: Boolean = false,
        fixturePort: Int? = null,
        fixtureHost: Boolean = false,
    ): Url {
        require(raw.isNotBlank()) { "Calium origin is required" }
        val trimmed = raw.trim()
        require(!trimmed.contains('@')) { "Calium origin must not contain user info" }

        val url = Url(trimmed)
        require(url.protocol == protocol) {
            "Calium origin must use ${protocol.name}"
        }
        require(url.user.isNullOrEmpty() && url.password.isNullOrEmpty()) {
            "Calium origin must not contain user info"
        }
        require(url.parameters.isEmpty()) { "Calium origin must not contain a query" }
        require(url.fragment.isEmpty()) { "Calium origin must not contain a fragment" }
        require(url.encodedPath.isEmpty() || url.encodedPath == "/") {
            "Calium origin must not contain a path"
        }

        if (requireCaliumHost) {
            require(url.specifiedPort == 0 || url.specifiedPort == 443) {
                "Release Calium origin must use HTTPS port 443"
            }
            require(isCaliumHost(url.host)) {
                "Release origin must be calium.fun, not ${url.host}"
            }
        }

        if (fixturePort != null) {
            require(url.host in fixtureHosts) {
                "Debug fixture host must be loopback or the emulator host"
            }
            require(url.specifiedPort == fixturePort) {
                "Debug fixture origin must use port $fixturePort"
            }
        }

        if (fixtureHost) {
            require(url.host in fixtureHosts) {
                "Debug fixture host must be loopback or the emulator host"
            }
        }

        return url
    }

    fun isCaliumHost(host: String): Boolean =
        host == "calium.fun" || host.endsWith(".calium.fun")

    fun deriveWsOrigin(url: Url): String = URLBuilder(url).apply {
        protocol = if (url.protocol == URLProtocol.HTTPS) URLProtocol.WSS else URLProtocol.WS
    }.buildString().trimEnd('/')

    fun sameOrigin(origin: String, candidate: String): Boolean {
        val expected = runCatching { Url(origin) }.getOrNull() ?: return false
        val actual = runCatching { Url(candidate) }.getOrNull() ?: return false
        return expected.protocol == actual.protocol &&
            expected.host == actual.host &&
            expected.port == actual.port
    }
}

/**
 * Resolves a Calium media reference into a loadable URL without ever attaching the session.
 *
 * The Calium backend returns most artwork, subtitle and MP4 links as origin-relative proxy paths
 * (`/api/anizium/asset?url=...`). Those resolve against the environment's configured content
 * origin: the explicit, verified release API origin, or the debug fixture media origin. Absolute
 * provider URLs pass through untouched, except that no release URL may end up on plain HTTP.
 *
 * Absolute Anizium asset URLs (the ones the backend proxy allowlist accepts) are routed through
 * that same proxy. That keeps Cloudflare bypass and caching identical to the web client, and it
 * also lifts plain-HTTP Anizium assets onto HTTPS. Playback manifests and segments are excluded:
 * the proxy does not rewrite playlists, so those keep their provider signed URL.
 *
 * Every absolute URL is parsed before it is returned: a missing host, user info, a backslash or a
 * raw control character is rejected instead of being forwarded to an image loader or player.
 */
class CaliumMediaUrlResolver(private val environment: CaliumEnvironment) {
    fun resolve(pathOrAbsoluteUrl: String): String {
        val value = pathOrAbsoluteUrl.trim()
        require(value.isNotEmpty()) { "Media URL is required" }
        require(!CaliumUrlSafety.hasCaliumSessionQuery(value)) {
            "Media URL must not carry a Calium session credential"
        }

        if (value.startsWith(DATA_IMAGE_PREFIX, ignoreCase = true)) return value

        if (value.startsWith("http://", ignoreCase = true) ||
            value.startsWith("https://", ignoreCase = true)
        ) {
            return resolveAbsolute(value)
        }

        return resolveRelative(value)
    }

    /**
     * Absolute URLs are parsed and rejected unless they are a well-formed http(s) URL with a
     * host and no user info, backslash or raw control character. A caller that receives user
     * info cannot accidentally forward it to an image loader or player.
     */
    private fun resolveAbsolute(value: String): String {
        val url = validateAbsolute(value)

        if (environment.mode == CaliumEnvironment.Mode.DEBUG_FIXTURE) {
            require(
                environment.isMediaOrigin(value) || environment.isApiOrigin(value),
            ) {
                "Debug media URL must use the fixture media origin"
            }
            return value
        }

        CaliumAniziumAssetProxy.proxyPathOrNull(value)?.let { proxied ->
            return "${environment.apiOrigin}$proxied"
        }

        require(url.protocol == URLProtocol.HTTPS) {
            "Release media URL must use HTTPS"
        }
        return value
    }

    private fun validateAbsolute(value: String): Url {
        require('\\' !in value) { "Media URL must not contain a backslash" }
        require(value.none { it < ' ' || it == '\u007F' }) {
            "Media URL must not contain raw control characters"
        }
        val url = runCatching { Url(value) }.getOrNull()
            ?: throw IllegalArgumentException("Media URL must be a valid absolute URL")
        require(url.user.isNullOrEmpty() && url.password.isNullOrEmpty()) {
            "Media URL must not contain user info"
        }

        // The parser accepts a missing authority (`https://` becomes `https://localhost/`) and
        // reads `https:///a.jpg` as host `a.jpg`. Require the written authority to be the parsed
        // host instead of trusting the substituted value.
        val authority = value.substringAfter("://", missingDelimiterValue = "")
            .takeWhile { it != '/' && it != '?' && it != '#' }
        require(authority.isNotBlank() && url.host.isNotBlank()) {
            "Media URL must name a host"
        }
        val authorityHost = if (authority.startsWith("[")) {
            authority.substringBefore(']').removePrefix("[")
        } else {
            authority.substringBefore(':')
        }
        require(authorityHost.equals(url.host, ignoreCase = true)) {
            "Media URL authority must match its host"
        }
        return url
    }

    /**
     * Relative path rules apply to the path only. The query of `/api/anizium/asset` carries a
     * percent-encoded provider URL, so encoded separators and dot segments inside it are the
     * provider's own and must survive untouched.
     */
    private fun resolveRelative(value: String): String {
        require(!value.startsWith("//")) { "Protocol-relative media URLs are not allowed" }
        require(value.none { it.isWhitespace() || it < ' ' || it == '\u007F' }) {
            "Media URL must not contain raw whitespace or control characters"
        }

        val path = value.takeWhile { it != '?' && it != '#' }
        require('\\' !in path) { "Media URL path must not contain a backslash" }
        require(!path.contains("%2f", ignoreCase = true) && !path.contains("%5c", ignoreCase = true)) {
            "Media URL path must not contain an encoded separator"
        }
        require(!hasDotSegment(path)) { "Media URL path must not contain a dot segment" }

        val origin = environment.contentOrigin.trimEnd('/')
        val resolved = "$origin/${value.removePrefix("/")}"
        require(CaliumOriginPolicy.sameOrigin(origin, resolved)) {
            "Relative media URL must stay on the configured Calium origin"
        }
        return resolved
    }

    private fun hasDotSegment(path: String): Boolean =
        path.split('/').any { segment ->
            val decoded = segment.replace("%2e", ".", ignoreCase = true)
            decoded == "." || decoded == ".."
        }

    private companion object {
        const val DATA_IMAGE_PREFIX = "data:image/"
    }
}

internal object CaliumUrlSafety {
    private val credentialQueryNames = setOf(
        "token",
        "access_token",
        "refresh_token",
        "authorization",
        "calium_session",
        "password",
        "secret",
        "jwt",
        "api_key",
        "apikey",
    )

    /** The only query names that identify the Calium session; see [hasCaliumSessionQuery]. */
    private val sessionQueryNames = setOf(
        "calium_session",
        "access_token",
        "refresh_token",
        "authorization",
    )

    fun hasCaliumCredentialQuery(value: String): Boolean {
        val url = runCatching { Url(value) }.getOrNull() ?: return false
        return url.parameters.names().any { name -> isCredentialQueryName(name) }
    }

    /**
     * Query names that can only carry the Calium session itself.
     *
     * Media URLs are not Calium API URLs: provider signed links legitimately use `token`, `jwt`,
     * `expires`, `signature` or `api_key`, so only the names that identify our own session are
     * refused there. [hasCaliumCredentialQuery] stays the stricter rule for Calium requests.
     */
    fun hasCaliumSessionQuery(value: String): Boolean {
        val url = runCatching { Url(value) }.getOrNull() ?: return false
        return url.parameters.names().any { name -> name.lowercase() in sessionQueryNames }
    }

    fun isCredentialQueryName(name: String): Boolean =
        credentialQueryNames.contains(name.lowercase())

    fun requireNoCredentialQuery(value: String) {
        require(!hasCaliumCredentialQuery(value)) {
            "Calium credentials must not be passed in a URL"
        }
    }
}
