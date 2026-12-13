package com.nuvio.app.features.player.skip

import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.watching.domain.isShortPlaceholderDuration

object PlayerNextEpisodeRules {

    fun resolveNextEpisode(
        videos: List<MetaVideo>,
        currentSeason: Int?,
        currentEpisode: Int?,
    ): MetaVideo? = nextEpisodePlan(videos, currentSeason, currentEpisode, mainStoryOnly = false)?.target

    internal data class NextEpisodePlan(
        val target: MetaVideo,
        val skippedCount: Int = 0,
        val firstSkipped: MetaVideo? = null,
    )

    internal fun nextEpisodePlan(
        videos: List<MetaVideo>,
        currentSeason: Int?,
        currentEpisode: Int?,
        mainStoryOnly: Boolean,
    ): NextEpisodePlan? {
        if (currentSeason == null || currentEpisode == null) return null
        val sortedEpisodes = videos
            .filter { it.season != null && it.episode != null }
            .sortedWith(
                compareBy<MetaVideo> { it.season ?: Int.MAX_VALUE }
                    .thenBy { it.episode ?: Int.MAX_VALUE }
            )

        val currentIndex = sortedEpisodes.indexOfFirst {
            it.season == currentSeason && it.episode == currentEpisode
        }
        if (currentIndex < 0) return null
        // Find the current episode before skipping, so a manually played filler can still advance.
        val start = currentIndex + 1
        var index = start
        while (mainStoryOnly && sortedEpisodes.getOrNull(index)?.filler == true) index++
        return NextEpisodePlan(
            target = sortedEpisodes.getOrNull(index) ?: return null,
            skippedCount = index - start,
            firstSkipped = if (index > start) sortedEpisodes[start] else null,
        )
    }

    /**
     * Whether the next-episode card belongs on screen at [positionMs].
     *
     * Timing precedence, highest first:
     * 1. [sourcePromptLeadMs], the provider's own `next_episode` marker. It describes this exact
     *    copy and is the shared prompt/outro start in both original Calium clients.
     * 2. Verified chapter/outro windows in [skipIntervals] (chapter-titled ED/credits, IntroDB
     *    outro). They are handled when no provider marker exists and are never preempted by the
     *    Calium fallback below.
     * 3. [caliumLastSecondsFallbackMs], the original Flutter player's last-seconds fallback, only
     *    for Calium episodes that published no usable marker.
     * 4. The configured percentage/minutes threshold, unchanged for Nuvio playback.
     *
     * Calium publishes a single marker, so when that marker also marks the outro start the card
     * cannot be placed earlier without inventing an offset; the fallback parameter below only
     * covers the no-marker case.
     */
    fun shouldShowNextEpisodeCard(
        positionMs: Long,
        durationMs: Long,
        skipIntervals: List<SkipInterval>,
        thresholdMode: NextEpisodeThresholdMode,
        thresholdPercent: Float,
        thresholdMinutesBeforeEnd: Float,
        sourcePromptLeadMs: Long? = null,
        /**
         * Original Flutter fallback: the last 8 seconds of any item longer than 15 seconds, used
         * only when the source response carries no usable `next_episode` marker. Null disables it
         * for every provider other than Calium.
         */
        caliumLastSecondsFallbackMs: Long? = null,
    ): Boolean {
        if (isShortPlaceholderDuration(durationMs)) return false
        // 1. Provider marker.
        if (sourcePromptLeadMs != null && sourcePromptLeadMs >= 0L) {
            if (durationMs <= 0L) return false
            val remainingMs = durationMs - positionMs
            return remainingMs <= sourcePromptLeadMs.coerceAtMost(durationMs / 2L)
        }
        val outroSegments = skipIntervals.filter { it.type in OUTRO_SEGMENT_TYPES }

        if (outroSegments.isNotEmpty()) {
            if (durationMs <= 0L) return false

            // Use the same post-credits detection as the skip button so the
            // next-episode card never appears over a post-credits scene.
            val latestOutro = outroSegments.maxByOrNull { it.endTime }
            val postCreditsScene = latestOutro?.findFollowingPostCreditsScene(skipIntervals, durationMs)

            if (postCreditsScene != null) {
                val sceneEndMs = (postCreditsScene.endTime * 1_000.0).toLong()
                    .coerceAtMost(durationMs)
                val userTriggerMs = userThresholdPositionMs(
                    durationMs, thresholdMode, thresholdPercent, thresholdMinutesBeforeEnd
                )
                val isHeuristic = postCreditsScene.provider == "heuristic"
                val sceneDurationMs = sceneEndMs - (postCreditsScene.startTime * 1_000.0).toLong()
                val userThresholdFromEndMs = durationMs - userTriggerMs
                return if (isHeuristic && sceneDurationMs < userThresholdFromEndMs) {
                    false
                } else if (isHeuristic) {
                    positionMs >= userTriggerMs
                } else {
                    positionMs >= maxOf(sceneEndMs, userTriggerMs)
                }
            }

            val latestOutroEndMs = (outroSegments.maxOf { it.endTime } * 1_000.0).toLong()
            val postOutroGapMs = durationMs - latestOutroEndMs

            // Calculate the user's configured threshold as milliseconds from end.
            val userThresholdMs = when (thresholdMode) {
                NextEpisodeThresholdMode.PERCENTAGE -> {
                    val clampedPercent = thresholdPercent.coerceIn(97f, 100f)
                    ((1.0 - clampedPercent / 100.0) * durationMs).toLong()
                }
                NextEpisodeThresholdMode.MINUTES_BEFORE_END -> {
                    val clampedMinutes = thresholdMinutesBeforeEnd.coerceIn(0f, 3.5f)
                    (clampedMinutes * 60_000f).toLong()
                }
            }

            return if (postOutroGapMs > userThresholdMs) {
                when (thresholdMode) {
                    NextEpisodeThresholdMode.PERCENTAGE -> {
                        val clampedPercent = thresholdPercent.coerceIn(97f, 100f)
                        (positionMs.toDouble() / durationMs.toDouble()) >= (clampedPercent / 100.0)
                    }
                    NextEpisodeThresholdMode.MINUTES_BEFORE_END -> {
                        val clampedMinutes = thresholdMinutesBeforeEnd.coerceIn(0f, 3.5f)
                        val remainingMs = durationMs - positionMs
                        remainingMs <= (clampedMinutes * 60_000f).toLong()
                    }
                }
            } else {
                // Outro ends close to the file end — fire at earliest outro start.
                positionMs / 1_000.0 >= outroSegments.minOf { it.startTime }
            }
        }

        // Fallback to the settings threshold when no outro data exists.
        if (durationMs <= 0L) return false
        // Calium-only original Flutter fallback. It stays below the provider marker and the
        // verified chapter/outro windows handled above so real segment data is never preempted.
        if (caliumLastSecondsFallbackMs != null && durationMs > CALIUM_FALLBACK_MIN_DURATION_MS) {
            return durationMs - positionMs <= caliumLastSecondsFallbackMs
        }
        return when (thresholdMode) {
            NextEpisodeThresholdMode.PERCENTAGE -> {
                val clampedPercent = thresholdPercent.coerceIn(97f, 100f)
                (positionMs.toDouble() / durationMs.toDouble()) >= (clampedPercent / 100.0)
            }
            NextEpisodeThresholdMode.MINUTES_BEFORE_END -> {
                val clampedMinutes = thresholdMinutesBeforeEnd.coerceIn(0f, 3.5f)
                val remainingMs = durationMs - positionMs
                remainingMs <= (clampedMinutes * 60_000f).toLong()
            }
        }
    }

