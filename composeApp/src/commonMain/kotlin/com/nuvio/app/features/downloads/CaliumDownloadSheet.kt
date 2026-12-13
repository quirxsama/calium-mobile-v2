package com.nuvio.app.features.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.i18n.localizedSeasonEpisodeCode
import com.nuvio.app.core.ui.NuvioBottomSheetDivider
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.NuvioPrimaryButton
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.core.ui.nuvioTypeScale
import com.nuvio.app.features.caliumcontent.CaliumContentIds
import com.nuvio.app.features.caliumcontent.CaliumContentProvider
import com.nuvio.app.features.caliumcontent.toStreamItems
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.details.SeasonDownloadLimit
import com.nuvio.app.features.details.components.isCaliumDownloadEligible
import com.nuvio.app.features.streams.StreamItem
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.calium_smart_download_enable
import nuvio.composeapp.generated.resources.calium_smart_download_disable
import nuvio.composeapp.generated.resources.calium_smart_download_preference
import nuvio.composeapp.generated.resources.calium_smart_download_save
import nuvio.composeapp.generated.resources.calium_download_already
import nuvio.composeapp.generated.resources.calium_download_audio_section
import nuvio.composeapp.generated.resources.calium_download_cancel_batch
import nuvio.composeapp.generated.resources.calium_download_cancelled
import nuvio.composeapp.generated.resources.calium_download_confirm_count
import nuvio.composeapp.generated.resources.calium_download_insufficient_storage
import nuvio.composeapp.generated.resources.calium_download_pick_episodes
import nuvio.composeapp.generated.resources.calium_download_season_limit
import nuvio.composeapp.generated.resources.calium_download_skipped_preflight
import nuvio.composeapp.generated.resources.calium_download_close
import nuvio.composeapp.generated.resources.calium_download_episode_button
import nuvio.composeapp.generated.resources.calium_download_episode_button_plain
import nuvio.composeapp.generated.resources.calium_download_error
import nuvio.composeapp.generated.resources.calium_download_failed
import nuvio.composeapp.generated.resources.calium_download_loading
import nuvio.composeapp.generated.resources.calium_download_no_source
import nuvio.composeapp.generated.resources.calium_download_options_title
import nuvio.composeapp.generated.resources.calium_download_provider_unavailable
import nuvio.composeapp.generated.resources.calium_download_quality_section
import nuvio.composeapp.generated.resources.calium_download_queue_progress
import nuvio.composeapp.generated.resources.calium_download_queued
import nuvio.composeapp.generated.resources.calium_download_retry
import nuvio.composeapp.generated.resources.calium_download_season_button
import nuvio.composeapp.generated.resources.calium_download_selected_button
import nuvio.composeapp.generated.resources.calium_download_summary
import nuvio.composeapp.generated.resources.calium_download_unsupported_platform
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/**
 * Whether the details screen may offer the Calium download action.
 *
 * The sheet itself also refuses non-Calium ids; this helper keeps the action
 * hidden instead of opening an empty sheet.
 */
