package com.nuvio.app.features.player

import com.nuvio.app.features.caliumcontent.CaliumContentIds
import com.nuvio.app.features.downloads.DownloadItem
import com.nuvio.app.features.downloads.DownloadRenditionPreference
import com.nuvio.app.features.downloads.DownloadsRepository
import com.nuvio.app.features.downloads.caliumAudioSourceLabel
import com.nuvio.app.features.downloads.caliumRenditionMatchesPreference
import com.nuvio.app.features.downloads.downloadRenditionQualityRank
import com.nuvio.app.features.downloads.isCaliumDownload
import com.nuvio.app.features.downloads.normalizeDownloadRenditionLabel

/*
 * Automatic offline rendition selection for Calium.
 *
 * Network playback keeps the audio language that is playing, then the current quality inside that
 * language, and only then falls back to the profile's Calium audio/quality intent. Offline
 * selection mirrors that order:
 *
 * 1. same audio + same quality,
 * 2. same audio, best available quality,
 * 3. profile audio intent + profile quality,
 * 4. profile audio intent, best available quality,
 * 5. whatever the download store ranks first (legacy fallback).
 *
 * The download store's comparator ranks an exact [DownloadRenditionPreference] first and then
 * quality globally, so "same audio, then best quality" cannot be expressed as one preference.
 * The ordered chain below is therefore matched against the repository's already-sorted renditions.
 * The chosen row is returned directly from that validated snapshot: a second `findPlayableDownload`
 * would prioritize *any* exact video-id row before the preference and could swap in a different
 * rendition (for example a legacy alternate video id with the wrong audio).
 *
 * Only Calium downloads are reordered here. Non-Calium lookups keep the plain selector exactly
 * as they were, and a single exact download row is never replaced by a different one.
 */

/** The label fields the download store persists for one Calium rendition. */
internal data class CaliumOfflineRendition(
    val id: String,
    val renditionKey: String?,
    val qualityLabel: String?,
    val audioLabel: String?,
)

internal fun DownloadItem.toCaliumOfflineRendition(): CaliumOfflineRendition =
    CaliumOfflineRendition(
        id = id,
        renditionKey = sourceRenditionKey,
        qualityLabel = sourceQualityLabel,
        audioLabel = sourceAudioLabel,
    )

/**
 * Preference chain for automatic offline selection, in network-priority order.
 *
 * [currentAudioLabel] and [currentQualityLabel] come from the rendition that is playing. The
 * profile intent comes from the profile-scoped `caliumDefaultAudioGroup` / `caliumDefaultQuality`
 * settings, and is resolved to a concrete audio label only from the renditions that actually
 * exist locally. A preference with an empty audio label is never produced.
 *
 * Audio is matched by its label rather than the provider group key: the Calium backend can change
 * group keys between episodes, while the download row persists the label the member sees. The
 * chosen row is returned from the validated snapshot, so its own persisted key is never rewritten.
 */
internal fun caliumOfflineRenditionPreferences(
    settings: PlayerSettingsUiState,
    currentAudioLabel: String?,
    currentQualityLabel: String?,
    available: List<CaliumOfflineRendition>,
): List<DownloadRenditionPreference> {
    val preferences = mutableListOf<DownloadRenditionPreference>()
    val currentAudio = currentAudioLabel?.trim()?.takeIf { it.isNotEmpty() }
    val currentQuality = currentQualityLabel?.trim()?.takeIf { it.isNotEmpty() }
    if (currentAudio != null) {
        if (currentQuality != null) {
            preferences += DownloadRenditionPreference(
                audioLabel = currentAudio,
                qualityLabel = currentQuality,
            )
            available.rankEquivalentQualityPreference(currentAudio, currentQuality)
                ?.let(preferences::add)
        }
        preferences += DownloadRenditionPreference(audioLabel = currentAudio)
    }

    val profileAudio = available.selectProfileAudioLabel(settings.caliumDefaultAudioGroup)
    if (profileAudio != null) {
        val profileQuality = settings.caliumDefaultQuality
            .takeUnless { it == CaliumQualityPreference.BEST }
            ?.storedValue
        if (profileQuality != null) {
            preferences += DownloadRenditionPreference(
                audioLabel = profileAudio,
                qualityLabel = profileQuality,
            )
            available.rankEquivalentQualityPreference(profileAudio, profileQuality)
                ?.let(preferences::add)
        }
        preferences += DownloadRenditionPreference(audioLabel = profileAudio)
    }

    return preferences.distinctBy { it.normalizedSignature() }
}

/**
 * Picks the rendition the preference chain ranks first.
 *
 * [available] must be in the download store's playback order (best quality first). A later chain
 * entry therefore means "best quality within that audio", matching the network selector's
 * "current quality, else best in the group" rule. If no preference matches, the store's own first
 * row is kept rather than inventing a different order.
 */
internal fun selectCaliumOfflineRendition(
    available: List<CaliumOfflineRendition>,
    preferences: List<DownloadRenditionPreference>,
): CaliumOfflineRendition? {
    if (available.isEmpty()) return null
    return preferences.firstNotNullOfOrNull { preference ->
        available.firstOrNull { rendition ->
            caliumRenditionMatchesPreference(
                sourceRenditionKey = rendition.renditionKey,
                sourceQualityLabel = rendition.qualityLabel,
                sourceAudioLabel = rendition.audioLabel,
                preference = preference,
            )
        }
    } ?: available.first()
}

