package com.nuvio.app.features.details.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nuvio.app.core.i18n.localizedEpisodeTitle
import com.nuvio.app.core.i18n.localizedSeasonEpisodeCode
import com.nuvio.app.core.ui.NuvioBottomSheetDivider
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.dismissNuvioBottomSheet
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.core.ui.withDuplicateSafeLazyKeys
import com.nuvio.app.features.details.EpisodeSearchCache
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.details.inEpisodeOrder
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * Visible entry point for the season-independent episode search. The details
 * header keeps it next to the season selector so the action is discoverable
 * without opening a long-press overflow.
 */
@Composable
internal fun EpisodeSearchEntry(
    episodeCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    reversed: Boolean = false,
    onToggleReversed: (() -> Unit)? = null,
) {
    val tokens = MaterialTheme.nuvio
    val shape = tokens.shapes.compactCard
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(tokens.colors.surfaceCard)
            .border(tokens.borders.thin, tokens.colors.borderDefault, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = null,
            tint = tokens.colors.textMuted,
            modifier = Modifier.size(20.dp),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = stringResource(Res.string.calium_episode_search_action),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                color = tokens.colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stringResource(Res.string.calium_episode_search_subtitle, episodeCount),
                style = MaterialTheme.typography.bodySmall,
                color = tokens.colors.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (onToggleReversed != null) {
            EpisodeOrderToggle(
                reversed = reversed,
                onToggle = onToggleReversed,
            )
        }
    }
}

@Composable
internal fun EpisodeOrderToggle(
    reversed: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = MaterialTheme.nuvio
    val label = stringResource(
        if (reversed) {
            Res.string.calium_episode_controls_sort_oldest
        } else {
            Res.string.calium_episode_controls_sort_newest
        },
    )
    Box(
        modifier = modifier
            .size(32.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, onClick = onToggle)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = if (reversed) Icons.Rounded.ArrowUpward else Icons.Rounded.ArrowDownward,
            contentDescription = null,
            tint = tokens.colors.textSecondary,
            modifier = Modifier.size(18.dp),
        )
    }
}

