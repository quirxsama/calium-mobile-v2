package com.nuvio.app.features.player

/**
 * Opt-in OpenSubtitles lookup for Calium playback.
 *
 * Calium's own subtitle list is the default source. Extra community subtitles come from the same
 * public Stremio OpenSubtitles endpoint the player's automatic subtitle sync already uses
 * (`SpotAudioSyncEngine` / `AudioSubtitleSyncController`). No API key, credential or private
 * endpoint is embedded here; the request only carries the media id and the OpenSubtitles hash the
 * player already computes from the stream.
 *
 * Calium video ids are not IMDb ids, so hash/filename extras are the only matching signal. This
 * search is therefore explicitly experimental: a miss is an expected outcome, never an error.
 */
internal const val CALIUM_OPEN_SUBTITLES_ORIGIN = "https://opensubtitles-v3.strem.io"
internal const val CALIUM_OPEN_SUBTITLES_ADDON_ID = "opensubtitles-v3"
internal const val CALIUM_OPEN_SUBTITLES_ADDON_NAME = "OpenSubtitles"

/** The OpenSubtitles search is opt-in and only ever runs for Calium playback with an id. */
internal fun shouldSearchCaliumOpenSubtitles(
    isCaliumPlayback: Boolean,
    experimentalEnabled: Boolean,
    videoId: String?,
): Boolean = isCaliumPlayback && experimentalEnabled && !videoId.isNullOrBlank()

/**
 * Whether any non-Calium subtitle search may run. Non-Calium playback keeps Nuvio's existing
 * add-on behaviour; Calium playback is Calium-only until the user opts in.
 */
internal fun caliumAddonSubtitleSearchEnabled(
    isCaliumPlayback: Boolean,
    experimentalEnabled: Boolean,
): Boolean = !isCaliumPlayback || experimentalEnabled

internal fun caliumOpenSubtitlesRequest(
    type: String,
    videoId: String,
    extras: SubtitleRequestExtras? = null,
): SubtitleAddonRequest? {
    val id = videoId.trim().takeIf { it.isNotEmpty() } ?: return null
    // SubtitleAddonRequest has no header channel by design: the public add-on fetch uses the URL
    // only, so provider/session credentials and signed media URLs can never travel with it.
    return SubtitleAddonRequest(
        url = buildSubtitleRequestUrl(
            manifestUrl = CALIUM_OPEN_SUBTITLES_ORIGIN,
            type = type,
            videoId = id,
            extras = extras,
        ),
        addonId = CALIUM_OPEN_SUBTITLES_ADDON_ID,
        addonName = CALIUM_OPEN_SUBTITLES_ADDON_NAME,
    )
}
