package com.nuvio.app.features.player

import com.nuvio.app.features.streams.StreamItem

/**
 * The value must stay in sync with the Calium content provider's addon id. It lives with the
 * pure grouping rules so the selection policy can be tested without the Compose player runtime.
 */
internal const val CALIUM_PLAYER_PROVIDER_ID = "calium"

/**
 * Pure grouping/lookup rules for providers that expose each audio language as its own stream URL
 * with one variant per quality (Calium does). The player keeps such a provider's language list in
 * the existing audio sheet and switches URLs, retaining the current position and, when possible,
 * the current quality.
 *
 * No provider names, URLs or UI live here; the runtime adapter maps `StreamItem`s onto
 * [CaliumAudioVariant].
 */
internal data class CaliumAudioVariant(
    val groupKey: String,
    val groupLabel: String,
    val qualityLabel: String?,
    val url: String,
)

internal data class CaliumAudioGroup(
    val key: String,
    /** Human label from the provider, e.g. "Türkçe Dublaj". */
    val label: String,
    val variants: List<CaliumAudioVariant>,
) {
    /**
     * The variant with the requested quality, else the highest quality the group offers.
     * Matching ignores case and a trailing/leading "p" so `1080p`, `1080` and `1080P` agree.
     */
    fun variantMatching(qualityLabel: String?): CaliumAudioVariant {
        val requested = qualityRank(qualityLabel)
        if (requested > 0) {
            variants.firstOrNull { qualityRank(it.qualityLabel) == requested }?.let { return it }
        }
        return variants.maxByOrNull { qualityRank(it.qualityLabel) } ?: variants.first()
    }
}

/**
 * Groups variants by their provider audio key, preserving the provider's order for both groups and
 * variants. Variants without a URL are dropped; groups left without variants never surface, which
 * is what hides an advertised-but-empty dub.
 */
internal fun List<CaliumAudioVariant>.toCaliumAudioGroups(): List<CaliumAudioGroup> {
    val groups = LinkedHashMap<String, MutableList<CaliumAudioVariant>>()
    forEach { variant ->
        val key = variant.groupKey.trim()
        val url = variant.url.trim()
        if (key.isEmpty() || url.isEmpty()) return@forEach
        groups.getOrPut(key) { mutableListOf() }.add(
            variant.copy(groupKey = key, url = url),
        )
    }
    return groups.map { (key, variants) ->
        CaliumAudioGroup(
            key = key,
            label = variants.firstOrNull()?.groupLabel?.trim()?.takeIf { it.isNotEmpty() }
                ?: key,
            variants = variants.distinctBy { it.url },
        )
    }
}

private fun qualityRank(label: String?): Int {
    val digits = label?.trim()?.filter(Char::isDigit)?.take(4)?.toString().orEmpty()
    return digits.toIntOrNull() ?: 0
}

/**
 * Two/three-letter language code at the tail of the provider group key (`calium:tr` -> `tr`).
 * Keys that are whole words (`calium:original`, `calium:japanese`) intentionally return null, so
 * callers only treat a real ISO-shaped code as authoritative.
 */
internal fun CaliumAudioGroup.languageCodeOrNull(): String? {
    val code = key.substringAfterLast(':').trim().lowercase()
    return code.takeIf { it.length in 2..3 && it.all(Char::isLetter) }
}

/** Maps one Calium stream onto its audio/quality variant, or null for other providers. */
internal fun StreamItem.toCaliumAudioVariantOrNull(): CaliumAudioVariant? {
    if (!addonId.equals(CALIUM_PLAYER_PROVIDER_ID, ignoreCase = true)) return null
    val url = playableDirectUrl ?: return null
    val label = sourceName?.trim()?.takeIf { it.isNotEmpty() }
        ?: description?.trim()?.takeIf { it.isNotEmpty() }
        ?: addonName
    val key = behaviorHints.bingeGroup?.trim()?.takeIf { it.isNotEmpty() }
        ?: sourceName?.trim()?.takeIf { it.isNotEmpty() }
        ?: label
    return CaliumAudioVariant(
        groupKey = key,
        groupLabel = label,
        qualityLabel = name?.trim()?.takeIf { it.isNotEmpty() },
        url = url,
    )
}

internal fun StreamItem.caliumAudioGroupKey(): String? =
    toCaliumAudioVariantOrNull()?.groupKey

/**
 * Picks the variant for the next episode that keeps the current audio language and, when the
 * provider has it, the current quality. Falls back to the highest quality of the same language,
 * then, when a missing current language is reported and preferences are supplied, to the persisted
 * Calium audio group and quality, and finally to whatever the provider returned.
 */
internal fun List<CaliumAudioVariant>.selectProvidedEpisodeVariant(
    groupKey: String?,
    qualityLabel: String?,
    fallbackAudioPreference: CaliumAudioPreference? = null,
    fallbackQualityPreference: CaliumQualityPreference? = null,
): CaliumAudioVariant? {
    val playable = filter { it.url.isNotBlank() }
    if (playable.isEmpty()) return null
    val key = groupKey?.trim()?.takeIf { it.isNotEmpty() }
    val groups = playable.toCaliumAudioGroups()
    val currentGroup = key?.let { group -> groups.firstOrNull { it.key == group } }
    val selectedGroup = currentGroup
        ?: fallbackAudioPreference?.let { groups.selectCaliumAudioGroup(it) }

    if (selectedGroup != null) {
        val requestedQuality = if (currentGroup != null) {
            qualityLabel
        } else {
            fallbackQualityPreference?.storedValue ?: qualityLabel
        }
        val selected = selectedGroup.variantMatching(requestedQuality)
        playable.firstOrNull { it.url == selected.url }?.let { return it }
    }

    val pool = if (key != null) playable.filter { it.groupKey == key }.ifEmpty { playable } else playable
    val requested = qualityRank(qualityLabel)
    if (requested > 0) {
        pool.firstOrNull { qualityRank(it.qualityLabel) == requested }?.let { return it }
    }
    return pool.maxByOrNull { qualityRank(it.qualityLabel) } ?: pool.first()
}
