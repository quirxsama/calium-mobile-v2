package com.nuvio.app.features.downloads

import com.nuvio.app.features.caliumcontent.CaliumContentIds
import com.nuvio.app.features.caliumcontent.CaliumContentSource
import com.nuvio.app.features.caliumcontent.toStreamItems
import com.nuvio.app.features.streams.StreamItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.Serializable

/**
 * Result of one download-sheet queue attempt.
 *
 * `queued` counts newly started downloads, `replaced` is kept separate because
 * the existing engine reports it explicitly. A caller can show both as
 * "added", while still knowing that a duplicate guard failed.
 */
data class CaliumDownloadQueueSummary(
    val requested: Int = 0,
    val queued: Int = 0,
    val skippedExisting: Int = 0,
    val unavailable: Int = 0,
    val failed: Int = 0,
    val replaced: Int = 0,
    val cancelled: Boolean = false,
) {
    val added: Int
        get() = queued + replaced

    val processed: Int
        get() = queued + replaced + skippedExisting + unavailable + failed

    val hasPartialFailure: Boolean
        get() = failed > 0 || unavailable > 0
}

/** Metadata shared by every episode queued from one Calium details page. */
internal data class CaliumDownloadMeta(
    val contentId: String,
    val contentType: String,
    val title: String,
    val poster: String?,
    val background: String?,
    val logo: String?,
)

/**
 * One exact episode target. [videoId] is the canonical Nuvio/Calium video id
 * from the details model, never a generated download id.
 */
internal data class CaliumDownloadTarget(
    val parentMetaId: String,
    val videoId: String,
    val season: Int,
    val episode: Int,
    val episodeTitle: String?,
    val episodeThumbnail: String?,
    val isMovie: Boolean,
) {
    val logicalKey: String
        get() = if (isMovie) {
            "${parentMetaId.trim()}|movie"
        } else {
            "${parentMetaId.trim()}|$season|$episode"
        }
}

/** Audio/quality pair selected in the sheet. */
@Serializable
internal data class CaliumDownloadSelection(
    val audioKey: String?,
    val audioLabel: String,
    val qualityLabel: String,
)

/**
 * Explicit target de-duplication for the shared queue workflow.
 *
 * Targets are episodes, not renditions: one batch resolves one audio/quality
 * choice from the sheet. The exact rendition duplicate check happens against
 * the store key immediately before enqueue.
 */
internal fun dedupeCaliumTargets(
    targets: List<CaliumDownloadTarget>,
): List<CaliumDownloadTarget> = targets.distinctBy(CaliumDownloadTarget::logicalKey)

internal data class CaliumDownloadExisting(
    val logicalKeys: Set<String> = emptySet(),
) {
    fun contains(logicalKey: String): Boolean = logicalKey in logicalKeys
}

/**
 * The only side effects of the queue runner. The production implementation
 * delegates to [DownloadsRepository], tests use an in-memory recorder.
 */
internal interface CaliumDownloadQueueSink {
    fun existing(): CaliumDownloadExisting

    fun enqueue(
        meta: CaliumDownloadMeta,
        target: CaliumDownloadTarget,
        stream: StreamItem,
    ): DownloadEnqueueResult
}

/**
 * Resolves and queues only the explicitly requested targets.
 *
 * The runner is sequential on purpose: a season tap must not flood the
 * provider or pre-create tasks for URLs that have not resolved yet. Every
 * target is checked against the download store immediately before its provider
 * request, exact duplicate renditions are skipped, and one failed episode does
 * not abort the rest. Cancellation is rethrown so the caller's coroutine stops;
 * episodes already queued stay in the engine.
 */
