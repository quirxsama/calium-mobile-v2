package com.nuvio.app.features.details.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.i18n.localizedEpisodeTitle
import com.nuvio.app.core.i18n.localizedSeasonEpisodeCode
import com.nuvio.app.core.ui.NuvioBottomSheetActionRow
import com.nuvio.app.core.ui.NuvioBottomSheetDivider
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.NuvioPrimaryButton
import com.nuvio.app.core.ui.dismissNuvioBottomSheet
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.features.caliumcontent.CaliumContentIds
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.details.SeasonDownloadLimit
import com.nuvio.app.features.details.inEpisodeOrder
import com.nuvio.app.features.details.selectableEpisodeIds
import com.nuvio.app.features.details.selectedEpisodesForConfirm
import com.nuvio.app.features.details.toggleEpisodeSelection
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_cancel
import nuvio.composeapp.generated.resources.calium_download_season_limit
import nuvio.composeapp.generated.resources.calium_download_select_limit
import nuvio.composeapp.generated.resources.calium_download_selected_button
import nuvio.composeapp.generated.resources.calium_episode_controls_deselect_all
import nuvio.composeapp.generated.resources.calium_episode_controls_select_all
import nuvio.composeapp.generated.resources.episodes_season
import nuvio.composeapp.generated.resources.episodes_specials
import nuvio.composeapp.generated.resources.settings_meta_episodes
import org.jetbrains.compose.resources.stringResource

/**
 * True when the episode is a canonical video of this Calium title and has the
 * season/episode identity the download engine resolves sources for.
 */
internal fun MetaVideo.isCaliumDownloadEligible(metaId: String): Boolean {
    if (!available) return false
    val seasonNumber = season?.takeIf { it >= 0 } ?: return false
    val episodeNumber = episode?.takeIf { it > 0 } ?: return false
    val animeId = CaliumContentIds.animeId(id) ?: return false
    if (CaliumContentIds.contentId(animeId) != metaId) return false
    if (id != CaliumContentIds.episodeVideoId(metaId, seasonNumber, episodeNumber)) return false
    return true
}

/**
 * Details-owned multi-select for Calium episode downloads.
 *
 * The draft lives inside the sheet: Cancel/back leaves the caller's committed
 * selection untouched, and [onConfirm] receives exactly the checked eligible
 * videos in the order they appear in [MetaDetails.videos]. No season expansion
 * happens here or in the parent; the download sheet queues that exact list.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CaliumEpisodeSelectionSheet(
    meta: MetaDetails,
    initialSeason: Int?,
    initialSelectedIds: Set<String>,
    onDismiss: () -> Unit,
    onConfirm: (List<MetaVideo>) -> Unit,
    reversed: Boolean = false,
    onToggleReversed: (() -> Unit)? = null,
) {
    val eligible = remember(meta.id, meta.videos) {
        meta.videos.filter { it.isCaliumDownloadEligible(meta.id) }
    }
    if (eligible.isEmpty()) return

    val seasons = remember(eligible) {
        eligible.mapNotNull(MetaVideo::season).distinct().sorted()
    }
    if (seasons.isEmpty()) return

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var currentSeason by remember(meta.id) {
        mutableStateOf(initialSeason?.takeIf { it in seasons } ?: seasons.first())
    }
    var draftIds by remember(meta.id) {
        val eligibleIds = eligible.mapTo(mutableSetOf<String>(), MetaVideo::id)
        mutableStateOf(initialSelectedIds.filter { it in eligibleIds }.toSet())
    }
    val seasonEpisodeIds = remember(eligible, currentSeason) {
        selectableEpisodeIds(eligible, currentSeason)
    }
    val seasonEpisodes = remember(eligible, currentSeason, reversed) {
        eligible
            .filter { it.season == currentSeason }
            .sortedBy { it.episode ?: Int.MAX_VALUE }
            .inEpisodeOrder(reversed)
    }
    val seasonCount = draftIds.count { it in seasonEpisodeIds }
    val seasonFull = seasonCount >= minOf(SeasonDownloadLimit, seasonEpisodeIds.size)
    val longSeason = seasonEpisodeIds.size > SeasonDownloadLimit

    val dismiss: () -> Unit = {
        scope.launch {
            dismissNuvioBottomSheet(sheetState = sheetState, onDismiss = onDismiss)
        }
    }
    val confirm: () -> Unit = {
        val selection = selectedEpisodesForConfirm(eligible, draftIds)
        scope.launch {
            dismissNuvioBottomSheet(
                sheetState = sheetState,
                onDismiss = { onConfirm(selection) },
            )
        }
    }

    NuvioModalBottomSheet(
        onDismissRequest = dismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = nuvioSafeBottomPadding(16.dp)),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(Res.string.settings_meta_episodes),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.SemiBold,
                )
                TextButton(onClick = dismiss) {
                    Text(stringResource(Res.string.action_cancel))
                }
            }
            NuvioBottomSheetDivider()

            if (seasons.size > 1) {
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(seasons, key = { season -> season }) { season ->
                        FilterChip(
                            selected = season == currentSeason,
                            onClick = { currentSeason = season },
                            label = {
                                Text(
                                    if (season <= 0) {
                                        stringResource(Res.string.episodes_specials)
                                    } else {
                                        stringResource(Res.string.episodes_season, season)
                                    },
                                )
                            },
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${seasonCount}/${seasonEpisodeIds.size}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.weight(1f))
                TextButton(
                    onClick = {
                        draftIds = toggleEpisodeSelection(
                            selectedIds = draftIds,
                            scopedIds = seasonEpisodeIds,
                            selectAll = !seasonFull,
                        )
                    },
                ) {
                    Text(
                        when {
                            seasonFull -> stringResource(Res.string.calium_episode_controls_deselect_all)
                            longSeason -> stringResource(Res.string.calium_download_select_limit, SeasonDownloadLimit)
                            else -> stringResource(Res.string.calium_episode_controls_select_all)
                        },
                    )
                }
                if (onToggleReversed != null) {
                    EpisodeOrderToggle(
                        reversed = reversed,
                        onToggle = onToggleReversed,
                    )
                }
            }

            if (longSeason) {
                Text(
                    text = stringResource(Res.string.calium_download_season_limit),
                    color = if (seasonFull) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                seasonEpisodes
                    .forEach { video ->
                        val checked = video.id in draftIds
                        NuvioBottomSheetActionRow(
                            title = video.selectionLabel(),
                            modifier = Modifier.alpha(if (seasonFull && !checked) 0.45f else 1f),
                            selected = checked,
                            onClick = {
                                draftIds = when {
                                    checked -> draftIds - video.id
                                    seasonFull -> draftIds
                                    else -> draftIds + video.id
                                }
                            },
                            trailingContent = {
                                Icon(
                                    imageVector = if (checked) {
                                        Icons.Rounded.CheckCircle
                                    } else {
                                        Icons.Rounded.RadioButtonUnchecked
                                    },
                                    contentDescription = null,
                                )
                            },
                        )
                    }
            }

            NuvioBottomSheetDivider()
            NuvioPrimaryButton(
                text = stringResource(
                    Res.string.calium_download_selected_button,
                    draftIds.size,
                ),
                enabled = draftIds.isNotEmpty(),
                onClick = confirm,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            )
        }
    }
}

private fun MetaVideo.selectionLabel(): String {
    val code = localizedSeasonEpisodeCode(season, episode)
    val localizedTitle = localizedEpisodeTitle(title, episode) ?: title
    return listOfNotNull(code, localizedTitle).joinToString(" • ")
}
