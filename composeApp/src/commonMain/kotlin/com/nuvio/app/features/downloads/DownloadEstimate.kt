package com.nuvio.app.features.downloads

import com.nuvio.app.core.network.createApiHttpClient
import com.nuvio.app.features.streams.StreamItem
import io.ktor.client.plugins.timeout
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.request.prepareHead
import io.ktor.http.HttpHeaders
import kotlinx.coroutines.CancellationException

internal const val DOWNLOAD_STORAGE_RESERVE = 16L * 1024 * 1024
private val estimateClient by lazy { createApiHttpClient().config { followRedirects = true } }

internal class InsufficientDownloadStorage(message: String) : IllegalStateException(message)

internal suspend fun estimateDownloadBytes(stream: StreamItem): Long? {
    val url = stream.playableDirectUrl?.trim()?.takeIf(String::isNotEmpty) ?: return null
    val headers = DownloadMediaHeaders.forCalium(stream.behaviorHints.proxyHeaders?.request.orEmpty(), crossOrigin = false)
    return try {
        if (DownloadSources.isHlsSource(url, stream.streamType)) {
            DownloadsPlatformDownloader.estimateHlsBytes(url, headers)
        } else {
            estimateDirectDownloadBytes(url, headers)
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }
}

internal suspend fun estimateDirectDownloadBytes(url: String, headers: Map<String, String>): Long? {
    val length = try {
        estimateClient.prepareHead(url) {
            headers.forEach { (name, value) -> header(name, value) }
            header(HttpHeaders.AcceptEncoding, "identity")
            timeout { requestTimeoutMillis = 5_000 }
        }.execute { response ->
            response.headers[HttpHeaders.ContentLength]?.toLongOrNull()?.takeIf {
                response.status.value == 200 && it > 0L
            }
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }
    if (length != null) return length
    return estimateClient.prepareGet(url) {
        headers.forEach { (name, value) -> header(name, value) }
        header(HttpHeaders.AcceptEncoding, "identity")
        header(HttpHeaders.Range, "bytes=0-0")
        timeout { requestTimeoutMillis = 5_000 }
    }.execute { response ->
        when (response.status.value) {
            206 -> response.headers[HttpHeaders.ContentRange]?.substringAfterLast('/')?.toLongOrNull()
            200 -> response.headers[HttpHeaders.ContentLength]?.toLongOrNull()
            else -> null
        }?.takeIf { it > 0L }
    }
}

internal fun DownloadItem.remainingEstimatedBytes(): Long =
    ((totalBytes ?: estimatedBytes ?: 0L) - downloadedBytes).coerceAtLeast(0L)

internal fun List<DownloadItem>.uncommittedDownloadBytes(): Long =
    filter { it.status == DownloadStatus.Downloading }.sumOf(DownloadItem::remainingEstimatedBytes)
