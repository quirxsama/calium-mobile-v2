package com.nuvio.app.features.player

/**
 * Filler is provider metadata on the episode itself: `CaliumContentWire` carries
 * `episode.filler`, `CaliumContentMappers` copies it to [com.nuvio.app.features.details.MetaVideo.filler],
 * and the details grid already renders it as a badge. The player has no launch argument for it,
 * so the marker is resolved from the known parent payload: `MetaDetailsRepository.peek` (already
 * read at player composition) and the meta the player observes.
 *
 * [Unknown] is deliberately distinct from [NotFiller]: an absent entry means the payload has not
 * arrived (or has no matching episode yet), and must not be spent as if the provider said "no".
 */
internal enum class EpisodeFillerState {
    Unknown,
    NotFiller,
    Filler,
}

internal fun PlayerScreenRuntime.currentEpisodeFillerState(): EpisodeFillerState {
    val videos = playerMetaVideos
    if (videos.isEmpty()) return EpisodeFillerState.Unknown
    val byId = activeVideoId?.let { id -> videos.firstOrNull { it.id == id } }
    val episode = byId ?: run {
        val season = activeSeasonNumber
        val number = activeEpisodeNumber
        if (season != null && number != null) {
            videos.firstOrNull { it.season == season && it.episode == number }
        } else {
            null
        }
    }
    return when (episode?.filler) {
        true -> EpisodeFillerState.Filler
        false -> EpisodeFillerState.NotFiller
        null -> EpisodeFillerState.Unknown
    }
}

/**
 * A filler banner belongs to the start of an episode only. Past [FillerBannerStartWindowMs] the
 * playhead is already inside the item (a resume, or a jump), so the informational banner is
 * skipped. The caller also spends a per-episode flag on its first decision, which is what makes
 * pause/resume and seeking unable to raise it again.
 */
internal const val FillerBannerStartWindowMs = 90_000L

internal fun fillerBannerApplies(
    fillerState: EpisodeFillerState,
    isPlaying: Boolean,
    positionMs: Long,
): Boolean = fillerState == EpisodeFillerState.Filler &&
    isPlaying &&
    positionMs in 0..FillerBannerStartWindowMs
