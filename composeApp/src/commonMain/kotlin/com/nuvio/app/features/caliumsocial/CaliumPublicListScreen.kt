package com.nuvio.app.features.caliumsocial

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import com.nuvio.app.core.ui.NuvioPosterCard
import com.nuvio.app.core.ui.NuvioScreenHeader
import com.nuvio.app.core.ui.NuvioSurfaceCard
import com.nuvio.app.core.ui.nuvio
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.calium_public_list_empty
import nuvio.composeapp.generated.resources.calium_public_list_error
import nuvio.composeapp.generated.resources.calium_public_list_items
import nuvio.composeapp.generated.resources.calium_public_list_like
import nuvio.composeapp.generated.resources.calium_public_list_likes
import nuvio.composeapp.generated.resources.calium_public_list_loading
import nuvio.composeapp.generated.resources.calium_public_list_not_found
import nuvio.composeapp.generated.resources.calium_public_list_owner_unknown
import nuvio.composeapp.generated.resources.calium_public_list_private
import nuvio.composeapp.generated.resources.calium_public_list_private_badge
import nuvio.composeapp.generated.resources.calium_public_list_public_badge
import nuvio.composeapp.generated.resources.calium_public_list_retry
import nuvio.composeapp.generated.resources.calium_public_list_sign_in
import nuvio.composeapp.generated.resources.calium_public_list_title
import nuvio.composeapp.generated.resources.calium_public_list_unlike
import org.jetbrains.compose.resources.stringResource

/**
 * Read-only public list detail for a Calium profile list/like card.
 *
 * Exact shell contract (navigation is owned by the shell):
 * ```
 * CaliumPublicListScreen(
 *     repository = CaliumSocialSession.social,
 *     listId = route.listId,
 *     onBack = onBack,
 *     openAnime = { animeId -> navigate(CaliumDetailRoute(animeId)) },
 * )
 * ```
 *
 * Data comes from `GET /api/lists/{id}` through the shared [CaliumSocialRepository], so auth,
 * cookie and origin are the same Calium transport as rooms/social. The route is owner-gated by
 * the server: a private list for a non-owner arrives as `403` and is rendered as the localized
 * private state without item content. Likes use the real `POST|DELETE /api/lists/{id}/like`
 * endpoint and are hidden for the owner (the server accepts them, but liking one's own list is
 * not a meaningful action).
 *
 * Stale-fence: the repository keeps one request generation plus the current `listId`; a slow
 * response for list A cannot populate a route that already moved to list B. The repository
 * instance is per signed-in account (`CaliumSocialSessionHolder`), so an account switch replaces
 * the whole state rather than leaking another account's list.
 */
@Composable
internal fun CaliumPublicListScreen(
    repository: CaliumSocialRepository,
    listId: String,
    onBack: () -> Unit,
    openAnime: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by repository.publicListState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val tokens = MaterialTheme.nuvio
    val detail = state.detail
    val fallbackTitle = stringResource(Res.string.calium_public_list_title)

    LaunchedEffect(listId) {
        repository.loadPublicList(listId)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(tokens.colors.background),
    ) {
        NuvioScreenHeader(
            title = detail?.list?.name?.takeIf { it.isNotBlank() } ?: fallbackTitle,
            onBack = onBack,
        )
        when {
            detail == null && (state.loading || state.error == null) -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        NuvioLoadingIndicator()
                        Text(
                            text = stringResource(Res.string.calium_public_list_loading),
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.colors.textMuted,
                        )
                    }
                }
            }

            detail == null -> {
                PublicListError(
                    state = state,
                    onRetry = { scope.launch { repository.loadPublicList(listId) } },
                    modifier = Modifier.weight(1f),
                )
            }

            else -> {
                PublicListContent(
                    state = state,
                    detail = detail,
                    onToggleLike = { scope.launch { repository.togglePublicListLike() } },
                    openAnime = openAnime,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun PublicListContent(
    state: CaliumPublicListUiState,
    detail: CaliumSocialListDetail,
    onToggleLike: () -> Unit,
    openAnime: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = MaterialTheme.nuvio
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 100.dp),
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            PublicListHeader(
                state = state,
                detail = detail,
                onToggleLike = onToggleLike,
            )
        }
        if (state.error != null) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    text = publicListErrorMessage(state),
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.colors.danger,
                )
            }
        }
        if (detail.list.items.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                NuvioSurfaceCard {
                    Text(
                        text = stringResource(Res.string.calium_public_list_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.colors.textMuted,
                    )
                }
            }
        } else {
            items(items = detail.list.items) { entry ->
                NuvioPosterCard(
                    title = entry.name,
                    imageUrl = entry.poster,
                    onClick = entry.animeId.takeIf { it.isNotBlank() }?.let { animeId ->
                        { openAnime(animeId) }
                    },
                )
            }
        }
    }
}

