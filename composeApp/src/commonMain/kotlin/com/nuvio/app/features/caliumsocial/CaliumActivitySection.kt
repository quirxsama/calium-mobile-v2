package com.nuvio.app.features.caliumsocial

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.party.PartyAvatar
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.calium_social_accept_request
import nuvio.composeapp.generated.resources.calium_social_clear_all
import nuvio.composeapp.generated.resources.calium_social_decline_request
import nuvio.composeapp.generated.resources.calium_social_hub_activity_empty_message
import nuvio.composeapp.generated.resources.calium_social_hub_day_earlier
import nuvio.composeapp.generated.resources.calium_social_hub_day_today
import nuvio.composeapp.generated.resources.calium_social_hub_day_yesterday
import nuvio.composeapp.generated.resources.calium_social_join_room
import nuvio.composeapp.generated.resources.calium_social_mark_all_read
import nuvio.composeapp.generated.resources.calium_social_no_notifications
import nuvio.composeapp.generated.resources.calium_social_notification_follow
import nuvio.composeapp.generated.resources.calium_social_notification_follow_accepted
import nuvio.composeapp.generated.resources.calium_social_notification_follow_request
import nuvio.composeapp.generated.resources.calium_social_notification_generic
import nuvio.composeapp.generated.resources.calium_social_notification_invite
import nuvio.composeapp.generated.resources.calium_social_notification_room
import nuvio.composeapp.generated.resources.calium_social_notifications
import nuvio.composeapp.generated.resources.calium_social_request_from
import nuvio.composeapp.generated.resources.calium_social_requests
import nuvio.composeapp.generated.resources.calium_social_unread
import org.jetbrains.compose.resources.stringResource

/**
 * Activity segment: pending follow requests first, then notifications grouped by the day they
 * arrived. Both blocks read [CaliumSocialUiState]; no item is synthesised.
 */
internal fun LazyListScope.caliumActivitySection(
    maxWidth: Dp,
    state: CaliumSocialUiState,
    todayIsoDate: String,
    initialLoading: Boolean,
    pendingRequestId: String?,
    onRespond: (CaliumFollowRequest, Boolean) -> Unit,
    onMarkAllRead: () -> Unit,
    onRequestClearAll: () -> Unit,
    onOpenNotification: (CaliumNotification) -> Unit,
) {
    if (state.requests.isNotEmpty()) {
        item(key = "requests_title") {
            CaliumSocialHubWidth(maxWidth = maxWidth) {
                CaliumSocialSectionTitle(
                    title = stringResource(Res.string.calium_social_requests),
                    count = state.requests.size,
                )
            }
        }
        items(
            count = state.requests.size,
            key = { index -> "request_${state.requests[index].id}" },
        ) { index ->
            val request = state.requests[index]
            CaliumSocialHubWidth(maxWidth = maxWidth) {
                CaliumFollowRequestRow(
                    request = request,
                    busy = state.busy,
                    pending = pendingRequestId == request.id,
                    onRespond = onRespond,
                )
            }
        }
    }

    item(key = "notifications_title") {
        CaliumSocialHubWidth(maxWidth = maxWidth) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                CaliumSocialSectionTitle(
                    modifier = Modifier.weight(1f),
                    title = stringResource(Res.string.calium_social_notifications),
                    count = state.notifications.size,
                )
                IconButton(
                    enabled = !state.busy && state.unreadCount > 0,
                    onClick = onMarkAllRead,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DoneAll,
                        contentDescription = stringResource(
                            Res.string.calium_social_mark_all_read,
                        ),
                        tint = if (state.unreadCount > 0) {
                            MaterialTheme.nuvio.colors.textSecondary
                        } else {
                            MaterialTheme.nuvio.colors.textDisabled
                        },
                    )
                }
                IconButton(
                    enabled = !state.busy && state.notifications.isNotEmpty(),
                    onClick = onRequestClearAll,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Delete,
                        contentDescription = stringResource(Res.string.calium_social_clear_all),
                        tint = if (state.notifications.isNotEmpty()) {
                            MaterialTheme.nuvio.colors.danger
                        } else {
                            MaterialTheme.nuvio.colors.textDisabled
                        },
                    )
                }
            }
        }
    }

    when {
        initialLoading && state.notifications.isEmpty() -> item(key = "notifications_skeleton") {
            CaliumSocialHubWidth(maxWidth = maxWidth) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    repeat(3) { CaliumSocialSkeletonRow() }
                }
            }
        }

        state.notifications.isEmpty() && !state.loading -> item(key = "notifications_empty") {
            CaliumSocialHubWidth(maxWidth = maxWidth) {
                CaliumSocialEmptyCard(
                    title = stringResource(Res.string.calium_social_no_notifications),
                    message = stringResource(
                        Res.string.calium_social_hub_activity_empty_message,
                    ),
                )
            }
        }

        else -> groupCaliumNotificationsByDay(state.notifications, todayIsoDate)
            .forEach { group ->
                item(key = "day_${group.day.name}") {
                    CaliumSocialHubWidth(maxWidth = maxWidth) {
                        Text(
                            text = group.day.label(),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.nuvio.colors.textMuted,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
                items(
                    count = group.notifications.size,
                    key = { index -> "notification_${group.notifications[index].id}" },
                ) { index ->
                    val notification = group.notifications[index]
                    CaliumSocialHubWidth(maxWidth = maxWidth) {
                        CaliumNotificationRow(
                            notification = notification,
                            onClick = { onOpenNotification(notification) },
                        )
                    }
                }
            }
    }
}

@Composable
private fun CaliumFollowRequestRow(
    request: CaliumFollowRequest,
    busy: Boolean,
    pending: Boolean,
    onRespond: (CaliumFollowRequest, Boolean) -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    val name = request.requester.displayName?.takeIf { it.isNotBlank() }
        ?: request.requester.username
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(tokens.colors.surfaceCard, tokens.shapes.compactCard)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PartyAvatar(
            name = name,
            imageUrl = request.requester.avatarUrl,
            color = null,
            size = 40.dp,
        )
        Text(
            text = stringResource(Res.string.calium_social_request_from, name),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            color = tokens.colors.textPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (pending) {
            NuvioLoadingIndicator(size = 20.dp)
        } else {
            IconButton(
                enabled = !busy,
                onClick = { onRespond(request, true) },
            ) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = stringResource(Res.string.calium_social_accept_request),
                    tint = if (busy) tokens.colors.textDisabled else tokens.colors.success,
                )
            }
            IconButton(
                enabled = !busy,
                onClick = { onRespond(request, false) },
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(Res.string.calium_social_decline_request),
                    tint = if (busy) tokens.colors.textDisabled else tokens.colors.textMuted,
                )
            }
        }
    }
}

