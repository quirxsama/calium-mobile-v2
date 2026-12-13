package com.nuvio.app.features.downloads

import com.nuvio.app.features.caliumcontent.CaliumContentIds
import com.nuvio.app.features.streams.StreamItem

internal data class CaliumDownloadQualityChoice(
    val label: String,
    val stream: StreamItem,
)

internal data class CaliumDownloadAudioChoice(
    val key: String?,
    val label: String,
    val qualities: List<CaliumDownloadQualityChoice>,
)

/**
 * Audio groups and their quality variants, in provider order.
 *
 * `CaliumEpisodeSources.toStreamItems()` already sorts each group from highest
 * to lowest quality, so the first quality is the default without inventing a
 * new ordering rule.
 */
internal data class CaliumDownloadCatalog(
    val audios: List<CaliumDownloadAudioChoice>,
) {
    val isEmpty: Boolean
        get() = audios.isEmpty()

    fun defaultSelection(): CaliumDownloadSelection? {
        val audio = audios.firstOrNull { it.qualities.isNotEmpty() } ?: return null
        val quality = audio.qualities.firstOrNull() ?: return null
        return CaliumDownloadSelection(
            audioKey = audio.key,
            audioLabel = audio.label,
            qualityLabel = quality.label,
        )
    }

    fun audioFor(selection: CaliumDownloadSelection?): CaliumDownloadAudioChoice? {
        if (selection == null) return audios.firstOrNull { it.qualities.isNotEmpty() }
        return matchingAudio(selection) ?: audios.firstOrNull { it.qualities.isNotEmpty() }
    }

    // An automatic download must never fall back to an unrelated group or quality.
    fun smartStreamFor(selection: CaliumDownloadSelection): StreamItem? =
        matchingAudio(selection)?.qualities?.firstOrNull {
            it.label.trim().equals(selection.qualityLabel.trim(), ignoreCase = true)
        }?.stream

    private fun matchingAudio(selection: CaliumDownloadSelection): CaliumDownloadAudioChoice? {
        val key = selection.audioKey?.trim()?.takeIf { it.isNotEmpty() }
        return audios.firstOrNull { audio ->
            key != null && audio.key?.trim().equals(key, ignoreCase = true)
        } ?: audios.firstOrNull { audio ->
            audio.label.trim().equals(selection.audioLabel.trim(), ignoreCase = true)
        }
    }

    fun qualityFor(selection: CaliumDownloadSelection?): CaliumDownloadQualityChoice? {
        val audio = audioFor(selection) ?: return null
        val label = selection?.qualityLabel?.trim().orEmpty()
        return audio.qualities.firstOrNull { quality ->
            quality.label.trim().equals(label, ignoreCase = true)
        } ?: audio.qualities.firstOrNull()
    }
}

internal fun buildCaliumDownloadCatalog(
    streams: List<StreamItem>,
    hlsSupported: Boolean,
): CaliumDownloadCatalog {
    val groups = LinkedHashMap<String, Pair<String?, String>>()
    val groupedStreams = LinkedHashMap<String, MutableList<StreamItem>>()

    streams.forEach { stream ->
        if (!stream.addonId.equals(CaliumContentIds.PROVIDER_ID, ignoreCase = true)) return@forEach
        val url = stream.playableDirectUrl?.trim().orEmpty()
        if (url.isEmpty()) return@forEach
        if (!DownloadSources.isSupportedDownloadUrl(url, hlsSupported, stream.streamType)) return@forEach

        val audioLabel = stream.audioGroupLabel()
        val audioKey = stream.behaviorHints.bingeGroup
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        val groupId = audioKey ?: audioLabel
        groups.putIfAbsent(groupId, audioKey to audioLabel)
        groupedStreams.getOrPut(groupId) { mutableListOf() }.add(stream)
    }

    val audios = groups.map { (groupId, identity) ->
        val (key, label) = identity
        val qualities = groupedStreams[groupId]
            .orEmpty()
            .mapNotNull { stream ->
                val quality = stream.name?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                CaliumDownloadQualityChoice(label = quality, stream = stream)
            }
            .distinctBy { it.label.lowercase() }
        CaliumDownloadAudioChoice(
            key = key,
            label = label,
            qualities = qualities,
        )
    }.filter { it.qualities.isNotEmpty() }

    return CaliumDownloadCatalog(audios = audios)
}