fun isCaliumDownloadAvailable(metaId: String?): Boolean =
    CaliumContentProvider.isActive && CaliumContentIds.isCaliumId(metaId)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CaliumDownloadSheet(
    meta: MetaDetails,
    selectedVideo: MetaVideo?,
    onDismiss: () -> Unit,
    onQueued: (CaliumDownloadQueueSummary) -> Unit = {},
    selectedEpisodes: List<MetaVideo> = emptyList(),
    onSelectEpisodes: (() -> Unit)? = null,
) {
    if (!CaliumContentIds.isCaliumId(meta.id)) return

    val isMovie = meta.type.trim().lowercase() in setOf("movie", "film")
    val currentVideo = selectedVideo
        ?: meta.videos.firstOrNull { it.id == meta.defaultVideoId }
        ?: meta.videos.firstOrNull()
    val currentSeason = currentVideo?.season
    val seasonEpisodes = remember(meta.videos, currentSeason, isMovie) {
        if (isMovie || currentSeason == null) {
            emptyList()
        } else {
            meta.videos
                .filter { it.season == currentSeason && it.isCaliumDownloadEligible(meta.id) }
                .sortedBy { it.episode ?: Int.MAX_VALUE }
        }
    }
    val singleTarget = remember(meta.id, currentVideo, isMovie) {
        buildCaliumTarget(meta = meta, video = currentVideo, isMovie = isMovie)
    } ?: return
    val seasonTargets = remember(meta.id, seasonEpisodes, isMovie) {
        buildCaliumTargets(meta = meta, videos = seasonEpisodes, isMovie = isMovie)
    }
    val selectedTargets = remember(meta.id, selectedEpisodes, isMovie) {
        buildCaliumTargets(meta = meta, videos = selectedEpisodes, isMovie = isMovie)
    }
    val downloadMeta = remember(meta, isMovie) {
        CaliumDownloadMeta(
            contentId = meta.id,
            contentType = if (isMovie) "movie" else "series",
            title = meta.name,
            poster = meta.poster,
            background = meta.background,
            logo = meta.logo,
        )
    }

    val smartSettings by SmartDownloads.settings.collectAsStateWithLifecycle()
    val smartRule = smartSettings.series[meta.id]
    if (DownloadsPlatformDownloader.smartDownloadsSupported) {
        LaunchedEffect(meta.id) { SmartDownloads.ensureLoaded() }
    }
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var optionsState by remember(meta.id, singleTarget.videoId) {
        mutableStateOf<CaliumDownloadOptionsState>(CaliumDownloadOptionsState.Loading)
    }
    var selection by remember(meta.id, singleTarget.videoId) {
        mutableStateOf<CaliumDownloadSelection?>(null)
    }
    var reloadKey by remember(meta.id, singleTarget.videoId) { mutableIntStateOf(0) }
    var isQueueing by remember(meta.id, singleTarget.videoId) { mutableStateOf(false) }
    var queueJob by remember(meta.id, singleTarget.videoId) { mutableStateOf<Job?>(null) }
    var queueProgress by remember(meta.id, singleTarget.videoId) {
        mutableStateOf<Pair<Int, Int>?>(null)
    }
    var queueFailure by remember(meta.id, singleTarget.videoId) { mutableStateOf(false) }
    var review by remember(meta.id, singleTarget.videoId) { mutableStateOf<CaliumDownloadReview?>(null) }
    var storageChanged by remember(meta.id, singleTarget.videoId) { mutableStateOf(false) }

    LaunchedEffect(meta.id, singleTarget.videoId, selectedTargets, reloadKey) {
        optionsState = CaliumDownloadOptionsState.Loading
        selection = null
        queueFailure = false

        val source = CaliumContentProvider.source
        if (source == null) {
            optionsState = CaliumDownloadOptionsState.ProviderUnavailable
            return@LaunchedEffect
        }

        try {
            val hlsSupported = DownloadsPlatformDownloader.supportsHlsDownloads
            var catalog = CaliumDownloadCatalog(emptyList())
            var onlyUnsupportedHls = false
            for (target in selectedTargets.ifEmpty { listOf(singleTarget) }) {
                val streams = source.episodeSources(
                    contentId = downloadMeta.contentId,
                    season = target.season,
                    episode = target.episode,
                ).toStreamItems()
                catalog = buildCaliumDownloadCatalog(streams, hlsSupported)
                if (!catalog.isEmpty) break
                onlyUnsupportedHls = onlyUnsupportedHls || streams.any { stream ->
                    val url = stream.playableDirectUrl?.trim().orEmpty()
                    url.isNotEmpty() && !hlsSupported && DownloadSources.isHlsSource(url, stream.streamType)
                }
            }
            if (catalog.isEmpty) {
                optionsState = if (onlyUnsupportedHls) {
                    CaliumDownloadOptionsState.Unsupported
                } else {
                    CaliumDownloadOptionsState.NoSource
                }
            } else {
                optionsState = CaliumDownloadOptionsState.Ready(catalog)
                selection = catalog.defaultSelection()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            optionsState = CaliumDownloadOptionsState.Failed
        }
    }

    fun currentSelection(catalog: CaliumDownloadCatalog): CaliumDownloadSelection? {
        val audio = catalog.audioFor(selection) ?: return null
        val quality = catalog.qualityFor(selection) ?: return null
        return CaliumDownloadSelection(
            audioKey = audio.key,
            audioLabel = audio.label,
            qualityLabel = quality.label,
        )
    }

    fun showMessage(message: String) {
        NuvioToastController.show(message)
    }

    fun prepareDownload(
        targets: List<CaliumDownloadTarget>,
        catalog: CaliumDownloadCatalog,
        single: Boolean = false,
    ) {
        if (isQueueing || targets.isEmpty()) return
        val resolved = currentSelection(catalog) ?: return
        val resolvedStream = if (single) {
            singleTarget to (catalog.qualityFor(selection)?.stream ?: return)
        } else null
        isQueueing = true
        queueFailure = false
        storageChanged = false
        queueProgress = 0 to targets.size

        queueJob = scope.launch {
            try {
                val sources = mutableListOf<Pair<CaliumDownloadTarget, StreamItem>>()
                val summary = queueCaliumDownloads(
                    source = CaliumContentProvider.source,
                    meta = downloadMeta,
                    targets = targets,
                    selection = resolved,
                    hlsSupported = DownloadsPlatformDownloader.supportsHlsDownloads,
                    sink = object : CaliumDownloadQueueSink {
                        override fun existing() = repositoryCaliumDownloads()

                        override fun enqueue(
                            meta: CaliumDownloadMeta,
                            target: CaliumDownloadTarget,
                            stream: StreamItem,
                        ): DownloadEnqueueResult {
                            sources += target to stream
                            return DownloadEnqueueResult.Started
                        }
                    },
                    onProgress = { queueProgress = it.processed to targets.size },
                    resolvedStream = resolvedStream,
                )
                if (sources.isEmpty()) {
                    showMessage(caliumDownloadQueueMessage(summary))
                    return@launch
                }
                var estimatedCount = 0
                val prepared = sources.chunked(3).flatMap { group ->
                    coroutineScope {
                        group.map { (target, stream) ->
                            async { PreparedCaliumDownload(target, stream, estimateDownloadBytes(stream)) }
                        }.awaitAll()
                    }.also {
                        estimatedCount += it.size
                        queueProgress = estimatedCount to sources.size
                    }
                }
                review = CaliumDownloadReview(prepared, summary)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                queueFailure = true
            } finally {
                isQueueing = false
                queueJob = null
                queueProgress = null
            }
        }
    }

    fun confirmDownload(plan: CaliumDownloadReview) {
        val existingKeys = repositoryCaliumDownloads()
        val newItems = plan.items.filterNot { existingKeys.contains(it.logicalKey) }
        if (plan.totalBytes == null) return
        val bytes = newItems.sumOf { checkNotNull(it.bytes) }
        if (bytes > DownloadsPlatformDownloader.availableBytes()) {
            storageChanged = true
            return
        }
        isQueueing = true
        var summary = plan.summary.copy(
            queued = 0,
            skippedExisting = plan.summary.skippedExisting + plan.items.size - newItems.size,
        )
        for (item in newItems) {
            summary = when (enqueueCaliumDownload(downloadMeta, item.target, item.stream, checkNotNull(item.bytes))) {
                DownloadEnqueueResult.Started -> summary.copy(queued = summary.queued + 1)
                DownloadEnqueueResult.Replaced -> summary.copy(replaced = summary.replaced + 1)
                else -> summary.copy(failed = summary.failed + 1)
            }
        }
        scope.launch {
            showMessage(caliumDownloadQueueMessage(summary))
            onQueued(summary)
            onDismiss()
        }
    }

    val tokens = MaterialTheme.nuvio
    NuvioModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = tokens.spacing.screenHorizontal)
                .padding(bottom = nuvioSafeBottomPadding(tokens.spacing.screenHorizontal)),
            verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s14),
        ) {
            CaliumDownloadSheetHeader(
                title = meta.name,
                episodeLabel = if (isMovie) {
                    stringResource(Res.string.calium_download_options_title)
                } else {
                    listOfNotNull(
                        stringResource(Res.string.calium_download_options_title),
                        localizedSeasonEpisodeCode(singleTarget.season, singleTarget.episode),
                        singleTarget.episodeTitle,
                    ).joinToString(DownloadTextSeparator)
                },
            )
            NuvioBottomSheetDivider()

            if (onSelectEpisodes != null && selectedTargets.isEmpty() && review == null) {
                OutlinedButton(
                    onClick = onSelectEpisodes,
                    enabled = !isQueueing,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(Res.string.calium_download_pick_episodes))
                }
            }

            when (val state = optionsState) {
                CaliumDownloadOptionsState.Loading -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = NuvioTokens.Space.s28),
                        horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s14),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp))
                        Text(
                            text = stringResource(Res.string.calium_download_loading),
                            style = MaterialTheme.typography.bodyMedium,
                            color = tokens.colors.textSecondary,
                        )
                    }
                }

                CaliumDownloadOptionsState.ProviderUnavailable,
                CaliumDownloadOptionsState.NoSource,
                CaliumDownloadOptionsState.Unsupported,
                CaliumDownloadOptionsState.Failed,
                -> {
                    val message = when (state) {
                        CaliumDownloadOptionsState.ProviderUnavailable ->
                            stringResource(Res.string.calium_download_provider_unavailable)
                        CaliumDownloadOptionsState.NoSource ->
                            stringResource(Res.string.calium_download_no_source)
                        CaliumDownloadOptionsState.Unsupported ->
                            stringResource(Res.string.calium_download_unsupported_platform)
                        else -> stringResource(Res.string.calium_download_error)
                    }
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.colors.textSecondary,
                    )
                    if (state != CaliumDownloadOptionsState.Unsupported) {
                        TextButton(onClick = { reloadKey += 1 }) {
                            Text(stringResource(Res.string.calium_download_retry))
                        }
                    } else {
                        TextButton(onClick = onDismiss) {
                            Text(stringResource(Res.string.calium_download_close))
                        }
                    }
                }

                is CaliumDownloadOptionsState.Ready -> {
                    val catalog = state.catalog
                    val currentAudio = catalog.audioFor(selection)
                    val currentQuality = catalog.qualityFor(selection)
                    val resolved = currentSelection(catalog)

                    Text(
                        text = stringResource(Res.string.calium_download_audio_section),
                        style = MaterialTheme.nuvioTypeScale.bodySm,
                        color = tokens.colors.textMuted,
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s8),
                        verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s8),
                    ) {
                        catalog.audios.forEach { audio ->
                            val selected = currentAudio != null &&
                                currentAudio.key == audio.key &&
                                currentAudio.label.equals(audio.label, ignoreCase = true)
                            FilterChip(
                                selected = selected,
                                enabled = !isQueueing && review == null,
                                onClick = {
                                    val nextQuality = audio.qualities.firstOrNull { quality ->
                                        quality.label.equals(selection?.qualityLabel, ignoreCase = true)
                                    } ?: audio.qualities.firstOrNull()
                                    selection = nextQuality?.let {
                                        CaliumDownloadSelection(
                                            audioKey = audio.key,
                                            audioLabel = audio.label,
                                            qualityLabel = it.label,
                                        )
                                    }
                                },
                                label = { Text(audio.label) },
                            )
                        }
                    }

                    Text(
                        text = stringResource(Res.string.calium_download_quality_section),
                        style = MaterialTheme.nuvioTypeScale.bodySm,
                        color = tokens.colors.textMuted,
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s8),
                        verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s8),
                    ) {
                        currentAudio?.qualities.orEmpty().forEach { quality ->
                            val selected = currentQuality?.label.equals(quality.label, ignoreCase = true)
                            FilterChip(
                                selected = selected,
                                enabled = !isQueueing && review == null,
                                onClick = {
                                    val audio = currentAudio
                                    if (audio != null) {
                                        selection = CaliumDownloadSelection(
                                            audioKey = audio.key,
                                            audioLabel = audio.label,
                                            qualityLabel = quality.label,
                                        )
                                    }
                                },
                                label = { Text(quality.label) },
                                leadingIcon = if (selected) {
                                    { Icon(Icons.Rounded.Check, contentDescription = null) }
                                } else {
                                    null
                                },
                            )
                        }
                    }

                    if (DownloadsPlatformDownloader.smartDownloadsSupported &&
                        !isMovie && resolved != null && review == null && !isQueueing
                    ) {
                        FilterChip(
                            selected = smartRule != null,
                            onClick = { SmartDownloads.setRule(meta.id, resolved.takeIf { smartRule == null }) },
                            label = {
                                Text(stringResource(
                                    if (smartRule == null) Res.string.calium_smart_download_enable
                                    else Res.string.calium_smart_download_disable,
                                ))
                            },
                        )
                        if (smartRule != null) {
                            Text(stringResource(
                                Res.string.calium_smart_download_preference,
                                smartRule.selection.audioLabel,
                                smartRule.selection.qualityLabel,
                            ))
                            if (smartRule.selection != resolved) {
                                TextButton(onClick = { SmartDownloads.setRule(meta.id, resolved) }) {
                                    Text(stringResource(Res.string.calium_smart_download_save))
                                }
                            }
                        }
                    }

                    queueProgress?.let { (done, total) ->
                        if (isQueueing && total > 0) {
                            LinearProgressIndicator(
                                progress = { done.toFloat() / total.toFloat() },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Text(
                                text = stringResource(
                                    Res.string.calium_download_queue_progress,
                                    done,
                                    total,
                                ),
                                style = MaterialTheme.nuvioTypeScale.bodySm,
                                color = tokens.colors.textMuted,
                            )
                        }
                    }

                    if (queueFailure) {
                        Text(
                            text = stringResource(Res.string.calium_download_failed),
                            style = MaterialTheme.typography.bodyMedium,
                            color = tokens.colors.danger,
                        )
                    }

                    val plan = review
                    if (plan != null) {
                        val available = DownloadsPlatformDownloader.availableBytes()
                        DownloadEstimateDetails(plan.totalBytes, available)
                        if (storageChanged && plan.totalBytes?.let { it <= available } == true) {
                            Text(stringResource(Res.string.calium_download_insufficient_storage))
                        }
                        val summary = plan.summary
                        if (summary.skippedExisting + summary.unavailable + summary.failed > 0) {
                            Text(
                                stringResource(
                                    Res.string.calium_download_skipped_preflight,
                                    summary.skippedExisting,
                                    summary.unavailable,
                                    summary.failed,
                                ),
                            )
                        }
                        NuvioPrimaryButton(
                            text = stringResource(Res.string.calium_download_confirm_count, plan.items.size),
                            enabled = plan.totalBytes?.let { it <= available } == true,
                            onClick = { confirmDownload(plan) },
                        )
                        TextButton(onClick = { review = null }) {
                            Text(stringResource(Res.string.calium_download_cancel_batch))
                        }
                    } else if (selectedTargets.isNotEmpty()) {
                        NuvioPrimaryButton(
                            text = stringResource(Res.string.calium_download_selected_button, selectedTargets.size),
                            enabled = resolved != null && !isQueueing,
                            onClick = { prepareDownload(selectedTargets, catalog) },
                        )
                    } else {
                        NuvioPrimaryButton(
                            text = resolved?.qualityLabel?.let { quality ->
                                stringResource(Res.string.calium_download_episode_button, quality)
                            } ?: stringResource(Res.string.calium_download_episode_button_plain),
                            enabled = resolved != null && !isQueueing,
                            onClick = { prepareDownload(listOf(singleTarget), catalog, single = true) },
                        )
                        if (seasonTargets.size > 1 && resolved != null) {
                            val existing = repositoryCaliumDownloads()
                            val remaining = seasonTargets.filterNot { target ->
                                existing.contains(
                                    downloadLogicalContentKey(
                                        parentMetaId = target.parentMetaId,
                                        seasonNumber = target.season,
                                        episodeNumber = target.episode,
                                        isCalium = true,
                                        qualityLabel = resolved.qualityLabel,
                                        audioLabel = resolved.audioLabel,
                                    ),
                                )
                            }
                            val limitedTargets = remaining.take(SeasonDownloadLimit)
                            OutlinedButton(
                                onClick = { prepareDownload(limitedTargets, catalog) },
                                enabled = limitedTargets.isNotEmpty() && !isQueueing,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(stringResource(Res.string.calium_download_season_button, limitedTargets.size))
                            }
                            if (remaining.size > SeasonDownloadLimit) {
                                Text(stringResource(Res.string.calium_download_season_limit))
                            }
                        }
                    }

                    if (isQueueing) {
                        TextButton(
                            onClick = { queueJob?.cancel() },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(Res.string.calium_download_cancel_batch))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CaliumDownloadSheetHeader(
    title: String,
    episodeLabel: String?,
) {
    val tokens = MaterialTheme.nuvio
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = NuvioTokens.Space.s8),
        horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s14),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(NuvioTokens.Space.s40)
                .clip(RoundedCornerShape(NuvioTokens.Space.s12))
                .background(tokens.colors.accent.copy(alpha = tokens.opacity.selected)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Download,
                contentDescription = null,
                tint = tokens.colors.accent,
                modifier = Modifier.size(NuvioTokens.Icon.md),
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s2),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = tokens.colors.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            episodeLabel?.takeIf { it.isNotBlank() }?.let { label ->
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

internal fun buildCaliumTargets(
    meta: MetaDetails,
    videos: List<MetaVideo>,
    isMovie: Boolean,
): List<CaliumDownloadTarget> {
    if (isMovie) return emptyList()
    return dedupeCaliumTargets(
        videos.mapNotNull { video -> buildCaliumTarget(meta = meta, video = video, isMovie = false) },
    )
}

private fun buildCaliumTarget(
    meta: MetaDetails,
    video: MetaVideo?,
    isMovie: Boolean,
): CaliumDownloadTarget? {
    if (isMovie) {
        val season = video?.season ?: 1
        val episode = video?.episode ?: 1
        return CaliumDownloadTarget(
            parentMetaId = meta.id,
            videoId = video?.id
                ?: meta.defaultVideoId
                ?: CaliumContentIds.episodeVideoId(meta.id, season, episode),
            season = season,
            episode = episode,
            episodeTitle = null,
            episodeThumbnail = video?.thumbnail,
            isMovie = true,
        )
    }

    val current = video ?: return null
    val season = current.season ?: return null
    val episode = current.episode ?: return null
    return CaliumDownloadTarget(
        parentMetaId = meta.id,
        videoId = current.id,
        season = season,
        episode = episode,
        episodeTitle = current.title,
        episodeThumbnail = current.thumbnail,
        isMovie = false,
    )
}

private suspend fun caliumDownloadQueueMessage(summary: CaliumDownloadQueueSummary): String =
    when {
        summary.cancelled ->
            getString(Res.string.calium_download_cancelled, summary.added)
        summary.requested == 1 &&
            summary.added == 0 &&
            summary.skippedExisting == 1 &&
            summary.unavailable == 0 &&
            summary.failed == 0 ->
            getString(Res.string.calium_download_already)
        summary.hasPartialFailure || summary.skippedExisting > 0 ->
            getString(
                Res.string.calium_download_summary,
                summary.added,
                summary.skippedExisting,
                summary.unavailable,
                summary.failed,
            )
        else ->
            getString(Res.string.calium_download_queued, summary.added)
    }

private data class PreparedCaliumDownload(
    val target: CaliumDownloadTarget,
    val stream: StreamItem,
    val bytes: Long?,
) {
    val logicalKey: String get() = downloadLogicalContentKey(
        parentMetaId = target.parentMetaId,
        seasonNumber = target.season.takeUnless { target.isMovie },
        episodeNumber = target.episode.takeUnless { target.isMovie },
        isCalium = true,
        qualityLabel = stream.name,
        audioLabel = stream.caliumAudioSourceLabel(),
    )
}

private data class CaliumDownloadReview(
    val items: List<PreparedCaliumDownload>,
    val summary: CaliumDownloadQueueSummary,
) {
    val totalBytes: Long? = if (items.any { it.bytes == null }) null else items.sumOf { checkNotNull(it.bytes) }
}

private fun repositoryCaliumDownloads(): CaliumDownloadExisting {
    DownloadsRepository.ensureLoaded()
    return CaliumDownloadExisting(
        logicalKeys = DownloadsRepository.uiState.value.items.mapTo(mutableSetOf(), DownloadItem::logicalContentKey),
    )
}

private fun enqueueCaliumDownload(
    meta: CaliumDownloadMeta,
    target: CaliumDownloadTarget,
    stream: StreamItem,
    estimatedBytes: Long,
): DownloadEnqueueResult =
    DownloadsRepository.enqueueFromStream(
        contentType = meta.contentType,
        videoId = target.videoId,
        parentMetaId = meta.contentId,
        parentMetaType = meta.contentType,
        title = meta.title,
        logo = meta.logo,
        poster = meta.poster,
        background = meta.background,
        seasonNumber = target.season.takeUnless { target.isMovie },
        episodeNumber = target.episode.takeUnless { target.isMovie },
        episodeTitle = target.episodeTitle.takeUnless { target.isMovie },
        episodeThumbnail = target.episodeThumbnail.takeUnless { target.isMovie },
        stream = stream,
        estimatedBytes = estimatedBytes,
    )

private sealed interface CaliumDownloadOptionsState {
    data object Loading : CaliumDownloadOptionsState
    data object ProviderUnavailable : CaliumDownloadOptionsState
    data object NoSource : CaliumDownloadOptionsState
    data object Unsupported : CaliumDownloadOptionsState
    data object Failed : CaliumDownloadOptionsState
    data class Ready(val catalog: CaliumDownloadCatalog) : CaliumDownloadOptionsState
}
