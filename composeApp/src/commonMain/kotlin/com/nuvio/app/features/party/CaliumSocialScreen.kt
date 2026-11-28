package com.nuvio.app.features.party

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtonStyle
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import com.nuvio.app.core.ui.NuvioScreenHeader
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioPlatformExtraTopPadding
import com.nuvio.app.features.caliumsocial.CaliumClearNotificationsDialog
import com.nuvio.app.features.caliumsocial.CaliumFollowRequest
import com.nuvio.app.features.caliumsocial.CaliumFollowState
import com.nuvio.app.features.caliumsocial.CaliumNotification
import com.nuvio.app.features.caliumsocial.CaliumRoomError
import com.nuvio.app.features.caliumsocial.CaliumSocialPersonRow
import com.nuvio.app.features.caliumsocial.CaliumSocialRepository
import com.nuvio.app.features.caliumsocial.CaliumSocialUser
import com.nuvio.app.features.caliumsocial.CaliumSocialUiState
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.calium_social_accept_request
import nuvio.composeapp.generated.resources.calium_social_cancel_request
import nuvio.composeapp.generated.resources.calium_social_clear_all
import nuvio.composeapp.generated.resources.calium_social_decline_request
import nuvio.composeapp.generated.resources.calium_social_error
import nuvio.composeapp.generated.resources.calium_social_follow
import nuvio.composeapp.generated.resources.calium_social_friends_and_following
import nuvio.composeapp.generated.resources.calium_social_join_room
import nuvio.composeapp.generated.resources.calium_social_loading
import nuvio.composeapp.generated.resources.calium_social_mark_all_read
import nuvio.composeapp.generated.resources.calium_social_no_friends
import nuvio.composeapp.generated.resources.calium_social_no_notifications
import nuvio.composeapp.generated.resources.calium_social_no_requests
import nuvio.composeapp.generated.resources.calium_social_no_results
import nuvio.composeapp.generated.resources.calium_social_notification_follow
import nuvio.composeapp.generated.resources.calium_social_notification_follow_accepted
import nuvio.composeapp.generated.resources.calium_social_notification_follow_request
import nuvio.composeapp.generated.resources.calium_social_notification_generic
import nuvio.composeapp.generated.resources.calium_social_notification_invite
import nuvio.composeapp.generated.resources.calium_social_notification_room
import nuvio.composeapp.generated.resources.calium_social_notifications
import nuvio.composeapp.generated.resources.calium_social_open_rooms
import nuvio.composeapp.generated.resources.calium_social_public_rooms_unavailable
import nuvio.composeapp.generated.resources.calium_social_requests
import nuvio.composeapp.generated.resources.calium_social_request_from
import nuvio.composeapp.generated.resources.calium_social_rooms
import nuvio.composeapp.generated.resources.calium_social_rooms_description
import nuvio.composeapp.generated.resources.calium_social_search_action
import nuvio.composeapp.generated.resources.calium_social_search_hint
import nuvio.composeapp.generated.resources.calium_social_title
import nuvio.composeapp.generated.resources.calium_social_unfollow
import org.jetbrains.compose.resources.stringResource

/**
 * Calium social screen: user search/follow, merged friends+following, follow requests,
 * notifications and a room entry. Reuses `PartyAvatar`, `CaliumTextField`,
 * `CaliumSocialPersonRow` and Nuvio dialog buttons; labels live in
 * `calium_social.xml` / `values-tr/calium_social.xml`.
 *
 * Shell entry (module-internal, same Gradle module):
 * ```
 * CaliumSocialScreen(
 *     repository = socialSession.social,
 *     onBack = onBack,
 *     onOpenRooms = { navigate(CaliumRoomRoute()) },
 *     onJoinRoom = { code -> navigate(CaliumRoomRoute(code)) },
 *     openProfile = { username -> navigate(CaliumPublicProfileRoute(username)) },
 * )
 * ```
 * [onJoinRoom] receives the `roomCode` from an invite notification. [openProfile] is optional
 * so existing call sites keep working; when supplied, every friend/following/search identity
 * area navigates while the trailing Follow/Unfollow button keeps its own click target.
 */
