package com.nuvio.app.features.downloads

/**
 * A rendition the player/UI wants to prefer when several local files exist for
 * one logical episode.
 *
 * All fields are optional so callers can pass only what they know. An empty
 * preference matches nothing; a non-empty preference never falls back to a
 * label-only match when the caller supplied a group key.
 */
data class DownloadRenditionPreference(
    val renditionKey: String? = null,
    val qualityLabel: String? = null,
    val audioLabel: String? = null,
) {
    val isEmpty: Boolean
        get() = normalizeDownloadRenditionLabel(renditionKey) == null &&
            normalizeDownloadRenditionLabel(qualityLabel) == null &&
            normalizeDownloadRenditionLabel(audioLabel) == null
}

private val downloadRenditionWhitespace = Regex("\\s+")

/**
 * Stable token for a provider label.
 *
 * Trim, collapse internal whitespace and fold case. The length-prefixed key
 * below makes the result unambiguous even when labels contain separators.
 */
internal fun normalizeDownloadRenditionLabel(value: String?): String? =
    value
        ?.trim()
        ?.replace(downloadRenditionWhitespace, " ")
        ?.lowercase()
        ?.takeIf { it.isNotEmpty() }

/**
 * Episode-only identity. This is the legacy key and is still the identity for
 * non-Calium downloads and for Calium rows that do not have both explicit
 * quality and audio labels.
 */
internal fun downloadEpisodeContentKey(
    parentMetaId: String,
    seasonNumber: Int?,
    episodeNumber: Int?,
): String = if (seasonNumber != null && episodeNumber != null) {
    "${parentMetaId.trim()}|$seasonNumber|$episodeNumber"
} else {
    "${parentMetaId.trim()}|movie"
}

/**
 * Calium-only rendition suffix.
 *
 * The Flutter original identifies a task by episode + quality + audio, not by
 * the audio-group key. `sourceRenditionKey` is therefore kept for refresh and
 * preference matching, but it is deliberately not part of duplicate identity:
 * two groups that expose the same quality/audio labels are the same Flutter
 * task and must be skipped as duplicates.
 *
 * Null means the labels are incomplete. Callers must then keep the legacy
 * episode-only identity and must not pretend it is a distinct rendition.
 */
internal fun downloadRenditionIdentitySuffix(
    qualityLabel: String?,
    audioLabel: String?,
): String? {
    val quality = normalizeDownloadRenditionLabel(qualityLabel) ?: return null
    val audio = normalizeDownloadRenditionLabel(audioLabel) ?: return null
    return "|calium|q${quality.length}:$quality|a${audio.length}:$audio"
}

/**
 * Full logical identity used by the download store.
 *
 * Non-Calium keeps exactly the previous episode/movie key. Calium gets the
 * rendition suffix only when both explicit labels exist; otherwise it falls
 * back to the same legacy key so an incomplete provider response cannot create
 * an ambiguous second row.
 */
internal fun downloadLogicalContentKey(
    parentMetaId: String,
    seasonNumber: Int?,
    episodeNumber: Int?,
    isCalium: Boolean,
    qualityLabel: String?,
    audioLabel: String?,
): String {
    val episodeKey = downloadEpisodeContentKey(parentMetaId, seasonNumber, episodeNumber)
    if (!isCalium) return episodeKey
    return episodeKey + (downloadRenditionIdentitySuffix(qualityLabel, audioLabel) ?: "")
}

/**
 * Exact preference match. A supplied group key is compared with the persisted
 * rendition key, so a caller that knows the group never matches a different
 * group just because labels happen to overlap.
 */
internal fun caliumRenditionMatchesPreference(
    sourceRenditionKey: String?,
    sourceQualityLabel: String?,
    sourceAudioLabel: String?,
    preference: DownloadRenditionPreference?,
): Boolean {
    if (preference == null || preference.isEmpty) return false
    val preferredKey = normalizeDownloadRenditionLabel(preference.renditionKey)
    val preferredQuality = normalizeDownloadRenditionLabel(preference.qualityLabel)
    val preferredAudio = normalizeDownloadRenditionLabel(preference.audioLabel)
    if (preferredKey != null &&
        normalizeDownloadRenditionLabel(sourceRenditionKey) != preferredKey
    ) {
        return false
    }
    if (preferredQuality != null &&
        normalizeDownloadRenditionLabel(sourceQualityLabel) != preferredQuality
    ) {
        return false
    }
    if (preferredAudio != null &&
        normalizeDownloadRenditionLabel(sourceAudioLabel) != preferredAudio
    ) {
        return false
    }
    return true
}

internal fun downloadRenditionQualityRank(qualityLabel: String?): Int {
    val normalized = normalizeDownloadRenditionLabel(qualityLabel) ?: return 0
    val digits = normalized.filter(Char::isDigit).take(4).toIntOrNull() ?: return 0
    return if (normalized.endsWith("k") && digits in 1..16) digits * 1000 else digits
}

/**
 * Pure sort inputs for deterministic offline lookup.
 *
 * Preference match wins. Otherwise the highest quality label wins, then the
 * newest item, then the stable generated download id. Legacy rows have rank 0,
 * so a complete explicit rendition is preferred when both exist.
 */
internal data class DownloadRenditionSortKey(
    val preferenceMatch: Boolean,
    val qualityRank: Int,
    val createdAtEpochMs: Long,
    val id: String,
)

internal val downloadRenditionSortComparator: Comparator<DownloadRenditionSortKey> =
    compareByDescending<DownloadRenditionSortKey> { it.preferenceMatch }
        .thenByDescending { it.qualityRank }
        .thenByDescending { it.createdAtEpochMs }
        .thenBy { it.id }
