package com.nuvio.app.core.calium

import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.URLBuilder
import io.ktor.http.contentType
import io.ktor.http.fromHttpToGmtDate
import io.ktor.util.date.GMTDate
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.errors.IOException
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.delay

/** Session source for Calium. Tokens must never be logged or put in a URL. */
interface CaliumSessionProvider {
    suspend fun currentToken(): String?

    /**
     * A request dispatched with [dispatchToken] was rejected with 401.
     *
     * [dispatchToken] is the exact token attached to that request, or null when none was
     * attached. Implementations must only invalidate the session when this is still the active
     * token, so an anonymous or stale request cannot expire a newer sign-in.
     */
    suspend fun onUnauthorized(dispatchToken: String?)
}

object NoCaliumSession : CaliumSessionProvider {
    override suspend fun currentToken(): String? = null

    override suspend fun onUnauthorized(dispatchToken: String?) = Unit
}

data class CaliumRetryPolicy(
    val maxAttempts: Int = 3,
    val baseDelayMs: Long = 250L,
    val maxDelayMs: Long = 2_000L,
) {
    init {
        require(maxAttempts >= 1) { "maxAttempts must be at least 1" }
        require(baseDelayMs >= 0L) { "baseDelayMs must not be negative" }
        require(maxDelayMs >= baseDelayMs) { "maxDelayMs must be at least baseDelayMs" }
    }
}

data class CaliumHttpResponse(
    val status: Int,
    val headers: Map<String, String>,
    val body: String,
) {
    val isSuccessful: Boolean get() = status in 200..299
}

class CaliumHttpException(
    val kind: Kind,
    val status: Int? = null,
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause) {
    enum class Kind {
        NETWORK,
        HTTP,
        REDIRECT_REFUSED,
        BODY_TOO_LARGE,
        INVALID_REQUEST,
    }
}

/**
 * Shared Calium REST transport.
 *
 * - Attaches `Authorization: Bearer` and `Cookie: calium_session` only to the
 *   configured Calium API origin.
 * - Sets the Origin/Referer pair the Calium Next middleware requires.
 * - Refuses redirects, credential query parameters and oversized bodies.
 * - Retries only idempotent GET/HEAD requests on 429/5xx, with a bounded delay.
 * - Reports 401 with the exact dispatched token; anonymous or stale requests never clear a
 *   newer sign-in.
 */