@Composable
private fun CaliumNotificationRow(
    notification: CaliumNotification,
    onClick: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    val roomCode = notification.payloadString("roomCode")?.takeIf { it.isNotBlank() }
    val isInvite = notification.isCaliumRoomInvite()
    val detail = notification.payloadString("animeName")?.takeIf { it.isNotBlank() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(tokens.shapes.compactCard)
            .background(
                if (notification.unread) {
                    tokens.colors.accent.copy(alpha = tokens.opacity.selected)
                } else {
                    tokens.colors.surfaceCard
                },
            )
            .clickable(
                onClickLabel = if (isInvite && roomCode != null) {
                    stringResource(Res.string.calium_social_join_room)
                } else {
                    null
                },
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(modifier = Modifier.size(40.dp)) {
            PartyAvatar(
                name = notification.actorName() ?: "?",
                imageUrl = notification.payloadString("avatarUrl")?.takeIf { it.isNotBlank() },
                color = null,
                size = 40.dp,
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(18.dp)
                    .background(tokens.colors.background, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = notification.glyph(),
                    contentDescription = null,
                    tint = tokens.colors.textSecondary,
                    modifier = Modifier.size(12.dp),
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = notification.actorLine(),
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.colors.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (detail != null) {
                Text(
                    text = detail,
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.colors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (notification.unread) {
                Text(
                    text = stringResource(Res.string.calium_social_unread),
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.colors.accent,
                    maxLines = 1,
                )
            }
        }
        if (notification.unread) {
            CaliumSocialUnreadDot()
        }
    }
}

@Composable
private fun CaliumNotificationDay.label(): String = stringResource(
    when (this) {
        CaliumNotificationDay.Today -> Res.string.calium_social_hub_day_today
        CaliumNotificationDay.Yesterday -> Res.string.calium_social_hub_day_yesterday
        CaliumNotificationDay.Earlier -> Res.string.calium_social_hub_day_earlier
    },
)

private fun CaliumNotification.isCaliumRoomInvite(): Boolean =
    type == "invite" || type == "offline_invite"

private fun CaliumNotification.glyph(): ImageVector = when {
    isCaliumRoomInvite() || type.startsWith("room") -> Icons.Rounded.Groups
    type.startsWith("follow") -> Icons.Rounded.Person
    else -> Icons.Rounded.Notifications
}

private fun CaliumNotification.actorName(): String? =
    payloadDisplayName()?.takeIf { it.isNotBlank() }

@Composable
private fun CaliumNotification.actorLine(): String {
    val actor = actorName()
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