/**
 * Automatic offline lookup used by next-episode autoplay and the episode panel.
 *
 * Calium content applies the preference chain above. Every other lookup is the unchanged plain
 * `findPlayableDownload` call, and the exact-row path (`DownloadItem.toRenditionPreference`) is
 * untouched. The chosen Calium row is returned from the `playableRenditionsFor` snapshot, which
 * already validated local playability over the exact-video + episode union. It is deliberately
 * not looked up again: `findPlayableDownload` prioritizes any exact video-id match before the
 * rendition preference, so a legacy alternate video id could replace the selected row.
 */
internal fun findAutomaticDownloadRendition(
    parentMetaId: String,
    seasonNumber: Int?,
    episodeNumber: Int?,
    videoId: String?,
    settings: PlayerSettingsUiState,
    currentAudioLabel: String? = null,
    currentQualityLabel: String? = null,
): DownloadItem? {
    if (!CaliumContentIds.isCaliumId(parentMetaId) && !CaliumContentIds.isCaliumId(videoId)) {
        return DownloadsRepository.findPlayableDownload(
            parentMetaId = parentMetaId,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            videoId = videoId,
        )
    }

    val caliumItems = DownloadsRepository.playableRenditionsFor(
        parentMetaId = parentMetaId,
        seasonNumber = seasonNumber,
        episodeNumber = episodeNumber,
        videoId = videoId,
    ).filter { it.isCaliumDownload() }
    if (caliumItems.isEmpty()) {
        return DownloadsRepository.findPlayableDownload(
            parentMetaId = parentMetaId,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            videoId = videoId,
        )
    }

    // Return the item from the validated snapshot. A second findPlayableDownload would prefer an
    // exact video-id row before the preference and could swap a legacy alternate-video row in.
    return selectCaliumOfflineDownload(
        items = caliumItems,
        settings = settings,
        currentAudioLabel = currentAudioLabel,
        currentQualityLabel = currentQualityLabel,
    )
}

/**
 * Snapshot-only item selection shared by [findAutomaticDownloadRendition].
 *
 * [items] must be the validated `playableRenditionsFor` result for one logical episode. The
 * returned object is that snapshot row, never a re-query: the store also unions exact-video
 * rows, and its video-first selector can return a different rendition than the preference chain
 * chose.
 */
internal fun selectCaliumOfflineDownload(
    items: List<DownloadItem>,
    settings: PlayerSettingsUiState,
    currentAudioLabel: String?,
    currentQualityLabel: String?,
): DownloadItem? {
    if (items.isEmpty()) return null
    val renditions = items.map { it.toCaliumOfflineRendition() }
    val chosen = selectCaliumOfflineRendition(
        available = renditions,
        preferences = caliumOfflineRenditionPreferences(
            settings = settings,
            currentAudioLabel = currentAudioLabel,
            currentQualityLabel = currentQualityLabel,
            available = renditions,
        ),
    ) ?: return null
    return items.firstOrNull { it.id == chosen.id }
}

/** Audio label of the Calium rendition that is playing, or of the local row when it is downloaded. */
internal fun PlayerScreenRuntime.caliumPlayingAudioLabel(): String? {
    if (!isCaliumPlayback()) return null
    return activeStream?.caliumAudioSourceLabel()
        ?: activeStreamSubtitle?.trim()?.takeIf { it.isNotEmpty() }
}

/** Quality label of the playing rendition, including a currently downloaded episode. */
internal fun PlayerScreenRuntime.caliumPlayingQualityLabel(): String? =
    if (isCaliumPlayback()) {
        activeStream?.name?.trim()?.takeIf { it.isNotEmpty() }
            ?: activeStreamTitle.trim().takeIf { it.isNotEmpty() }
    } else {
        activeStream?.name
    }

private fun List<CaliumOfflineRendition>.selectProfileAudioLabel(
    preference: CaliumAudioPreference,
): String? {
    val groups = mapNotNull { rendition ->
        val label = rendition.audioLabel?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        val key = rendition.renditionKey?.trim()?.takeIf { it.isNotEmpty() } ?: label
        CaliumAudioGroup(key = key, label = label, variants = emptyList())
    }.distinctBy { it.key.lowercase() to it.label.lowercase() }
    return groups.selectCaliumAudioGroup(preference)?.label
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
}

/**
 * Exact preference for the local row whose quality rank equals [requestedQualityLabel].
 *
 * Network selection compares quality by rank (`1080p` == `1080`), while a download preference
 * compares labels. Reusing the local row's own label keeps that equivalence without changing the
 * download store's comparator.
 */
private fun List<CaliumOfflineRendition>.rankEquivalentQualityPreference(
    audioLabel: String,
    requestedQualityLabel: String,
): DownloadRenditionPreference? {
    val audio = normalizeDownloadRenditionLabel(audioLabel) ?: return null
    val requestedRank = downloadRenditionQualityRank(requestedQualityLabel)
    if (requestedRank <= 0) return null
    val match = firstOrNull { rendition ->
        normalizeDownloadRenditionLabel(rendition.audioLabel) == audio &&
            downloadRenditionQualityRank(rendition.qualityLabel) == requestedRank
    } ?: return null
    val quality = match.qualityLabel?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return DownloadRenditionPreference(audioLabel = audioLabel, qualityLabel = quality)
}

private fun DownloadRenditionPreference.normalizedSignature(): String =
    listOf(renditionKey, qualityLabel, audioLabel)
        .joinToString("|") { normalizeDownloadRenditionLabel(it).orEmpty() }
