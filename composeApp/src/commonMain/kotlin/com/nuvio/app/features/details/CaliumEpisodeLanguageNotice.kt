package com.nuvio.app.features.details

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioSurfaceCard
import com.nuvio.app.features.caliumcontent.CaliumContentIds
import com.nuvio.app.features.caliumcontent.CaliumContentProvider
import com.nuvio.app.features.caliumcontent.CaliumEpisodeSources
import com.nuvio.app.features.caliumcontent.toStreamItems
import com.nuvio.app.features.player.CaliumAudioPreference
import com.nuvio.app.features.player.PlayerSettingsUiState
import com.nuvio.app.features.player.languageLabelForCode
import com.nuvio.app.features.player.languageLabelResForCode
import com.nuvio.app.features.player.languageMatchesPreference
import com.nuvio.app.features.player.normalizeLanguageCode
import com.nuvio.app.features.player.toCaliumAudioGroups
import com.nuvio.app.features.player.toCaliumAudioVariantOrNull
import com.nuvio.app.features.player.audioPreference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.calium_missing_dub
import nuvio.composeapp.generated.resources.calium_missing_subtitles
import org.jetbrains.compose.resources.stringResource

private fun selectedForeignLanguage(value: String?): String? =
    normalizeLanguageCode(value)?.takeIf { code ->
        code.substringBefore('-').let { it.length in 2..3 && it != "tr" && it != "und" } &&
            languageLabelResForCode(code) != null
    }

@Composable
internal fun CaliumEpisodeLanguageNotice(
    meta: MetaDetails,
    video: MetaVideo?,
    settings: PlayerSettingsUiState,
    modifier: Modifier = Modifier,
) {
    if (!CaliumContentIds.isCaliumId(meta.id)) return
    val caliumPreference = settings.caliumDefaultAudioGroup
    val audio = if (caliumPreference == CaliumAudioPreference.ORIGINAL) {
        selectedForeignLanguage(settings.preferredAudioLanguage)
    } else {
        selectedForeignLanguage(caliumPreference.storedValue)
    }
    val subtitle = selectedForeignLanguage(settings.preferredSubtitleLanguage)
    if (audio == null && subtitle == null) return
    val target = CaliumContentIds.resolvePlayback(video?.id, meta.id, video?.season, video?.episode) ?: return
    val sources by produceState<CaliumEpisodeSources?>(null, target) {
        value = null
        value = try {
            withTimeoutOrNull(6_000L) {
                CaliumContentProvider.source?.episodeSources(target.contentId, target.season, target.episode)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
    }
    val data = sources ?: return
    val groups = data.toStreamItems().mapNotNull { it.toCaliumAudioVariantOrNull() }.toCaliumAudioGroups()
    if (groups.isEmpty()) return
    val missingDub = audio != null && groups.none { group ->
        languageMatchesPreference(group.audioPreference()?.storedValue, audio) ||
            languageMatchesPreference(group.key.substringAfterLast(':'), audio) ||
            languageMatchesPreference(group.label, audio) ||
            group.audioPreference() == CaliumAudioPreference.ORIGINAL && languageMatchesPreference(meta.language, audio)
    }
    val missingSubtitles = subtitle != null && data.subtitles.none { track ->
        languageMatchesPreference(track.group, subtitle) || languageMatchesPreference(track.name, subtitle)
    }
    if (!missingDub && !missingSubtitles) return
    NuvioSurfaceCard(modifier = modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp), modifier = Modifier.padding(vertical = 2.dp)) {
            if (missingDub) {
                Text(stringResource(Res.string.calium_missing_dub, languageLabelForCode(audio)),
                    style = MaterialTheme.typography.bodySmall)
            }
            if (missingSubtitles) {
                Text(stringResource(Res.string.calium_missing_subtitles, languageLabelForCode(subtitle)),
                    style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
