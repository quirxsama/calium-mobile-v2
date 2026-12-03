package com.nuvio.app.features.caliumsocial

import com.nuvio.app.features.caliumclips.CaliumProfileClips
import com.nuvio.app.features.caliumclips.CaliumClip
import nuvio.composeapp.generated.resources.calium_clips
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.People
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtonStyle
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import com.nuvio.app.core.ui.NuvioScreen
import com.nuvio.app.core.ui.NuvioScreenHeader
import com.nuvio.app.core.ui.NuvioSurfaceCard
import com.nuvio.app.core.ui.nuvio
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.calium_profile_about_account
import nuvio.composeapp.generated.resources.calium_profile_about_joined
import nuvio.composeapp.generated.resources.calium_profile_about_privacy
import nuvio.composeapp.generated.resources.calium_profile_about_private
import nuvio.composeapp.generated.resources.calium_profile_about_public
import nuvio.composeapp.generated.resources.calium_profile_about_username
import nuvio.composeapp.generated.resources.calium_profile_about_visibility
import nuvio.composeapp.generated.resources.calium_profile_cancel_request
import nuvio.composeapp.generated.resources.calium_profile_comments_empty
import nuvio.composeapp.generated.resources.calium_profile_comments_error
import nuvio.composeapp.generated.resources.calium_profile_comments_hidden
import nuvio.composeapp.generated.resources.calium_profile_comments_load_more
import nuvio.composeapp.generated.resources.calium_profile_comment_episode
import nuvio.composeapp.generated.resources.calium_profile_comment_open_anime
import nuvio.composeapp.generated.resources.calium_profile_comment_series
import nuvio.composeapp.generated.resources.calium_profile_episode_format
import nuvio.composeapp.generated.resources.calium_profile_error
import nuvio.composeapp.generated.resources.calium_profile_follow
import nuvio.composeapp.generated.resources.calium_profile_history_empty
import nuvio.composeapp.generated.resources.calium_profile_history_private
import nuvio.composeapp.generated.resources.calium_profile_joined_unknown
import nuvio.composeapp.generated.resources.calium_profile_like
import nuvio.composeapp.generated.resources.calium_profile_likes
import nuvio.composeapp.generated.resources.calium_profile_list_meta
import nuvio.composeapp.generated.resources.calium_profile_lists_empty
import nuvio.composeapp.generated.resources.calium_profile_lists_private
import nuvio.composeapp.generated.resources.calium_profile_loading
import nuvio.composeapp.generated.resources.calium_profile_private
import nuvio.composeapp.generated.resources.calium_profile_private_description
import nuvio.composeapp.generated.resources.calium_profile_retry
import nuvio.composeapp.generated.resources.calium_profile_stat_favorites
import nuvio.composeapp.generated.resources.calium_profile_stat_followers
import nuvio.composeapp.generated.resources.calium_profile_stat_following
import nuvio.composeapp.generated.resources.calium_profile_stat_friends
import nuvio.composeapp.generated.resources.calium_profile_stat_lists
import nuvio.composeapp.generated.resources.calium_profile_tab_about
import nuvio.composeapp.generated.resources.calium_profile_tab_comments
import nuvio.composeapp.generated.resources.calium_profile_tab_history
import nuvio.composeapp.generated.resources.calium_profile_tab_lists
import nuvio.composeapp.generated.resources.calium_profile_title
import nuvio.composeapp.generated.resources.calium_profile_unfollow
import nuvio.composeapp.generated.resources.calium_profile_unlike
import nuvio.composeapp.generated.resources.calium_profile_visibility_comments
import nuvio.composeapp.generated.resources.calium_profile_visibility_history
import nuvio.composeapp.generated.resources.calium_profile_visibility_lists
import nuvio.composeapp.generated.resources.calium_profile_visibility_off
import nuvio.composeapp.generated.resources.calium_profile_visibility_on
import nuvio.composeapp.generated.resources.calium_profile_visibility_profile
import org.jetbrains.compose.resources.stringResource

private val profileContentMaxWidth = 640.dp

