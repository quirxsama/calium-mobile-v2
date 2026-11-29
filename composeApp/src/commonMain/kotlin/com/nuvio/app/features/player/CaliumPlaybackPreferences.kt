package com.nuvio.app.features.player

import com.nuvio.app.features.streams.StreamItem

/**
 * Default audio language for Calium playback.
 *
 * The stored values are stable intents rather than provider group keys, because Calium labels
 * its groups but the keys behind those labels are backend-owned and can change between episodes
 * or catalog revisions.
 *
 * `ORIGINAL` matches only a group the provider itself marks as original (`Orijinal` / `Original`
 * in the group key or label). The app never labels the first stream, the first quality variant or
 * the provider's first group as original without that marker; provider order is only a last-resort
 * playable fallback when no group carries the marker.
 */
enum class CaliumAudioPreference(val storedValue: String) {
    ORIGINAL("original"),
    TURKISH("tr"),
    ENGLISH("en"),
    JAPANESE("ja");

    companion object {
        fun fromStoredValue(value: String?): CaliumAudioPreference? {
            val normalized = value?.trim()?.lowercase() ?: return null
            return entries.firstOrNull { it.storedValue == normalized }
        }
    }
}

/**
 * Default quality for Calium playback.
 *
 * Every entry is a preference, not a promise: a rendition is only selected when the provider
 * actually ships that resolution. A missing resolution falls back to the highest variant of the
 * chosen audio language instead of inventing a stream or switching language.
 */
enum class CaliumQualityPreference(val storedValue: String) {
    BEST("best"),
    P2160("2160p"),
    P1440("1440p"),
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

private fun CaliumAudioGroup.preferenceHaystack(): String = "$key $label".lowercase()

private fun CaliumAudioGroup.hasOriginalLabel(): Boolean =
    preferenceHaystack().let { it.contains("orijinal") || it.contains("original") }

/**
 * Maps a provider group to the persisted intent. The language code from the group key wins so an
 * English or Japanese dub is never mistaken for the original just because its label changed.
 * Group labels are only used when the key carries no language code.
 */
internal fun CaliumAudioGroup.audioPreference(): CaliumAudioPreference? {
    val code = languageCodeOrNull()
    return when {
        code == "tr" -> CaliumAudioPreference.TURKISH
        code == "en" || code == "eng" -> CaliumAudioPreference.ENGLISH
        code == "ja" || code == "jp" || code == "jpn" -> CaliumAudioPreference.JAPANESE
        hasOriginalLabel() -> CaliumAudioPreference.ORIGINAL
        else -> when {
            matchesAudioPreference(CaliumAudioPreference.TURKISH) -> CaliumAudioPreference.TURKISH
            matchesAudioPreference(CaliumAudioPreference.ENGLISH) -> CaliumAudioPreference.ENGLISH
            matchesAudioPreference(CaliumAudioPreference.JAPANESE) -> CaliumAudioPreference.JAPANESE
            else -> null
        }
    }
}

/**
 * True when this group can satisfy [preference].
 *
 * A group may satisfy more than one intent: a Japanese track labelled `Japonca (Orijinal)` is
 * both the original and the Japanese audio, so both settings select it. Only `ORIGINAL` requires
 * the provider's explicit original marker; language intents use the key code or the label.
 */
internal fun CaliumAudioGroup.matchesAudioPreference(preference: CaliumAudioPreference): Boolean {
    val code = languageCodeOrNull()
    val haystack = preferenceHaystack()
    return when (preference) {
        CaliumAudioPreference.ORIGINAL -> hasOriginalLabel()
        CaliumAudioPreference.TURKISH ->
            code == "tr" || haystack.contains("türkçe") ||
                haystack.contains("turkce") || haystack.contains("turkish")
        CaliumAudioPreference.ENGLISH ->
            code == "en" || code == "eng" ||
                haystack.contains("ngilizce") || haystack.contains("english")
        CaliumAudioPreference.JAPANESE ->
            code == "ja" || code == "jp" || code == "jpn" ||
                haystack.contains("japon") || haystack.contains("japanese")
    }
}

/**
 * Picks the persisted group. A missing language falls back to the provider's explicit original
 * group first. The provider's first group is returned only when no group carries an original
 * marker, as a last-resort playable fallback rather than an "original" classification.
 */
internal fun List<CaliumAudioGroup>.selectCaliumAudioGroup(
    preference: CaliumAudioPreference,
): CaliumAudioGroup? {
    firstOrNull { it.matchesAudioPreference(preference) }?.let { return it }
    if (preference != CaliumAudioPreference.ORIGINAL) {
        firstOrNull { it.matchesAudioPreference(CaliumAudioPreference.ORIGINAL) }?.let { return it }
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
