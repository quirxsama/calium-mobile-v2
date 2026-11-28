package com.nuvio.app.features.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.features.details.MetaVideo
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.party_host_only_note
import nuvio.composeapp.generated.resources.player_error_stream_unavailable
import org.jetbrains.compose.resources.getString
import kotlin.time.Duration.Companion.seconds

private val RoomSeekHintLifetime = 2.seconds

internal val PlayerScreenRuntime.canControlPlayback: Boolean
    get() = roomSession?.canControlPlayback ?: true

/**
 * Gate for a local user control onset. Remote room effects go through [PlayerRoomControl] and are
 * intentionally not gated here. The default session allows control, so non-room playback is
 * exactly Nuvio.
 */
internal fun PlayerScreenRuntime.roomBlocksControl(showFeedback: Boolean = true): Boolean {
    if (canControlPlayback) return false
    if (showFeedback) {
        scope.launch { showGestureMessage(getString(Res.string.party_host_only_note)) }
    }
    return true
}

internal class RuntimePlayerRoomControl(
    private val runtime: PlayerScreenRuntime,
) : PlayerRoomControl {
    override val positionSeconds: Double
        get() = positionMsToRoomSeconds(runtime.roomPlaybackPositionMs())

    /** Intent, not transient buffering: the room should not see a pause while rebuffering. */
    override val paused: Boolean
        get() = !runtime.shouldPlay

    override val rate: Double
        get() = runtime.playbackSnapshot.playbackSpeed
            .takeIf { it.isFinite() && it > 0f }
            ?.toDouble()
            ?: 1.0

    override fun seekTo(positionSeconds: Double) {
        runtime.roomEchoGuard.whileApplyingRemote {
            runtime.applyRoomSeek(roomSecondsToPositionMs(positionSeconds))
        }
    }

    override fun play() {
        runtime.roomEchoGuard.whileApplyingRemote { runtime.applyRoomPlaying(true) }
    }

    override fun pause() {
        runtime.roomEchoGuard.whileApplyingRemote { runtime.applyRoomPlaying(false) }
    }

    override fun setRate(rate: Double) {
        runtime.roomEchoGuard.whileApplyingRemote { runtime.applyRoomRate(rate) }
    }
}

@Composable
internal fun PlayerScreenRuntime.BindPlayerRoomEffects() {
    val session = roomSession
    val control = remember(session) { roomControl() }
    DisposableEffect(session) {
        session?.bind(control)
        onDispose { session?.unbind() }
    }
    LaunchedEffect(session, initialLoadCompleted, activeVideoId) {
        if (session != null && initialLoadCompleted &&
            playbackSnapshotKey == activePlaybackKey
        ) {
            session.onPlayerReady()
        }
    }
    LaunchedEffect(session) {
        session?.events?.collect { event -> handlePlayerRoomEvent(event) }
    }
}

private fun PlayerScreenRuntime.roomPlaybackPositionMs(): Long {
    val hint = roomSeekHintMs
    val mark = roomSeekHintMark
    if (hint != null && mark != null && mark.elapsedNow() < RoomSeekHintLifetime) return hint
    return playbackSnapshot.positionMs.coerceAtLeast(0L)
}

private fun PlayerScreenRuntime.applyRoomSeek(positionMs: Long) {
    val durationMs = playbackSnapshot.durationMs
    val targetMs = if (durationMs > 0L) {
        positionMs.coerceIn(0L, (durationMs - 1L).coerceAtLeast(0L))
    } else {
        positionMs.coerceAtLeast(0L)
    }
    roomSeekHintMs = targetMs
    roomSeekHintMark = kotlin.time.TimeSource.Monotonic.markNow()
    playerController?.seekTo(targetMs)
    scheduleProgressSyncAfterSeek()
}

private fun PlayerScreenRuntime.applyRoomPlaying(playing: Boolean) {
    shouldPlay = playing
    if (playing) playerController?.play() else playerController?.pause()
}

private fun PlayerScreenRuntime.applyRoomRate(rate: Double) {
    if (!rate.isFinite() || rate <= 0.0) return
    playerController?.setPlaybackSpeed(rate.toFloat())
}

/** Reports a user-driven play/pause, unless a remote room effect is being applied. */
internal fun PlayerScreenRuntime.notifyRoomLocalPlayback() {
    if (!roomEchoGuard.shouldPublishLocalChange()) return
    val session = roomSession ?: return
    if (shouldPlay || playbackSnapshot.isPlaying) session.onLocalPlay() else session.onLocalPause()
}

