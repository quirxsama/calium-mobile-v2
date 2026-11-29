package com.nuvio.app.features.caliumsocial

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.NuvioInputField
import com.nuvio.app.core.ui.NuvioPrimaryButton
import com.nuvio.app.core.ui.NuvioSectionLabel
import com.nuvio.app.core.ui.SkeletonBlock
import com.nuvio.app.core.ui.nuvio
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.calium_social_hub_active_room
import nuvio.composeapp.generated.resources.calium_social_hub_all_rooms
import nuvio.composeapp.generated.resources.calium_social_hub_choose_title
import nuvio.composeapp.generated.resources.calium_social_hub_code_label
import nuvio.composeapp.generated.resources.calium_social_hub_create_from_library
import nuvio.composeapp.generated.resources.calium_social_hub_join_action
import nuvio.composeapp.generated.resources.calium_social_hub_join_invalid
import nuvio.composeapp.generated.resources.calium_social_hub_join_title
import nuvio.composeapp.generated.resources.calium_social_hub_members
import nuvio.composeapp.generated.resources.calium_social_hub_public_rooms
import nuvio.composeapp.generated.resources.calium_social_hub_public_rooms_empty
import nuvio.composeapp.generated.resources.calium_social_hub_public_rooms_error
import nuvio.composeapp.generated.resources.calium_social_hub_return_to_room
import nuvio.composeapp.generated.resources.calium_social_hub_room_ended_description
import nuvio.composeapp.generated.resources.calium_social_hub_room_ended_title
import nuvio.composeapp.generated.resources.calium_social_hub_tab_together
import nuvio.composeapp.generated.resources.calium_social_hub_you_are_host
import nuvio.composeapp.generated.resources.calium_social_join_room
import nuvio.composeapp.generated.resources.calium_social_error
import nuvio.composeapp.generated.resources.calium_social_public_rooms_unavailable
import nuvio.composeapp.generated.resources.calium_social_rooms_description
import nuvio.composeapp.generated.resources.party_error_ended
import nuvio.composeapp.generated.resources.party_error_network
import nuvio.composeapp.generated.resources.party_error_not_found
import nuvio.composeapp.generated.resources.party_error_rate_limited
import nuvio.composeapp.generated.resources.party_error_removed
import nuvio.composeapp.generated.resources.party_hosted_by
import nuvio.composeapp.generated.resources.party_sign_in_required
import org.jetbrains.compose.resources.stringResource

/**
 * Together section: the room the caller is still in, a closed-room notice, or the public-room
 * rail. Every value comes from [CaliumRoomUiState]; nothing is invented. Room creation is only
 * offered through [onCreateRoom], which must open the shell's real title/episode picker; the
 * social surface never posts placeholder title data on its own.
 */
