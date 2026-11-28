package com.nuvio.app.features.details

import com.nuvio.app.CaliumRoomCreateSource
import com.nuvio.app.features.caliumcontent.CaliumContentIds

/**
 * Room-create source for the selection Details would play.
 *
 * Series use the same resolved next/resume episode as the Play button so the room never
 * carries a guessed episode id; a series without a resolved released episode has no action.
 * Movies pass the Calium `film` convention through the shell by leaving the episode fields
 * null. Non-Calium ids return null.
 */
internal fun caliumWatchTogetherSource(
    meta: MetaDetails,
    seriesAction: SeriesPrimaryAction?,
    seriesStreamVideoId: String?,
): CaliumRoomCreateSource? {
    if (CaliumContentIds.rawAnimeId(meta.id) == null) return null
    val isMovie = meta.type.trim().lowercase() in setOf("movie", "film")
    val episode = seriesAction.takeUnless { isMovie }
    if (!isMovie && episode == null) return null
    return CaliumRoomCreateSource(
        contentId = meta.id,
        contentTitle = meta.name,
        contentType = meta.type,
        videoId = episode?.let { action ->
            seriesStreamVideoId?.takeIf { it.isNotBlank() } ?: action.videoId
        },
        seasonNumber = episode?.seasonNumber,
        episodeNumber = episode?.episodeNumber,
        episodeTitle = episode?.episodeTitle,
        poster = meta.poster,
        isPublic = false,
    )
}
