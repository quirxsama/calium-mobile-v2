package com.nuvio.app.features.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nuvio.app.core.i18n.localizedEpisodeTitle
import com.nuvio.app.core.i18n.localizedSeasonEpisodeCode
import com.nuvio.app.core.ui.DisintegrationRequest
import com.nuvio.app.core.ui.DisintegratingContainer
import com.nuvio.app.core.ui.NuvioProgressBar
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.ScopedDisintegrationTracker
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * One history row: the newest playback state for a title.
 *
 * History is per title rather than per episode, matching the Calium client: resuming opens the
 * episode that was actually watched last, and removing a row clears every episode of that title.
 */
internal data class CaliumHistoryItem(
    val parentMetaId: String,
    val parentMetaType: String,
    val title: String,
    val poster: String?,
    val episodeThumbnail: String?,
    val seasonNumber: Int?,
    val episodeNumber: Int?,
    val episodeTitle: String?,
    val progressFraction: Float,
    val isResumable: Boolean,
    val lastUpdatedEpochMs: Long,
    val entry: WatchProgressEntry,
)

/**
 * Builds the History tab from the watch-progress repository snapshot.
 *
 * The list is account-agnostic: a guest sees the local entries, a signed-in Calium account sees
 * the pulled mirror because the repository already owns that switch. Rows are deduplicated by
 * [WatchProgressEntry.parentMetaId] and ordered by the newest playback.
 */
internal fun buildCaliumHistory(entries: List<WatchProgressEntry>): List<CaliumHistoryItem> =
    entries
        .filter { entry -> entry.parentMetaId.isNotBlank() && entry.title.isNotBlank() }
        .groupBy(WatchProgressEntry::parentMetaId)
        .values
        .mapNotNull { candidates ->
            val newest = candidates.maxWithOrNull(
                compareBy<WatchProgressEntry> { entry -> entry.lastUpdatedEpochMs }
                    .thenBy { entry -> entry.lastPositionMs },
            ) ?: return@mapNotNull null
            CaliumHistoryItem(
                parentMetaId = newest.parentMetaId,
                parentMetaType = newest.parentMetaType,
                title = newest.title,
                poster = newest.poster,
                episodeThumbnail = newest.episodeThumbnail,
                seasonNumber = newest.seasonNumber,
                episodeNumber = newest.episodeNumber,
                episodeTitle = newest.episodeTitle,
                progressFraction = newest.progressFraction,
                isResumable = newest.isResumable,
                lastUpdatedEpochMs = newest.lastUpdatedEpochMs,
                entry = newest,
            )
        }
        .sortedByDescending(CaliumHistoryItem::lastUpdatedEpochMs)

/**
 * Clear targets every stored episode, not only the newest row of each title. Grouping above
 * deduplicates the visible list, so the clear action must read the repository snapshot.
 */
internal fun caliumHistoryClearVideoIds(entries: List<WatchProgressEntry>): List<String> =
    entries
        .map(WatchProgressEntry::videoId)
        .filter(String::isNotBlank)
        .distinct()

internal fun LazyListScope.caliumHistoryItems(
    historyItems: List<CaliumHistoryItem>,
    tracker: ScopedDisintegrationTracker<String, String, CaliumHistoryItem>,
    request: DisintegrationRequest<String>?,
    onResume: (CaliumHistoryItem) -> Unit,
    onRemove: (CaliumHistoryItem) -> Unit,
    modifier: Modifier = Modifier,
    onDisintegrated: (String) -> Unit = tracker::onDisintegrated,
) {
    val trackedItems = tracker.sync("calium-history", historyItems, request)
    items(
        items = trackedItems,
        key = { tracked -> "calium-history:${tracked.key}" },
    ) { tracked ->
        DisintegratingContainer(
            disintegrating = tracked.exiting,
            onDisintegrated = { onDisintegrated(tracked.key) },
            modifier = libraryContentTransitionModifier(),
        ) {
            CaliumHistoryRow(
                item = tracked.item,
                onResume = { onResume(tracked.item) },
                onRemove = { onRemove(tracked.item) },
                modifier = modifier,
            )
        }
    }
}

@Composable
internal fun CaliumHistoryRow(
    item: CaliumHistoryItem,
    onResume: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = MaterialTheme.nuvio
    val artwork = item.episodeThumbnail?.takeIf(String::isNotBlank)
        ?: item.poster?.takeIf(String::isNotBlank)
    val episodeCode = localizedSeasonEpisodeCode(item.seasonNumber, item.episodeNumber)
    val episodeTitle = localizedEpisodeTitle(item.episodeTitle, item.episodeNumber)
    val subtitle = listOfNotNull(episodeCode, episodeTitle)
        .joinToString(separator = " · ")
        .ifBlank { stringResource(Res.string.media_movie) }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(tokens.shapes.card)
            .clickable(onClick = onResume),
        color = tokens.colors.surface,
        shape = tokens.shapes.card,
    ) {
        Row(
            modifier = Modifier.padding(NuvioTokens.Space.s12),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(112.dp)
                    .height(64.dp)
                    .clip(tokens.shapes.compactCard)
                    .background(tokens.colors.surfaceElevated),
                contentAlignment = Alignment.Center,
            ) {
                if (artwork != null) {
                    AsyncImage(
                        model = artwork,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Spacer(modifier = Modifier.width(NuvioTokens.Space.s12))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s6),
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = tokens.colors.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                NuvioProgressBar(progress = item.progressFraction)
                Text(
                    text = stringResource(
                        if (item.isResumable) {
                            Res.string.calium_history_resume
                        } else {
                            Res.string.calium_history_completed
                        },
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (item.isResumable) tokens.colors.accent else tokens.colors.textMuted,
                    fontWeight = FontWeight.Medium,
                )
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s2),
            ) {
                IconButton(onClick = onResume) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(
                            if (item.isResumable) {
                                Res.string.calium_history_resume
                            } else {
                                Res.string.calium_history_replay
                            },
                        ),
                        tint = tokens.colors.accent,
                    )
                }
                IconButton(
                    onClick = onRemove,
                    modifier = Modifier.size(NuvioTokens.Space.s40),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(Res.string.calium_history_remove),
                        tint = tokens.colors.textMuted,
                        modifier = Modifier.size(NuvioTokens.Space.s20),
                    )
                }
            }
        }
    }
}
