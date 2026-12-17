package com.nuvio.app.features.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

private val tvGutter = 36.dp
private val tvTile = RoundedCornerShape(10.dp)

/** The screen supplies its real profile-aware lists and navigation actions. No second feed. */
@Composable
internal fun CaliumTvHome(
    modifier: Modifier,
    listState: LazyListState,
    home: HomeUiState,
    shortcuts: List<HomeShortcut>,
    watching: List<ContinueWatchingItem>,
    upcoming: List<ContinueWatchingItem>,
    onResume: ((ContinueWatchingItem) -> Unit)?,
    onResumeLongClick: ((ContinueWatchingItem) -> Unit)?,
    onPoster: ((MetaPreview) -> Unit)?,
    onPosterLongClick: ((MetaPreview) -> Unit)?,
    onCatalog: ((HomeCatalogSection) -> Unit)?,
    onRetry: () -> Unit,
    heroEnabled: Boolean = true,
) {
    val featured = remember(home.heroItems, home.sections, heroEnabled) {
        tvFeaturedItems(heroEnabled, home.heroItems, home.sections.firstOrNull()?.items.orEmpty())
    }
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 6.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (featured.isNotEmpty()) {
            item(key = "tv-featured") {
                LazyRow(
                    modifier = Modifier.focusRestorer().focusGroup(),
                    contentPadding = PaddingValues(horizontal = tvGutter, vertical = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    items(featured) { preview ->
                        Box(
                            Modifier.width(386.dp).height(166.dp).clip(tvTile)
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .combinedClickable(
                                    onClick = { onPoster?.invoke(preview) },
                                    onLongClick = onPosterLongClick?.let { { it(preview) } },
                                ),
                        ) {
                            AsyncImage(
                                model = preview.banner?.takeIf { it.isNotBlank() } ?: preview.poster,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                            Column(
                                Modifier.fillMaxSize()
                                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .92f))))
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.Bottom,
                            ) {
                                Text(preview.name, color = Color.White, style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val info = listOfNotNull(preview.releaseInfo, preview.genres.take(2).joinToString(" · ")
                                    .takeIf { it.isNotBlank() }, preview.imdbRating?.let { "★ $it" })
                                if (info.isNotEmpty()) {
                                    Text(info.joinToString("   "), color = Color.White, style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }
        item(key = "tv-shortcuts") {
            LazyRow(
                modifier = Modifier.focusRestorer().focusGroup(),
                contentPadding = PaddingValues(horizontal = tvGutter, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(shortcuts, key = HomeShortcut::key) { shortcut ->
                    Row(
                        modifier = Modifier.clip(tvTile).background(MaterialTheme.colorScheme.surfaceVariant)
                            .clickable(onClick = shortcut.onClick).padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(shortcut.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(19.dp))
                        Text(shortcut.label, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
        if (watching.isNotEmpty()) {
            item(key = "tv-resume") {
                TvProgressRow(stringResource(Res.string.compose_settings_page_continue_watching), watching, onResume, onResumeLongClick)
            }
        }
        if (upcoming.isNotEmpty()) {
            item(key = "tv-upcoming") {
                TvProgressRow(stringResource(Res.string.upcoming_section_title), upcoming, onResume, onResumeLongClick)
            }
        }
        if (home.sections.isEmpty()) {
            item(key = "tv-empty") {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    if (home.isLoading) CircularProgressIndicator() else {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(stringResource(if (home.errorMessage != null) Res.string.home_load_failed_title
                                else Res.string.home_empty_no_rows_title))
                            TextButton(onClick = onRetry) { Text(stringResource(Res.string.action_retry)) }
                        }
                    }
                }
            }
        }
        items(home.sections, key = { "tv-catalog:${it.key}" }) { section ->
            Column {
                Row(Modifier.padding(horizontal = tvGutter), verticalAlignment = Alignment.CenterVertically) {
                    Text(section.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    if (onCatalog != null && section.canOpenCatalog(section.items.size)) {
                        TextButton(onClick = { onCatalog(section) }) { Text(stringResource(Res.string.home_view_all)) }
                    }
                }
                LazyRow(
                    modifier = Modifier.focusRestorer().focusGroup(),
                    contentPadding = PaddingValues(horizontal = tvGutter, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    items(section.items) { preview ->
                        Column(
                            Modifier.width(120.dp).combinedClickable(
                                onClick = { onPoster?.invoke(preview) },
                                onLongClick = onPosterLongClick?.let { { it(preview) } },
                            ),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            AsyncImage(
                                model = preview.poster ?: preview.banner,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxWidth().height(174.dp).clip(tvTile)
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                            )
                            Text(preview.name, style = MaterialTheme.typography.labelLarge,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TvProgressRow(
    title: String,
    entries: List<ContinueWatchingItem>,
    onClick: ((ContinueWatchingItem) -> Unit)?,
    onLongClick: ((ContinueWatchingItem) -> Unit)?,
) {
    Column {
        Text(title, modifier = Modifier.padding(horizontal = tvGutter), style = MaterialTheme.typography.titleMedium)
        LazyRow(
            modifier = Modifier.focusRestorer().focusGroup(),
            contentPadding = PaddingValues(horizontal = tvGutter, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(entries) { entry ->
                Column(
                    modifier = Modifier.width(203.dp).combinedClickable(
                        onClick = { onClick?.invoke(entry) },
                        onLongClick = onLongClick?.let { { it(entry) } },
                    ),
                ) {
                    AsyncImage(
                        model = entry.imageUrl ?: entry.background ?: entry.poster,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxWidth().height(100.dp).clip(tvTile)
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                    )
                    if (entry.progressFraction > 0f) {
                        LinearProgressIndicator(progress = { entry.progressFraction.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth())
                    }
                    Text(entry.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(entry.subtitle, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

internal fun tvFeaturedItems(
    enabled: Boolean,
    featured: List<MetaPreview>,
    firstShelf: List<MetaPreview>,
): List<MetaPreview> {
    if (!enabled) return emptyList()
    if (featured.isNotEmpty()) return featured
    return firstShelf.asSequence()
        .filter { !it.banner.isNullOrBlank() || !it.poster.isNullOrBlank() }
        .distinctBy { it.stableKey() }
        .take(5)
        .toList()
}