/**
 * Public Calium profile surface.
 *
 * Exact shell contract (navigation is wired by the shell owner):
 * ```
 * CaliumPublicProfileScreen(
 *     repository = CaliumSocialSession.social,
 *     username = route.username,
 *     onBack = onBack,
 *     openProfile = { username -> navigate(CaliumPublicProfileRoute(username)) },
 *     openList = { listId -> navigate(CaliumListRoute(listId)) },
 *     openAnime = { animeId -> navigate(CaliumDetailRoute(animeId)) },
 * )
 * ```
 * `repository` is the shared [CaliumSocialRepository]; the profile state lives in
 * [CaliumSocialRepository.profileState] so the shell does not need a second repository or
 * transport. `openProfile` is used by the comment author rows and is safe to ignore when the
 * destination would be the same profile.
 *
 * Mirrors the original Calium mobile profile: follow/unfollow, five stats, recent history,
 * lists with like counts and likes, about/privacy, and paginated comments. Restricted and
 * hidden sections render explicit copy instead of empty dead tabs.
 */
@Composable
internal fun CaliumPublicProfileScreen(
    repository: CaliumSocialRepository,
    username: String,
    onBack: () -> Unit,
    openProfile: (String) -> Unit,
    openList: (String) -> Unit,
    openAnime: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by repository.profileState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var selectedTab by rememberSaveable(username) { mutableStateOf(0) }

    LaunchedEffect(username) {
        repository.loadProfile(username)
    }

    val tokens = MaterialTheme.nuvio
    val profile = state.profile
    val title = profile?.displayName?.takeIf { it.isNotBlank() }
        ?: username.takeIf { it.isNotBlank() }
        ?: stringResource(Res.string.calium_profile_title)

    NuvioScreen(modifier = modifier) {
        stickyHeader {
            NuvioScreenHeader(title = title, onBack = onBack)
        }

        when {
            profile == null && (state.loading || state.error == null) -> item {
                ProfileStatusRow(
                    text = stringResource(Res.string.calium_profile_loading),
                    loading = true,
                )
            }

            profile == null -> item {
                ProfileErrorCard(
                    message = state.errorDetail,
                    onRetry = { scope.launch { repository.loadProfile(username) } },
                )
            }

            else -> {
                item {
                    ProfileHeader(
                        profile = profile,
                        busy = state.busy,
                        onFollow = { scope.launch { repository.toggleProfileFollow() } },
                    )
                }
                if (state.error != null) {
                    item {
                        ProfileInlineError(
                            message = state.errorDetail
                                ?: stringResource(Res.string.calium_profile_error),
                        )
                    }
                }
                if (profile.restricted) {
                    item { PrivacyNotice() }
                }
                item {
                    ProfileTabRow(
                        selectedTab = selectedTab,
                        onSelect = { selectedTab = it },
                    )
                }
                item {
                    ProfileTabContent(
                        state = state,
                        selectedTab = selectedTab,
                        onToggleListLike = { listId ->
                            scope.launch { repository.toggleProfileListLike(listId) }
                        },
                        onLoadMoreComments = {
                            scope.launch { repository.loadMoreProfileComments() }
                        },
                        onRetryComments = { scope.launch { repository.loadProfile(username) } },
                        onClipChanged = repository::onProfileClipChanged,
                        openProfile = openProfile,
                        openList = openList,
                        openAnime = openAnime,
                    )
                }
                if (state.loading) {
                    item {
                        ProfileStatusRow(
                            text = stringResource(Res.string.calium_profile_loading),
                            loading = true,
                        )
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(tokens.spacing.screenBottom)) }
    }
}

@Composable
private fun ProfileHeader(
    profile: CaliumProfile,
    busy: Boolean,
    onFollow: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = profileContentMaxWidth),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ProfileAvatar(
            imageUrl = profile.avatarUrl,
            name = profile.displayName,
            size = 86.dp,
        )
        Text(
            text = profile.displayName,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
            color = tokens.colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = "@${profile.username}",
            style = MaterialTheme.typography.bodyMedium,
            color = tokens.colors.accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        profile.bio?.takeIf { it.isNotBlank() }?.let { bio ->
            Text(
                text = bio,
                style = MaterialTheme.typography.bodySmall,
                color = tokens.colors.textSecondary,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (profile.canFollow) {
            DialogButton(
                text = when (profile.followStatus) {
                    CaliumFollowState.Following -> stringResource(Res.string.calium_profile_unfollow)
                    CaliumFollowState.Requested -> stringResource(Res.string.calium_profile_cancel_request)
                    else -> stringResource(Res.string.calium_profile_follow)
                },
                style = if (profile.followStatus == CaliumFollowState.Following) {
                    DialogButtonStyle.Secondary
                } else {
                    DialogButtonStyle.Primary
                },
                enabled = !busy,
                loading = busy,
                onClick = onFollow,
                modifier = Modifier.widthIn(min = 160.dp),
            )
        }
        StatsRow(profile)
    }
}

@Composable
private fun StatsRow(profile: CaliumProfile) {
    NuvioSurfaceCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            StatCell(
                icon = Icons.Rounded.Favorite,
                value = profile.favoritesCount,
                label = stringResource(Res.string.calium_profile_stat_favorites),
                modifier = Modifier.weight(1f),
            )
            StatCell(
                icon = Icons.Rounded.PlaylistPlay,
                value = profile.listsCount,
                label = stringResource(Res.string.calium_profile_stat_lists),
                modifier = Modifier.weight(1f),
            )
            StatCell(
                icon = Icons.Rounded.People,
                value = profile.followersCount,
                label = stringResource(Res.string.calium_profile_stat_followers),
                modifier = Modifier.weight(1f),
            )
            StatCell(
                icon = Icons.Rounded.PersonAdd,
                value = profile.followingCount,
                label = stringResource(Res.string.calium_profile_stat_following),
                modifier = Modifier.weight(1f),
            )
            StatCell(
                icon = Icons.Rounded.Groups,
                value = profile.friendsCount,
                label = stringResource(Res.string.calium_profile_stat_friends),
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun StatCell(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    value: Int,
    label: String,
    modifier: Modifier = Modifier,
) {
    val tokens = MaterialTheme.nuvio
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tokens.colors.textMuted,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = value.toString(),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = tokens.colors.textPrimary,
            maxLines = 1,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = tokens.colors.textMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PrivacyNotice() {
    val tokens = MaterialTheme.nuvio
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = profileContentMaxWidth)
            .clip(RoundedCornerShape(14.dp))
            .background(tokens.colors.surfaceCard)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.Lock,
            contentDescription = null,
            tint = tokens.colors.textMuted,
            modifier = Modifier.size(20.dp),
        )
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = stringResource(Res.string.calium_profile_private),
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.colors.textPrimary,
            )
            Text(
                text = stringResource(Res.string.calium_profile_private_description),
                style = MaterialTheme.typography.bodySmall,
                color = tokens.colors.textSecondary,
            )
        }
    }
}

@Composable
private fun ProfileInlineError(message: String) {
    val tokens = MaterialTheme.nuvio
    Text(
        text = message,
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = profileContentMaxWidth),
        style = MaterialTheme.typography.bodySmall,
        color = tokens.colors.danger,
    )
}

