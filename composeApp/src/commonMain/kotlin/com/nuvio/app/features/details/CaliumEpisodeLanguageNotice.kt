package com.nuvio.app.features.details

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioDropdownChip
import com.nuvio.app.core.ui.NuvioDropdownOption
import com.nuvio.app.core.ui.NuvioSurfaceCard
import com.nuvio.app.features.caliumcontent.CaliumContentIds
import com.nuvio.app.features.caliumcontent.CaliumContentProvider
import com.nuvio.app.features.caliumcontent.CaliumVideoRef
import com.nuvio.app.features.player.CALIUM_OPEN_SUBTITLES_ADDON_NAME
import com.nuvio.app.features.player.CaliumAudioPreference
import com.nuvio.app.features.player.PlayerSettingsUiState
import com.nuvio.app.features.player.fetchSubtitleTracks
import com.nuvio.app.features.player.languageLabelForCode
import com.nuvio.app.features.player.languageLabelResForCode
import com.nuvio.app.features.player.normalizeLanguageCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

private fun selectedForeignLanguage(value: String?): String? =
    normalizeLanguageCode(value)?.takeIf { code ->
        code.substringBefore('-').let { it.length in 2..3 && it != "tr" && it != "und" } &&
            languageLabelResForCode(code) != null
    }

internal data class SubtitleSourceState(val result: State<SubtitlePreview>, val retry: () -> Unit)

internal data class CaliumSubtitleCardState(
    val target: CaliumVideoRef,
    val selectedId: String?,
    val onSelect: (String) -> Unit,
    val builtIn: SubtitleSourceState,
    val community: SubtitleSourceState,
    val audio: String?,
    val subtitle: String?,
)

@Composable
private fun rememberSubtitleSource(
    unavailable: SubtitlePreview? = null,
    fetch: suspend () -> SubtitlePreview.Ready,
): SubtitleSourceState {
    var attempt by remember { mutableIntStateOf(0) }
    val result = key(attempt) {
        produceState<SubtitlePreview>(unavailable ?: SubtitlePreview.Loading) {
            if (unavailable == null) value = withContext(Dispatchers.Default) { loadSubtitlePreview(fetch) }
        }
    }
    return SubtitleSourceState(result) { attempt++ }
}

// Keep results at screen scope so scrolling the card out of the lazy list doesn't repeat requests.
@Composable
internal fun rememberCaliumSubtitleCard(
    meta: MetaDetails,
    video: MetaVideo?,
    settings: PlayerSettingsUiState,
): CaliumSubtitleCardState? {
    if (!CaliumContentIds.isCaliumId(meta.id)) return null
    var selectedId by rememberSaveable(meta.id) { mutableStateOf<String?>(null) }
    val selected = selectedId?.let { id -> meta.videos.firstOrNull { it.id == id } } ?: video
    if (selected == null && meta.type != "movie") return null
    val target = CaliumContentIds.resolvePlayback(selected?.id, meta.id, selected?.season, selected?.episode) ?: return null
    val preference = settings.caliumDefaultAudioGroup
    val audio = remember(preference, settings.preferredAudioLanguage) {
        selectedForeignLanguage(
            if (preference == CaliumAudioPreference.ORIGINAL) settings.preferredAudioLanguage else preference.storedValue,
        )
    }
    val subtitle = remember(settings.preferredSubtitleLanguage) {
        selectedForeignLanguage(settings.preferredSubtitleLanguage)
    }
    val enabled = settings.caliumExperimentalSubtitles
    val request = remember(enabled, meta.type, meta.imdbId, target) {
        detailSubtitleRequest(enabled, meta.type, meta.imdbId, target)
    }
    val builtIn = key(target, audio, subtitle, meta.language) {
        rememberSubtitleSource {
            val source = checkNotNull(CaliumContentProvider.source)
            source.episodeSources(target.contentId, target.season, target.episode)
                .builtInPreview(audio, subtitle, meta.language)
        }
    }
    val community = key(target, enabled, request, settings.preferredSubtitleLanguage) {
        val unavailable = when {
            !enabled -> SubtitlePreview.Disabled
            request == null -> SubtitlePreview.MissingId
            else -> null
        }
        rememberSubtitleSource(unavailable) {
            val tracks = fetchSubtitleTracks(checkNotNull(request))
            SubtitlePreview.Ready(
                subtitleLanguageCounts(tracks.map { it.url to it.language }, settings.preferredSubtitleLanguage),
            )
        }
    }
    return CaliumSubtitleCardState(target, selected?.id, { selectedId = it }, builtIn, community, audio, subtitle)
}

