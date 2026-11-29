package com.nuvio.app.features.player

import com.nuvio.app.CaliumRoomCreateSource
import com.nuvio.app.CaliumRoomCreation
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.features.caliumcontent.CaliumContentIds
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.party_unavailable
import org.jetbrains.compose.resources.getString

/**
 * Room-create source for the title and episode the player is actually showing.
 *
 * The details surface already creates rooms from its resolved Play selection. The player uses
 * the same shell seam ([CaliumRoomCreation]) so an active playback can start a room without
 * leaving to Details first. Only canonical Calium content is accepted: the shell resolves the
 * raw Anizium ids and refuses a guessed episode.
 *
 * [contentType] decides the shape. `movie`/`film` pass through with no episode fields, matching
 * the backend's `film` convention. Every other type needs the exact season and episode that are
 * playing, so a series without a resolved episode has no room action.
 */
internal fun caliumRoomPlaybackSource(
    contentId: String?,
    contentTitle: String?,
    contentType: String?,
    videoId: String?,
    seasonNumber: Int?,
    episodeNumber: Int?,
    episodeTitle: String?,
    poster: String?,
    startPositionMs: Long? = null,
): CaliumRoomCreateSource? {
    if (CaliumContentIds.rawAnimeId(contentId) == null) return null
    val canonicalContentId = contentId?.trim().orEmpty()
    val title = contentTitle?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val type = contentType?.trim()?.takeIf { it.isNotEmpty() }
    val movieType = type?.lowercase()
    val isMovie = movieType == "movie" || movieType == "film"
    // A series must carry the episode that is playing. Without both numbers the shell would
    // have to guess, and a guessed episode must never reach a room.
    if (!isMovie && (seasonNumber == null || episodeNumber == null)) return null
    return CaliumRoomCreateSource(
        contentId = canonicalContentId,
        contentTitle = title,
        contentType = type,
        videoId = if (isMovie) null else videoId?.trim()?.takeIf { it.isNotEmpty() },
        seasonNumber = if (isMovie) null else seasonNumber,
        episodeNumber = if (isMovie) null else episodeNumber,
        episodeTitle = if (isMovie) null else episodeTitle?.trim()?.takeIf { it.isNotEmpty() },
        poster = poster?.trim()?.takeIf { it.isNotEmpty() },
        isPublic = false,
        startPositionMs = startPositionMs?.takeIf { it > 0L },
    )
}

/** The current player selection as a room source, or null when it cannot back a room. */
internal fun PlayerScreenRuntime.caliumRoomCreateSource(): CaliumRoomCreateSource? {
    // A room-scoped player already belongs to a joined room. Offering Create there would split
    // the party by starting a second room mid-playback. Leaving the room stays shell-owned.
    if (roomSession != null) return null
    return caliumRoomPlaybackSource(
        contentId = parentMetaId,
        contentTitle = title,
        contentType = parentMetaType,
        videoId = activeVideoId,
        seasonNumber = activeSeasonNumber,
        episodeNumber = activeEpisodeNumber,
        episodeTitle = activeEpisodeTitle,
        poster = poster,
        startPositionMs = (scrubbingPositionMs ?: playbackSnapshot.positionMs).takeIf { it > 0L },
    )
}

/**
 * Claims the one-shot room action for this player session.
 *
 * Returns null while a request is still settling, when this player already belongs to a room, or
 * when the current selection cannot back a room. The shell remains the authority that refuses a
 * second room; [releaseCaliumRoomAction] lets a returned player ask again without bypassing it.
 */
internal fun PlayerScreenRuntime.claimCaliumRoomAction(): CaliumRoomCreateSource? {
    if (caliumRoomActionInFlight) return null
    val source = caliumRoomCreateSource() ?: return null
    caliumRoomActionInFlight = true
    return source
}

/**
 * Opens the Calium room for the now-playing title through the shell seam.
 *
 * Returns false when there is no source or no Calium shell host. A hosted Nuvio party is never
 * started from here; the player only ever hands Nuvio ids to [CaliumRoomCreation].
 *
 * The local player is stopped before the shell pushes the room route: the player stays in the
 * back stack, so leaving it playing would keep decoding audio behind the room. The flushed
 * progress is what the room's Watch action resumes from.
 *
 * The claim is released after a short settle. A guest hand-off to Account, or a shell that falls
 * back to Details because raw ids did not resolve, can keep this player in the back stack; when
 * the member returns it must be able to ask again. Duplicate rooms stay prevented by the shell:
 * `MainAppContent.roomCreateInFlight` is set synchronously and the create payload is one-shot.
 */
internal fun PlayerScreenRuntime.openCaliumRoomFromPlayback(): Boolean {
    val source = claimCaliumRoomAction() ?: return false
    if (!CaliumRoomCreation.isAvailable()) {
        releaseCaliumRoomAction()
        scope.launch { NuvioToastController.show(getString(Res.string.party_unavailable)) }
        return false
    }
    // Flush before handing the create action to the shell. The source already carries the exact
    // position, so progress thresholds/completion projection cannot change what the room starts
    // with. Restore playback if the shell disappears between the checkout and the call.
    val wasPlaying = shouldPlay || playbackSnapshot.isPlaying
    shouldPlay = false
    playerController?.pause()
    flushWatchProgress()
    if (!CaliumRoomCreation.open(source)) {
        shouldPlay = wasPlaying
        if (wasPlaying) playerController?.play()
        releaseCaliumRoomAction()
        scope.launch { NuvioToastController.show(getString(Res.string.party_unavailable)) }
        return false
    }
    scope.launch {
        delay(CaliumRoomActionSettleMs)
        releaseCaliumRoomAction()
    }
    return true
}

/** Releases the one-shot claim so a returned player can retry; never creates another room itself. */
internal fun PlayerScreenRuntime.releaseCaliumRoomAction() {
    caliumRoomActionInFlight = false
}

/**
 * How long the player refuses a second room request after handing one to the shell. Long enough
 * to swallow an accidental double tap, short enough that a returned player can retry.
 */
private const val CaliumRoomActionSettleMs = 4_000L