@Composable
private fun ProfileTabRow(selectedTab: Int, onSelect: (Int) -> Unit) {
    val tokens = MaterialTheme.nuvio
    val labels = listOf(
        stringResource(Res.string.calium_profile_tab_history),
        stringResource(Res.string.calium_profile_tab_lists),
        stringResource(Res.string.calium_profile_tab_about),
        stringResource(Res.string.calium_profile_tab_comments),
        stringResource(Res.string.calium_clips),
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = profileContentMaxWidth),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        labels.forEachIndexed { index, label ->
            val selected = index == selectedTab
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { onSelect(index) }
                    .padding(vertical = 9.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (selected) tokens.colors.accent else tokens.colors.textSecondary,
                    fontWeight = if (selected) FontWeight.SemiBold else null,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                        .background(
                            if (selected) tokens.colors.accent else tokens.colors.background,
                            CircleShape,
                        ),
                )
            }
        }
    }
}

@Composable
private fun ProfileTabContent(
    state: CaliumProfileUiState,
    selectedTab: Int,
    onToggleListLike: (String) -> Unit,
    onLoadMoreComments: () -> Unit,
    onRetryComments: () -> Unit,
    onClipChanged: (CaliumClip, Boolean) -> Unit,
    openProfile: (String) -> Unit,
    openList: (String) -> Unit,
    openAnime: (String) -> Unit,
) {
    val profile = state.profile ?: return
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = profileContentMaxWidth),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        when (selectedTab) {
            0 -> HistoryTab(profile = profile, openAnime = openAnime)
            1 -> ListsTab(
                profile = profile,
                likeBusyListId = state.likeBusyListId,
                onToggleListLike = onToggleListLike,
                openList = openList,
            )
            2 -> AboutTab(profile)
            4 -> CaliumProfileClips(profile.clips, profile.isOwner, onClipChanged)
            else -> CommentsTab(
                state = state,
                onLoadMoreComments = onLoadMoreComments,
                onRetryComments = onRetryComments,
                openProfile = openProfile,
                openAnime = openAnime,
            )
        }
    }
}