internal fun LazyListScope.caliumTogetherSection(
    maxWidth: Dp,
    roomState: CaliumRoomUiState?,
    roomsRequested: Boolean,
    onOpenRooms: () -> Unit,
    onJoinRoom: (String) -> Unit,
    onJoinCode: (String) -> Unit,
    onRetryRooms: () -> Unit,
    onCreateRoom: (() -> Unit)? = null,
) {
    val room = roomState?.room
    val activeRoom = room.takeIf { it.isActiveCaliumRoom() }
    val endedRoom = room.takeIf { it.isEndedCaliumRoom() }

    item(key = "together_title") {
        CaliumSocialHubWidth(maxWidth = maxWidth) {
            CaliumSocialSectionTitle(
                title = stringResource(Res.string.calium_social_hub_tab_together),
                actionLabel = stringResource(Res.string.calium_social_hub_all_rooms),
                onAction = onOpenRooms,
            )
        }
    }

    when {
        activeRoom != null -> item(key = "together_active_room") {
            CaliumSocialHubWidth(maxWidth = maxWidth) {
                CaliumActiveRoomCard(
                    room = activeRoom,
                    isHost = roomState?.isHost == true,
                    onReturn = onOpenRooms,
                )
            }
        }

        endedRoom != null -> item(key = "together_ended_room") {
            CaliumSocialHubWidth(maxWidth = maxWidth) {
                CaliumEndedRoomCard(room = endedRoom)
            }
        }

        else -> {
            if (roomState != null) {
                item(key = "together_join_code") {
                    CaliumSocialHubWidth(maxWidth = maxWidth) {
                        CaliumCodeJoinCard(
                            busy = roomState.busy,
                            error = roomState.error,
                            onJoin = onJoinCode,
                        )
                    }
                }
            }
            item(key = "together_rooms_label") {
                CaliumSocialHubWidth(maxWidth = maxWidth) {
                    NuvioSectionLabel(
                        text = stringResource(Res.string.calium_social_hub_public_rooms),
                    )
                }
            }
            when {
                roomState == null -> item(key = "together_rooms_unavailable") {
                    CaliumSocialHubWidth(maxWidth = maxWidth) {
                        CaliumRoomsJoinCard(onOpenRooms = onOpenRooms)
                    }
                }

                roomState.publicRooms.isEmpty() &&
                    (roomState.loadingPublicRooms || !roomsRequested) ->
                    item(key = "together_rooms_loading") {
                        CaliumSocialHubWidth(maxWidth = maxWidth) {
                            CaliumRoomRailSkeleton()
                        }
                    }

                roomState.publicRoomsError != null -> item(key = "together_rooms_error") {
                    CaliumSocialHubWidth(maxWidth = maxWidth) {
                        CaliumSocialInlineError(
                            message = caliumRoomsErrorText(roomState.publicRoomsError),
                            onRetry = onRetryRooms,
                            retryEnabled = !roomState.loadingPublicRooms,
                        )
                    }
                }

                roomState.publicRooms.isNotEmpty() -> item(key = "together_rooms_rail") {
                    CaliumSocialHubWidth(maxWidth = maxWidth) {
                        CaliumPublicRoomsRail(
                            rooms = roomState.publicRooms,
                            columns = caliumSocialHubRoomColumns(maxWidth),
                            onOpen = onJoinRoom,
                        )
                    }
                }

                else -> item(key = "together_rooms_empty") {
                    CaliumSocialHubWidth(maxWidth = maxWidth) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = stringResource(
                                    Res.string.calium_social_hub_public_rooms_empty,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.nuvio.colors.textMuted,
                            )
                            NuvioPrimaryButton(
                                text = stringResource(Res.string.calium_social_hub_join_title),
                                onClick = onOpenRooms,
                            )
                        }
                    }
                }
            }
        }
    }

    if (activeRoom == null) {
        item(key = "together_create_hint") {
            CaliumSocialHubWidth(maxWidth = maxWidth) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(Res.string.calium_social_hub_create_from_library),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.nuvio.colors.textMuted,
                    )
                    if (onCreateRoom != null) {
                        NuvioPrimaryButton(
                            text = stringResource(Res.string.calium_social_hub_choose_title),
                            onClick = onCreateRoom,
                        )
                    }
                }
            }
        }
    }
}

/** Real code join through the shared room repository or the shell's room route. */
@Composable
private fun CaliumCodeJoinCard(
    busy: Boolean,
    error: CaliumRoomError?,
    onJoin: (String) -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    var code by remember { mutableStateOf("") }
    var attempted by remember { mutableStateOf(false) }
    val invalid = attempted && code.length < 4
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(tokens.colors.surfaceCard, tokens.shapes.compactCard)
            .padding(tokens.spacing.cardPaddingCompact),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = stringResource(Res.string.calium_social_hub_join_title),
            style = MaterialTheme.typography.titleSmall,
            color = tokens.colors.textPrimary,
        )
        NuvioInputField(
            value = code,
            onValueChange = { value ->
                code = normalizeCaliumRoomCode(value)
                if (code.isNotEmpty()) attempted = false
            },
            placeholder = stringResource(Res.string.calium_social_hub_code_label),
        )
        if (invalid) {
            Text(
                text = stringResource(Res.string.calium_social_hub_join_invalid),
                style = MaterialTheme.typography.labelSmall,
                color = tokens.colors.danger,
            )
        }
        if (error != null) {
            Text(
                text = caliumRoomActionErrorText(error),
                style = MaterialTheme.typography.labelSmall,
                color = tokens.colors.danger,
            )
        }
        NuvioPrimaryButton(
            text = stringResource(Res.string.calium_social_hub_join_action),
            enabled = !busy && code.isNotEmpty(),
            onClick = {
                attempted = true
                if (code.length >= 4) onJoin(code)
            },
        )
    }
}

