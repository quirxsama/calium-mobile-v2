package com.nuvio.app.features.player

import com.nuvio.app.features.streams.StreamItem

/**
 * Default audio group and quality for the first stream of a Calium item.
 *
 * Why this is not the raw provider key: Calium labels its groups, but the values behind those
 * labels are backend-owned and can change between episodes or catalog revisions. The stored
 * values are therefore the stable intent (`original` / `tr`) rather than `calium:<group>`.
 */
enum class CaliumAudioPreference(val storedValue: String) {
    ORIGINAL("original"),
    TURKISH("tr");

    companion object {
        fun fromStoredValue(value: String?): CaliumAudioPreference? {
            val normalized = value?.trim()?.lowercase() ?: return null
            return entries.firstOrNull { it.storedValue == normalized }
        }
    }
}

enum class CaliumQualityPreference(val storedValue: String) {
    BEST("best"),
    P1080("1080p"),
    P720("720p"),
    P480("480p");

    companion object {
        fun fromStoredValue(value: String?): CaliumQualityPreference? {
            val normalized = value?.trim()?.lowercase() ?: return null
            return entries.firstOrNull { it.storedValue == normalized }
        }
    }
}

/**
 * Maps a provider group to the persisted intent. The language code from the group key wins so a
 * Turkish dub is never mistaken for the original just because its label changed. Group names are
 * only used when the key carries no language code.
 */
internal fun CaliumAudioGroup.audioPreference(): CaliumAudioPreference? {
    if (languageCodeOrNull() == "tr") return CaliumAudioPreference.TURKISH
    val haystack = "$key $label".lowercase()
    return when {
        haystack.contains("orijinal") || haystack.contains("original") -> CaliumAudioPreference.ORIGINAL
        haystack.contains("türkçe") ||
            haystack.contains("turkce") ||
            haystack.contains("turkish") -> CaliumAudioPreference.TURKISH
        else -> null
    }
}

/**
 * Picks the persisted group, then falls back to the original group for a missing Turkish dub and
 * finally to whatever the provider returned first.
 */
internal fun List<CaliumAudioGroup>.selectCaliumAudioGroup(
    preference: CaliumAudioPreference,
): CaliumAudioGroup? {
    firstOrNull { it.audioPreference() == preference }?.let { return it }
    if (preference == CaliumAudioPreference.TURKISH) {
        firstOrNull { it.audioPreference() == CaliumAudioPreference.ORIGINAL }?.let { return it }
    }
    return firstOrNull()
}

/**
 * The stream to play first for the persisted choices. A requested quality that the group does not
 * offer falls back to the highest quality in that group, never to another language.
 */
internal fun List<StreamItem>.selectCaliumDefaultStream(
    audioPreference: CaliumAudioPreference,
    qualityPreference: CaliumQualityPreference,
): StreamItem? {
    val variants = mapNotNull { it.toCaliumAudioVariantOrNull() }
    val groups = variants.toCaliumAudioGroups()
    if (groups.isEmpty()) return firstOrNull { it.playableDirectUrl != null }
    val group = groups.selectCaliumAudioGroup(audioPreference) ?: return firstOrNull { it.playableDirectUrl != null }
    val variant = group.variantMatching(qualityPreference.storedValue)
    return firstOrNull { it.playableDirectUrl == variant.url }
        ?: firstOrNull { it.playableDirectUrl != null }
}

/**
 * Auto-play candidate order: the persisted language first, with that group's quality variants in
 * the provider's order (highest first), so a failed quality fallback keeps the language stable.
 */
internal fun List<StreamItem>.orderCaliumDefaultCandidates(
    audioPreference: CaliumAudioPreference,
    qualityPreference: CaliumQualityPreference,
): List<StreamItem> {
    val selected = selectCaliumDefaultStream(audioPreference, qualityPreference) ?: return this
    val selectedGroup = selected.toCaliumAudioVariantOrNull()?.groupKey ?: return this
    val (sameGroup, otherGroups) = partition { stream ->
        stream.toCaliumAudioVariantOrNull()?.groupKey == selectedGroup
    }
    return sameGroup + otherGroups
}
