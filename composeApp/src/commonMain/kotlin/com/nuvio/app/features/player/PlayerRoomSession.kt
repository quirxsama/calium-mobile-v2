package com.nuvio.app.features.player

import kotlinx.coroutines.flow.Flow
import kotlin.math.roundToLong

/**
 * Shell-supplied watch-room session carried by [PlayerLaunch].
 *
 * The shell owns the room repository and its lifetime; the player only exposes its engine through
 * [PlayerRoomControl] and reports user-driven changes. Remote effects are applied through the
 * control too, which is why implementations must pair it with [PlayerRoomEchoGuard] to avoid
 * forwarding those effects back to the room.
 *
 * No stream URL, header or token crosses this boundary.
 */
interface PlayerRoomSession {
    /**
     * Whether this member may drive transport controls. The safe room default is false; the
     * shell adapter must return true for the host. Without a room session the player never reads
     * this property, so inherited Nuvio controls are unchanged.
     */
    val canControlPlayback: Boolean
        get() = false

    fun bind(control: PlayerRoomControl)

    fun unbind()

    val events: Flow<PlayerRoomEvent>

    fun onLocalPlay()

    fun onLocalPause()

    fun onLocalSeeked()

    fun onLocalRateChanged()

    fun onPlayerReady()

    fun onEpisodeChanged(episodeId: String, episodeName: String?)

    fun onPlayerReconnect()
}

/** Player side of the room boundary; all positions are seconds. */
interface PlayerRoomControl {
    val positionSeconds: Double
    val paused: Boolean
    val rate: Double

    fun seekTo(positionSeconds: Double)

    fun play()

    fun pause()

    fun setRate(rate: Double)
}

/** Remote room actions the shell maps from its repository's events. */
sealed interface PlayerRoomEvent {
    data class SwitchEpisode(
        val episodeId: String,
        val episodeName: String?,
    ) : PlayerRoomEvent

    data object PrepareForPlayerReload : PlayerRoomEvent

    data object Kicked : PlayerRoomEvent

    data object Closed : PlayerRoomEvent

    data object HostLeft : PlayerRoomEvent
}

/**
 * Suppresses room notifications while a remote effect is being applied. Re-entrant so nested
 * effects (seek then play) cannot leak a local event.
 */
internal class PlayerRoomEchoGuard {
    private var remoteDepth = 0

    val isApplyingRemoteEffect: Boolean
        get() = remoteDepth > 0

    fun <T> whileApplyingRemote(block: () -> T): T {
        remoteDepth += 1
        try {
            return block()
        } finally {
            remoteDepth -= 1
        }
    }

    fun shouldPublishLocalChange(): Boolean = remoteDepth == 0
}

internal fun positionMsToRoomSeconds(positionMs: Long): Double =
    positionMs.coerceAtLeast(0L) / 1_000.0

internal fun roomSecondsToPositionMs(positionSeconds: Double): Long =
    if (!positionSeconds.isFinite() || positionSeconds <= 0.0) {
        0L
    } else {
        (positionSeconds * 1_000.0).roundToLong()
    }