internal suspend fun queueCaliumDownloads(
    source: CaliumContentSource?,
    meta: CaliumDownloadMeta,
    targets: List<CaliumDownloadTarget>,
    selection: CaliumDownloadSelection,
    hlsSupported: Boolean,
    sink: CaliumDownloadQueueSink,
    onProgress: (CaliumDownloadQueueSummary) -> Unit = {},
    resolvedStream: Pair<CaliumDownloadTarget, StreamItem>? = null,
): CaliumDownloadQueueSummary {
    val uniqueTargets = dedupeCaliumTargets(targets)
        .sortedWith(compareBy(CaliumDownloadTarget::season, CaliumDownloadTarget::episode))
    var summary = CaliumDownloadQueueSummary(requested = uniqueTargets.size)
    if (uniqueTargets.isEmpty()) return summary

    if (source == null && resolvedStream == null) {
        summary = summary.copy(failed = uniqueTargets.size)
        onProgress(summary)
        return summary
    }

    val existing = sink.existing()
    for (target in uniqueTargets) {
        currentCoroutineContext().ensureActive()

        val seasonNumber = target.season.takeUnless { target.isMovie }
        val episodeNumber = target.episode.takeUnless { target.isMovie }
        val requestedKey = downloadLogicalContentKey(
            parentMetaId = meta.contentId,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            isCalium = true,
            qualityLabel = selection.qualityLabel,
            audioLabel = selection.audioLabel,
        )
        if (existing.contains(requestedKey)) {
            summary = summary.copy(skippedExisting = summary.skippedExisting + 1)
            onProgress(summary)
            continue
        }

        val streams = if (resolvedStream?.first == target) listOf(resolvedStream.second) else try {
            source?.episodeSources(
                contentId = meta.contentId,
                season = target.season,
                episode = target.episode,
            )?.toStreamItems().orEmpty()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            summary = summary.copy(failed = summary.failed + 1)
            onProgress(summary)
            continue
        }

        val stream = selectCaliumDownloadStream(
            streams = streams,
            selection = selection,
            hlsSupported = hlsSupported,
        )
        if (stream == null) {
            summary = summary.copy(unavailable = summary.unavailable + 1)
            onProgress(summary)
            continue
        }

        val actualQualityLabel = stream.name?.trim()?.takeIf { it.isNotBlank() }
        val actualAudioLabel = stream.caliumAudioSourceLabel()
        if (downloadRenditionIdentitySuffix(actualQualityLabel, actualAudioLabel) == null) {
            // Do not create a second, label-less row for a Calium episode.
            summary = summary.copy(unavailable = summary.unavailable + 1)
            onProgress(summary)
            continue
        }
        val actualKey = downloadLogicalContentKey(
            parentMetaId = meta.contentId,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            isCalium = true,
            qualityLabel = actualQualityLabel,
            audioLabel = actualAudioLabel,
        )
        if (existing.contains(actualKey)) {
            summary = summary.copy(skippedExisting = summary.skippedExisting + 1)
            onProgress(summary)
            continue
        }

        val result = try {
            sink.enqueue(meta, target, stream)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            summary = summary.copy(failed = summary.failed + 1)
            onProgress(summary)
            continue
        }

        summary = when (result) {
            DownloadEnqueueResult.Started -> summary.copy(queued = summary.queued + 1)
            DownloadEnqueueResult.Replaced -> summary.copy(replaced = summary.replaced + 1)
            DownloadEnqueueResult.MissingUrl,
            DownloadEnqueueResult.UnsupportedFormat,
            DownloadEnqueueResult.InsufficientStorage,
            -> summary.copy(failed = summary.failed + 1)
        }
        onProgress(summary)
    }

    return summary
}

internal fun selectCaliumDownloadStream(
    streams: List<StreamItem>,
    selection: CaliumDownloadSelection,
    hlsSupported: Boolean,
): StreamItem? {
    val candidates = streams.filter { it.isCaliumDownloadCandidate(hlsSupported) }
    if (candidates.isEmpty()) return null

    val audioKey = selection.audioKey?.trim()?.takeIf { it.isNotEmpty() }
    val keyMatches = if (audioKey == null) {
        emptyList()
    } else {
        candidates.filter { stream ->
            stream.behaviorHints.bingeGroup?.trim().equals(audioKey, ignoreCase = true)
        }
    }
    val audioMatches = keyMatches.ifEmpty {
        candidates.filter { stream ->
            stream.audioGroupLabel().equals(selection.audioLabel.trim(), ignoreCase = true)
        }
    }
    if (audioMatches.isEmpty()) return null

    val qualityLabel = selection.qualityLabel.trim()
    return audioMatches.firstOrNull { stream ->
        stream.name?.trim().equals(qualityLabel, ignoreCase = true)
    } ?: audioMatches.first()
}

private fun StreamItem.isCaliumDownloadCandidate(hlsSupported: Boolean): Boolean {
    if (!addonId.equals(CaliumContentIds.PROVIDER_ID, ignoreCase = true)) return false
    val url = playableDirectUrl?.trim().orEmpty()
    if (url.isEmpty()) return false
    return DownloadSources.isSupportedDownloadUrl(
        url = url,
        hlsSupported = hlsSupported,
        streamType = streamType,
    )
}

internal fun StreamItem.caliumAudioSourceLabel(): String? =
    (description ?: sourceName)
        ?.trim()
        ?.takeIf { it.isNotEmpty() }

internal fun StreamItem.audioGroupLabel(): String =
    caliumAudioSourceLabel() ?: CaliumContentIds.PROVIDER_NAME