/** Reports a user-driven seek with the exact target so the repository does not read a stale tick. */
internal fun PlayerScreenRuntime.notifyRoomLocalSeeked(positionMs: Long) {
    if (!roomEchoGuard.shouldPublishLocalChange()) return
    roomSeekHintMs = positionMs.coerceAtLeast(0L)
    roomSeekHintMark = kotlin.time.TimeSource.Monotonic.markNow()
    roomSession?.onLocalSeeked()
}

internal fun PlayerScreenRuntime.notifyRoomLocalRateChanged() {
    if (!roomEchoGuard.shouldPublishLocalChange()) return
    roomSession?.onLocalRateChanged()
}

internal fun PlayerScreenRuntime.notifyRoomEpisodeChanged(episodeId: String, episodeName: String?) {
    if (!roomEchoGuard.shouldPublishLocalChange()) return
    roomSession?.onEpisodeChanged(episodeId, episodeName)
}

/**
 * Resolves a room episode by stable identity: the canonical [MetaVideo.id] first, then the
 * trailing season/episode pair. Stream URLs are never used for identity.
 */
internal fun PlayerScreenRuntime.resolveRoomEpisode(episodeId: String): MetaVideo? {
    val id = episodeId.trim()
    if (id.isEmpty()) return null
    playerMetaVideos.firstOrNull { it.id == id }?.let { return it }
    val parts = id.split(':')
    val season: Int?
    val episode: Int?
    if (parts.size >= 3) {
        season = parts[parts.size - 2].toIntOrNull()
        episode = parts[parts.size - 1].toIntOrNull()
    } else if (parts.size == 2) {
        season = parts[0].toIntOrNull()
        episode = parts[1].toIntOrNull()
    } else {
        season = null
        episode = null
    }
    if (season != null && episode != null) {
        return playerMetaVideos.firstOrNull {
            it.season == season && it.episode == episode
        }
    }
    return null
}

private suspend fun PlayerScreenRuntime.handlePlayerRoomEvent(event: PlayerRoomEvent) {
    when (event) {
        is PlayerRoomEvent.SwitchEpisode -> applyRoomEpisodeSwitch(event)
        PlayerRoomEvent.PrepareForPlayerReload -> applyRoomReload()
        // Room lifetime/UI is shell-owned; the player keeps playing until the shell closes it.
        PlayerRoomEvent.Kicked, PlayerRoomEvent.Closed, PlayerRoomEvent.HostLeft -> Unit
    }
}

private suspend fun PlayerScreenRuntime.applyRoomEpisodeSwitch(event: PlayerRoomEvent.SwitchEpisode) {
    val video = resolveRoomEpisode(event.episodeId)
    if (video == null) {
        showRoomSourceUnavailable()
        return
    }
    if (video.id == activeVideoId) {
        // Same episode: the repository's pending resume is consumed by onPlayerReady.
        roomSession?.onPlayerReady()
        return
    }
    val sources = fetchProvidedSourcesForVideo(video)
    storeProvidedTiming(video.id, sources.timing)
    val selected = selectProvidedEpisodeStream(
        streams = sources.streams,
        bingeGroup = currentStreamBingeGroup,
        qualityLabel = activeStream?.name,
        fallbackAudioPreference = playerSettingsUiState.caliumDefaultAudioGroup,
        fallbackQualityPreference = playerSettingsUiState.caliumDefaultQuality,
    )
    if (selected == null) {
        showRoomSourceUnavailable()
        return
    }
    switchToEpisodeStream(selected, video)
}

private suspend fun PlayerScreenRuntime.applyRoomReload() {
    roomSession?.onPlayerReconnect()
    val resumeAtMs = roomPlaybackPositionMs()
    val sources = fetchProvidedSourcesForActiveItem()
    storeProvidedTiming(activeVideoId, sources.timing)
    val selected = selectProvidedEpisodeStream(
        streams = sources.streams,
        bingeGroup = currentStreamBingeGroup,
        qualityLabel = activeStream?.name,
        fallbackAudioPreference = playerSettingsUiState.caliumDefaultAudioGroup,
        fallbackQualityPreference = playerSettingsUiState.caliumDefaultQuality,
    )
    if (selected?.playableDirectUrl != null && selected.playableDirectUrl != activeSourceUrl) {
        switchToSource(selected)
        activeInitialPositionMs = resumeAtMs
        activeInitialProgressFraction = null
    } else {
        reopenPlaybackAt(resumeAtMs, markOpening = true)
    }
}

private suspend fun PlayerScreenRuntime.showRoomSourceUnavailable() {
    NuvioToastController.show(getString(Res.string.player_error_stream_unavailable))
}
