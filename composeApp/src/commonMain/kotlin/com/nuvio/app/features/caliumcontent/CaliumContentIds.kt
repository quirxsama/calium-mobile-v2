package com.nuvio.app.features.caliumcontent

/**
 * Canonical Calium content identities.
 *
 * A content id is always `calium:<aniziumAnimeId>`; the raw Anizium id only
 * exists at the REST boundary. An episode video id is
 * `<contentId>:<season>:<episode>`, matching Nuvio's existing playback and
 * progress identity rules.
 */
object CaliumContentIds {
    const val PROVIDER_ID = "calium"
    const val PROVIDER_NAME = "Calium"

    private const val PREFIX = "calium:"

    fun isCaliumId(id: String?): Boolean =
        id?.trim()?.startsWith(PREFIX, ignoreCase = true) == true

    fun contentId(animeId: String): String =
        "$PREFIX${animeId.trim()}"

    /** Raw Anizium id for the REST boundary, or null for a foreign id. */
    fun animeId(id: String?): String? {
        val value = id?.trim()?.takeIf { it.startsWith(PREFIX, ignoreCase = true) } ?: return null
        return value.substringAfter(':')
            .substringBefore(':')
            .trim()
            .takeIf { it.isNotEmpty() }
    }

    /** Account/UI alias for the raw id; null when the id is not a Calium id. */
    fun rawAnimeId(id: String?): String? = animeId(id)

    fun episodeVideoId(
        contentId: String,
        season: Int,
        episode: Int,
    ): String = "$contentId:$season:$episode"

    /**
     * Resolves the Calium episode to ask for at the stream seam.
     *
     * Movies have no season/episode in their canonical id, so the Calium
     * single-feature convention (season 1, episode 1) is used. Series ids
     * that carry an episode suffix keep it; explicit route values win.
     */
    fun resolvePlayback(
        videoId: String?,
        parentMetaId: String?,
        season: Int?,
        episode: Int?,
    ): CaliumVideoRef? {
        val candidate = parentMetaId?.takeIf(::isCaliumId)
            ?: videoId?.takeIf(::isCaliumId)
            ?: return null
        val animeId = animeId(candidate) ?: return null
        val contentId = contentId(animeId)
        val suffix = videoId
            ?.takeIf { value -> value.startsWith("$contentId:", ignoreCase = true) }
            ?.episodeSuffix()

        return CaliumVideoRef(
            contentId = contentId,
            animeId = animeId,
            season = season ?: suffix?.first ?: 1,
            episode = episode ?: suffix?.second ?: 1,
        )
    }

    private fun String.episodeSuffix(): Pair<Int, Int>? {
        val parts = split(':')
        if (parts.size < 4) return null
        val season = parts[parts.size - 2].toIntOrNull() ?: return null
        val episode = parts[parts.size - 1].toIntOrNull() ?: return null
        return season to episode
    }
}

data class CaliumVideoRef(
    val contentId: String,
    val animeId: String,
    val season: Int,
    val episode: Int,
)
