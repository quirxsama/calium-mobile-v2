package com.nuvio.app.features.caliumsocial

/**
 * Player boundary for a Calium watch room.
 *
 * The player/UI lane implements this once and binds it with
 * [CaliumRoomRepository.bindPlayer]. Position is **seconds** (`player.currentTime`), rate is
 * the current playback speed and every setter must be idempotent.
 *
 * Callbacks the player must forward to the repository:
 * - [CaliumRoomRepository.onLocalPlay] / [CaliumRoomRepository.onLocalPause] /
 *   [CaliumRoomRepository.onLocalSeeked] / [CaliumRoomRepository.onLocalRateChanged] on
 *   local, user-driven changes (not when applying a guest effect);
 * - [CaliumRoomRepository.onPlayerReady] after the first load, an episode switch, or a
 *   per-member stream re-resolve;
 * - [CaliumRoomRepository.onEpisodeChanged] when the host moves the room to another episode.
 *
 * The repository never receives a stream URL, header or token through this boundary.
 *
 * Threading: the repository marshals every player read and command to its own player
 * dispatcher (the main thread on Android, where Media3 requires it), so implementations may
 * assert that the members below are called on that lane. The player-initiated callbacks
 * ([CaliumRoomRepository.bindPlayer], [CaliumRoomRepository.onPlayerReady] and the
 * `onLocal*` methods) are called from the player's main-thread callbacks; `unbind` fences
 * any room effect that was still queued for the previous binding.
 */
internal interface CaliumRoomPlayer {
    val positionSeconds: Double
    val paused: Boolean
    val rate: Double

    fun seekTo(positionSeconds: Double)

    fun play()

    fun pause()

    fun setRate(rate: Double)
}