@Composable
private fun PublicListHeader(
    state: CaliumPublicListUiState,
    detail: CaliumSocialListDetail,
    onToggleLike: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    val owner = detail.list.user
    val ownerName = detail.ownerName.ifBlank {
        stringResource(Res.string.calium_public_list_owner_unknown)
    }
    NuvioSurfaceCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ListOwnerAvatar(
                imageUrl = owner?.avatarUrl,
                name = ownerName,
                size = 44.dp,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = ownerName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = tokens.colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                detail.ownerUsername.takeIf { it.isNotBlank() }?.let { username ->
                    Text(
                        text = "@$username",
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.colors.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (detail.isOwner) {
                Text(
                    text = stringResource(Res.string.calium_public_list_likes, detail.likeCount),
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.colors.textMuted,
                )
            } else {
                PublicListLikeButton(
                    liked = detail.liked,
                    count = detail.likeCount,
                    enabled = !state.busy,
                    onClick = onToggleLike,
                )
            }
        }
        detail.list.description?.takeIf { it.isNotBlank() }?.let { description ->
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.colors.textSecondary,
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = if (detail.list.isPublic) Icons.Rounded.Public else Icons.Rounded.Lock,
                contentDescription = null,
                tint = tokens.colors.textMuted,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = stringResource(
                    if (detail.list.isPublic) {
                        Res.string.calium_public_list_public_badge
                    } else {
                        Res.string.calium_public_list_private_badge
                    },
                ),
                style = MaterialTheme.typography.labelSmall,
                color = tokens.colors.textMuted,
            )
            Text(
                text = stringResource(Res.string.calium_public_list_items, detail.itemCount),
                style = MaterialTheme.typography.labelSmall,
                color = tokens.colors.textMuted,
            )
        }
    }
}

@Composable
private fun PublicListLikeButton(
    liked: Boolean,
    count: Int,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        IconButton(enabled = enabled, onClick = onClick) {
            Icon(
                imageVector = if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                contentDescription = stringResource(
                    if (liked) Res.string.calium_public_list_unlike else Res.string.calium_public_list_like,
                ),
                tint = if (liked) tokens.colors.accent else tokens.colors.textMuted,
                modifier = Modifier.size(20.dp),
            )
        }
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.labelSmall,
            color = tokens.colors.textMuted,
        )
    }
}

@Composable
private fun PublicListError(
    state: CaliumPublicListUiState,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = MaterialTheme.nuvio
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(16.dp),
        contentAlignment = Alignment.Center,
    ) {
        NuvioSurfaceCard {
            Text(
                text = publicListErrorMessage(state),
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.colors.textSecondary,
            )
            TextButton(onClick = onRetry) {
                Text(
                    text = stringResource(Res.string.calium_public_list_retry),
                    style = MaterialTheme.typography.labelLarge,
                    color = tokens.colors.textSecondary,
                )
            }
        }
    }
}

@Composable
private fun publicListErrorMessage(state: CaliumPublicListUiState): String {
    val fallback = stringResource(Res.string.calium_public_list_error)
    return when (state.error) {
        CaliumRoomError.Forbidden -> stringResource(Res.string.calium_public_list_private)
        CaliumRoomError.NotFound -> stringResource(Res.string.calium_public_list_not_found)
        CaliumRoomError.Unauthorized -> stringResource(Res.string.calium_public_list_sign_in)
        CaliumRoomError.Network -> fallback
        else -> state.errorDetail?.takeIf { it.isNotBlank() } ?: fallback
    }
}

@Composable
private fun ListOwnerAvatar(
    imageUrl: String?,
    name: String,
    size: Dp,
) {
    val tokens = MaterialTheme.nuvio
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(tokens.colors.surfaceElevated),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = name.trim().take(1).uppercase().ifEmpty { "?" },
            style = MaterialTheme.typography.titleMedium,
            color = tokens.colors.textPrimary,
        )
        imageUrl?.takeIf { it.isNotBlank() }?.let { url ->
            AsyncImage(
                model = url,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
    }
}
