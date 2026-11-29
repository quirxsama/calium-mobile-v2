package com.nuvio.app.features.caliumaccount

import kotlinx.coroutines.CancellationException

/**
 * Minimal request boundary for the Calium account feature.
 *
 * Gate 0 / C1 own the real HTTP client (`calium_session` cookie, bearer header, Origin,
 * bounded retries). This lane only defines the call shape, so no origin, transport
 * dependency or second client is embedded here. An executor must:
 * - add the Calium origin and the browser-required `Origin`/`Referer` headers for mutations;
 * - attach `Authorization: Bearer <token>` when [CaliumRequest.bearerToken] is set and keep
 *   the `calium_session` cookie in sync;
 * - return the response body text and status for every HTTP response, throwing only on
 *   transport failure (timeout, offline, TLS);
 * - never log the token, cookie or body of auth requests.
 */
internal enum class CaliumHttpMethod {
    Get,
    Post,
    Delete,
}

internal data class CaliumRequest(
    val method: CaliumHttpMethod,
    val path: String,
    val body: String? = null,
    val bearerToken: String? = null,
    val headers: Map<String, String> = emptyMap(),
)

internal data class CaliumResponse(
    val status: Int,
    val body: String,
)

internal fun interface CaliumRequestExecutor {
    suspend fun execute(request: CaliumRequest): CaliumResponse
}

internal object CaliumPaths {
    const val LOGIN = "/api/auth/login"
    const val REGISTER = "/api/auth/register"
    const val ME = "/api/auth/me"
    const val LOGOUT = "/api/auth/logout"
    const val ACCOUNT = "/api/account"
    const val ACCOUNT_PASSWORD = "/api/account/password"
    const val ACCOUNT_DELETE = "/api/account/delete"
    const val AVATAR_PRESETS = "/api/avatar-presets"
    const val LISTS = "/api/lists"
    const val LIKED_LISTS = "/api/lists/liked"
    const val HISTORY = "/api/sync/history"
    const val FAVORITES = "/api/sync/favorites"
}

/**
 * Runs one request and maps transport failures to [CaliumAccountException.Network].
 * HTTP status handling stays with the callers so auth and sync can differ.
 */
internal suspend fun CaliumRequestExecutor.executeSafely(request: CaliumRequest): CaliumResponse =
    try {
        execute(request)
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (error: Throwable) {
        throw CaliumAccountException.Network(
            error.message?.takeIf { it.isNotBlank() } ?: "Calium isteği başarısız.",
        )
    }
