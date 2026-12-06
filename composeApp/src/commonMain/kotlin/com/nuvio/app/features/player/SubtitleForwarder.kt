package com.nuvio.app.features.player

import com.nuvio.app.features.caliumcontent.CaliumContentIds
import com.nuvio.app.features.details.MetaDetailsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

object SubtitleForwarder {

    /**
     * Fetches addon subtitles for the given content and filters them by the user's
     * preferred and secondary language. Returns null on failure or timeout for
     * graceful degradation (external player launches without subtitles).
     *
     * Note: this path does **not** trigger lazy hash computation. The caller passes
     * whatever extras are already available (from [StreamBehaviorHints]). Computing
     * the hash would add latency that is unacceptable for the external-player launch
     * flow, which is already bounded by [timeoutMs].
     */
    suspend fun fetchForExternalPlayer(
        type: String,
        videoId: String,
        preferredLanguage: String,
        secondaryLanguage: String?,
        extras: SubtitleRequestExtras? = null,
        timeoutMs: Long = 10_000L,
    ): List<SubtitleInput>? {
        return try {
            // Calium playback is Calium-only by default on the internal and external paths.
            // The same opt-in gate from the player applies here; with the experiment off, no
            // third-party subtitle service is contacted.
            val caliumPlayback = videoId.startsWith("calium:", ignoreCase = true)
            PlayerSettingsRepository.ensureLoaded()
            val searchEnabled = caliumAddonSubtitleSearchEnabled(
                isCaliumPlayback = caliumPlayback,
                experimentalEnabled = PlayerSettingsRepository.uiState.value.caliumExperimentalSubtitles,
            )
            if (!searchEnabled) {
                return emptyList()
            }
            withTimeoutOrNull(timeoutMs) {
                val requests = if (caliumPlayback) {
                    val episode = CaliumContentIds.resolvePlayback(videoId, null, null, null)
                    val imdbId = MetaDetailsRepository.uiState.value.meta
                        ?.takeIf { it.id == episode?.contentId }?.imdbId
                    val id = caliumOpenSubtitlesVideoId(type, imdbId, episode?.season, episode?.episode) ?: videoId
                    caliumOpenSubtitlesRequests(type, id, extras)
                } else addonSubtitleRequests(type, videoId, extras)
                val allSubtitles = loadAddonSubtitles(requests).distinctBy { it.language to it.url }

                val filtered = allSubtitles.filter { subtitle ->
                    languageMatchesPreference(subtitle.language, preferredLanguage) ||
                        (secondaryLanguage != null &&
                            languageMatchesPreference(subtitle.language, secondaryLanguage))
                }

                filtered.map { subtitle ->
                    SubtitleInput(
                        url = subtitle.url,
                        name = subtitle.display,
                        lang = subtitle.language,
                    )
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
    }
}
