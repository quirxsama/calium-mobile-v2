package com.nuvio.app

import com.nuvio.app.features.caliumcontent.CaliumContentIds
import kotlin.concurrent.Volatile

/**
 * A Nuvio title/episode selection handed to the Calium shell to create a watch room.
 *
 * [contentId] and [videoId] are the stable Nuvio/Calium ids used everywhere else in the app
 * (`calium:<animeId>` and optionally `calium:<animeId>:<season>:<episode>`). The shell resolves
 * the raw Anizium ids against the Calium detail DTOs before the room request is built; callers
 * must not pass backend ids that they guessed.
 */
internal data class CaliumRoomCreateSource(
    val contentId: String,
    val contentTitle: String,
    val contentType: String? = null,
    val videoId: String? = null,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val episodeTitle: String? = null,
    val poster: String? = null,
    /** Room visibility. Defaults to the Calium web client's private room. */
    val isPublic: Boolean = false,
)

/**
 * Raw Calium room fields after the shell resolved the selected episode.
 *
 * This is deliberately separate from the wire/request model: it is the route-bound payload the
 * shell keeps in memory, and the feature layer converts it to `CaliumRoomCreateRequest`.
 */
internal data class CaliumRoomCreateTarget(
    val animeId: String,
    val animeName: String,
    val episodeId: String,
    val episodeName: String? = null,
    val poster: String? = null,
    val isPublic: Boolean = false,
)

internal const val CaliumMovieEpisodeId: String = "film"

private const val MaxAnimeIdLength = 64
private const val MaxEpisodeIdLength = 64
private const val MaxTitleLength = 200
private const val MaxPosterLength = 500

/**
 * Raw Anizium anime id for a canonical `calium:<id>` content id.
 *
 * Raw ids are only accepted through [CaliumContentIds.animeId]; a foreign or malformed id
 * returns null so a room cannot be created against a title that is not Calium content.
 */
internal fun caliumRoomRawAnimeId(contentId: String?): String? =
    CaliumContentIds.animeId(contentId)
        ?.trim()
        ?.takeIf { it.isNotEmpty() && it.length <= MaxAnimeIdLength }

/**
 * Canonical `calium:<anime>:<season>:<episode>` video id for a selected episode.
 *
 * A canonical Nuvio video id is kept; otherwise the season/episode numbers are turned into the
 * same canonical id. A selection with neither returns null.
 */
internal fun caliumRoomCanonicalVideoId(
    contentId: String,
    videoId: String?,
    seasonNumber: Int?,
    episodeNumber: Int?,
): String? = when {
    CaliumContentIds.isCaliumId(videoId) -> videoId?.trim()?.takeIf { it.isNotEmpty() }
    seasonNumber != null && episodeNumber != null ->
        CaliumContentIds.episodeVideoId(contentId, seasonNumber, episodeNumber)
    else -> null
}

/**
 * Chooses the raw backend episode id for a selected Nuvio episode.
 *
 * [resolvedCanonicalEpisodeId] is the existing Calium detail mapper's answer for
 * [canonicalVideoId]. Movies fall back to the backend's `film` convention. A raw (non-canonical)
 * video id passes through unchanged.
 */
internal fun caliumRoomRawEpisodeId(
    canonicalVideoId: String?,
    videoId: String?,
    isMovie: Boolean,
    resolvedCanonicalEpisodeId: String?,
): String? =
    resolvedCanonicalEpisodeId?.trim()?.takeIf { it.isNotEmpty() }
        ?: videoId?.trim()?.takeIf { it.isNotEmpty() && !CaliumContentIds.isCaliumId(it) }
        ?: CaliumMovieEpisodeId.takeIf { isMovie }

/**
 * Playable coordinates for a room whose raw episode id is the backend's movie sentinel.
 *
 * A movie room stores `film` instead of a real episode id, so no detail episode can match it. The
 * Calium web client plays that room as its single feature (season 1, episode 1), and the sentinel
 * itself is the authoritative room record. Any other unmatched raw id returns null: a series
 * whose episode is missing from the detail must still fall back to Details instead of a guess.
 */
internal fun caliumRoomSentinelEpisode(roomEpisodeId: String?): Pair<Int, Int>? =
    if (roomEpisodeId?.trim() == CaliumMovieEpisodeId) 1 to 1 else null

/** Validates the resolved raw ids and the user-visible room fields against the backend limits. */
internal fun buildCaliumRoomCreateTarget(
    source: CaliumRoomCreateSource,
    rawEpisodeId: String?,
): CaliumRoomCreateTarget? {
    val animeId = caliumRoomRawAnimeId(source.contentId) ?: return null
    val animeName = source.contentTitle.trim()
        .take(MaxTitleLength)
        .takeIf { it.isNotEmpty() }
        ?: return null
    val episodeId = rawEpisodeId
        ?.trim()
        ?.takeIf { it.isNotEmpty() && it.length <= MaxEpisodeIdLength }
        ?: return null
    return CaliumRoomCreateTarget(
        animeId = animeId,
        animeName = animeName,
        episodeId = episodeId,
        episodeName = source.episodeTitle
            ?.trim()
            ?.take(MaxTitleLength)
            ?.takeIf { it.isNotEmpty() },
        poster = source.poster
            ?.trim()
            ?.take(MaxPosterLength)
            ?.takeIf { it.isNotEmpty() },
        isPublic = source.isPublic,
    )
}

/**
 * One-shot room creation payload retained while a guest signs in.
 *
 * Mirrors the invite store: nothing is persisted and the value is cleared when the session
 * becomes ready or the guest explicitly leaves the Account surface without signing in.
 */
internal object CaliumRoomCreateStore {
    @Volatile
    private var pending: CaliumRoomCreateTarget? = null

    fun remember(target: CaliumRoomCreateTarget) {
        pending = target
    }

    fun peek(): CaliumRoomCreateTarget? = pending

    fun clear() {
        pending = null
    }
}

/**
 * In-memory payload for [com.nuvio.app.navigation.CaliumRoomCreateRoute].
 *
 * The route carries only a launch id, so a restored route after process death finds no payload
 * and closes instead of creating a duplicate room. [take] is the one-shot read used by the
 * destination.
 */
internal object CaliumRoomCreateLaunchStore {
    private var nextLaunchId = 1L
    private val launches = mutableMapOf<Long, CaliumRoomCreateTarget>()

    fun put(target: CaliumRoomCreateTarget): Long {
        val launchId = nextLaunchId++
        launches[launchId] = target
        return launchId
    }

    fun get(launchId: Long): CaliumRoomCreateTarget? = launches[launchId]

    fun take(launchId: Long): CaliumRoomCreateTarget? = launches.remove(launchId)

    fun remove(launchId: Long) {
        launches.remove(launchId)
    }

    fun clear() {
        nextLaunchId = 1L
        launches.clear()
    }
}
