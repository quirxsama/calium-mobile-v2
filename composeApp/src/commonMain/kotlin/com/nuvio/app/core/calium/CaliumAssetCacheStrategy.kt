package com.nuvio.app.core.calium

import coil3.annotation.ExperimentalCoilApi
import coil3.network.CacheStrategy
import coil3.network.NetworkRequest
import coil3.network.NetworkResponse
import coil3.network.cachecontrol.CacheControlCacheStrategy
import coil3.network.httpHeaders
import coil3.request.Options
import io.ktor.client.statement.HttpResponse

/**
 * Coil cache strategy for Calium-owned image traffic.
 *
 * Eligible public CDN artwork gets a bounded default freshness only when the whole exchange is
 * provably public and unredirected (see [CaliumPublicImageCachePolicy]). The provider's own
 * headers and the caller's request directives still win whenever present.
 *
 * The synthesized header is fed back through [delegate] instead of returning a raw
 * [CacheStrategy.WriteResult]: the delegate keeps Coil's disk-cache enable/disable decision,
 * revalidation metadata merging and request-directive checks intact. Every ineligible response
 * (Calium asset-proxy artwork, video, subtitles, authenticated or personalised responses, foreign
 * hosts) delegates byte-for-byte unchanged.
 */
@OptIn(ExperimentalCoilApi::class)
internal class CaliumAssetCacheStrategy(
    private val delegate: CacheStrategy = CacheControlCacheStrategy(),
) : CacheStrategy {

    override suspend fun read(
        cacheResponse: NetworkResponse,
        networkRequest: NetworkRequest,
        options: Options,
    ): CacheStrategy.ReadResult = delegate.read(cacheResponse, networkRequest, options)

    override suspend fun write(
        cacheResponse: NetworkResponse?,
        networkRequest: NetworkRequest,
        networkResponse: NetworkResponse,
        options: Options,
    ): CacheStrategy.WriteResult {
        val seconds = CaliumPublicImageCachePolicy.cacheSecondsFor(
            url = networkRequest.url,
            statusCode = networkResponse.code,
            callerHeaders = options.httpHeaders.asMap(),
            responseHeaders = networkResponse.headers.asMap(),
            redirectVerified = CaliumResponseProvenance.isDirectResponse(networkRequest, networkResponse),
        ) ?: return delegate.write(cacheResponse, networkRequest, networkResponse, options)

        val headers = networkResponse.headers.newBuilder()
            .set(
                CACHE_CONTROL_NAME,
                CaliumPublicImageCachePolicy.cacheControlValueFor(
                    existing = networkResponse.headers[CACHE_CONTROL_NAME],
                    seconds = seconds,
                ),
            )
            .build()
        return delegate.write(
            cacheResponse,
            networkRequest,
            networkResponse.copy(headers = headers),
            options,
        )
    }

    private companion object {
        const val CACHE_CONTROL_NAME = "Cache-Control"
    }
}

/**
 * Proves that a network response is the direct answer for the requested URL.
 *
 * The app builds its image loaders with `KtorNetworkFetcherFactory`, so
 * [NetworkResponse.delegate] is the final Ktor [HttpResponse]. Ktor's redirect plugin
 * re-executes a copied request builder per hop, which makes `call.request.url` the last hop's
 * URL. Only exact equality is accepted: a redirect, a non-Ktor delegate or a non-GET exchange
 * is treated as unverifiable and therefore not eligible for a synthetic lifetime.
 */
internal object CaliumResponseProvenance {
    private val credentialHeaders = setOf(
        "authorization",
        "cookie",
        "proxy-authorization",
    )

    fun isDirectResponse(request: NetworkRequest, response: NetworkResponse): Boolean {
        if (!request.method.equals("GET", ignoreCase = true)) return false
        val ktorResponse = response.delegate as? HttpResponse ?: return false
        val finalUrl = runCatching { ktorResponse.call.request.url.toString() }.getOrNull() ?: return false
        if (finalUrl != request.url) return false
        // Defense in depth: refuse when the actual Ktor request carries credentials, even if the
        // caller never put them on the Coil request.
        val wireHeaders = runCatching { ktorResponse.call.request.headers }.getOrNull() ?: return false
        return wireHeaders.names().none { it.lowercase() in credentialHeaders }
    }
}
