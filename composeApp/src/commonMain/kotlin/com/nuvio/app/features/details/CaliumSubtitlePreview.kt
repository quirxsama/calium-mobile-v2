package com.nuvio.app.features.details

import com.nuvio.app.features.caliumcontent.CaliumEpisodeSources
import com.nuvio.app.features.caliumcontent.CaliumVideoRef
import com.nuvio.app.features.caliumcontent.toStreamItems
import com.nuvio.app.features.player.CaliumAudioPreference
import com.nuvio.app.features.player.SubtitleAddonRequest
import com.nuvio.app.features.player.audioPreference
import com.nuvio.app.features.player.caliumOpenSubtitlesRequests
import com.nuvio.app.features.player.caliumOpenSubtitlesVideoId
import com.nuvio.app.features.player.languageLabelResForCode
import com.nuvio.app.features.player.languageMatchesPreference
import com.nuvio.app.features.player.normalizeLanguageCode
import com.nuvio.app.features.player.toCaliumAudioGroups
import com.nuvio.app.features.player.toCaliumAudioVariantOrNull
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/** Only language labels and counts survive a lookup. Never keep signed media URLs in UI state. */
internal data class SubtitleLanguageCount(val code: String, val count: Int, val fallback: String? = null)

internal sealed interface SubtitlePreview {
    data object Loading : SubtitlePreview
    data object Disabled : SubtitlePreview
    data object MissingId : SubtitlePreview
    data object Failed : SubtitlePreview
    data class Ready(
        val languages: List<SubtitleLanguageCount>,
        val missingDub: Boolean = false,
        val missingBuiltIn: Boolean = false,
    ) : SubtitlePreview
}

internal fun subtitleLanguageCounts(
    tracks: List<Pair<String, String>>,
    preferred: String?,
    names: Map<String, String> = emptyMap(),
): List<SubtitleLanguageCount> = tracks.asSequence()
    .filter { (url, _) -> url.isNotBlank() }
    .distinctBy { (url, _) -> url }
    .groupingBy { (_, language) -> normalizeLanguageCode(language) ?: "unknown" }
    .eachCount()
    .map { (code, count) -> SubtitleLanguageCount(code, count, names[code]) }
    .sortedByDescending { preferred != null && languageMatchesPreference(it.code, preferred) }

internal fun CaliumEpisodeSources.builtInPreview(
    audio: String?,
    subtitle: String?,
    originalLanguage: String?,
): SubtitlePreview.Ready {
    val names = mutableMapOf<String, String>()
    val tracks = subtitles.map { track ->
        val code = normalizeLanguageCode(track.group)?.takeIf { languageLabelResForCode(it) != null }
            ?: normalizeLanguageCode(track.name) ?: "unknown"
        if (track.name.isNotBlank()) names[code] = track.name
        track.link to code
    }
    val groups = if (audio == null) emptyList() else {
        toStreamItems().mapNotNull { it.toCaliumAudioVariantOrNull() }.toCaliumAudioGroups()
    }
    val missingDub = audio != null && groups.isNotEmpty() && groups.none { group ->
        languageMatchesPreference(group.audioPreference()?.storedValue, audio) ||
            languageMatchesPreference(group.key.substringAfterLast(':'), audio) ||
            languageMatchesPreference(group.label, audio) ||
            group.audioPreference() == CaliumAudioPreference.ORIGINAL && languageMatchesPreference(originalLanguage, audio)
    }
    val languages = subtitleLanguageCounts(tracks, subtitle, names)
    return SubtitlePreview.Ready(
        languages = languages,
        missingDub = missingDub,
        missingBuiltIn = subtitle != null && languages.none { languageMatchesPreference(it.code, subtitle) },
    )
}

/** The details page never downloads the video to compute a hash or queries unrelated add-ons. */
internal fun detailSubtitleRequest(
    enabled: Boolean,
    type: String,
    imdbId: String?,
    target: CaliumVideoRef,
): SubtitleAddonRequest? {
    if (!enabled) return null
    val videoId = caliumOpenSubtitlesVideoId(type, imdbId, target.season, target.episode) ?: return null
    return caliumOpenSubtitlesRequests(type, videoId).singleOrNull()
}

internal suspend fun loadSubtitlePreview(load: suspend () -> SubtitlePreview.Ready): SubtitlePreview =
    try {
        withTimeoutOrNull(8_000L) { load() } ?: SubtitlePreview.Failed
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        SubtitlePreview.Failed
    }