@Composable
internal fun CaliumEpisodeLanguageNotice(
    meta: MetaDetails,
    state: CaliumSubtitleCardState,
    modifier: Modifier = Modifier,
) {
    NuvioSurfaceCard(modifier = modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Default.Subtitles, contentDescription = null, modifier = Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.primary)
            Text(stringResource(Res.string.compose_player_subtitles), modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium)
            if (meta.type != "movie") {
                val target = state.target
                val label = stringResource(Res.string.compose_player_episode_code_full, target.season, target.episode)
                if (meta.videos.size > 1) {
                    val options = remember(meta.videos) {
                        meta.videos.map { item ->
                            NuvioDropdownOption(item.id, "${item.season}×${item.episode}  ·  ${item.title}")
                        }
                    }
                    NuvioDropdownChip(
                        title = stringResource(Res.string.calium_subtitles_choose_episode),
                        label = label,
                        selectedKey = state.selectedId,
                        options = options,
                        onSelected = { state.onSelect(it.key) },
                    )
                } else {
                    Text(label, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        key(state.target) {
            SubtitleSourceRow(stringResource(Res.string.calium_subtitles_builtin), state.builtIn)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SubtitleSourceRow(CALIUM_OPEN_SUBTITLES_ADDON_NAME, state.community)
        }
        val builtIn = state.builtIn.result.value as? SubtitlePreview.Ready
        if (builtIn?.missingDub == true) {
            Text(stringResource(Res.string.calium_missing_dub, languageLabelForCode(state.audio)),
                style = MaterialTheme.typography.bodySmall)
        }
        if (builtIn?.missingBuiltIn == true) {
            Text(stringResource(Res.string.calium_missing_subtitles, languageLabelForCode(state.subtitle)),
                style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun SubtitleSourceRow(title: String, source: SubtitleSourceState) {
    val result by source.result
    var expanded by remember { mutableStateOf(false) }
    val languages = (result as? SubtitlePreview.Ready)?.languages.orEmpty()
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            val description = when (result) {
                SubtitlePreview.Loading -> stringResource(Res.string.player_loading_subtitles)
                SubtitlePreview.Disabled -> stringResource(Res.string.compose_action_off)
                SubtitlePreview.MissingId -> stringResource(Res.string.calium_subtitles_no_imdb)
                SubtitlePreview.Failed -> stringResource(Res.string.calium_subtitles_error)
                is SubtitlePreview.Ready -> if (languages.isEmpty()) {
                    stringResource(Res.string.compose_player_no_subtitles_found)
                } else {
                    val visible = if (expanded) languages else languages.take(3)
                    visible.map { language ->
                        val resource = remember(language.code) { languageLabelResForCode(language.code) }
                        val label = resource?.let { stringResource(it) } ?: language.fallback
                            ?: stringResource(Res.string.subtitle_language_unknown)
                        if (language.count > 1) "$label (${language.count})" else label
                    }.joinToString("  ·  ")
                }
            }
            Text(description, style = MaterialTheme.typography.bodyMedium)
        }
        if (result == SubtitlePreview.Failed) {
            TextButton(onClick = source.retry) { Text(stringResource(Res.string.action_retry)) }
        } else if (languages.size > 3) {
            TextButton(onClick = { expanded = !expanded }) {
                Text(if (expanded) stringResource(Res.string.details_show_less) else "+${languages.size - 3}")
            }
        }
    }
}
