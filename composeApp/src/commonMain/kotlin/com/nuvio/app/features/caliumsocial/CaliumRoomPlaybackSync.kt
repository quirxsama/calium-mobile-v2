package com.nuvio.app.features.caliumsocial

import kotlin.math.abs

/**
 * Host intent and guest drift reconciliation for Calium watch rooms.
 *
 * Every rule here is taken from the Calium web room client
 * (`src/components/rooms/room-client.tsx`): `time` is positional seconds, `sentAt` is the
 * host's epoch-millisecond stamp, the host emits play/pause/seek immediately plus a full
 * `sync` every 10 s, and the guest hard-seeks on `seek` beyond 0.9 s, on `sync` beyond
 * 3 s, and on its own 1.5 s ticker beyond 3 s. The guest clock extrapolates
 * `time + (now - sentAt) * rate`; the web client never sends a rate, so its frames project
 * at 1x, while this client carries an explicit non-1 rate additively (legacy web readers
 * ignore it). Nuvio Party's `PartySync` also multiplies by rate, so a rate-aware Calium
 * clock can be mapped to `PartyPlayback.rate` directly.
 *
 * Frames are host-only: the server rejects guest `room.playback` with
 * `error:not_host`, and the guest side below discards any frame whose `from` is not the
 * room host so a forged or replayed frame cannot steer playback.
 */
object CaliumRoomTimings {
    const val HOST_SYNC_INTERVAL_MS = 10_000L
    const val GUEST_TICK_MS = 1_500L
    const val MEMBER_JOIN_PRIME_DELAY_MS = 900L
    const val MEMBER_JOIN_STATE_DELAY_MS = 250L
    const val APPLY_SUPPRESS_MS = 300L
    const val RESYNC_SUPPRESS_MS = 120L
}

object CaliumRoomTolerance {
    const val SEEK_SECONDS = 0.9
    const val SYNC_SECONDS = 3.0
}

/** The player state the host publishes; seconds, not milliseconds. */
data class CaliumRoomPlaybackState(
    val episodeId: String? = null,
    val episodeName: String? = null,
    val positionSeconds: Double = 0.0,
    val paused: Boolean = true,
    val rate: Double = 1.0,
) {
    val positionMs: Long
        get() = caliumSecondsToMs(positionSeconds)
}

/**
 * A decoded or locally built playback intent. [from] is null for host-built frames because
 * the server stamps the sender on broadcast.
 */
data class CaliumRoomPlaybackIntent(
    val roomId: String,
    val action: CaliumRoomAction?,
    val data: CaliumRoomPlaybackData,
    val from: String? = null,
) {
    /** Null when the action is unknown, so an unactionable frame is never sent. */
    fun encode(): String? = action?.let { CaliumRoomCodec.encodePlayback(roomId, it, data) }
}

data class CaliumRoomScheduledIntent(
    val delayMs: Long,
    val intent: CaliumRoomPlaybackIntent,
)

fun CaliumRoomFrame.Playback.toPlaybackIntent(): CaliumRoomPlaybackIntent =
    CaliumRoomPlaybackIntent(
        roomId = roomId,
        action = action,
        data = data,
        from = from,
    )

/**
 * Host-side intent builders. Play/pause/seek/sync carry `rate` only when it is a valid
 * non-1 value, so default-speed frames stay byte-identical to the Calium web client and
 * old readers ignore the additive key. `episodeId`/`episodeName` are part of every intent,
 * exactly like the web client, so a guest can recover from a missed `room.update`.
 */
object CaliumRoomHost {
    fun play(roomId: String, state: CaliumRoomPlaybackState, nowMs: Long): CaliumRoomPlaybackIntent =
        build(roomId, CaliumRoomAction.Play, state, nowMs, paused = false)

    fun pause(roomId: String, state: CaliumRoomPlaybackState, nowMs: Long): CaliumRoomPlaybackIntent =
        build(roomId, CaliumRoomAction.Pause, state, nowMs, paused = true)

    /** The web client includes the current paused flag on `seek` too. */
    fun seek(roomId: String, state: CaliumRoomPlaybackState, nowMs: Long): CaliumRoomPlaybackIntent =
        build(roomId, CaliumRoomAction.Seek, state, nowMs, paused = state.paused)

    fun sync(roomId: String, state: CaliumRoomPlaybackState, nowMs: Long): CaliumRoomPlaybackIntent =
        build(roomId, CaliumRoomAction.Sync, state, nowMs, paused = state.paused)

