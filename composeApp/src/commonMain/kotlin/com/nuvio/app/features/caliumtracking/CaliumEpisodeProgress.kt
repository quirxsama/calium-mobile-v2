package com.nuvio.app.features.caliumtracking

import com.nuvio.app.features.caliumcontent.CaliumAnimeDetail

/**
 * Cumulative AniList/MAL progress for a Calium catalog episode.
 *
 * Provider progress is a series total, not a season-local episode number. Season and episode
 * numbers use the same normalization as `CaliumAnimeDetail.toMetaDetails` (explicit positive
 * number, otherwise 1-based index). Any duplicate/ambiguous mapping returns null so the caller
 * skips the write instead of guessing.
 */
internal data class CaliumEpisodeProgress(
    val completedEpisodes: Int,
    val totalEpisodes: Int,
)

internal fun caliumEpisodeProgress(
    detail: CaliumAnimeDetail,
    seasonNumber: Int,
    episodeNumber: Int,
): CaliumEpisodeProgress? {
    if (seasonNumber <= 0 || episodeNumber <= 0) return null
    if (detail.seasons.isEmpty()) return null

    val normalizedSeasons = detail.seasons.mapIndexed { index, season ->
        (season.number?.takeIf { it > 0 } ?: (index + 1)) to season
    }
    val seasonNumbers = normalizedSeasons.map { it.first }
    if (seasonNumbers.toSet().size != seasonNumbers.size) return null
    val current = normalizedSeasons.firstOrNull { it.first == seasonNumber } ?: return null

    val normalizedEpisodes = current.second.episodes.mapIndexed { index, episode ->
        (episode.number?.takeIf { it > 0 } ?: (index + 1)) to episode
    }
    val episodeNumbers = normalizedEpisodes.map { it.first }
    if (episodeNumbers.toSet().size != episodeNumbers.size) return null
    val episodeIndex = normalizedEpisodes.indexOfFirst { it.first == episodeNumber }
    if (episodeIndex < 0) return null

    val offset = normalizedSeasons
        .filter { it.first < seasonNumber }
        .sumOf { it.second.episodes.size }
    val completed = offset + episodeIndex + 1
    val total = detail.totalEpisodes?.takeIf { it > 0 }
        ?: normalizedSeasons.sumOf { it.second.episodes.size }
    if (total <= 0 || completed > total) return null

    return CaliumEpisodeProgress(
        completedEpisodes = completed,
        totalEpisodes = total,
    )
}
