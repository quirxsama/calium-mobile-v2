package com.nuvio.app.features.player

import com.nuvio.app.features.player.skip.SkipInterval

/**
 * Segment timing the source provider already knows for the item being played.
 *
 * A provider that returns its own intro window and next-episode marker (Calium does, as
 * `content.opening` and `content.next_episode`) should attach them to the player launch instead
 * of making the player discover them again through IntroDB/AniSkip. The values are optional and
 * purely additive: when absent, the player keeps using the existing remote skip providers and
 * the configured next-episode threshold.
 *
 * Times are milliseconds relative to the start of the current item.
 */
data class PlayerSourceTiming(
    val introStartMs: Long? = null,
    val introEndMs: Long? = null,
    /**
     * Position at which the provider wants the next-episode prompt. The player turns it into a
     * "remaining time" trigger, so it keeps working for later episodes of the same series whose
     * absolute duration may differ.
     */
    val nextEpisodePromptAtMs: Long? = null,
    /** Where the timing came from (`calium`, ...). Only used for diagnostics and interval priority. */
    val provider: String? = null,
) {
    internal fun hasIntro(): Boolean =
        introStartMs?.let { start -> introEndMs?.let { end -> start >= 0L && end > start } } == true

    companion object {
        /**
         * Builds timing from a provider's clock strings (`HH:mm:ss`, `mm:ss` or plain seconds).
         * Returns null when neither a usable intro window nor a next marker remains.
         */
        fun fromClockStrings(
            introStart: String?,
            introEnd: String?,
            nextEpisodePrompt: String?,
            provider: String? = null,
        ): PlayerSourceTiming? {
            val timing = PlayerSourceTiming(
                introStartMs = parsePlayerClockMs(introStart),
                introEndMs = parsePlayerClockMs(introEnd),
                nextEpisodePromptAtMs = parsePlayerClockMs(nextEpisodePrompt),
                provider = provider,
            )
            return timing.takeIf { it.introStartMs != null || it.nextEpisodePromptAtMs != null }
        }
    }
}

internal fun parsePlayerClockMs(value: String?): Long? {
    val text = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val parts = text.split(':')
    val seconds = when (parts.size) {
        1 -> parts[0].toLongOrNull()
        2 -> parts[0].toLongOrNull()?.let { minutes ->
            parts[1].toLongOrNull()?.let { sec -> minutes * 60L + sec }
        }
        3 -> parts[0].toLongOrNull()?.let { hours ->
            parts[1].toLongOrNull()?.let { minutes ->
                parts[2].toLongOrNull()?.let { sec -> hours * 3600L + minutes * 60L + sec }
            }
        }
        else -> null
    } ?: return null
    return (seconds * 1_000L).takeIf { it >= 0L }
}

internal const val SOURCE_TIMING_PROVIDER = "source"

/**
 * The IMDb id an IntroDB lookup must use for this video id.
 *
 * A provider that embeds the id in the video id (`tt…`) wins. Otherwise, an exact IMDb id resolved
 * for the content (Calium's TMDB external-id lookup) is used. No title/name matching happens here;
 * a null result simply skips the remote recap/outro lookup.
 */
internal fun skipLookupImdbId(videoId: String, imdbFromContent: String?): String? =
    videoId.substringBefore(':').takeIf { it.startsWith("tt") } ?: imdbFromContent

/**
 * The intro window as a provider-priority skip interval, or null when the timing is incomplete or
 * implausible. Calium never sends an inverted or negative window; when it does, ignore it rather
 * than seek somewhere the user did not ask for.
 */
internal fun PlayerSourceTiming.introSkipInterval(): SkipInterval? {
    if (!hasIntro()) return null
    val start = introStartMs ?: return null
    val end = introEndMs ?: return null
    return SkipInterval(
        startTime = start / 1000.0,
        endTime = end / 1000.0,
        type = "intro",
        provider = provider?.trim()?.takeIf { it.isNotEmpty() } ?: SOURCE_TIMING_PROVIDER,
    )
}

/**
 * How long before the end of the item the next-episode prompt should appear, or null when the
 * provider marker is missing or implausible.
 *
 * Calium publishes one shared marker (`next_episode`): the Flutter player uses it as the prompt
 * time, the web player as the outro start. Neither client reads `next_episode_end`/`finish`, so
 * there is no second data point to place the card before the outro. Markers outside the second
 * half of the item are rejected: an episode number or a duration parsed as a timestamp must never
 * trigger an early switch. The result is capped at half the duration so a broken marker cannot
 * make the card appear at the start.
 */
internal fun nextEpisodePromptLeadFromSource(
    promptAtMs: Long?,
    durationMs: Long,
): Long? {
    if (durationMs <= 0L) return null
    val marker = promptAtMs
        ?.takeIf { it > durationMs / 2L && it < durationMs }
        ?: return null
    return (durationMs - marker).coerceAtMost(durationMs / 2L)
}