/** Fallback card when no room repository is supplied: the lobby still owns the full form. */
@Composable
private fun CaliumRoomsJoinCard(onOpenRooms: () -> Unit) {
    val tokens = MaterialTheme.nuvio
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(tokens.colors.surfaceCard, tokens.shapes.compactCard)
            .padding(tokens.spacing.cardPaddingCompact),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = stringResource(Res.string.calium_social_rooms_description),
            style = MaterialTheme.typography.bodySmall,
            color = tokens.colors.textMuted,
        )
        NuvioPrimaryButton(
            text = stringResource(Res.string.calium_social_hub_join_title),
            onClick = onOpenRooms,
        )
    }
}

@Composable
private fun CaliumActiveRoomCard(
    room: CaliumRoomDetail,
    isHost: Boolean,
    onReturn: (() -> Unit)?,
) {
    val tokens = MaterialTheme.nuvio
    val hostName = room.host?.let { it.displayName?.takeIf(String::isNotBlank) ?: it.username }
        ?.takeIf { it.isNotBlank() }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(tokens.colors.surfaceCard, tokens.shapes.card)
            .padding(tokens.spacing.cardPadding),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.controlGap),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .background(tokens.colors.accent, CircleShape),
            )
            Text(
                text = stringResource(Res.string.calium_social_hub_active_room),
                style = MaterialTheme.typography.labelMedium,
                color = tokens.colors.accent,
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CaliumRoomPoster(
                posterUrl = room.poster,
                title = room.animeName,
                modifier = Modifier
                    .width(72.dp)
                    .aspectRatio(0.68f),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = room.animeName,
                    style = MaterialTheme.typography.titleMedium,
                    color = tokens.colors.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                room.episodeName?.takeIf { it.isNotBlank() }?.let { episode ->
                    Text(
                        text = episode,
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = stringResource(
                        Res.string.calium_social_hub_members,
                        room.activeMembers.size,
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.colors.textMuted,
                )
                Text(
                    text = if (isHost) {
                        stringResource(Res.string.calium_social_hub_you_are_host)
                    } else if (hostName != null) {
                        stringResource(Res.string.party_hosted_by, hostName)
                    } else {
                        stringResource(Res.string.calium_social_hub_active_room)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.colors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (onReturn != null) {
            NuvioPrimaryButton(
                text = stringResource(Res.string.calium_social_hub_return_to_room),
                onClick = onReturn,
            )
        }
    }
}

@Composable
private fun CaliumEndedRoomCard(room: CaliumRoomDetail) {
    val tokens = MaterialTheme.nuvio
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(tokens.colors.surfaceElevated, tokens.shapes.compactCard)
            .padding(tokens.spacing.cardPaddingCompact),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = stringResource(Res.string.calium_social_hub_room_ended_title),
            style = MaterialTheme.typography.titleSmall,
            color = tokens.colors.textPrimary,
        )
        Text(
            text = stringResource(Res.string.calium_social_hub_room_ended_description),
            style = MaterialTheme.typography.bodySmall,
            color = tokens.colors.textSecondary,
        )
        Text(
            text = listOfNotNull(
                room.animeName.takeIf { it.isNotBlank() },
                room.episodeName?.takeIf { it.isNotBlank() },
            ).joinToString(" · "),
            style = MaterialTheme.typography.labelSmall,
            color = tokens.colors.textMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CaliumRoomRailSkeleton() {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        repeat(2) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SkeletonBlock(
                    modifier = Modifier.fillMaxWidth(),
                    height = 168.dp,
                    cornerRadius = 12.dp,
                )
                SkeletonBlock(modifier = Modifier.fillMaxWidth(0.8f), height = 13.dp)
                SkeletonBlock(modifier = Modifier.fillMaxWidth(0.5f), height = 11.dp)
            }
        }
    }
}

/**
 * Public-room discovery. One column is a horizontal rail; from 840 dp the same rooms are laid
 * out as a two-column grid so the wider surface does not produce an endless strip.
 */
@Composable
private fun CaliumPublicRoomsRail(
    rooms: List<CaliumRoomSummary>,
    columns: Int,
    onOpen: (String) -> Unit,
) {
    if (columns <= 1) {
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            userScrollEnabled = rooms.size > 1,
        ) {
            items(rooms.size) { index ->
                CaliumPublicRoomCard(
                    room = rooms[index],
                    modifier = Modifier.width(168.dp),
                    onOpen = onOpen,
                )
            }
        }
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        rooms.chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { room ->
                    CaliumPublicRoomCard(
                        room = room,
                        modifier = Modifier.weight(1f),
                        onOpen = onOpen,
                    )
                }
                repeat(columns - row.size) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun CaliumPublicRoomCard(
    room: CaliumRoomSummary,
    modifier: Modifier = Modifier,
    onOpen: (String) -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    val code = room.code.takeIf { it.isNotBlank() }
    val hostName = room.host?.let { it.displayName?.takeIf(String::isNotBlank) ?: it.username }
        ?.takeIf { it.isNotBlank() }
    Column(
        modifier = modifier
            .clip(tokens.shapes.compactCard)
            .clickable(
                enabled = code != null,
                onClickLabel = stringResource(Res.string.calium_social_join_room),
                role = Role.Button,
            ) { code?.let(onOpen) }
            .padding(bottom = 2.dp),
    ) {
        CaliumRoomPoster(
            posterUrl = room.poster,
            title = room.animeName,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.68f),
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = room.animeName,
            style = MaterialTheme.typography.bodyMedium,
            color = tokens.colors.textPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        room.episodeName?.takeIf { it.isNotBlank() }?.let { episode ->
            Text(
                text = episode,
                style = MaterialTheme.typography.labelSmall,
                color = tokens.colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = stringResource(Res.string.calium_social_hub_members, room.memberCount),
            style = MaterialTheme.typography.labelSmall,
            color = tokens.colors.textMuted,
            maxLines = 1,
        )
        if (hostName != null) {
            Text(
                text = stringResource(Res.string.party_hosted_by, hostName),
                style = MaterialTheme.typography.labelSmall,
                color = tokens.colors.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CaliumRoomPoster(
    posterUrl: String?,
    title: String,
    modifier: Modifier = Modifier,
) {
    val tokens = MaterialTheme.nuvio
    Box(
        modifier = modifier
            .clip(tokens.shapes.poster)
            .background(tokens.colors.surfaceElevated),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = title.trim().take(1).uppercase().ifEmpty { "?" },
            style = MaterialTheme.typography.titleLarge,
            color = tokens.colors.textMuted,
        )
        posterUrl?.takeIf { it.isNotBlank() }?.let { url ->
            AsyncImage(
                model = url,
                contentDescription = null,
                modifier = Modifier.fillMaxWidth().aspectRatio(0.68f),
                contentScale = ContentScale.Crop,
            )
        }
    }
}

@Composable
private fun caliumRoomsErrorText(error: CaliumRoomError?): String = when (error) {
    CaliumRoomError.Unsupported -> stringResource(Res.string.calium_social_public_rooms_unavailable)
    else -> stringResource(Res.string.calium_social_hub_public_rooms_error)
}

@Composable
private fun caliumRoomActionErrorText(error: CaliumRoomError): String = when (error) {
    CaliumRoomError.Unauthorized -> stringResource(Res.string.party_sign_in_required)
    CaliumRoomError.NotFound -> stringResource(Res.string.party_error_not_found)
    CaliumRoomError.Forbidden -> stringResource(Res.string.party_error_removed)
    CaliumRoomError.Ended -> stringResource(Res.string.party_error_ended)
    CaliumRoomError.RateLimited -> stringResource(Res.string.party_error_rate_limited)
    CaliumRoomError.Network -> stringResource(Res.string.party_error_network)
    CaliumRoomError.Unsupported -> stringResource(Res.string.calium_social_public_rooms_unavailable)
    else -> stringResource(Res.string.calium_social_error)
}
