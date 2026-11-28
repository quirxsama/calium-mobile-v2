package com.nuvio.app.features.caliumaccount

import com.nuvio.app.features.caliumcontent.CaliumAnimeDetail
import com.nuvio.app.features.caliumcontent.CaliumContentProvider
import com.nuvio.app.features.caliumcontent.CaliumEpisode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Calium's history wire shows a single, raw Anizium episode id (`HistoryItem.episodeId`), the
 * same value the web player and the original Flutter client store. The Nuvio shell addresses an
 * episode as `calium:<anime>:<season>:<episode>`, and that canonical id is **not** reversible
 * without the detail payload. This seam owns the one-way translation from a canonical episode
 * position back to the raw backend id.
 *
 * Implementations return `null` when the row cannot be resolved yet (no detail, no matching
 * episode, offline). Callers must keep the write queued instead of inventing an id.
 */
internal fun interface CaliumHistoryEpisodeIds {
    suspend fun rawEpisodeId(
        contentId: String,
        seasonNumber: Int?,
        episodeNumber: Int?,
    ): String?
}

/** The episode id the Calium web player uses for a single-feature title. */
internal const val CALIUM_MOVIE_EPISODE_ID = "film"

/**
 * Resolves raw episode ids from the installed Calium content source, with a small detail cache
 * so one playback cost at most one detail request per title per process.
 *
 * Numbering follows the same rule as `CaliumAnimeDetail.toMetaDetails`: a missing or non-positive
 * season/episode number falls back to its list position. That keeps the mapping identical to the
 * ids the player already uses.
 */
internal class CaliumContentHistoryEpisodeIds(
    private val loadDetail: suspend (contentId: String) -> CaliumAnimeDetail? = ::loadInstalledCaliumDetail,
) : CaliumHistoryEpisodeIds {
    private val mutex = Mutex()
    private val details = mutableMapOf<String, CaliumAnimeDetail?>()
    private val resolved = mutableMapOf<ResolvedKey, String?>()

    override suspend fun rawEpisodeId(
        contentId: String,
        seasonNumber: Int?,
        episodeNumber: Int?,
    ): String? {
        val id = contentId.trim()
        if (!CaliumContentIds.isCaliumContentId(id)) return null
        val season = seasonNumber?.takeIf { it > 0 }
        val episode = episodeNumber?.takeIf { it > 0 }
        val key = ResolvedKey(id, season, episode)
        return mutex.withLock {
            if (resolved.containsKey(key)) return@withLock resolved[key]
            val detail = detailLocked(id)
            val matched = if (detail != null && season != null && episode != null) {
                detail.findEpisodeByNumber(season, episode)
                    ?.id
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
            } else {
                null
            }
            // A single-feature title is stored by the web player as the virtual "film"
            // episode. Only use it when the payload really has no episodes to ask for.
            val value = matched ?: if (detail?.isSingleFeature() == true) {
                CALIUM_MOVIE_EPISODE_ID
            } else {
                null
            }
            resolved[key] = value
            value
        }
    }

    private suspend fun detailLocked(contentId: String): CaliumAnimeDetail? {
        if (details.containsKey(contentId)) return details[contentId]
        val loaded = try {
            loadDetail(contentId)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Throwable) {
            null
        }
        details[contentId] = loaded
        return loaded
    }

    private data class ResolvedKey(
        val contentId: String,
        val seasonNumber: Int?,
        val episodeNumber: Int?,
    )
}

/**
 * Rewrites a pending ledger row that this client wrote with a composite episode id into the raw
 * backend id, so the server never keeps (or receives again) a canonical local id. Rows without a
 * composite id are already canonical and pass through untouched.
 */
internal suspend fun caliumRawEpisodeHistoryRow(
    row: CaliumHistoryWire,
    episodeIds: CaliumHistoryEpisodeIds,
): CaliumHistoryWire? {
    if (!isCaliumCanonicalEpisodeId(row.episodeId)) return row
    val rawEpisodeId = episodeIds.rawEpisodeId(
        contentId = CaliumContentIds.libraryId(row.animeId),
        seasonNumber = row.seasonNumber,
        episodeNumber = row.episodeNumber,
    ) ?: return null
    return row.copy(episodeId = rawEpisodeId)
}

private fun CaliumAnimeDetail.findEpisodeByNumber(
    seasonNumber: Int,
    episodeNumber: Int,
): CaliumEpisode? {
    seasons.forEachIndexed { seasonIndex, season ->
        val number = season.number?.takeIf { it > 0 } ?: (seasonIndex + 1)
        if (number != seasonNumber) return@forEachIndexed
        season.episodes.forEachIndexed { episodeIndex, episode ->
            val episodeNo = episode.number?.takeIf { it > 0 } ?: (episodeIndex + 1)
            if (episodeNo == episodeNumber) return episode
        }
    }
    return null
}

private fun CaliumAnimeDetail.isSingleFeature(): Boolean =
    isMovieType(type) && seasons.none { season -> season.episodes.isNotEmpty() }

private fun isMovieType(type: String?): Boolean = when (type?.trim()?.lowercase()) {
    "movie", "film" -> true
    else -> false
}

private suspend fun loadInstalledCaliumDetail(contentId: String): CaliumAnimeDetail? {
    val source = CaliumContentProvider.source ?: return null
    return try {
        source.details(contentId)
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (_: Throwable) {
        null
    }
}
