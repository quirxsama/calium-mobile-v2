package com.nuvio.app.features.player

import com.nuvio.app.features.details.validImdbId
import io.ktor.http.URLProtocol
import io.ktor.http.Url

internal const val CALIUM_OPEN_SUBTITLES_ORIGIN = "https://opensubtitles-v3.strem.io"
internal const val CALIUM_OPEN_SUBTITLES_ADDON_ID = "opensubtitles-v3"
internal const val CALIUM_OPEN_SUBTITLES_ADDON_NAME = "OpenSubtitles"

/** The OpenSubtitles search is opt-in and only ever runs for Calium playback with an id. */
internal fun shouldSearchCaliumOpenSubtitles(
    isCaliumPlayback: Boolean,
    experimentalEnabled: Boolean,
    videoId: String?,
): Boolean = isCaliumPlayback && experimentalEnabled && !videoId.isNullOrBlank()

/**
 * Whether any non-Calium subtitle search may run. Non-Calium playback keeps Nuvio's existing
 * add-on behaviour; Calium playback is Calium-only until the user opts in.
 */
internal fun caliumAddonSubtitleSearchEnabled(
    isCaliumPlayback: Boolean,
    experimentalEnabled: Boolean,
): Boolean = !isCaliumPlayback || experimentalEnabled

internal fun caliumOpenSubtitlesVideoId(
    type: String,
    imdbId: String?,
    season: Int?,
    episode: Int?,
): String? {
    val title = validImdbId(imdbId) ?: return null
    return when (type.lowercase()) {
        "movie", "film" -> title
        else -> if (season != null && season >= 0 && episode != null && episode > 0) "$title:$season:$episode" else null
    }
}

internal fun caliumOpenSubtitlesRequests(
    type: String,
    videoId: String,
    extras: SubtitleRequestExtras? = null,
): List<SubtitleAddonRequest> {
    val id = videoId.trim().takeIf { it.isNotEmpty() } ?: return emptyList()
    val imdb = id.substringBefore(':').let(::validImdbId) != null
    val hash = extras?.videoHash?.takeIf { Regex("[0-9a-fA-F]{16}").matches(it) }
    val hashExtras = hash?.let { SubtitleRequestExtras(videoHash = it, videoSize = extras?.videoSize) }
    // The addon can answer the title/episode lookup even when it has no matching release hash.
    // Never transmit filenames, source URLs, cookies or headers from Calium.
    val variants = buildList {
        if (hashExtras != null) add(hashExtras)
        if (imdb) add(null)
    }
    val requestType = if (type.equals("movie", true) || type.equals("film", true)) "movie" else "series"
    return variants.map { variant ->
        SubtitleAddonRequest(
            url = buildSubtitleRequestUrl(CALIUM_OPEN_SUBTITLES_ORIGIN, requestType, id, variant),
            addonId = CALIUM_OPEN_SUBTITLES_ADDON_ID,
            addonName = CALIUM_OPEN_SUBTITLES_ADDON_NAME,
        )
    }
}

internal fun isOpenSubtitlesDownloadUrl(value: String): Boolean {
    val url = runCatching { Url(value) }.getOrNull() ?: return false
    val host = url.host.lowercase()
    return url.protocol == URLProtocol.HTTPS && url.port == 443 && url.user == null && url.password == null &&
        (host == "strem.io" || host.endsWith(".strem.io"))
}