/**
 * Full-height search sheet. Results always span every loaded season; each row
 * labels its season and episode code so a long-running catalog stays readable.
 * The sheet owns only query state and a tiny memo; playback, download and the
 * watched action sheet remain details-owned callbacks.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EpisodeSearchSheet(
    meta: MetaDetails,
    onDismiss: () -> Unit,
    onPlay: (MetaVideo) -> Unit,
    onDownload: ((MetaVideo) -> Unit)? = null,
    onEpisodeLongPress: ((MetaVideo) -> Unit)? = null,
    reversed: Boolean = false,
    onToggleReversed: (() -> Unit)? = null,
) {
    if (meta.videos.size <= 1) return

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val cache = remember(meta.id) { EpisodeSearchCache() }
    var query by rememberSaveable(meta.id) { mutableStateOf("") }
    val results = remember(cache, meta.videos, query) {
        cache.search(meta.videos, query)
    }
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current

    val closeThen: (() -> Unit) -> Unit = { after ->
        scope.launch {
            dismissNuvioBottomSheet(sheetState = sheetState, onDismiss = onDismiss)
            after()
        }
    }

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    NuvioModalBottomSheet(
        onDismissRequest = { closeThen {} },
        sheetState = sheetState,
        fullHeight = true,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.92f)
                .imePadding()
                .padding(bottom = nuvioSafeBottomPadding(12.dp)),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = stringResource(Res.string.calium_episode_search_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.nuvio.colors.textPrimary,
                    )
                    Text(
                        text = stringResource(
                            Res.string.calium_episode_search_subtitle,
                            meta.videos.size,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.nuvio.colors.textMuted,
                    )
                }
                if (onToggleReversed != null) {
                    EpisodeOrderToggle(
                        reversed = reversed,
                        onToggle = onToggleReversed,
                    )
                }
                IconButton(onClick = { closeThen {} }) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(Res.string.calium_episode_search_close),
                        tint = MaterialTheme.nuvio.colors.textSecondary,
                    )
                }
            }

            NuvioBottomSheetDivider()

            val tokens = MaterialTheme.nuvio
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .focusRequester(focusRequester),
                singleLine = true,
                shape = tokens.shapes.compactCard,
                placeholder = {
                    Text(
                        text = stringResource(Res.string.calium_episode_search_placeholder),
                        color = tokens.colors.textMuted,
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = tokens.colors.textMuted,
                    )
                },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(Res.string.calium_episode_search_clear),
                                tint = tokens.colors.textSecondary,
                            )
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = tokens.colors.borderFocus,
                    unfocusedBorderColor = tokens.colors.borderDefault,
                    focusedContainerColor = tokens.colors.surfaceCard,
                    unfocusedContainerColor = tokens.colors.surfaceCard,
                    cursorColor = tokens.colors.accent,
                ),
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                EpisodeSearchState(
                    query = query,
                    results = results,
                    meta = meta,
                    reversed = reversed,
                    onPlay = { video -> closeThen { onPlay(video) } },
                    onDownload = onDownload?.let { download ->
                        { video: MetaVideo -> closeThen { download(video) } }
                    },
                    onLongPress = onEpisodeLongPress?.let { longPress ->
                        { video: MetaVideo -> closeThen { longPress(video) } }
                    },
                )
            }
        }
    }
}

private enum class EpisodeSearchStateKind {
    Prompt,
    Empty,
    Results,
}

@Composable
private fun EpisodeSearchState(
    query: String,
    results: List<MetaVideo>,
    meta: MetaDetails,
    reversed: Boolean,
    onPlay: (MetaVideo) -> Unit,
    onDownload: ((MetaVideo) -> Unit)?,
    onLongPress: ((MetaVideo) -> Unit)?,
) {
    val kind = when {
        query.isBlank() -> EpisodeSearchStateKind.Prompt
        results.isEmpty() -> EpisodeSearchStateKind.Empty
        else -> EpisodeSearchStateKind.Results
    }
    AnimatedContent(
        targetState = kind,
        transitionSpec = {
            fadeIn(tween(160)) togetherWith fadeOut(tween(100))
        },
        label = "episode_search_state",
        modifier = Modifier.fillMaxSize(),
    ) { state ->
        when (state) {
            EpisodeSearchStateKind.Prompt -> EpisodeSearchMessage(
                title = stringResource(Res.string.calium_episode_search_hint),
                detail = null,
            )
            EpisodeSearchStateKind.Empty -> EpisodeSearchMessage(
                title = stringResource(Res.string.calium_episode_search_empty, query.trim()),
                detail = stringResource(Res.string.calium_episode_search_hint),
            )
            EpisodeSearchStateKind.Results -> EpisodeSearchResults(
                meta = meta,
                results = results,
                reversed = reversed,
                onPlay = onPlay,
                onDownload = onDownload,
                onLongPress = onLongPress,
            )
        }
    }
}

@Composable
private fun EpisodeSearchMessage(
    title: String,
    detail: String?,
) {
    val tokens = MaterialTheme.nuvio
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = null,
            tint = tokens.colors.textMuted,
            modifier = Modifier.size(30.dp),
        )
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = tokens.colors.textSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 12.dp),
        )
        if (detail != null) {
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = tokens.colors.textMuted,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

@Composable
private fun EpisodeSearchResults(
    meta: MetaDetails,
    results: List<MetaVideo>,
    reversed: Boolean,
    onPlay: (MetaVideo) -> Unit,
    onDownload: ((MetaVideo) -> Unit)?,
    onLongPress: ((MetaVideo) -> Unit)?,
) {
    val tokens = MaterialTheme.nuvio
    val downloadCallback = onDownload
    val longPressCallback = onLongPress
    val orderedResults = remember(results, reversed) { results.inEpisodeOrder(reversed) }
    val keyedResults = remember(orderedResults) {
        orderedResults.withDuplicateSafeLazyKeys { video ->
            "${video.season}:${video.episode}:${video.id}"
        }
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 4.dp,
            bottom = 12.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "episode-search-count") {
            Text(
                text = stringResource(Res.string.calium_episode_search_results, results.size),
                style = MaterialTheme.typography.labelMedium,
                color = tokens.colors.textMuted,
                modifier = Modifier.padding(bottom = 2.dp),
            )
        }
        items(
            items = keyedResults,
            key = { entry -> "episode-search-${entry.lazyKey}" },
        ) { entry ->
            val video = entry.value
            val download = downloadCallback?.takeIf {
                video.isCaliumDownloadEligible(meta.id)
            }
            EpisodeSearchResultRow(
                meta = meta,
                video = video,
                onPlay = { onPlay(video) },
                onDownload = download?.let { callback -> { callback(video) } },
                onLongPress = longPressCallback?.let { callback -> { callback(video) } },
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EpisodeSearchResultRow(
    meta: MetaDetails,
    video: MetaVideo,
    onPlay: () -> Unit,
    onDownload: (() -> Unit)?,
    onLongPress: (() -> Unit)?,
) {
    val tokens = MaterialTheme.nuvio
    val imageUrl = video.thumbnail ?: meta.background ?: meta.poster
    val title = localizedEpisodeTitle(video.title, video.episode) ?: video.title
    val code = if (video.season != null && video.season <= 0) {
        val episodeCode = video.episode?.let { "E$it" }
        listOfNotNull(stringResource(Res.string.episodes_specials), episodeCode).joinToString(" • ")
    } else {
        localizedSeasonEpisodeCode(video.season, video.episode)
    }
    val downloadDescription = video.downloadActionLabel()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(tokens.shapes.compactCard)
            .background(tokens.colors.surfaceCard)
            .combinedClickable(
                onClick = onPlay,
                onLongClick = onLongPress,
            )
            .padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(88.dp)
                .height(50.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(tokens.colors.surfaceElevated),
            contentAlignment = Alignment.Center,
        ) {
            if (imageUrl != null) {
                AsyncImage(
                    model = imageUrl,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.18f)),
            )
            Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.92f),
                modifier = Modifier.size(22.dp),
            )
            EpisodeAvailabilityBadge(
                video = video,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(4.dp),
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            if (code != null) {
                Text(
                    text = code,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = tokens.colors.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = tokens.colors.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!video.overview.isNullOrBlank()) {
                Text(
                    text = video.overview,
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.colors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (onDownload != null) {
            EpisodeDownloadIconButtonOnSurface(
                contentDescription = downloadDescription,
                onClick = onDownload,
            )
        }
    }
}
