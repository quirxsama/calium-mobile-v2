package com.nuvio.app.features.downloads

import com.nuvio.app.features.caliumcontent.CaliumContentIds
import com.nuvio.app.features.caliumcontent.CaliumContentProvider
import com.nuvio.app.features.caliumcontent.toStreamItems
import com.nuvio.app.features.streams.StreamItem
import kotlinx.coroutines.CancellationException

/**
 * Persisted identity of the exact rendition a download came from.
 *
 * Calium signs its media URLs, so the URL a download was enqueued with can be
 * stale by the time the user resumes it. The identity below is what must stay
 * identical: the provider's rendition key (`calium:<audio group>`) plus the
 * quality and audio labels the user picked. A different key, quality or audio
 * group is a different download and must never be substituted implicitly.
 */
internal data class DownloadRenditionIdentity(
    val renditionKey: String?,
    val qualityLabel: String,
    val audioLabel: String?,
    val isHls: Boolean,
)

internal fun DownloadItem.isCaliumDownload(): Boolean {
    val addonId = providerAddonId?.trim()?.takeIf { it.isNotBlank() }
    if (addonId != null) {
        return addonId.equals(CaliumContentIds.PROVIDER_ID, ignoreCase = true)
    }
    return CaliumContentIds.isCaliumId(parentMetaId) || CaliumContentIds.isCaliumId(videoId)
}

/**
 * Reads the persisted Calium rendition identity.
 *
 * Items created after rendition fields were introduced carry the exact
 * provider key. Older Calium items only have the stream labels: those are used
 * as a best-effort identity, but only when both the quality and audio labels
 * exist, so an ambiguous legacy item is left alone instead of being switched.
 */
internal fun DownloadItem.renditionIdentity(): DownloadRenditionIdentity? {
    if (!isCaliumDownload()) return null
    val key = sourceRenditionKey?.trim()?.takeIf { it.isNotBlank() }
    val quality = (
        sourceQualityLabel
            ?: streamTitle.takeIf { key == null && it.looksLikeQualityLabel() }
        )
        ?.trim()
        ?.takeIf { it.isNotBlank() }
        ?: return null
    val audio = (
        sourceAudioLabel
            ?: streamSubtitle.takeIf { key == null }
        )
        ?.trim()
        ?.takeIf { it.isNotBlank() }
    if (key == null && audio == null) return null
    return DownloadRenditionIdentity(
        renditionKey = key,
        qualityLabel = quality,
        audioLabel = audio,
        isHls = DownloadSources.isHlsSource(sourceUrl, sourceStreamType),
    )
}

/**
 * Picks the persisted rendition out of a fresh provider response.
 *
 * Returns null for no exact match and for ambiguous matches; the caller then
 * keeps the stored URL. Container expectation (HLS vs progressive) is part of
 * the identity, because switching it would change the saved file type.
 */
internal fun selectSameRenditionStream(
    streams: List<StreamItem>,
    identity: DownloadRenditionIdentity,
): StreamItem? {
    val matches = streams
        .filter { stream ->
            stream.addonId.equals(CaliumContentIds.PROVIDER_ID, ignoreCase = true)
        }
        .filter { stream ->
            val url = stream.playableDirectUrl?.trim().orEmpty()
            url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)
        }
        .filter { stream ->
            DownloadSources.isHlsSource(
                stream.playableDirectUrl.orEmpty(),
                stream.streamType,
            ) == identity.isHls
        }
        .filter { stream ->
            identity.renditionKey == null || stream.behaviorHints.bingeGroup == identity.renditionKey
        }
        .filter { stream ->
            stream.name?.trim().equals(identity.qualityLabel, ignoreCase = true)
        }
        .filter { stream ->
            identity.audioLabel == null ||
                (stream.description ?: stream.sourceName)?.trim()
                    .equals(identity.audioLabel, ignoreCase = true)
        }

    val urls = matches.mapNotNull { it.playableDirectUrl?.trim() }.distinct()
    return if (urls.size == 1) {
        matches.first { it.playableDirectUrl?.trim() == urls.single() }
    } else {
        null
    }
}

/**
 * Refreshes a Calium download's signed media URL without changing rendition.
 *
 * The refreshed URL and container hint replace the persisted ones. Provider
 * headers and cookies are never copied, and only an approved media-header set
 * survives (origin-bound headers are also dropped when the origin changes).
 * External subtitle URLs are refreshed only for tracks whose exact
 * language+name identity already exists; provider-added tracks are ignored.
 *
 * A provider/network failure or an exact-match miss leaves the item untouched,
 * so the normal transfer and its bounded network retries still run. There is
 * no fallback to a different quality or audio group.
 */
internal object DownloadSourceRefresher {
    suspend fun refresh(item: DownloadItem): DownloadItem {
        if (!item.isCaliumDownload()) return item
        val sanitizedItem = item.withMediaSafeHeaders()
        if (!sanitizedItem.isSupportedCaliumEpisode()) return sanitizedItem
        val identity = sanitizedItem.renditionIdentity() ?: return sanitizedItem
        val reference = CaliumContentIds.resolvePlayback(
            videoId = sanitizedItem.videoId,
            parentMetaId = sanitizedItem.parentMetaId,
            season = sanitizedItem.seasonNumber,
            episode = sanitizedItem.episodeNumber,
        ) ?: return sanitizedItem
        val source = CaliumContentProvider.source ?: return sanitizedItem

        val streams = try {
            source.episodeSources(
                contentId = reference.contentId,
                season = reference.season,
                episode = reference.episode,
            ).toStreamItems()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return sanitizedItem
        }

        val matched = selectSameRenditionStream(streams, identity) ?: return sanitizedItem
        val url = matched.playableDirectUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return sanitizedItem
        if (url == sanitizedItem.sourceUrl) return sanitizedItem

        val crossOrigin = !DownloadMediaHeaders.sameOrigin(sanitizedItem.sourceUrl, url)
        return sanitizedItem.copy(
            sourceUrl = url,
            sourceStreamType = if (DownloadSources.isHlsSource(url, matched.streamType)) {
                "hls"
            } else {
                matched.streamType
                    ?.trim()
                    ?.lowercase()
                    ?.takeIf { it.isNotBlank() }
                    ?: sanitizedItem.sourceStreamType
            },
            sourceHeaders = DownloadMediaHeaders.forCalium(
                sanitizedItem.sourceHeaders,
                crossOrigin = crossOrigin,
            ),
            sourceSubtitles = refreshExactSubtitleTracks(
                existing = sanitizedItem.sourceSubtitles,
                fresh = matched.externalSubtitles,
            ),
        )
    }
}

private fun DownloadItem.withMediaSafeHeaders(): DownloadItem {
    val headers = DownloadMediaHeaders.forCalium(sourceHeaders, crossOrigin = false)
    return if (headers == sourceHeaders) this else copy(sourceHeaders = headers)
}

/**
 * Refreshing needs a stable episode identity. A series item without persisted
 * season/episode must not fall back to Calium's 1:1 convention, because that
 * could point the download at a different episode.
 */
private fun DownloadItem.isSupportedCaliumEpisode(): Boolean {
    if (parentMetaType.equals("movie", ignoreCase = true) ||
        contentType.equals("movie", ignoreCase = true)
    ) {
        return true
    }
    return seasonNumber != null && episodeNumber != null
}

internal fun String.looksLikeQualityLabel(): Boolean {
    val normalized = trim().lowercase()
    return normalized.isNotEmpty() &&
        normalized.any(Char::isDigit) &&
        (normalized.endsWith('p') || normalized.endsWith('k'))
}
