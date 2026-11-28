package com.nuvio.app.features.player

/**
 * Bounded recovery for a silent mid-playback stall: the engine reports buffering, playback was
 * requested, and the position does not move. The source is reopened at the same position at most
 * [maxAttempts] times; after that the caller surfaces a terminal error instead of looping.
 *
 * The attempts counter deliberately survives a successful reopen. A source that stalls, recovers,
 * and stalls again is still unhealthy, and resetting the counter would allow an endless
 * reopen loop. It is reset only when the source or the item changes.
 *
 * Pure by design: the caller supplies the clock so the behaviour is testable without timers.
 */
internal enum class PlaybackStallDecision {
    None,
    Reopen,
    Exhausted,
}

internal class PlaybackStallRecovery(
    private val maxAttempts: Int = MAX_STALL_RECOVERY_ATTEMPTS,
    private val stallThresholdMs: Long = STALL_RECOVERY_THRESHOLD_MS,
) {
    private var stagnantSinceMs: Long? = null
    private var lastPositionMs: Long? = null
    private var exhaustedReported = false

    var attempts: Int = 0
        private set

    /** Called when the source/item changes: a new source deserves its own attempt budget. */
    fun resetAttempts() {
        attempts = 0
        exhaustedReported = false
        resetStagnation()
    }

    fun resetStagnation() {
        stagnantSinceMs = null
        lastPositionMs = null
    }

    fun observe(
        isEligible: Boolean,
        isBuffering: Boolean,
        positionMs: Long,
        nowMs: Long,
    ): PlaybackStallDecision {
        if (!isEligible || !isBuffering) {
            resetStagnation()
            return PlaybackStallDecision.None
        }

        val last = lastPositionMs
        lastPositionMs = positionMs
        if (last != null && positionMs > last + STALL_POSITION_PROGRESS_MS) {
            // Playback moved: the current buffering episode is normal.
            stagnantSinceMs = null
            return PlaybackStallDecision.None
        }

        val since = stagnantSinceMs ?: nowMs.also { stagnantSinceMs = it }
        if (nowMs - since < stallThresholdMs) return PlaybackStallDecision.None

        if (attempts >= maxAttempts) {
            if (exhaustedReported) return PlaybackStallDecision.None
            exhaustedReported = true
            return PlaybackStallDecision.Exhausted
        }

        attempts += 1
        // Start a fresh window so the next attempt gets its own grace period.
        stagnantSinceMs = null
        return PlaybackStallDecision.Reopen
    }
}

internal const val MAX_STALL_RECOVERY_ATTEMPTS = 3

/** Matches Calium's eight second buffering watchdog. */
internal const val STALL_RECOVERY_THRESHOLD_MS = 8_000L

internal const val STALL_WATCH_INTERVAL_MS = 1_000L

/** Position movement smaller than this is jitter, not playback progress. */
internal const val STALL_POSITION_PROGRESS_MS = 250L

/** Only plain network sources can be reopened by recreating the player surface. */
internal fun isReopenableNetworkSource(url: String?): Boolean {
    val value = url?.trim()?.lowercase() ?: return false
    return value.startsWith("http://") || value.startsWith("https://")
}