class CaliumHttpClient(
    private val client: HttpClient,
    private val environment: CaliumEnvironment,
    private val session: CaliumSessionProvider = NoCaliumSession,
    private val retryPolicy: CaliumRetryPolicy = CaliumRetryPolicy(),
    private val maxBodyBytes: Int = 8 * 1024 * 1024,
    private val delayForRetry: suspend (Long) -> Unit = { delay(it) },
) {
    init {
        require(maxBodyBytes > 0) { "maxBodyBytes must be positive" }
    }

    suspend fun get(
        path: String,
        query: Map<String, String> = emptyMap(),
    ): CaliumHttpResponse = execute(HttpMethod.Get, path, query, body = null, retryable = true)

    suspend fun head(
        path: String,
        query: Map<String, String> = emptyMap(),
    ): CaliumHttpResponse = execute(HttpMethod.Head, path, query, body = null, retryable = true)

    suspend fun post(
        path: String,
        query: Map<String, String> = emptyMap(),
        body: String? = null,
    ): CaliumHttpResponse = execute(HttpMethod.Post, path, query, body, retryable = false)

    suspend fun patch(
        path: String,
        query: Map<String, String> = emptyMap(),
        body: String? = null,
    ): CaliumHttpResponse = execute(HttpMethod.Patch, path, query, body, retryable = false)

    suspend fun delete(
        path: String,
        query: Map<String, String> = emptyMap(),
        body: String? = null,
    ): CaliumHttpResponse = execute(HttpMethod.Delete, path, query, body, retryable = false)

    internal suspend fun execute(
        method: HttpMethod,
        path: String,
        query: Map<String, String> = emptyMap(),
        body: String? = null,
        bearerToken: String? = null,
        extraHeaders: Map<String, String> = emptyMap(),
        retryable: Boolean = method == HttpMethod.Get || method == HttpMethod.Head,
    ): CaliumHttpResponse {
        require(path.startsWith("/") && !path.startsWith("//")) {
            "Calium request path must be origin-relative"
        }
        require(!path.contains('?') && !path.contains('#')) {
            "Calium request path must not contain a query or fragment"
        }
        CaliumUrlSafety.requireNoCredentialQuery(path)
        query.keys.forEach { name ->
            require(!CaliumUrlSafety.isCredentialQueryName(name)) {
                "Calium credentials must not be passed in a query"
            }
        }
        extraHeaders.keys.forEach { name ->
            require(name.lowercase() !in forbiddenExtraHeaders) {
                "Calium transport owns the $name header"
            }
        }

        return runRequest(
            method = method,
            path = path,
            query = query,
            body = body,
            bearerToken = bearerToken,
            extraHeaders = extraHeaders,
            retryable = retryable,
            origin = environment.apiOrigin,
            carriesSession = true,
        )
    }

    /**
     * Content GET against the environment's explicit content target.
     *
     * Fixture content lives on the media origin and never receives the Calium session, the
     * API Origin/Referer pair or any extra header. Release content stays on the API origin.
     */
    internal suspend fun getContent(
        path: CaliumContentPath,
        query: Map<String, String> = emptyMap(),
    ): CaliumHttpResponse {
        query.keys.forEach { name ->
            require(!CaliumUrlSafety.isCredentialQueryName(name)) {
                "Calium credentials must not be passed in a query"
            }
        }
        return runRequest(
            method = HttpMethod.Get,
            path = path.value,
            query = query,
            body = null,
            bearerToken = null,
            extraHeaders = emptyMap(),
            retryable = true,
            origin = environment.contentOrigin,
            carriesSession = environment.contentCarriesSession,
        )
    }

    private suspend fun runRequest(
        method: HttpMethod,
        path: String,
        query: Map<String, String>,
        body: String?,
        bearerToken: String?,
        extraHeaders: Map<String, String>,
        retryable: Boolean,
        origin: String,
        carriesSession: Boolean,
    ): CaliumHttpResponse {
        val url = buildUrl(origin, path, query)
        var attempt = 0
        while (true) {
            val dispatchToken = if (carriesSession) resolveToken(bearerToken) else null
            val response = try {
                perform(method, url, body, dispatchToken, extraHeaders, origin, carriesSession)
            } catch (error: CaliumHttpException) {
                throw error
            } catch (error: IOException) {
                if (retryable && attempt < retryPolicy.maxAttempts - 1) {
                    delayForRetry(retryDelayMillis(attempt, retryAfterHeader = null))
                    attempt += 1
                    continue
                }
                throw CaliumHttpException(
                    kind = CaliumHttpException.Kind.NETWORK,
                    message = "Network error for ${method.value} $path",
                    cause = error,
                )
            }

            val status = response.status
            if (status in 300..399) {
                throw CaliumHttpException(
                    kind = CaliumHttpException.Kind.REDIRECT_REFUSED,
                    status = status,
                    message = "Redirect refused for ${method.value} $path",
                )
            }
            if (status == 401) {
                if (dispatchToken != null) session.onUnauthorized(dispatchToken)
                return response
            }
            if (retryable && isRetryableStatus(status) && attempt < retryPolicy.maxAttempts - 1) {
                delayForRetry(
                    retryDelayMillis(
                        attempt = attempt,
                        retryAfterHeader = response.headers[HttpHeaders.RetryAfter],
                    ),
                )
                attempt += 1
                continue
            }
            return response
        }
    }

    private suspend fun resolveToken(bearerToken: String?): String? {
        val token = (bearerToken ?: session.currentToken())?.takeIf { it.isNotBlank() }
            ?: return null
        require(
            token.none { it.isWhitespace() || it == '\n' || it == '\r' || it == ';' || it == ',' },
        ) {
            "Calium session token contains an invalid character"
        }
        return token
    }

    private suspend fun perform(
        method: HttpMethod,
        url: String,
        body: String?,
        token: String?,
        extraHeaders: Map<String, String>,
        origin: String,
        carriesSession: Boolean,
    ): CaliumHttpResponse {
        val response: HttpResponse = client.request(url) {
            this.method = method
            header(HttpHeaders.Accept, ContentType.Application.Json.toString())
            if (carriesSession) {
                header(HttpHeaders.Origin, origin)
                header("Referer", "$origin/")
            }
            extraHeaders.forEach { (name, value) -> header(name, value) }
            if (token != null) {
                header(HttpHeaders.Authorization, "Bearer $token")
                header(HttpHeaders.Cookie, "calium_session=$token")
            }
            if (body != null) {
                contentType(ContentType.Application.Json)
                setBody(body)
            }
        }

        return CaliumHttpResponse(
            status = response.status.value,
            headers = response.headers.entries().associate { entry ->
                entry.key to entry.value.joinToString(",")
            },
            body = readBoundedBody(response),
        )
    }

    private suspend fun readBoundedBody(response: HttpResponse): String {
        val declared = response.headers[HttpHeaders.ContentLength]?.toLongOrNull()
        if (declared != null && declared > maxBodyBytes) {
            throw CaliumHttpException(
                kind = CaliumHttpException.Kind.BODY_TOO_LARGE,
                status = response.status.value,
                message = "Calium response exceeds the body limit",
            )
        }

        val channel: ByteReadChannel = response.bodyAsChannel()
        val chunks = mutableListOf<ByteArray>()
        var total = 0
        while (true) {
            val buffer = ByteArray(minOf(8_192, maxBodyBytes - total + 1))
            val count = channel.readAvailable(buffer, 0, buffer.size)
            if (count == -1) break
            if (count == 0) continue
            total += count
            if (total > maxBodyBytes) {
                throw CaliumHttpException(
                    kind = CaliumHttpException.Kind.BODY_TOO_LARGE,
                    status = response.status.value,
                    message = "Calium response exceeds the body limit",
                )
            }
            chunks += buffer.copyOf(count)
        }

        val bytes = ByteArray(total)
        var offset = 0
        chunks.forEach { chunk ->
            chunk.copyInto(bytes, offset)
            offset += chunk.size
        }
        return bytes.decodeToString()
    }

    private fun buildUrl(origin: String, path: String, query: Map<String, String>): String {
        val builder = URLBuilder(origin + path)
        query.forEach { (name, value) -> builder.parameters.append(name, value) }
        return builder.buildString()
    }

    private fun retryDelayMillis(attempt: Int, retryAfterHeader: String?): Long {
        val exponential = (retryPolicy.baseDelayMs shl attempt.coerceIn(0, 6))
            .coerceAtMost(retryPolicy.maxDelayMs)
        val retryAfter = retryAfterHeader
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let { value ->
                value.toLongOrNull()
                    ?.coerceAtLeast(0L)
                    ?.times(1_000L)
                    ?: runCatching {
                        value.fromHttpToGmtDate().timestamp - GMTDate().timestamp
                    }.getOrNull()?.coerceAtLeast(0L)
            }
        return (retryAfter ?: exponential).coerceAtMost(retryPolicy.maxDelayMs)
    }

    private fun isRetryableStatus(status: Int): Boolean =
        status == 429 || status == 500 || status == 502 || status == 503 || status == 504

    private companion object {
        val forbiddenExtraHeaders = setOf(
            "authorization",
            "cookie",
            "host",
            "content-length",
            "connection",
            "upgrade",
        )
    }
}