@Composable
internal fun CaliumSocialScreen(
    repository: CaliumSocialRepository,
    onBack: () -> Unit,
    onOpenRooms: () -> Unit,
    onJoinRoom: (String) -> Unit,
    openProfile: ((String) -> Unit)? = null,
) {
    val state by repository.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var showClearNotifications by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        repository.refresh()
    }

    val clearError = when {
        !showClearNotifications || state.error == null -> null
        else -> state.errorDetail?.takeIf { it.isNotBlank() }
            ?: stringResource(Res.string.calium_social_error)
    }

    CaliumSocialPage(onBack = onBack) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            if (!showClearNotifications) SocialError(state)

            // Page-level refresh indicator. Kept above the sections so a long friends or
            // notifications list cannot push it below the fold, where it would read as the
            // footer of the last section instead of a page state.
            if (state.loading) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    NuvioLoadingIndicator(size = 20.dp)
                    Text(
                        text = stringResource(Res.string.calium_social_loading),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.nuvio.colors.textMuted,
                    )
                }
            }

            RoomEntryCard(onOpenRooms = onOpenRooms)

            SearchSection(
                query = query,
                onQueryChange = { query = it },
                state = state,
                onSearch = { scope.launch { repository.search(query) } },
                onFollow = { user -> scope.launch { repository.follow(user) } },
                onUnfollow = { user -> scope.launch { repository.unfollow(user) } },
                openProfile = openProfile,
            )

            FriendsSection(
                state = state,
                onUnfollow = { user -> scope.launch { repository.unfollow(user) } },
                openProfile = openProfile,
            )

            RequestsSection(
                state = state,
                onRespond = { request, accept ->
                    scope.launch { repository.respondToRequest(request, accept) }
                },
            )

            NotificationsSection(
                state = state,
                onMarkAllRead = { scope.launch { repository.markAllNotificationsRead() } },
                onRequestClearAll = {
                    repository.clearError()
                    showClearNotifications = true
                },
                onOpen = { notification ->
                    scope.launch {
                        repository.markNotificationRead(notification)
                        val code = notification.payloadString("roomCode")
                        if (notification.isRoomInvite() && !code.isNullOrBlank()) onJoinRoom(code)
                    }
                },
                onJoinRoom = onJoinRoom,
            )
        }
    }

    CaliumClearNotificationsDialog(
        visible = showClearNotifications,
        busy = state.busy,
        error = clearError,
        onDismiss = {
            if (!state.busy) showClearNotifications = false
        },
        onConfirm = {
            scope.launch {
                if (repository.clearAllNotifications()) showClearNotifications = false
            }
        },
    )
}

/**
 * Same chrome, insets and motion as [PartyPage] (Nuvio header, 520 dp content column), but
 * with the social title. Kept local so the watch-room screen keeps its own title.
 */
@Composable
private fun CaliumSocialPage(
    onBack: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(tokens.colors.background)
            .padding(top = tokens.spacing.screenTop + statusBarTop + nuvioPlatformExtraTopPadding)
            .padding(horizontal = tokens.spacing.screenHorizontal),
    ) {
        NuvioScreenHeader(
            title = stringResource(Res.string.calium_social_title),
            onBack = onBack,
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .widthIn(max = 520.dp)
                .fillMaxWidth()
                .align(Alignment.CenterHorizontally),
            content = content,
        )
    }
}

@Composable
private fun RoomEntryCard(onOpenRooms: () -> Unit) {
    val tokens = MaterialTheme.nuvio
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(tokens.colors.surfaceCard, RoundedCornerShape(18.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Groups,
                contentDescription = null,
                tint = tokens.colors.textSecondary,
                modifier = Modifier.size(22.dp),
            )
            Text(
                text = stringResource(Res.string.calium_social_rooms),
                style = MaterialTheme.typography.titleMedium,
                color = tokens.colors.textPrimary,
            )
        }
        Text(
            text = stringResource(Res.string.calium_social_rooms_description),
            style = MaterialTheme.typography.bodySmall,
            color = tokens.colors.textSecondary,
        )
        DialogButton(
            text = stringResource(Res.string.calium_social_open_rooms),
            onClick = onOpenRooms,
            style = DialogButtonStyle.Primary,
        )
    }
}

