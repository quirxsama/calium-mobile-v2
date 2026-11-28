package com.nuvio.app.features.caliumtracking

/**
 * Narrow PATCH-capable transport for tracking.
 *
 * The account lane's request executor only carries GET/POST/DELETE, while
 * `PATCH /api/tracking/entries` is the canonical entry write. The installed runtime adapter
 * `CaliumRuntimeTrackingTransport` reuses the Gate 0 `CaliumRuntimeHolder` data client, so
 * origin, cookie/bearer, retry and redaction rules stay in one place; this lane never builds an
 * HTTP client of its own. Tests inject this interface directly.
 */
internal enum class CaliumTrackingHttpMethod { Get, Post, Patch, Delete }

internal data class CaliumTrackingHttpResponse(
    val status: Int,
    val body: String,
)

/**
 * Account/session identity captured before any suspend work. The token is only passed to the
 * shared Calium request boundary as an explicit bearer override, so a request can never turn
 * into the next account's request after a sign-out/switch.
 */
internal data class CaliumTrackingSessionFence(
    val accountId: String,
    internal val token: String,
) {
    override fun toString(): String =
        "CaliumTrackingSessionFence(accountId=$accountId, token=<redacted>)"
}

internal fun interface CaliumTrackingSessionSource {
    fun current(): CaliumTrackingSessionFence?
}

internal fun interface CaliumTrackingTransport {
    suspend fun execute(
        method: CaliumTrackingHttpMethod,
        path: String,
        body: String?,
    ): CaliumTrackingHttpResponse

    /**
     * Fenced dispatch used by account-bound operations. The default keeps simple test doubles
     * source-compatible; the installed runtime adapter validates the fence against the live
     * session immediately before dispatch and passes the captured token explicitly.
     */
    suspend fun executeFenced(
        method: CaliumTrackingHttpMethod,
        path: String,
        body: String?,
        fence: CaliumTrackingSessionFence?,
    ): CaliumTrackingHttpResponse = execute(method, path, body)
}

internal object CaliumTrackingPaths {
    const val INTEGRATIONS = "/api/integrations"
    const val INTEGRATIONS_SYNC = "/api/integrations/sync"
    const val TRACKING_ENTRIES = "/api/tracking/entries"
    const val TRACKING_PROGRESS = "/api/tracking/progress"
    const val TRACKING_CONFLICTS_RESOLVE = "/api/tracking/conflicts/resolve"
    const val OAUTH_EXCHANGE = "/api/auth/oauth/exchange"

    fun oauthStart(provider: CaliumTrackingProvider): String =
        "/api/auth/oauth/${provider.wireValue}/start"

    fun integration(provider: CaliumTrackingProvider): String =
        "$INTEGRATIONS/${provider.wireValue}"
}
