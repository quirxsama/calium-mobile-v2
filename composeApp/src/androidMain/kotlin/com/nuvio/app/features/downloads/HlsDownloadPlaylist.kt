package com.nuvio.app.features.downloads

import java.security.MessageDigest
import okhttp3.HttpUrl

/**
 * Raised when an HLS playlist is valid but cannot become an offline file.
 *
 * This is a permanent condition, so it deliberately does not extend
 * [java.io.IOException]: the transfer retry policy must not retry it.
 */
internal class HlsDownloadUnsupportedException(message: String) : IllegalStateException(message)

internal data class HlsMediaPlaylist(
    val initSegmentUrl: String?,
    val segmentUrls: List<String>,
) {
    val identity: String = hlsPlaylistIdentity(initSegmentUrl, segmentUrls)
}

/**
 * Returns the first variant playlist referenced by a master playlist, or null
 * when [content] is already a media playlist.
 */
internal fun hlsVariantUrl(content: String, baseUrl: HttpUrl): String? {
    val lines = hlsLines(content)
    val index = lines.indexOfFirst { it.startsWith("#EXT-X-STREAM-INF") }
    if (index < 0) return null
    val uri = lines.drop(index + 1).firstOrNull { !it.startsWith("#") }
        ?: throw HlsDownloadUnsupportedException("HLS master playlist has no variants")
    return baseUrl.resolve(uri)?.toString()
        ?: throw HlsDownloadUnsupportedException("HLS variant URL is invalid")
}

internal fun parseHlsMediaPlaylist(content: String, baseUrl: HttpUrl): HlsMediaPlaylist {
    val lines = hlsLines(content)
    if (lines.isEmpty() || !lines.first().startsWith("#EXTM3U")) {
        throw HlsDownloadUnsupportedException("The download source is not a valid HLS playlist")
    }
    if (lines.any { it.startsWith("#EXT-X-STREAM-INF") }) {
        throw HlsDownloadUnsupportedException("HLS master playlist was not resolved")
    }
    if (lines.any(::isEncryptedKey)) {
        throw HlsDownloadUnsupportedException("Encrypted HLS streams cannot be saved offline")
    }
    if (lines.any { it.startsWith("#EXT-X-BYTERANGE") || it.contains("BYTERANGE=") }) {
        throw HlsDownloadUnsupportedException("Byte-range HLS streams cannot be saved offline")
    }
    if (lines.any { it.startsWith("#EXT-X-DISCONTINUITY") }) {
        throw HlsDownloadUnsupportedException("HLS streams with discontinuities cannot be saved offline")
    }
    if (lines.any { it.startsWith("#EXT-X-I-FRAMES-ONLY") }) {
        throw HlsDownloadUnsupportedException("HLS I-frame playlists cannot be saved offline")
    }
    if (lines.none { it.startsWith("#EXT-X-ENDLIST") }) {
        throw HlsDownloadUnsupportedException("Live HLS streams cannot be saved offline")
    }

    val initSegmentUrl = lines.firstOrNull { it.startsWith("#EXT-X-MAP:") }
        ?.let(::parseMapUri)
        ?.let { uri ->
            baseUrl.resolve(uri)
                ?: throw HlsDownloadUnsupportedException("HLS initialization segment URL is invalid")
        }
        ?.toString()

    val segmentUrls = lines
        .filterNot { it.startsWith("#") }
        .map { line ->
            baseUrl.resolve(line)
                ?: throw HlsDownloadUnsupportedException("HLS segment URL is invalid")
        }
        .map { it.toString() }

    if (segmentUrls.isEmpty()) {
        throw HlsDownloadUnsupportedException("HLS playlist has no segments")
    }
    return HlsMediaPlaylist(initSegmentUrl = initSegmentUrl, segmentUrls = segmentUrls)
}

internal fun hlsPlaylistIdentity(initSegmentUrl: String?, segmentUrls: List<String>): String {
    val payload = buildString {
        append(initSegmentUrl.orEmpty())
        segmentUrls.forEach { segment ->
            append('\n')
            append(segment)
        }
    }
    return MessageDigest.getInstance("SHA-256").digest(payload.toByteArray())
        .joinToString("") { byte -> "%02x".format(byte) }
}

private fun hlsLines(content: String): List<String> =
    content.removePrefix("\uFEFF")
        .lineSequence()
        .map(String::trim)
        .filter(String::isNotEmpty)
        .toList()

private fun isEncryptedKey(line: String): Boolean {
    if (!line.startsWith("#EXT-X-KEY:")) return false
    val method = Regex("METHOD=([^,\\s]+)").find(line)
        ?.groupValues
        ?.get(1)
        ?.trim()
        ?.uppercase()
    return method != null && method != "NONE"
}

private fun parseMapUri(line: String): String =
    Regex("URI=\"([^\"]+)\"").find(line)
        ?.groupValues
        ?.get(1)
        ?.trim()
        ?.takeIf(String::isNotEmpty)
        ?: throw HlsDownloadUnsupportedException("HLS initialization segment is invalid")