@Composable
private fun HistoryTab(profile: CaliumProfile, openAnime: (String) -> Unit) {
    val tokens = MaterialTheme.nuvio
    if (!profile.historyVisible) {
        EmptySection(
            text = stringResource(Res.string.calium_profile_history_private),
            icon = Icons.Rounded.History,
        )
        return
    }
    if (profile.recentHistory.isEmpty()) {
        EmptySection(
            text = stringResource(Res.string.calium_profile_history_empty),
            icon = Icons.Rounded.History,
        )
        return
    }
    profile.recentHistory.forEach { item ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(tokens.colors.surfaceCard)
                .clickable(enabled = item.animeId.isNotBlank()) { openAnime(item.animeId) }
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(width = 54.dp, height = 74.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(tokens.colors.surfaceElevated),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlaylistPlay,
                    contentDescription = null,
                    tint = tokens.colors.textMuted,
                    modifier = Modifier.size(20.dp),
                )
                item.poster?.takeIf { it.isNotBlank() }?.let { poster ->
                    AsyncImage(
                        model = poster,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = item.animeName.ifBlank { item.episodeName },
                    style = MaterialTheme.typography.titleSmall,
                    color = tokens.colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = episodeLabel(item),
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.colors.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                LinearProgressIndicator(
                    progress = { item.progressFraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(CircleShape),
                    color = tokens.colors.accent,
                    trackColor = tokens.colors.surfaceElevated,
                )
            }
        }
    }
}

@Composable
private fun ListsTab(
    profile: CaliumProfile,
    likeBusyListId: String?,
    onToggleListLike: (String) -> Unit,
    openList: (String) -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    if (profile.restricted || (!profile.user.listsPublic && !profile.isOwner)) {
        EmptySection(
            text = stringResource(Res.string.calium_profile_lists_private),
            icon = Icons.Rounded.PlaylistPlay,
        )
        return
    }
    if (profile.lists.isEmpty()) {
        EmptySection(
            text = stringResource(Res.string.calium_profile_lists_empty),
            icon = Icons.Rounded.PlaylistPlay,
        )
        return
    }
    profile.lists.forEach { list ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(tokens.colors.surfaceCard)
                .clickable(enabled = list.id.isNotBlank()) { openList(list.id) }
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.PlaylistPlay,
                contentDescription = null,
                tint = tokens.colors.accent,
                modifier = Modifier.size(22.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = list.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = tokens.colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                list.description?.takeIf { it.isNotBlank() }?.let { description ->
                    Text(
                        text = description,
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = stringResource(
                        Res.string.calium_profile_list_meta,
                        list.itemCount,
                        list.likeCount,
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.colors.textMuted,
                )
            }
            if (profile.isOwner) {
                ListLikeCount(count = list.likeCount)
            } else {
                ListLikeButton(
                    liked = list.liked == true,
                    count = list.likeCount,
                    enabled = likeBusyListId == null,
                    onClick = { onToggleListLike(list.id) },
                )
            }
        }
    }
}

@Composable
private fun ListLikeCount(count: Int) {
    val tokens = MaterialTheme.nuvio
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(
            imageVector = Icons.Rounded.FavoriteBorder,
            contentDescription = null,
            tint = tokens.colors.textMuted,
            modifier = Modifier.size(20.dp),
        )
        Text(
            text = stringResource(Res.string.calium_profile_likes, count),
            style = MaterialTheme.typography.labelSmall,
            color = tokens.colors.textMuted,
        )
    }
}

@Composable
private fun ListLikeButton(
    liked: Boolean,
    count: Int,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        IconButton(enabled = enabled, onClick = onClick) {
            Icon(
                imageVector = if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                contentDescription = stringResource(
                    if (liked) Res.string.calium_profile_unlike else Res.string.calium_profile_like,
                ),
                tint = if (liked) tokens.colors.accent else tokens.colors.textMuted,
                modifier = Modifier.size(20.dp),
            )
        }
        Text(
            text = stringResource(Res.string.calium_profile_likes, count),
            style = MaterialTheme.typography.labelSmall,
            color = tokens.colors.textMuted,
        )
    }
}

