package com.nuvio.app.features.downloads

/**
 * Source rules shared by the download queue and the platform transfer.
 *
 * HLS is only accepted when the active platform downloader can assemble an
 * unencrypted VOD playlist into a single playable file.
 */
internal object DownloadSources {
    fun isHlsSource(url: String, streamType: String? = null): Boolean =
        isHlsUrl(url) ||
            streamType?.trim().equals("hls", ignoreCase = true) ||
            streamType?.trim().equals("m3u8", ignoreCase = true)

    fun isHlsUrl(url: String): Boolean {
        val normalized = url.trim().lowercase()
        return normalized.endsWith(".m3u8") ||
            normalized.contains(".m3u8?") ||
            normalized.contains(".m3u8#")
    }

    fun isSupportedDownloadUrl(
        url: String,
        hlsSupported: Boolean,
        streamType: String? = null,
    ): Boolean {
        val normalized = url.trim().lowercase()
        if (normalized.startsWith("magnet:")) return false
        if (normalized.endsWith(".mpd") || normalized.contains(".mpd?")) return false
        if (normalized.endsWith(".torrent") || normalized.contains(".torrent?")) return false
        if (isHlsSource(normalized, streamType)) return hlsSupported
        return normalized.startsWith("http://") || normalized.startsWith("https://")
    }

    fun fileNameExtension(sourceUrl: String, streamType: String? = null): String {
        if (isHlsSource(sourceUrl, streamType)) return "ts"
        val withoutQuery = sourceUrl.substringBefore('?').substringBefore('#')
        val suffix = withoutQuery.substringAfterLast('.', missingDelimiterValue = "")
            .lowercase()
            .trim()
        return if (suffix.length in 2..5 && suffix.all { it.isLetterOrDigit() }) {
            suffix
        } else {
            "mp4"
        }
    }
}
