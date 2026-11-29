package com.nuvio.app

import com.nuvio.app.features.caliumcontent.CaliumContentIds
import com.nuvio.app.features.caliumsocial.CaliumRoomCreateRequest
import kotlin.concurrent.Volatile

/**
 * Shell seam for creating a Calium watch room from a title or player surface.
 *
 * The player/detail owner calls [open] with the currently selected title and episode. The
 * runtime-owning `MainAppContent` installs the handler once; other hosts (iOS per-tab
 * compositions) leave it uninstalled so a room is never created twice.
 *
 * This is intentionally a callback seam rather than a Compose parameter on the player: the
 * player already knows its `parentMetaId`, active `videoId`, season/episode and title, and does
 * not need the navigation graph or the Calium session.
 */
internal object CaliumRoomCreation {
    @Volatile
    private var active: Pair<Any, (CaliumRoomCreateSource) -> Unit>? = null

    /** Installs the shell handler. The returned function uninstalls only this token. */
    fun install(handler: (CaliumRoomCreateSource) -> Unit): () -> Unit {
        val token = Any()
        active = token to handler
        return {
            if (active?.first === token) active = null
        }
    }

    /** Whether a Calium shell is currently hosting room creation. */
    fun isAvailable(): Boolean = active?.second != null

    /** Returns false when no Calium shell is hosting room creation. */
    fun open(source: CaliumRoomCreateSource): Boolean {
        val handler = active?.second ?: return false
        handler(source)
        return true
    }
}

/**
 * Resolves the selected episode to the raw Anizium ids the Calium room API stores.
 *
 * `animeId` comes from the stable `calium:<animeId>` content id. The episode is resolved
 * through the existing [CaliumEpisodeIds] mapper, which loads the Calium detail DTO and matches
 * the canonical season/episode to its backend id. Movies without a series episode use the
 * backend's `film` convention. Returning null lets the shell open the title detail instead of
 * creating a room with guessed ids.
 */
internal suspend fun resolveCaliumRoomCreateTarget(
    source: CaliumRoomCreateSource,
): CaliumRoomCreateTarget? {
    val animeId = caliumRoomRawAnimeId(source.contentId) ?: return null
    val contentId = CaliumContentIds.contentId(animeId)
    val canonicalVideoId = caliumRoomCanonicalVideoId(
        contentId = contentId,
        videoId = source.videoId,
        seasonNumber = source.seasonNumber,
        episodeNumber = source.episodeNumber,
    )
    val resolvedCanonicalEpisodeId = canonicalVideoId?.let { canonical ->
        runCatching { CaliumEpisodeIds.rawEpisodeId(animeId, canonical) }.getOrNull()
    }
    val rawEpisodeId = caliumRoomRawEpisodeId(
        canonicalVideoId = canonicalVideoId,
        videoId = source.videoId,
        isMovie = source.isMovie(),
        resolvedCanonicalEpisodeId = resolvedCanonicalEpisodeId,
    )
    return buildCaliumRoomCreateTarget(source, rawEpisodeId)
}

internal fun CaliumRoomCreateTarget.toCaliumRoomCreateRequest(): CaliumRoomCreateRequest =
    CaliumRoomCreateRequest(
        animeId = animeId,
        animeName = animeName,
        episodeId = episodeId,
        episodeName = episodeName,
        poster = poster,
        isPublic = isPublic,
    )

private fun CaliumRoomCreateSource.isMovie(): Boolean {
    val type = contentType?.trim() ?: return false
    return type.equals("movie", ignoreCase = true) || type.equals("film", ignoreCase = true)
}