@Composable
private fun AboutTab(profile: CaliumProfile) {
    val tokens = MaterialTheme.nuvio
    NuvioSurfaceCard {
        Text(
            text = stringResource(Res.string.calium_profile_about_account),
            style = MaterialTheme.typography.titleSmall,
            color = tokens.colors.textPrimary,
        )
        Spacer(Modifier.height(8.dp))
        InfoRow(
            icon = Icons.Rounded.People,
            label = stringResource(Res.string.calium_profile_about_username),
            value = "@${profile.username}",
        )
        HorizontalDivider(
            modifier = Modifier.padding(vertical = 8.dp),
            color = tokens.colors.borderSubtle,
        )
        InfoRow(
            icon = Icons.Rounded.CalendarMonth,
            label = stringResource(Res.string.calium_profile_about_joined),
            value = formatDate(profile.createdAt)
                ?: stringResource(Res.string.calium_profile_joined_unknown),
        )
        HorizontalDivider(
            modifier = Modifier.padding(vertical = 8.dp),
            color = tokens.colors.borderSubtle,
        )
        InfoRow(
            icon = if (profile.isPrivate) Icons.Rounded.Lock else Icons.Rounded.Public,
            label = stringResource(Res.string.calium_profile_about_privacy),
            value = stringResource(
                if (profile.isPrivate) {
                    Res.string.calium_profile_about_private
                } else {
                    Res.string.calium_profile_about_public
                },
            ),
        )
    }
    NuvioSurfaceCard {
        Text(
            text = stringResource(Res.string.calium_profile_about_visibility),
            style = MaterialTheme.typography.titleSmall,
            color = tokens.colors.textPrimary,
        )
        Spacer(Modifier.height(4.dp))
        VisibilityRow(
            label = stringResource(Res.string.calium_profile_visibility_profile),
            visible = profile.user.profilePublic,
        )
        VisibilityRow(
            label = stringResource(Res.string.calium_profile_visibility_lists),
            visible = profile.user.listsPublic,
        )
        VisibilityRow(
            label = stringResource(Res.string.calium_profile_visibility_history),
            visible = profile.user.historyPublic,
        )
        VisibilityRow(
            label = stringResource(Res.string.calium_profile_visibility_comments),
            visible = profile.user.commentsPublic,
        )
    }
}

@Composable
private fun InfoRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String,
) {
    val tokens = MaterialTheme.nuvio
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tokens.colors.textMuted,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = tokens.colors.textSecondary,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = tokens.colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun VisibilityRow(label: String, visible: Boolean) {
    val tokens = MaterialTheme.nuvio
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = tokens.colors.textSecondary,
        )
        Text(
            text = stringResource(
                if (visible) {
                    Res.string.calium_profile_visibility_on
                } else {
                    Res.string.calium_profile_visibility_off
                },
            ),
            style = MaterialTheme.typography.labelSmall,
            color = if (visible) tokens.colors.accent else tokens.colors.textMuted,
        )
    }
}

@Composable
private fun CommentsTab(
    state: CaliumProfileUiState,
    onLoadMoreComments: () -> Unit,
    onRetryComments: () -> Unit,
    openProfile: (String) -> Unit,
    openAnime: (String) -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    if (!state.commentsVisible) {
        EmptySection(
            text = stringResource(Res.string.calium_profile_comments_hidden),
            icon = Icons.Rounded.ChatBubbleOutline,
        )
        return
    }
    if (state.comments.isEmpty() && state.commentsError != null) {
        EmptySection(
            text = state.commentsError ?: stringResource(Res.string.calium_profile_comments_error),
            icon = Icons.Rounded.ChatBubbleOutline,
            actionLabel = stringResource(Res.string.calium_profile_retry),
            onAction = onRetryComments,
        )
        return
    }
    if (state.comments.isEmpty()) {
        EmptySection(
            text = stringResource(Res.string.calium_profile_comments_empty),
            icon = Icons.Rounded.ChatBubbleOutline,
        )
        return
    }
    state.comments.forEach { comment ->
        CommentCard(
            comment = comment,
            openProfile = openProfile,
            openAnime = openAnime,
        )
    }
    state.commentsError?.let { error ->
        Text(
            text = error,
            style = MaterialTheme.typography.bodySmall,
            color = tokens.colors.danger,
        )
    }
    if (state.hasMoreComments) {
        TextButton(
            enabled = !state.loadingMoreComments,
            onClick = onLoadMoreComments,
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (state.loadingMoreComments) {
                NuvioLoadingIndicator(size = 16.dp)
            } else {
                Text(
                    text = stringResource(Res.string.calium_profile_comments_load_more),
                    style = MaterialTheme.typography.labelLarge,
                    color = tokens.colors.textSecondary,
                )
            }
        }
    }
}