    fun hasEpisodeAired(raw: String?): Boolean {
        val value = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return true
        val dateStr = when {
            value.length >= 10 -> value.substring(0, 10)
            else -> return true
        }
        // Parse YYYY-MM-DD
        val parts = dateStr.split("-")
        if (parts.size != 3) return true
        val year = parts[0].toIntOrNull() ?: return true
        val month = parts[1].toIntOrNull() ?: return true
        val day = parts[2].toIntOrNull() ?: return true

        val today = currentDateComponents()
        return compareDate(year, month, day, today.year, today.month, today.day) <= 0
    }

    private fun compareDate(
        y1: Int, m1: Int, d1: Int,
        y2: Int, m2: Int, d2: Int,
    ): Int {
        if (y1 != y2) return y1.compareTo(y2)
        if (m1 != m2) return m1.compareTo(m2)
        return d1.compareTo(d2)
    }

    val OUTRO_SEGMENT_TYPES = setOf("outro", "ed", "mixed-ed")

    /** Last-seconds fallback of Calium's original Flutter player when no marker is published. */
    const val CALIUM_LAST_SECONDS_FALLBACK_MS = 8_000L

    /** The Flutter player only applied that fallback to items longer than 15 seconds. */
    const val CALIUM_FALLBACK_MIN_DURATION_MS = 15_000L

    private const val POST_CREDITS_GAP_MS = 5_000L

    private fun SkipInterval.findFollowingPostCreditsScene(
        intervals: List<SkipInterval>,
        durationMs: Long,
    ): SkipInterval? {
        if (type !in OUTRO_SEGMENT_TYPES) return null
        val explicit = intervals.filter {
            it.type.trim().lowercase() == "post-credits" &&
                it.startTime.isFinite() && it.endTime.isFinite() &&
                it.startTime >= endTime && it.endTime > it.startTime &&
                (durationMs <= 0L || it.startTime * 1000.0 < durationMs)
        }.minByOrNull { it.startTime }
        if (explicit != null) return explicit
        if (durationMs > 0L) {
            val creditsEndMs = (endTime * 1000.0).toLong()
            val gapMs = durationMs - creditsEndMs
            if (gapMs > POST_CREDITS_GAP_MS) {
                return SkipInterval(
                    startTime = endTime,
                    endTime = durationMs / 1000.0,
                    type = "post-credits",
                    provider = "heuristic",
                )
            }
        }
        return null
    }

    private fun userThresholdPositionMs(
        durationMs: Long,
        thresholdMode: NextEpisodeThresholdMode,
        thresholdPercent: Float,
        thresholdMinutesBeforeEnd: Float,
    ): Long = when (thresholdMode) {
        NextEpisodeThresholdMode.PERCENTAGE -> {
            val clampedPercent = thresholdPercent.coerceIn(97f, 100f)
            kotlin.math.ceil(durationMs * (clampedPercent / 100.0)).toLong()
        }
        NextEpisodeThresholdMode.MINUTES_BEFORE_END -> {
            val clampedMinutes = thresholdMinutesBeforeEnd.coerceIn(0f, 3.5f)
            durationMs - (clampedMinutes * 60_000f).toLong()
        }
    }
}

internal expect fun currentDateComponents(): DateComponents

data class DateComponents(val year: Int, val month: Int, val day: Int)
