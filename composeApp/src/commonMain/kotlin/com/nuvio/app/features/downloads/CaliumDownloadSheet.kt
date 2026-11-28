package com.nuvio.app.features.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.calium_download_already
import nuvio.composeapp.generated.resources.calium_download_audio_section
import nuvio.composeapp.generated.resources.calium_download_cancel_batch
import nuvio.composeapp.generated.resources.calium_download_cancelled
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

/**
 * Details-owned entry point for choosing one episode, an explicit selection, or
 * the whole season and one audio/quality rendition, then queueing the existing
 * download engine.
 *
 * Exact signature for the details owner:
 * ```
 * CaliumDownloadSheet(
 *     meta = metaDetails,
 *     selectedVideo = selectedEpisode,
 *     onDismiss = { downloadSheetVideo = null },
 *     onQueued = { summary -> /* optional toast/navigation */ },
 *     selectedEpisodes = selectedEpisodes, // optional; same MetaVideo ids
 * )
 * ```
 *
 * [selectedVideo] is the episode the user acted on. The sheet derives the
 * rest of that season from [MetaDetails.videos]; movies ignore season batching.
 * [selectedEpisodes] comes from the details-owned multi-select state; the sheet
 * never invents a selection and only queues the exact ids it receives.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CaliumDownloadSheet(
    meta: MetaDetails,
    selectedVideo: MetaVideo?,
    onDismiss: () -> Unit,
    onQueued: (CaliumDownloadQueueSummary) -> Unit = {},
    selectedEpisodes: List<MetaVideo> = emptyList(),
) {
    if (!CaliumContentIds.isCaliumId(meta.id)) return

    val isMovie = meta.type.equals("movie", ignoreCase = true)
    val currentVideo = selectedVideo
        ?: meta.videos.firstOrNull { it.id == meta.defaultVideoId }
        ?: meta.videos.firstOrNull()
    val currentSeason = currentVideo?.season
    val seasonEpisodes = remember(meta.videos, currentSeason, isMovie) {
        if (isMovie || currentSeason == null) {
            emptyList()
        } else {
            meta.videos
                .filter { it.season == currentSeason }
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
    var cancelledAfter by remember(meta.id, singleTarget.videoId) { mutableStateOf<Int?>(null) }

    LaunchedEffect(meta.id, singleTarget.videoId, reloadKey) {
        optionsState = CaliumDownloadOptionsState.Loading
        selection = null
        queueFailure = false
        cancelledAfter = null

        val source = CaliumContentProvider.source
        if (source == null) {
            optionsState = CaliumDownloadOptionsState.ProviderUnavailable
            return@LaunchedEffect
        }

        try {
            val streams = source.episodeSources(
                contentId = downloadMeta.contentId,
                season = singleTarget.season,
                episode = singleTarget.episode,
            ).toStreamItems()
            val hlsSupported = DownloadsPlatformDownloader.supportsHlsDownloads
            val catalog = buildCaliumDownloadCatalog(streams, hlsSupported)
            if (catalog.isEmpty) {
                val onlyUnsupportedHls = streams.any { stream ->
                    val url = stream.playableDirectUrl?.trim().orEmpty()
                    url.isNotEmpty() &&
                        DownloadSources.isHlsSource(url, stream.streamType) &&
                        !hlsSupported
                }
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

    fun enqueueSingle(catalog: CaliumDownloadCatalog) {
        if (isQueueing) return
        queueFailure = false
        cancelledAfter = null
        val chosenQuality = catalog.qualityFor(selection)
        val resolved = currentSelection(catalog)
        if (chosenQuality == null || resolved == null) return
        val sink = RepositoryCaliumDownloadSink
        val existing = sink.existing()
        val seasonNumber = singleTarget.season.takeUnless { singleTarget.isMovie }
        val episodeNumber = singleTarget.episode.takeUnless { singleTarget.isMovie }
        val requestedKey = downloadLogicalContentKey(
            parentMetaId = downloadMeta.contentId,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            isCalium = true,
            qualityLabel = resolved.qualityLabel,
            audioLabel = resolved.audioLabel,
        )
        val summary = when {
            existing.contains(requestedKey) ->
                CaliumDownloadQueueSummary(requested = 1, skippedExisting = 1)
            else -> {
                val actualQualityLabel = chosenQuality.stream.name?.trim()?.takeIf { it.isNotBlank() }
                val actualAudioLabel = chosenQuality.stream.caliumAudioSourceLabel()
                val actualKey = downloadLogicalContentKey(
                    parentMetaId = downloadMeta.contentId,
                    seasonNumber = seasonNumber,
                    episodeNumber = episodeNumber,
                    isCalium = true,
                    qualityLabel = actualQualityLabel,
                    audioLabel = actualAudioLabel,
                )
                when {
                    downloadRenditionIdentitySuffix(actualQualityLabel, actualAudioLabel) == null ->
                        CaliumDownloadQueueSummary(requested = 1, failed = 1)
                    existing.contains(actualKey) ->
                        CaliumDownloadQueueSummary(requested = 1, skippedExisting = 1)
                    else -> when (sink.enqueue(downloadMeta, singleTarget, chosenQuality.stream)) {
                        DownloadEnqueueResult.Started ->
                            CaliumDownloadQueueSummary(requested = 1, queued = 1)
                        DownloadEnqueueResult.Replaced ->
                            CaliumDownloadQueueSummary(requested = 1, replaced = 1)
                        DownloadEnqueueResult.MissingUrl,
                        DownloadEnqueueResult.UnsupportedFormat,
                        -> CaliumDownloadQueueSummary(requested = 1, failed = 1)
                    }
                }
            }
        }

        if (summary.failed > 0) {
            queueFailure = true
            scope.launch {
                showMessage(getString(Res.string.calium_download_failed))
            }
            return
        }

        isQueueing = true
        scope.launch {
            showMessage(caliumDownloadQueueMessage(summary))
            onQueued(summary)
            onDismiss()
        }
    }

    fun enqueueBatch(targets: List<CaliumDownloadTarget>, catalog: CaliumDownloadCatalog) {
        if (isQueueing || targets.isEmpty()) return
        val resolved = currentSelection(catalog) ?: return
        isQueueing = true
        queueFailure = false
        cancelledAfter = null
        queueProgress = 0 to targets.size
        var lastSummary = CaliumDownloadQueueSummary(requested = targets.size)

        queueJob = scope.launch {
            try {
                val summary = queueCaliumDownloads(
                    source = CaliumContentProvider.source,
                    meta = downloadMeta,
                    targets = targets,
                    selection = resolved,
                    hlsSupported = DownloadsPlatformDownloader.supportsHlsDownloads,
                    sink = RepositoryCaliumDownloadSink,
                    onProgress = { progress ->
                        lastSummary = progress
                        queueProgress = progress.processed to targets.size
                    },
                )
                showMessage(caliumDownloadQueueMessage(summary))
                onQueued(summary)
                onDismiss()
            } catch (cancelled: CancellationException) {
                lastSummary = lastSummary.copy(cancelled = true)
                cancelledAfter = lastSummary.added
                throw cancelled
            } catch (_: Throwable) {
                queueFailure = true
                showMessage(getString(Res.string.calium_download_failed))
            } finally {
                isQueueing = false
                queueJob = null
                queueProgress = null
            }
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
                                enabled = !isQueueing,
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
                                enabled = !isQueueing,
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

                    cancelledAfter?.let { addedCount ->
                        Text(
                            text = stringResource(Res.string.calium_download_cancelled, addedCount),
                            style = MaterialTheme.typography.bodyMedium,
                            color = tokens.colors.textSecondary,
                        )
                    }

                    NuvioPrimaryButton(
                        text = resolved?.qualityLabel?.let { quality ->
                            stringResource(Res.string.calium_download_episode_button, quality)
                        } ?: stringResource(Res.string.calium_download_episode_button_plain),
                        enabled = resolved != null && !isQueueing,
                        onClick = { enqueueSingle(catalog) },
                    )

                    if (!isMovie && selectedTargets.isNotEmpty()) {
                        OutlinedButton(
                            onClick = { enqueueBatch(selectedTargets, catalog) },
                            enabled = resolved != null && !isQueueing,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                            shape = RoundedCornerShape(NuvioTokens.Space.s12),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = stringResource(
                                    Res.string.calium_download_selected_button,
                                    selectedTargets.size,
                                ),
                                modifier = Modifier.padding(start = NuvioTokens.Space.s8),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    if (!isMovie && seasonTargets.size > 1) {
                        OutlinedButton(
                            onClick = { enqueueBatch(seasonTargets, catalog) },
                            enabled = resolved != null && !isQueueing,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                            shape = RoundedCornerShape(NuvioTokens.Space.s12),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DownloadDone,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = stringResource(
                                    Res.string.calium_download_season_button,
                                    seasonTargets.size,
                                ),
                                modifier = Modifier.padding(start = NuvioTokens.Space.s8),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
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

private object RepositoryCaliumDownloadSink : CaliumDownloadQueueSink {
    override fun existing(): CaliumDownloadExisting {
        DownloadsRepository.ensureLoaded()
        val items = DownloadsRepository.uiState.value.items
        return CaliumDownloadExisting(
            logicalKeys = items.mapTo(mutableSetOf(), DownloadItem::logicalContentKey),
        )
    }

    override fun enqueue(
        meta: CaliumDownloadMeta,
        target: CaliumDownloadTarget,
        stream: com.nuvio.app.features.streams.StreamItem,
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
        )
}

private sealed interface CaliumDownloadOptionsState {
    data object Loading : CaliumDownloadOptionsState
    data object ProviderUnavailable : CaliumDownloadOptionsState
    data object NoSource : CaliumDownloadOptionsState
    data object Unsupported : CaliumDownloadOptionsState
    data object Failed : CaliumDownloadOptionsState
    data class Ready(val catalog: CaliumDownloadCatalog) : CaliumDownloadOptionsState
}