@Composable
private fun CommentCard(
    comment: CaliumProfileComment,
    openProfile: (String) -> Unit,
    openAnime: (String) -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(tokens.colors.surfaceCard)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(enabled = comment.user.username.isNotBlank()) {
                        openProfile(comment.user.username)
                    }
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ProfileAvatar(
                    imageUrl = comment.user.avatarUrl,
                    name = comment.authorName,
                    size = 30.dp,
                )
                Text(
                    text = comment.authorName,
                    style = MaterialTheme.typography.labelLarge,
                    color = tokens.colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            formatDate(comment.createdAt)?.let { date ->
                Text(
                    text = date,
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.colors.textMuted,
                )
            }
        }
        Text(
            text = stringResource(
                if (comment.isEpisodeComment) {
                    Res.string.calium_profile_comment_episode
                } else {
                    Res.string.calium_profile_comment_series
                },
            ),
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(tokens.colors.surfaceElevated)
                .padding(horizontal = 8.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelSmall,
            color = if (comment.isEpisodeComment) tokens.colors.accent else tokens.colors.textSecondary,
        )
        Text(
            text = comment.body.ifBlank { "—" },
            style = MaterialTheme.typography.bodyMedium,
            color = tokens.colors.textPrimary,
        )
        if (comment.animeId.isNotBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { openAnime(comment.animeId) }
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = tokens.colors.accent,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = stringResource(Res.string.calium_profile_comment_open_anime),
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.colors.accent,
                )
            }
        }
    }
}

@Composable
private fun EmptySection(
    text: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val tokens = MaterialTheme.nuvio
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(tokens.colors.surfaceCard)
            .padding(horizontal = 16.dp, vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tokens.colors.textMuted,
            modifier = Modifier.size(30.dp),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = tokens.colors.textSecondary,
        )
        if (actionLabel != null && onAction != null) {
            DialogButton(
                text = actionLabel,
                style = DialogButtonStyle.Secondary,
                onClick = onAction,
            )
        }
    }
}

@Composable
private fun ProfileErrorCard(message: String?, onRetry: () -> Unit) {
    val tokens = MaterialTheme.nuvio
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = profileContentMaxWidth)
            .clip(RoundedCornerShape(14.dp))
            .background(tokens.colors.surfaceCard)
            .padding(horizontal = 16.dp, vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = message?.takeIf { it.isNotBlank() }
                ?: stringResource(Res.string.calium_profile_error),
            style = MaterialTheme.typography.bodyMedium,
            color = tokens.colors.textSecondary,
        )
        DialogButton(
            text = stringResource(Res.string.calium_profile_retry),
            style = DialogButtonStyle.Primary,
            onClick = onRetry,
        )
    }
}

@Composable
private fun ProfileStatusRow(text: String, loading: Boolean) {
    val tokens = MaterialTheme.nuvio
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = profileContentMaxWidth)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (loading) NuvioLoadingIndicator(size = 18.dp)
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = tokens.colors.textMuted,
        )
    }
}

@Composable
private fun ProfileAvatar(
    imageUrl: String?,
    name: String,
    size: androidx.compose.ui.unit.Dp,
) {
    val tokens = MaterialTheme.nuvio
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(tokens.colors.surfaceElevated)
            .border(2.dp, tokens.colors.accent.copy(alpha = 0.55f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = name.trim().take(1).uppercase().ifEmpty { "?" },
            style = MaterialTheme.typography.titleLarge,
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

@Composable
private fun episodeLabel(item: CaliumProfileHistoryItem): String {
    item.episodeName.takeIf { it.isNotBlank() }?.let { return it }
    val season = item.seasonNumber
    val episode = item.episodeNumber
    return if (season != null && episode != null) {
        stringResource(Res.string.calium_profile_episode_format, season, episode)
    } else {
        ""
    }
}

/** Converts the ISO `yyyy-MM-dd...` values used by the Calium API to a short local label. */
private fun formatDate(raw: String?): String? {
    val date = raw?.substringBefore('T')?.takeIf { it.length >= 10 } ?: return null
    val parts = date.split('-')
    if (parts.size != 3) return null
    return "${parts[2]}.${parts[1]}.${parts[0]}"
}