    fun rate(roomId: String, state: CaliumRoomPlaybackState, nowMs: Long): CaliumRoomPlaybackIntent =
        CaliumRoomPlaybackIntent(
            roomId = roomId,
            action = CaliumRoomAction.Rate,
            data = CaliumRoomPlaybackData(
                rate = state.rate.takeIf { it.isFinite() && it > 0.0 },
                paused = state.paused,
                sentAtMs = nowMs,
                episodeId = state.episodeId,
                episodeName = state.episodeName,
            ),
        )

    fun episodeChange(
        roomId: String,
        state: CaliumRoomPlaybackState,
        nowMs: Long,
    ): CaliumRoomPlaybackIntent =
        CaliumRoomPlaybackIntent(
            roomId = roomId,
            action = CaliumRoomAction.EpisodeChange,
            data = CaliumRoomPlaybackData(
                timeSeconds = state.positionSeconds,
                rate = state.rate.takeIf(::isExplicitRate),
                paused = state.paused,
                sentAtMs = nowMs,
                episodeId = state.episodeId,
                episodeName = state.episodeName,
            ),
        )

    /** Web `changeEpisode` sends `episode-change` and `sync` back to back. */
    fun episodeChangeBurst(
        roomId: String,
        state: CaliumRoomPlaybackState,
        nowMs: Long,
    ): List<CaliumRoomPlaybackIntent> = listOf(
        episodeChange(roomId, state, nowMs),
        sync(roomId, state, nowMs),
    )

    /**
     * Web `onMember` re-primes a joining guest after 900 ms with `episode-change` + `sync`
     * carrying the position captured *now* (so the guest's extrapolation catches up), then
     * repeats pause/play 250 ms later with a fresh stamp.
     */
    fun memberJoinBurst(
        roomId: String,
        state: CaliumRoomPlaybackState,
        nowMs: Long,
    ): List<CaliumRoomScheduledIntent> {
        val stateAtMs = nowMs + CaliumRoomTimings.MEMBER_JOIN_PRIME_DELAY_MS +
            CaliumRoomTimings.MEMBER_JOIN_STATE_DELAY_MS
        return listOf(
            CaliumRoomScheduledIntent(
                delayMs = CaliumRoomTimings.MEMBER_JOIN_PRIME_DELAY_MS,
                intent = episodeChange(roomId, state, nowMs),
            ),
            CaliumRoomScheduledIntent(
                delayMs = CaliumRoomTimings.MEMBER_JOIN_PRIME_DELAY_MS,
                intent = sync(roomId, state, nowMs),
            ),
            CaliumRoomScheduledIntent(
                delayMs = CaliumRoomTimings.MEMBER_JOIN_PRIME_DELAY_MS +
                    CaliumRoomTimings.MEMBER_JOIN_STATE_DELAY_MS,
                intent = if (state.paused) {
                    pause(roomId, state, stateAtMs)
                } else {
                    play(roomId, state, stateAtMs)
                },
            ),
        )
    }

    fun syncDue(lastSyncSentAtMs: Long?, nowMs: Long): Boolean =
        lastSyncSentAtMs == null ||
            nowMs - lastSyncSentAtMs >= CaliumRoomTimings.HOST_SYNC_INTERVAL_MS

    private fun build(
        roomId: String,
        action: CaliumRoomAction,
        state: CaliumRoomPlaybackState,
        nowMs: Long,
        paused: Boolean,
    ): CaliumRoomPlaybackIntent = CaliumRoomPlaybackIntent(
        roomId = roomId,
        action = action,
        data = CaliumRoomPlaybackData(
            timeSeconds = state.positionSeconds,
            rate = state.rate.takeIf(::isExplicitRate),
            paused = paused,
            sentAtMs = nowMs,
            episodeId = state.episodeId,
            episodeName = state.episodeName,
        ),
    )
}

private fun isExplicitRate(rate: Double): Boolean =
    rate.isFinite() && rate > 0.0 && rate != 1.0

data class CaliumRoomClock(
    val timeSeconds: Double,
    val sentAtMs: Long,
    val rate: Double = 1.0,
)

data class CaliumRoomPendingResume(
    val positionSeconds: Double,
    val paused: Boolean,
    val rate: Double = 1.0,
)