@Composable
private fun SearchSection(
    query: String,
    onQueryChange: (String) -> Unit,
    state: CaliumSocialUiState,
    onSearch: () -> Unit,
    onFollow: (CaliumSocialUser) -> Unit,
    onUnfollow: (CaliumSocialUser) -> Unit,
    openProfile: ((String) -> Unit)?,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CaliumTextField(
                value = query,
                onValueChange = onQueryChange,
                placeholder = stringResource(Res.string.calium_social_search_hint),
                modifier = Modifier.weight(1f),
                imeAction = ImeAction.Search,
                onSend = onSearch,
            )
            IconButton(
                enabled = !state.busy && !state.searching && query.trim().length >= 2,
                onClick = onSearch,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = stringResource(Res.string.calium_social_search_action),
                    tint = MaterialTheme.nuvio.colors.textSecondary,
                )
            }
            if (state.searching) {
                NuvioLoadingIndicator(size = 18.dp)
            }
        }
        val term = query.trim()
        if (term.length >= 2) {
            when {
                state.completedSearchQuery == term && state.searchResults.isNotEmpty() ->
                    state.searchResults.forEach { user ->
                        val followState = CaliumFollowState.fromWire(user.followStatus)
                        CaliumSocialPersonRow(
                            user = user,
                            openProfile = openProfile,
                            actions = {
                                TextButton(
                                    enabled = !state.busy,
                                    onClick = {
                                        if (followState == CaliumFollowState.Following ||
                                            followState == CaliumFollowState.Requested
                                        ) {
                                            onUnfollow(user)
                                        } else {
                                            onFollow(user)
                                        }
                                    },
                                ) {
                                    Text(
                                        text = when (followState) {
                                            CaliumFollowState.Following ->
                                                stringResource(Res.string.calium_social_unfollow)
                                            CaliumFollowState.Requested ->
                                                stringResource(Res.string.calium_social_cancel_request)
                                            else -> stringResource(Res.string.calium_social_follow)
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.nuvio.colors.textSecondary,
                                    )
                                }
                            },
                        )
                    }

                // Empty only after a successful request for the query currently in the field.
                state.searching || state.error != null -> Unit
                state.completedSearchQuery == term -> EmptyLabel(
                    stringResource(Res.string.calium_social_no_results),
                )
            }
        }
    }
}

@Composable
private fun FriendsSection(
    state: CaliumSocialUiState,
    onUnfollow: (CaliumSocialUser) -> Unit,
    openProfile: ((String) -> Unit)?,
) {
    SectionHeader(stringResource(Res.string.calium_social_friends_and_following), state.friends.size)
    if (state.friends.isEmpty() && !state.loading) {
        EmptyLabel(stringResource(Res.string.calium_social_no_friends))
    } else {
        state.friends.forEach { user ->
            CaliumSocialPersonRow(
                user = user,
                openProfile = openProfile,
                actions = {
                    TextButton(
                        enabled = !state.busy,
                        onClick = { onUnfollow(user) },
                    ) {
                        Text(
                            text = stringResource(Res.string.calium_social_unfollow),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.nuvio.colors.textSecondary,
                        )
                    }
                },
            )
        }
    }
}

@Composable
private fun RequestsSection(
    state: CaliumSocialUiState,
    onRespond: (CaliumFollowRequest, Boolean) -> Unit,
) {
    SectionHeader(stringResource(Res.string.calium_social_requests), state.requests.size)
    if (state.requests.isEmpty() && !state.loading) {
        EmptyLabel(stringResource(Res.string.calium_social_no_requests))
    } else {
        state.requests.forEach { request ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PartyAvatar(
                    name = request.requester.displayName ?: request.requester.username,
                    imageUrl = request.requester.avatarUrl,
                    color = null,
                    size = 40.dp,
                )
                Text(
                    text = stringResource(
                        Res.string.calium_social_request_from,
                        request.requester.displayName ?: request.requester.username,
                    ),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.nuvio.colors.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                IconButton(
                    enabled = !state.busy,
                    onClick = { onRespond(request, true) },
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = stringResource(Res.string.calium_social_accept_request),
                        tint = MaterialTheme.nuvio.colors.textSecondary,
                    )
                }
                IconButton(
                    enabled = !state.busy,
                    onClick = { onRespond(request, false) },
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(Res.string.calium_social_decline_request),
                        tint = MaterialTheme.nuvio.colors.textMuted,
                    )
                }
            }
        }
    }
}

