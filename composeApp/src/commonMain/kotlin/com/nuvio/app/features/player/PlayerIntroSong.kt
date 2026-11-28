package com.nuvio.app.features.player

/**
 * Intro-song metadata supplied by the shell/provider. The player owns only presentation and the
 * intro window; provider content, network and caching stay outside the player tree.
 */
data class PlayerIntroSong(
    val title: String,
    val artist: String,
    val coverUrl: String? = null,
    val spotifyUrl: String = "",
)

data class PlayerIntroSongRequest(
    val videoId: String?,
    val parentMetaId: String,
    val parentMetaType: String,
    val season: Int?,
    val episode: Int?,
    val introStartMs: Long?,
    /**
     * Kept for the proposed seam. Calium's content source resolves the song from the episode
     * identity and does not need the media URL, so the player passes null and never exposes
     * signed/tokenized URLs through this boundary.
     */
    val streamUrl: String? = null,
)

fun interface PlayerIntroSongProvider {
    suspend fun introSong(request: PlayerIntroSongRequest): PlayerIntroSong?
}

/**
 * Returns the Spotify URL only when it is an HTTPS link on a Spotify-controlled host. Anything
 * else (http, javascript, lookalike hosts, userinfo) is treated as absent.
 */
internal fun validSpotifyUrl(raw: String?): String? {
    val value = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    if (!value.startsWith("https://", ignoreCase = true)) return null
    val remainder = value.substring("https://".length)
    val authority = remainder.substringBefore('/').substringBefore('?').substringBefore('#')
    if (authority.isEmpty() || authority.contains('@') || authority.any(Char::isWhitespace)) return null
    val host = authority.substringBefore(':').trimEnd('.').lowercase()
    val allowed = host == "spotify.com" ||
        host.endsWith(".spotify.com") ||
        host == "spotify.link"
    return value.takeIf { allowed }
}