/**
 * Guest state that survives player (re)creation. [watermarkMs] is the highest `sentAt`
 * already applied; the web client drops strictly older frames (`sentAt < lastRemoteSyncAt`)
 * and accepts equal ones. It is deliberately not reset on reconnect: `sentAt` is wall-clock
 * milliseconds, so a reconnect cannot replay an older host frame as newer.
 */
data class CaliumRoomGuestState(
    val watermarkMs: Long = Long.MIN_VALUE,
    val clock: CaliumRoomClock? = null,
    val paused: Boolean = true,
    val rate: Double = 1.0,
    val episodeId: String? = null,
    val episodeName: String? = null,
    val pendingResume: CaliumRoomPendingResume? = null,
    val lastUpdateSentAtMs: Long = Long.MIN_VALUE,
)

sealed interface CaliumRoomEffect {
    data class SwitchEpisode(
        val episodeId: String,
        val episodeName: String?,
    ) : CaliumRoomEffect

    data class SeekTo(val positionSeconds: Double) : CaliumRoomEffect

    data object Play : CaliumRoomEffect

    data object Pause : CaliumRoomEffect

    data class SetRate(val rate: Double) : CaliumRoomEffect

    data object PrepareForPlayerReload : CaliumRoomEffect
}

enum class CaliumRoomIgnore {
    RoomMismatch,
    NotHost,
    Stale,
    UnknownAction,
}

data class CaliumRoomApplyResult(
    val state: CaliumRoomGuestState,
    val effects: List<CaliumRoomEffect>,
    val ignored: CaliumRoomIgnore? = null,
)

data class CaliumRoomUpdateResult(
    val state: CaliumRoomGuestState,
    val effects: List<CaliumRoomEffect>,
    val ignored: CaliumRoomIgnore? = null,
)

data class CaliumRoomPlayerReadyResult(
    val state: CaliumRoomGuestState,
    val effects: List<CaliumRoomEffect>,
)

object CaliumRoomGuest {
    /**
     * Applies one host intent. [localPositionSeconds], [localPaused] and [localRate] describe
     * the guest player right now; position drives the seek/sync tolerance checks and the
     * other two let a `sync` emit play/pause/rate only when it actually differs, like the web
     * client. A frame without `rate` projects at 1x (legacy web compatibility).
     */
    fun apply(
        state: CaliumRoomGuestState,
        intent: CaliumRoomPlaybackIntent,
        nowMs: Long,
        localPositionSeconds: Double,
        roomId: String,
        hostId: String?,
        localPaused: Boolean = state.paused,
        localRate: Double = state.rate,
    ): CaliumRoomApplyResult {
        if (intent.roomId != roomId) {
            return CaliumRoomApplyResult(state, emptyList(), CaliumRoomIgnore.RoomMismatch)
        }
        if (hostId == null || intent.from != hostId) {
            return CaliumRoomApplyResult(state, emptyList(), CaliumRoomIgnore.NotHost)
        }
        val data = intent.data
        val sentAt = data.sentAtMs ?: nowMs
        if (sentAt < state.watermarkMs) {
            return CaliumRoomApplyResult(state, emptyList(), CaliumRoomIgnore.Stale)
        }

        var next = state.copy(watermarkMs = sentAt)
        val action = intent.action
        val effects = mutableListOf<CaliumRoomEffect>()
        var clock = next.clock
        val timeSeconds = data.timeSeconds?.coerceAtLeast(0.0)
        val episodeId = data.episodeId
        val frameRate = data.rate?.takeIf { it.isFinite() && it > 0.0 }
        val effectiveRate = frameRate ?: 1.0

        if (frameRate != null) {
            next = next.copy(rate = frameRate)
            if (frameRate != localRate) effects += CaliumRoomEffect.SetRate(frameRate)
        }

        if (episodeId != null &&
            (episodeId != next.episodeId || data.episodeName != next.episodeName)
        ) {
            next = next.copy(
                episodeId = episodeId,
                episodeName = data.episodeName,
                pendingResume = CaliumRoomPendingResume(
                    positionSeconds = timeSeconds ?: clock?.timeSeconds ?: 0.0,
                    paused = data.paused ?: next.paused,
                    rate = effectiveRate,
                ),
            )
            effects += CaliumRoomEffect.SwitchEpisode(episodeId, data.episodeName)
        }

        when (action) {
            CaliumRoomAction.Play -> {
                next = next.copy(paused = false)
                if (timeSeconds != null) {
                    clock = CaliumRoomClock(timeSeconds, sentAt, effectiveRate)
                    effects += CaliumRoomEffect.SeekTo(timeSeconds)
                }
                effects += CaliumRoomEffect.Play
            }

            CaliumRoomAction.Pause -> {
                next = next.copy(paused = true)
                if (timeSeconds != null) {
                    clock = CaliumRoomClock(timeSeconds, sentAt, effectiveRate)
                    effects += CaliumRoomEffect.SeekTo(timeSeconds)
                }
                effects += CaliumRoomEffect.Pause
            }

            CaliumRoomAction.Seek -> {
                if (timeSeconds != null) {
                    clock = CaliumRoomClock(timeSeconds, sentAt, effectiveRate)
                    if (abs(localPositionSeconds - timeSeconds) > CaliumRoomTolerance.SEEK_SECONDS) {
                        effects += CaliumRoomEffect.SeekTo(timeSeconds)
                    }
                }
            }

            CaliumRoomAction.Sync -> {
                if (timeSeconds != null) {
                    clock = CaliumRoomClock(timeSeconds, sentAt, effectiveRate)
                    if (abs(localPositionSeconds - timeSeconds) > CaliumRoomTolerance.SYNC_SECONDS) {
                        effects += CaliumRoomEffect.SeekTo(timeSeconds)
                    }
                }
                data.paused?.let { paused ->
                    next = next.copy(paused = paused)
                    if (paused != localPaused) {
                        effects += if (paused) CaliumRoomEffect.Pause else CaliumRoomEffect.Play
                    }
                }
            }

            CaliumRoomAction.Rate -> {
                // The shared rate handling above already set the state and emitted SetRate.
            }

            CaliumRoomAction.EpisodeChange -> {
                if (timeSeconds != null) {
                    next = next.copy(
                        pendingResume = CaliumRoomPendingResume(
                            positionSeconds = timeSeconds,
                            paused = data.paused ?: false,
                            rate = effectiveRate,
                        ),
                    )
                }
            }

            null -> {
                return CaliumRoomApplyResult(next.copy(clock = clock), effects, CaliumRoomIgnore.UnknownAction)
            }
        }

        return CaliumRoomApplyResult(next.copy(clock = clock), effects)
    }

