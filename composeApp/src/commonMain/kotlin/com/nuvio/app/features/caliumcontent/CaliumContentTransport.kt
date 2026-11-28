package com.nuvio.app.features.caliumcontent

/**
 * Minimal Calium REST boundary for content features.
 *
 * Gate 0 / C1 own the real HTTP client (`Authorization: Bearer`, the
 * `calium_session` cookie, Origin/Referer, redirect refusal, bounded retry,
 * 401 handling). This lane only defines the call shape, so no origin,
 * transport dependency or second HTTP client is embedded here.
 *
 * An implementation must:
 * - resolve [path] against the configured Calium origin;
 * - attach the authenticated headers/cookie when a session exists;
 * - return the response status and body for every HTTP response, throwing
 *   only on transport failure (offline, timeout, TLS);
 * - never log the token, cookie or signed media URL.
 */
data class CaliumTransportResponse(
    val status: Int,
    val body: String,
)

fun interface CaliumContentTransport {
    suspend fun get(
        path: String,
        parameters: Map<String, String>,
    ): CaliumTransportResponse
}

class CaliumContentException(
    val status: Int? = null,
    message: String,
) : Exception(message)
