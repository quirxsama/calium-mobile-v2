package com.nuvio.app.features.downloads

import com.nuvio.app.features.streams.StreamSubtitle

/**
 * Exact offline-track identity (language + name), so a re-signed subtitle URL
 * updates the existing track instead of adding a duplicate manifest entry.
 */
internal fun StreamSubtitle.downloadTrackKey(): String =
    subtitleTrackKey(language = language, name = name)

internal fun subtitleTrackKey(language: String, name: String?): String =
    buildString {
        append(language.trim().lowercase())
        append('\u0000')
        append(name?.trim()?.lowercase().orEmpty())
    }

/**
 * Replaces only the URLs of tracks whose identity already exists. Tracks the
 * provider added or removed are ignored, and provider headers are never
 * copied; the offline header set stays exactly as persisted.
 */
internal fun refreshExactSubtitleTracks(
    existing: List<StreamSubtitle>,
    fresh: List<StreamSubtitle>,
): List<StreamSubtitle> {
    if (existing.isEmpty() || fresh.isEmpty()) return existing
    val freshUrlsByIdentity = fresh
        .groupBy { it.downloadTrackKey() }
        .mapNotNull { (identity, tracks) ->
            val urls = tracks
                .mapNotNull { track -> track.url.trim().takeIf(String::isNotEmpty) }
                .distinct()
            urls.singleOrNull()?.let { identity to it }
        }
        .toMap()
    if (freshUrlsByIdentity.isEmpty()) return existing
    return existing.map { track ->
        val refreshedUrl = freshUrlsByIdentity[track.downloadTrackKey()] ?: return@map track
        if (refreshedUrl == track.url) return@map track
        val crossOrigin = !DownloadMediaHeaders.sameOrigin(track.url, refreshedUrl)
        val refreshedHeaders = if (!crossOrigin) {
            track.headers
        } else {
            track.headers
                ?.let { DownloadMediaHeaders.forCalium(it, crossOrigin = true) }
                ?.takeIf { it.isNotEmpty() }
        }
        track.copy(url = refreshedUrl, headers = refreshedHeaders)
    }
}
