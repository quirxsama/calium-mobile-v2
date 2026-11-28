package com.nuvio.app.core.calium

import io.ktor.http.HttpMethod

/**
 * Public, feature-agnostic Calium data boundary.
 *
 * Content, account and social adapters should call this one boundary instead of
 * owning an HTTP client or repeating origin/cookie/retry rules.
 */
enum class CaliumDataMethod {
    Get,
    Head,
    Post,
    Patch,
    Delete,
}

data class CaliumDataRequest(
    val method: CaliumDataMethod,
    val path: String,
    val query: Map<String, String> = emptyMap(),
    val body: String? = null,
    /** Explicit session override; account auth sets this for restore/logout. */
    val bearerToken: String? = null,
    val headers: Map<String, String> = emptyMap(),
)

data class CaliumDataResponse(
    val status: Int,
    val body: String,
    val headers: Map<String, String> = emptyMap(),
) {
    val isSuccessful: Boolean get() = status in 200..299
}

class CaliumDataClient(
    private val http: CaliumHttpClient,
) {
    suspend fun execute(request: CaliumDataRequest): CaliumDataResponse {
        val response = http.execute(
            method = request.method.toHttpMethod(),
            path = request.path,
            query = request.query,
            body = request.body,
            bearerToken = request.bearerToken,
            extraHeaders = request.headers,
            retryable = request.method == CaliumDataMethod.Get ||
                request.method == CaliumDataMethod.Head,
        )
        return CaliumDataResponse(
            status = response.status,
            body = response.body,
            headers = response.headers,
        )
    }

    suspend fun get(
        path: String,
        query: Map<String, String> = emptyMap(),
    ): CaliumDataResponse = execute(
        CaliumDataRequest(method = CaliumDataMethod.Get, path = path, query = query),
    )

    /**
     * Content GET against [CaliumEnvironment.contentOrigin].
     *
     * The debug fixture target is the media origin and never carries the Calium session; the
     * release target is the configured API origin. Callers cannot override the origin.
     */
    internal suspend fun getContent(
        path: CaliumContentPath,
        query: Map<String, String> = emptyMap(),
    ): CaliumDataResponse {
        val response = http.getContent(path, query)
        return CaliumDataResponse(
            status = response.status,
            body = response.body,
            headers = response.headers,
        )
    }
}

private fun CaliumDataMethod.toHttpMethod(): HttpMethod = when (this) {
    CaliumDataMethod.Get -> HttpMethod.Get
    CaliumDataMethod.Head -> HttpMethod.Head
    CaliumDataMethod.Post -> HttpMethod.Post
    CaliumDataMethod.Patch -> HttpMethod.Patch
    CaliumDataMethod.Delete -> HttpMethod.Delete
}