    /**
     * The 1.5 s guest ticker: enforce the host pause state, then pull a playing guest back
     * when it drifts more than 3 s from the extrapolated host clock. Mirrors the web
     * early-return after pausing.
     */
    fun tick(
        state: CaliumRoomGuestState,
        nowMs: Long,
        localPositionSeconds: Double,
        localPaused: Boolean,
    ): List<CaliumRoomEffect> {
        if (state.paused) {
            return if (!localPaused) listOf(CaliumRoomEffect.Pause) else emptyList()
        }
        val effects = mutableListOf<CaliumRoomEffect>()
        if (localPaused) effects += CaliumRoomEffect.Play
        val clock = state.clock ?: return effects
        val target = expectedPositionSeconds(clock, nowMs)
        if (abs(localPositionSeconds - target) > CaliumRoomTolerance.SYNC_SECONDS) {
            effects += CaliumRoomEffect.SeekTo(target)
        }
        return effects
    }

    /**
     * The guest player just became ready (first mount, episode switch, or reconnect after
     * a stream re-resolve). A pending episode resume wins and rebases the clock at
     * [nowMs], exactly like the web client does on `onPlayerReady`; otherwise the last
     * known clock is projected forward and used as the seek target.
     */
    fun onPlayerReady(state: CaliumRoomGuestState, nowMs: Long): CaliumRoomPlayerReadyResult {
        val pending = state.pendingResume
        if (pending != null) {
            val clock = CaliumRoomClock(pending.positionSeconds, nowMs, pending.rate)
            return CaliumRoomPlayerReadyResult(
                state = state.copy(
                    clock = clock,
                    paused = pending.paused,
                    rate = pending.rate,
                    pendingResume = null,
                ),
                effects = seekAndState(
                    positionSeconds = pending.positionSeconds,
                    paused = pending.paused,
                    rate = pending.rate,
                    localRate = state.rate,
                ),
            )
        }
        val clock = state.clock ?: return CaliumRoomPlayerReadyResult(state, emptyList())
        val target = expectedPositionSeconds(clock, nowMs)
        return CaliumRoomPlayerReadyResult(
            state = state.copy(rate = clock.rate),
            effects = seekAndState(
                positionSeconds = target,
                paused = state.paused,
                rate = clock.rate,
                localRate = state.rate,
            ),
        )
    }