@Composable
private fun NotificationsSection(
    state: CaliumSocialUiState,
    onMarkAllRead: () -> Unit,
    onRequestClearAll: () -> Unit,
    onOpen: (CaliumNotification) -> Unit,
    onJoinRoom: (String) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SectionHeader(
            title = stringResource(Res.string.calium_social_notifications),
            count = state.notifications.size,
            modifier = Modifier.weight(1f),
        )
        TextButton(
            enabled = !state.busy && state.unreadCount > 0,
            onClick = onMarkAllRead,
        ) {
            Icon(
                imageVector = Icons.Rounded.DoneAll,
                contentDescription = null,
                tint = MaterialTheme.nuvio.colors.textSecondary,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.size(6.dp))
            Text(
                text = stringResource(Res.string.calium_social_mark_all_read),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.nuvio.colors.textSecondary,
            )
        }
        TextButton(
            enabled = !state.busy && state.notifications.isNotEmpty(),
            onClick = onRequestClearAll,
        ) {
            Icon(
                imageVector = Icons.Rounded.Delete,
                contentDescription = null,
                tint = MaterialTheme.nuvio.colors.danger,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.size(6.dp))
            Text(
                text = stringResource(Res.string.calium_social_clear_all),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.nuvio.colors.danger,
            )
        }
    }
    // The combined refresh is still in flight: an empty inbox is not a settled result yet.
    if (state.notifications.isEmpty() && !state.loading) {
        EmptyLabel(stringResource(Res.string.calium_social_no_notifications))
    } else {
        state.notifications.forEach { notification ->
            val roomCode = notification.payloadString("roomCode")
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        MaterialTheme.nuvio.colors.surfaceCard,
                        RoundedCornerShape(14.dp),
                    )
                    .clickable { onOpen(notification) }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box {
                    Icon(
                        imageVector = if (notification.isRoomInvite()) {
                            Icons.Rounded.Groups
                        } else {
                            Icons.Rounded.Notifications
                        },
                        contentDescription = null,
                        tint = MaterialTheme.nuvio.colors.textSecondary,
                        modifier = Modifier.size(22.dp),
                    )
                    if (notification.unread) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .size(8.dp)
                                .background(MaterialTheme.nuvio.colors.accent, CircleShape),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = notification.actorLine(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.nuvio.colors.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val detail = notification.payloadString("animeName")
                    if (!detail.isNullOrBlank()) {
                        Text(
                            text = detail,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.nuvio.colors.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (notification.isRoomInvite() && !roomCode.isNullOrBlank()) {
                    TextButton(onClick = { onJoinRoom(roomCode) }) {
                        Text(
                            text = stringResource(Res.string.calium_social_join_room),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.nuvio.colors.textSecondary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(
    title: String,
    count: Int,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.nuvio.colors.textPrimary,
        )
        if (count > 0) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.nuvio.colors.textMuted,
            )
        }
    }
}

@Composable
private fun EmptyLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.nuvio.colors.textMuted,
    )
}

@Composable
private fun SocialError(state: CaliumSocialUiState) {
    val error = state.error ?: return
    val message = when (error) {
        CaliumRoomError.Unsupported -> stringResource(Res.string.calium_social_public_rooms_unavailable)
        CaliumRoomError.Network -> stringResource(Res.string.calium_social_error)
        else -> state.errorDetail ?: stringResource(Res.string.calium_social_error)
    }
    Text(
        text = message,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.nuvio.colors.danger,
    )
}

private fun CaliumNotification.isRoomInvite(): Boolean =
    type == "invite" || type == "offline_invite"

@Composable
private fun CaliumNotification.actorLine(): String {
    val actor = payloadDisplayName()
    val action = when (type) {
        "follow" -> stringResource(Res.string.calium_social_notification_follow)
        "follow_request" -> stringResource(Res.string.calium_social_notification_follow_request)
        "follow_accepted" -> stringResource(Res.string.calium_social_notification_follow_accepted)
        "invite", "offline_invite" -> stringResource(Res.string.calium_social_notification_invite)
        else -> if (type.startsWith("room")) {
            stringResource(Res.string.calium_social_notification_room)
        } else {
            stringResource(Res.string.calium_social_notification_generic)
        }
    }
    return if (actor.isNullOrBlank()) action else "$actor $action"
}