    /**
     * Call when the room is re-joined and the player will be recreated. It records the last
     * known live position as a pending resume so the recreated player seeks there once
     * ready; the transport still owns the re-join, room GET and per-member stream resolve.
     */
    fun onReconnect(state: CaliumRoomGuestState, nowMs: Long): CaliumRoomGuestState {
        if (state.pendingResume != null) return state
        val clock = state.clock ?: return state
        return state.copy(
            pendingResume = CaliumRoomPendingResume(
                positionSeconds = expectedPositionSeconds(clock, nowMs),
                paused = state.paused,
                rate = clock.rate,
            ),
        )
    }

    /**
     * Folds the room GET/join snapshot. A different episode invalidates the clock and idle
     * resume so the new episode cannot inherit the previous position; the same episode
     * keeps the clock for the post-reconnect seek. The `sentAt` watermark is preserved
     * because it is wall-clock based.
     */
    fun onRoomSnapshot(
        state: CaliumRoomGuestState,
        episodeId: String?,
        episodeName: String?,
    ): CaliumRoomGuestState {
        if (episodeId == state.episodeId && episodeName == state.episodeName) return state
        return state.copy(
            episodeId = episodeId,
            episodeName = episodeName,
            clock = null,
            pendingResume = null,
        )
    }

    /**
     * Applies a `room.update` episode notification. The web client drops older updates,
     * always un-readies the player, and changes the episode identity when it differs.
     * Because a bare identity change carries no position, the old clock is cleared so the
     * new episode waits for the host's `episode-change`/`sync` instead of seeking to the
     * previous episode's timestamp.
     */
    fun applyUpdate(
        state: CaliumRoomGuestState,
        update: CaliumRoomFrame.Updated,
        nowMs: Long,
        roomId: String,
    ): CaliumRoomUpdateResult {
        if (update.roomId != roomId) {
            return CaliumRoomUpdateResult(state, emptyList(), CaliumRoomIgnore.RoomMismatch)
        }
        val sentAt = update.sentAtMs ?: nowMs
        if (sentAt < state.lastUpdateSentAtMs) {
            return CaliumRoomUpdateResult(state, emptyList(), CaliumRoomIgnore.Stale)
        }
        var next = state.copy(lastUpdateSentAtMs = sentAt)
        val effects = mutableListOf<CaliumRoomEffect>(CaliumRoomEffect.PrepareForPlayerReload)
        if (update.episodeId != state.episodeId || update.episodeName != state.episodeName) {
            next = next.copy(
                episodeId = update.episodeId,
                episodeName = update.episodeName,
                clock = null,
                pendingResume = null,
            )
            effects += CaliumRoomEffect.SwitchEpisode(update.episodeId, update.episodeName)
        }
        return CaliumRoomUpdateResult(next, effects)
    }

    fun expectedPositionSeconds(clock: CaliumRoomClock, nowMs: Long): Double {
        val elapsedMs = (nowMs - clock.sentAtMs).coerceAtLeast(0L)
        val rate = clock.rate.takeIf { it.isFinite() && it > 0.0 } ?: 1.0
        return (clock.timeSeconds + elapsedMs / 1000.0 * rate).coerceAtLeast(0.0)
    }

    private fun seekAndState(
        positionSeconds: Double,
        paused: Boolean,
        rate: Double,
        localRate: Double,
    ): List<CaliumRoomEffect> = buildList {
        if (rate.isFinite() && rate > 0.0 && rate != localRate) add(CaliumRoomEffect.SetRate(rate))
        add(CaliumRoomEffect.SeekTo(positionSeconds))
        add(if (paused) CaliumRoomEffect.Pause else CaliumRoomEffect.Play)
    }
}

/**
 * Echo suppression windows used while the guest applies a host intent: local player
 * events fired by the programmatic seek/play/pause are ignored for 300 ms, and re-sync
 * listeners use 120 ms, matching the web client's timeouts.
 */
object CaliumRoomSuppression {
    fun suppressUntilMs(nowMs: Long): Long =
        nowMs + CaliumRoomTimings.APPLY_SUPPRESS_MS

    fun resyncUntilMs(nowMs: Long): Long =
        nowMs + CaliumRoomTimings.RESYNC_SUPPRESS_MS

    fun isSuppressed(untilMs: Long?, nowMs: Long): Boolean =
        untilMs != null && nowMs < untilMs
}
