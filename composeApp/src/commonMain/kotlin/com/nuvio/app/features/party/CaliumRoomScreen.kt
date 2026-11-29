package com.nuvio.app.features.party

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.People
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.CaliumRoomStartPositionStore
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtonStyle
import com.nuvio.app.core.ui.ResizeForKeyboard
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.features.caliumsocial.CaliumRoomChat
import com.nuvio.app.features.caliumsocial.CaliumRoomConnection
import com.nuvio.app.features.caliumsocial.CaliumInviteTarget
import com.nuvio.app.features.caliumsocial.CaliumRoomCreateRequest
import com.nuvio.app.features.caliumsocial.CaliumRoomDetail
import com.nuvio.app.features.caliumsocial.CaliumRoomError
import com.nuvio.app.features.caliumsocial.CaliumRoomMember
import com.nuvio.app.features.caliumsocial.CaliumRoomPlayer
import com.nuvio.app.features.caliumsocial.CaliumRoomRepository
import com.nuvio.app.features.caliumsocial.CaliumRoomSummary
import com.nuvio.app.features.caliumsocial.caliumInviteTarget
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_retry
import nuvio.composeapp.generated.resources.calium_social_chat_send_failed
import nuvio.composeapp.generated.resources.calium_social_copy_code
import nuvio.composeapp.generated.resources.calium_social_copy_invite
import nuvio.composeapp.generated.resources.calium_social_error
import nuvio.composeapp.generated.resources.calium_social_invite_code
import nuvio.composeapp.generated.resources.calium_social_loading
import nuvio.composeapp.generated.resources.calium_social_my_rooms
import nuvio.composeapp.generated.resources.calium_social_no_public_rooms
import nuvio.composeapp.generated.resources.calium_social_no_rooms
import nuvio.composeapp.generated.resources.calium_social_public_rooms
import nuvio.composeapp.generated.resources.calium_social_public_rooms_unavailable
import nuvio.composeapp.generated.resources.party_chat_empty_message
import nuvio.composeapp.generated.resources.party_chat_empty_title
import nuvio.composeapp.generated.resources.party_chat_placeholder
import nuvio.composeapp.generated.resources.party_chat_send
import nuvio.composeapp.generated.resources.party_code_label
import nuvio.composeapp.generated.resources.party_error_ended
import nuvio.composeapp.generated.resources.party_error_network
import nuvio.composeapp.generated.resources.party_error_not_found
import nuvio.composeapp.generated.resources.party_error_rate_limited
import nuvio.composeapp.generated.resources.party_error_removed
import nuvio.composeapp.generated.resources.party_host
import nuvio.composeapp.generated.resources.party_hosted_by
import nuvio.composeapp.generated.resources.party_join_action
import nuvio.composeapp.generated.resources.party_join_description
import nuvio.composeapp.generated.resources.party_join_title
import nuvio.composeapp.generated.resources.party_leave
import nuvio.composeapp.generated.resources.party_open_seat
import nuvio.composeapp.generated.resources.party_reconnecting
import nuvio.composeapp.generated.resources.party_sign_in_required
import nuvio.composeapp.generated.resources.party_start_action
import nuvio.composeapp.generated.resources.party_start_description
import nuvio.composeapp.generated.resources.party_start_title
import nuvio.composeapp.generated.resources.party_watch_with_party
import org.jetbrains.compose.resources.stringResource

/**
 * Calium watch-room screen. Reuses the Nuvio Party shell, tabs, avatars, chat rows and
 * 220 ms route fades; the data and transport are [CaliumRoomRepository].
 *
 * Shell entry (handoff):
 * `CaliumRoomScreen(repository, initialCode, createRequest, onBack, onWatch, caliumOrigin)`.
 * `createRequest` carries the selected episode from detail/player, so the lobby can create
 * without knowing catalog types. `onWatch` receives the room detail; the player lane
 * resolves the per-member stream and binds [CaliumRoomPlayer]. `caliumOrigin` is the
 * configured API origin used to turn the relative invite path into a copyable link; without
 * it the screen copies the code instead. `createStartPositionMs` is only set by a create
 * handed over from an active player; it is stored with the new room id and account for the
 * host's first Watch launch and is never sent to the room API.
 */
@Composable
internal fun CaliumRoomScreen(
    repository: CaliumRoomRepository,
    initialCode: String,
    createRequest: CaliumRoomCreateRequest?,
    onBack: () -> Unit,
    onWatch: (CaliumRoomDetail) -> Unit,
    caliumOrigin: String? = null,
    createStartPositionMs: Long? = null,
    createAccountKey: String? = null,
) {
    val state by repository.state.collectAsStateWithLifecycle()
    var chatSelected by rememberSaveable { mutableStateOf(false) }

    // Only a player-initiated create carries an exact start. It is bound to the freshly created
    // room id and signed-in account and stays in memory for the host's first Watch launch; any
    // other room route clears a stale value.
    LaunchedEffect(state.room?.id, state.isHost, createStartPositionMs, createAccountKey) {
        val room = state.room
        val roomId = room?.id
        val accountKey = createAccountKey?.trim()?.takeIf { it.isNotEmpty() }
        val hostAccount = room != null && accountKey != null &&
            (room.hostId.trim() == accountKey || (room.hostId.isBlank() && state.isHost))
        if (createStartPositionMs == null) {
            CaliumRoomStartPositionStore.clear()
        } else if (roomId != null && hostAccount) {
            CaliumRoomStartPositionStore.remember(roomId, accountKey, createStartPositionMs)
        }
    }

    LaunchedEffect(initialCode, createRequest) {
        repository.refreshRooms()
        repository.refreshPublicRooms()
        when {
            initialCode.isNotBlank() -> repository.joinByCode(initialCode)
            createRequest != null -> repository.create(createRequest)
        }
    }

    LaunchedEffect(state.room?.id) {
        if (state.room == null) chatSelected = false
    }

    AnimatedContent(
        targetState = state.room != null,
        transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(150)) },
        modifier = Modifier.fillMaxSize(),
    ) { inRoom ->
        val room = state.room
        if (inRoom && room != null) {
            CaliumRoomContent(
                repository = repository,
                room = room,
                chatSelected = chatSelected,
                onChatSelected = { chatSelected = it },
                onBack = onBack,
                onWatch = { onWatch(room) },
                caliumOrigin = caliumOrigin,
            )
        } else {
            CaliumRoomLobby(
                repository = repository,
                createRequest = createRequest,
                onBack = onBack,
            )
        }
    }
}

@Composable
private fun CaliumRoomLobby(
    repository: CaliumRoomRepository,
    createRequest: CaliumRoomCreateRequest?,
    onBack: () -> Unit,
) {
    val state by repository.state.collectAsStateWithLifecycle()
    val lobbyState by repository.lobbyState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var code by rememberSaveable { mutableStateOf("") }

    PartyPage(onBack = onBack) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(top = 8.dp, bottom = nuvioSafeBottomPadding(24.dp)),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = stringResource(Res.string.party_start_title),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.nuvio.colors.textPrimary,
            )
            Text(
                text = stringResource(Res.string.party_start_description),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.nuvio.colors.textSecondary,
            )

            CaliumError(state.error, state.errorDetail)

            if (createRequest != null) {
                DialogButton(
                    text = stringResource(Res.string.party_start_action),
                    onClick = { scope.launch { repository.create(createRequest) } },
                    style = DialogButtonStyle.Primary,
                    enabled = !state.busy,
                )
            }

            Text(
                text = stringResource(Res.string.party_join_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.nuvio.colors.textPrimary,
            )
            Text(
                text = stringResource(Res.string.party_join_description),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.nuvio.colors.textMuted,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CaliumTextField(
                    value = code,
                    onValueChange = { value -> code = value.uppercase().filter { it.isLetterOrDigit() }.take(12) },
                    placeholder = stringResource(Res.string.party_code_label),
                    modifier = Modifier.weight(1f),
                    imeAction = ImeAction.Go,
                    onSend = {
                        if (code.isNotBlank() && !state.busy) {
                            scope.launch { repository.joinByCode(code) }
                        }
                    },
                )
                DialogButton(
                    text = stringResource(Res.string.party_join_action),
                    onClick = {
                        if (code.isNotBlank()) scope.launch { repository.joinByCode(code) }
                    },
                    style = DialogButtonStyle.Primary,
                    enabled = !state.busy && code.isNotBlank(),
                )
            }

            CaliumRoomsSection(
                title = stringResource(Res.string.calium_social_my_rooms),
                rooms = state.rooms,
                loading = state.loadingRooms,
                error = lobbyState.roomsError,
                errorDetail = lobbyState.roomsErrorDetail,
                emptyText = stringResource(Res.string.calium_social_no_rooms),
                onOpen = { room -> scope.launch { repository.openRoom(room.id) } },
                onRetry = { scope.launch { repository.refreshRooms() } },
            )

            CaliumRoomsSection(
                title = stringResource(Res.string.calium_social_public_rooms),
                rooms = state.publicRooms,
                loading = state.loadingPublicRooms,
                error = state.publicRoomsError,
                errorDetail = state.publicRoomsErrorDetail,
                emptyText = stringResource(Res.string.calium_social_no_public_rooms),
                onOpen = { room -> scope.launch { repository.openRoom(room.id) } },
                onRetry = { scope.launch { repository.refreshPublicRooms() } },
            )
        }
    }
}

@Composable
private fun CaliumRoomsSection(
    title: String,
    rooms: List<CaliumRoomSummary>,
    loading: Boolean,
    emptyText: String,
    onOpen: (CaliumRoomSummary) -> Unit,
    error: CaliumRoomError? = null,
    errorDetail: String? = null,
    onRetry: (() -> Unit)? = null,
) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.nuvio.colors.textPrimary,
    )
    when {
        loading -> Text(
            text = stringResource(Res.string.calium_social_loading),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.nuvio.colors.textMuted,
        )

        error == CaliumRoomError.Unsupported -> Text(
            text = stringResource(Res.string.calium_social_public_rooms_unavailable),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.nuvio.colors.textMuted,
        )

        error != null -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = errorDetail ?: stringResource(Res.string.calium_social_error),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.nuvio.colors.danger,
            )
            if (onRetry != null) {
                TextButton(onClick = onRetry) {
                    Text(
                        text = stringResource(Res.string.action_retry),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.nuvio.colors.textSecondary,
                    )
                }
            }
        }

        rooms.isEmpty() -> Text(
            text = emptyText,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.nuvio.colors.textMuted,
        )

        else -> rooms.forEach { room ->
            CaliumRoomRow(room) { onOpen(room) }
        }
    }
}

@Composable
private fun CaliumRoomRow(room: CaliumRoomSummary, onClick: () -> Unit) {
    val tokens = MaterialTheme.nuvio
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(tokens.colors.surfaceCard, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = room.animeName,
                style = MaterialTheme.typography.titleSmall,
                color = tokens.colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val episode = room.episodeName ?: room.episodeId
            Text(
                text = episode,
                style = MaterialTheme.typography.bodySmall,
                color = tokens.colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val host = room.host?.displayName ?: room.host?.username
            if (!host.isNullOrBlank()) {
                Text(
                    text = stringResource(Res.string.party_hosted_by, host),
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.colors.textMuted,
                    maxLines = 1,
                )
            }
        }
        Icon(
            imageVector = Icons.Rounded.People,
            contentDescription = null,
            tint = tokens.colors.textMuted,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = room.memberCount.toString(),
            style = MaterialTheme.typography.labelSmall,
            color = tokens.colors.textMuted,
        )
    }
}

@Composable
private fun CaliumRoomContent(
    repository: CaliumRoomRepository,
    room: CaliumRoomDetail,
    chatSelected: Boolean,
    onChatSelected: (Boolean) -> Unit,
    onBack: () -> Unit,
    onWatch: () -> Unit,
    caliumOrigin: String?,
) {
    val state by repository.state.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val members = remember(room.members) { room.members.map { it.toPartyMember() } }
    var inviteName by rememberSaveable { mutableStateOf("") }
    val inviteTarget = remember(caliumOrigin, state.inviteUrl, room.code) {
        caliumInviteTarget(caliumOrigin, state.inviteUrl, room.code)
    }
    val copyInvite: () -> Unit = { clipboard.setText(AnnotatedString(inviteTarget.copyValue())) }
    val invite: () -> Unit = {
        if (inviteName.isNotBlank()) {
            scope.launch { repository.invite(username = inviteName) }
        }
    }

    PartyPage(onBack = onBack) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            // PartyPage caps the room at 520.dp, so a landscape phone (2400x1080 at 420 dpi)
            // measures wide but short, about 520x350 dp, which is less than the lane's stacked
            // height. Only that short case collapses the card to one strip and docks the actions;
            // portrait and tall windows keep the stacked card and the in-lane actions.
            val compactLandscape = maxWidth > maxHeight
            // Edge to edge, the IME overlays the room instead of resizing it: Gboard in
            // landscape is ~261 dp of this 411 dp window. The strip and tabs are 128 dp of fixed
            // chrome, so the lane ends up shorter than the IME and its imePadding() has no room
            // for the composer (CP20 95-room-chat-ime). While typing in the short layout, drop
            // that chrome so the lane owns the IME-free height; it returns when the keyboard does.
            val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
            val typingInShortLayout = compactLandscape && imeVisible
            Column(modifier = Modifier.fillMaxSize()) {
                if (!typingInShortLayout) {
                    CaliumRoomSummaryCard(
                        room = room,
                        members = members,
                        reconnecting = state.connection == CaliumRoomConnection.Reconnecting ||
                            state.connection == CaliumRoomConnection.Connecting,
                        inviteTarget = inviteTarget,
                        onCopyInvite = copyInvite,
                        compact = compactLandscape,
                    )

                    Spacer(Modifier.height(if (compactLandscape) 10.dp else 14.dp))
                    PartyTabs(
                        chatSelected = chatSelected,
                        unread = 0,
                        onSelect = onChatSelected,
                    )
                    Spacer(Modifier.height(if (compactLandscape) 10.dp else 12.dp))
                }

                CaliumError(state.error, state.errorDetail)

                AnimatedContent(
                    targetState = chatSelected,
                    transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(120)) },
                    modifier = Modifier.weight(1f),
                ) { chat ->
                    if (chat) {
                        CaliumChat(
                            repository = repository,
                            messages = state.messages,
                            members = members,
                            chatSendFailed = state.chatSendFailed,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        CaliumPartyLane(
                            room = room,
                            inviteName = inviteName,
                            onInviteNameChange = { value ->
                                inviteName = value.filter { it.isLetterOrDigit() || it == '_' }.take(32)
                            },
                            onInvite = invite,
                            busy = state.busy,
                            inviteUrl = state.inviteUrl,
                            inviteTarget = inviteTarget,
                            onCopyInvite = copyInvite,
                            showActions = !compactLandscape,
                            onWatch = onWatch,
                            onLeave = { scope.launch { repository.leave() } },
                        )
                    }
                }

                // The short landscape lane cannot hold the stacked actions, so the primary action
                // docks above the safe inset as a full 48.dp target instead of being clipped.
                // While the IME is up that 68 dp would come out of the lane's IME-free height, so
                // the dock yields to the composer and returns when the keyboard closes.
                if (compactLandscape && !chatSelected && !imeVisible) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp, bottom = nuvioSafeBottomPadding(12.dp)),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        DialogButton(
                            text = stringResource(Res.string.party_watch_with_party),
                            onClick = onWatch,
                            modifier = Modifier.weight(1f),
                            style = DialogButtonStyle.Primary,
                        )
                        DialogButton(
                            text = stringResource(Res.string.party_leave),
                            onClick = { scope.launch { repository.leave() } },
                            modifier = Modifier.weight(1f),
                            style = DialogButtonStyle.Secondary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CaliumRoomSummaryCard(
    room: CaliumRoomDetail,
    members: List<PartyMember>,
    reconnecting: Boolean,
    inviteTarget: CaliumInviteTarget,
    onCopyInvite: () -> Unit,
    compact: Boolean,
) {
    val tokens = MaterialTheme.nuvio
    val episode = room.episodeName ?: room.episodeId
    if (compact) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(tokens.colors.surfaceCard, RoundedCornerShape(20.dp))
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = room.animeName,
                    style = MaterialTheme.typography.titleMedium,
                    color = tokens.colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = episode,
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (reconnecting) {
                    Text(
                        text = stringResource(Res.string.party_reconnecting),
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.colors.textMuted,
                        maxLines = 1,
                    )
                }
            }
            AvatarStack(members = members, size = 32.dp, animateIn = true)
            Text(
                text = stringResource(Res.string.party_code_label) + ": " + room.code,
                style = MaterialTheme.typography.labelMedium,
                color = tokens.colors.textSecondary,
                maxLines = 1,
            )
            CaliumCopyInviteButton(inviteTarget = inviteTarget, onCopyInvite = onCopyInvite)
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(tokens.colors.surfaceCard, RoundedCornerShape(20.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = room.animeName,
                style = MaterialTheme.typography.titleLarge,
                color = tokens.colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = episode,
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.colors.textSecondary,
            )
            if (reconnecting) {
                Text(
                    text = stringResource(Res.string.party_reconnecting),
                    style = MaterialTheme.typography.labelMedium,
                    color = tokens.colors.textMuted,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AvatarStack(members = members, size = 36.dp, animateIn = true)
                Spacer(Modifier.weight(1f))
                Text(
                    text = stringResource(Res.string.party_code_label) + ": " + room.code,
                    style = MaterialTheme.typography.labelMedium,
                    color = tokens.colors.textSecondary,
                )
                CaliumCopyInviteButton(inviteTarget = inviteTarget, onCopyInvite = onCopyInvite)
            }
        }
    }
}

@Composable
private fun CaliumCopyInviteButton(
    inviteTarget: CaliumInviteTarget,
    onCopyInvite: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    IconButton(onClick = onCopyInvite) {
        Icon(
            imageVector = Icons.Rounded.ContentCopy,
            contentDescription = when (inviteTarget) {
                is CaliumInviteTarget.Url ->
                    stringResource(Res.string.calium_social_copy_invite)
                is CaliumInviteTarget.Code ->
                    stringResource(Res.string.calium_social_copy_code)
            },
            tint = tokens.colors.textSecondary,
        )
    }
}

@Composable
private fun CaliumPartyLane(
    room: CaliumRoomDetail,
    inviteName: String,
    onInviteNameChange: (String) -> Unit,
    onInvite: () -> Unit,
    busy: Boolean,
    inviteUrl: String?,
    inviteTarget: CaliumInviteTarget,
    onCopyInvite: () -> Unit,
    showActions: Boolean,
    onWatch: () -> Unit,
    onLeave: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = nuvioSafeBottomPadding(if (showActions) 16.dp else 12.dp)),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        room.members.forEach { member ->
            CaliumMemberRow(member)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "@",
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.colors.textMuted,
            )
            CaliumTextField(
                value = inviteName,
                onValueChange = onInviteNameChange,
                placeholder = "",
                modifier = Modifier.weight(1f),
                imeAction = ImeAction.Send,
                onSend = onInvite,
            )
            DialogButton(
                text = stringResource(Res.string.party_open_seat),
                onClick = onInvite,
                style = DialogButtonStyle.Secondary,
                enabled = !busy && inviteName.isNotBlank(),
            )
        }
        if (inviteUrl != null) {
            when (val target = inviteTarget) {
                is CaliumInviteTarget.Url -> Text(
                    text = stringResource(Res.string.calium_social_copy_invite),
                    modifier = Modifier
                        .clickable { onCopyInvite() }
                        .padding(vertical = 6.dp),
                    style = MaterialTheme.typography.labelLarge,
                    color = tokens.colors.textSecondary,
                )

                is CaliumInviteTarget.Code -> Column {
                    Text(
                        text = stringResource(
                            Res.string.calium_social_invite_code,
                            target.value,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.colors.textSecondary,
                    )
                    Text(
                        text = stringResource(Res.string.calium_social_copy_code),
                        modifier = Modifier
                            .clickable { onCopyInvite() }
                            .padding(vertical = 6.dp),
                        style = MaterialTheme.typography.labelLarge,
                        color = tokens.colors.textSecondary,
                    )
                }
            }
        }
        if (showActions) {
            Spacer(Modifier.height(4.dp))
            DialogButton(
                text = stringResource(Res.string.party_watch_with_party),
                onClick = onWatch,
                style = DialogButtonStyle.Primary,
            )
            DialogButton(
                text = stringResource(Res.string.party_leave),
                onClick = onLeave,
                style = DialogButtonStyle.Secondary,
            )
        }
    }
}

@Composable
private fun CaliumMemberRow(member: CaliumRoomMember) {
    val tokens = MaterialTheme.nuvio
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PartyAvatar(
            name = member.user.displayName ?: member.user.username,
            imageUrl = member.user.avatarUrl,
            color = null,
            size = 40.dp,
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = member.user.displayName ?: member.user.username,
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "@${member.user.username}",
                style = MaterialTheme.typography.labelSmall,
                color = tokens.colors.textMuted,
            )
        }
        if (member.isHost) {
            Text(
                text = stringResource(Res.string.party_host),
                style = MaterialTheme.typography.labelSmall,
                color = tokens.colors.textSecondary,
            )
        }
    }
}

@Composable
private fun CaliumChat(
    repository: CaliumRoomRepository,
    messages: List<CaliumRoomChat>,
    members: List<PartyMember>,
    chatSendFailed: Boolean,
    modifier: Modifier = Modifier,
) {
    ResizeForKeyboard()
    val tokens = MaterialTheme.nuvio
    val scope = rememberCoroutineScope()
    var draft by remember { mutableStateOf("") }
    val rows = remember(messages, members) {
        partyChatRows(
            messages.map { chat ->
                PartyChatMessage(
                    key = chat.id,
                    id = null,
                    memberId = chat.userId,
                    name = members.firstOrNull { it.id == chat.userId }?.displayName.orEmpty(),
                    avatarUrl = members.firstOrNull { it.id == chat.userId }?.avatarUrl,
                    avatarColor = null,
                    body = chat.text,
                    sentAt = chat.sentAtMs,
                    mine = chat.mine,
                    status = if (chat.failed) PartyChatStatus.Failed else PartyChatStatus.Sent,
                )
            },
        ).asReversed()
    }

    Column(modifier = modifier.imePadding()) {
        // With the keyboard open the IME inset already covers the system bar; otherwise the
        // composer keeps clear of the navigation/gesture inset, matching the room lanes.
        val keyboardOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0
        BoxWithConstraints(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            if (rows.isEmpty()) {
                // The compact landscape IME state leaves a strip of history next to the composer;
                // the two-line empty copy would only be clipped there, so it is left out.
                if (maxHeight >= 72.dp) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = stringResource(Res.string.party_chat_empty_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = tokens.colors.textPrimary,
                        )
                        Text(
                            text = stringResource(Res.string.party_chat_empty_message),
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.colors.textMuted,
                        )
                    }
                }
            } else {
                LazyColumn(
                    reverseLayout = true,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(rows, key = { it.message.key }) { row ->
                        MessageRow(
                            row = row,
                            members = members,
                            bubbleWidth = 280.dp,
                        )
                    }
                }
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    top = 8.dp,
                    bottom = if (keyboardOpen) 8.dp else nuvioSafeBottomPadding(12.dp),
                ),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CaliumTextField(
                value = draft,
                onValueChange = { draft = it.take(500) },
                placeholder = stringResource(Res.string.party_chat_placeholder),
                modifier = Modifier.weight(1f),
                imeAction = ImeAction.Send,
                onSend = {
                    if (draft.isNotBlank()) {
                        val body = draft
                        draft = ""
                        scope.launch { repository.sendChat(body) }
                    }
                },
            )
            IconButton(
                enabled = draft.isNotBlank(),
                onClick = {
                    val body = draft
                    draft = ""
                    scope.launch { repository.sendChat(body) }
                },
            ) {
                Icon(
                    imageVector = Icons.Rounded.Send,
                    contentDescription = stringResource(Res.string.party_chat_send),
                    tint = if (draft.isNotBlank()) tokens.colors.accent else tokens.colors.textMuted,
                )
            }
        }
        if (chatSendFailed) {
            Text(
                text = stringResource(Res.string.calium_social_chat_send_failed),
                modifier = Modifier.padding(top = 4.dp),
                style = MaterialTheme.typography.labelSmall,
                color = tokens.colors.danger,
            )
        }
    }
}

@Composable
internal fun CaliumTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    imeAction: ImeAction,
    onSend: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier
            .heightIn(min = 44.dp)
            .background(tokens.colors.surfaceCard, RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = tokens.colors.textPrimary),
        cursorBrush = SolidColor(tokens.colors.accent),
        keyboardOptions = KeyboardOptions(imeAction = imeAction),
        keyboardActions = KeyboardActions(
            onSend = { onSend() },
            onGo = { onSend() },
            onSearch = { onSend() },
        ),
        singleLine = true,
        decorationBox = { inner ->
            Box {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.colors.textMuted,
                    )
                }
                inner()
            }
        },
    )
}

@Composable
private fun CaliumError(error: CaliumRoomError?, detail: String?) {
    if (error == null) return
    val tokens = MaterialTheme.nuvio
    Text(
        text = caliumErrorText(error, detail),
        style = MaterialTheme.typography.bodySmall,
        color = tokens.colors.danger,
    )
}

@Composable
private fun caliumErrorText(error: CaliumRoomError, detail: String?): String = when (error) {
    CaliumRoomError.Unauthorized -> stringResource(Res.string.party_sign_in_required)
    CaliumRoomError.NotFound -> stringResource(Res.string.party_error_not_found)
    CaliumRoomError.Forbidden -> stringResource(Res.string.party_error_removed)
    CaliumRoomError.Ended -> stringResource(Res.string.party_error_ended)
    CaliumRoomError.RateLimited -> stringResource(Res.string.party_error_rate_limited)
    CaliumRoomError.Network -> stringResource(Res.string.party_error_network)
    CaliumRoomError.Unsupported -> stringResource(Res.string.calium_social_public_rooms_unavailable)
    else -> detail ?: stringResource(Res.string.party_error_network)
}

private fun CaliumRoomMember.toPartyMember(): PartyMember = PartyMember(
    id = userId,
    displayName = user.displayName ?: user.username,
    avatarUrl = user.avatarUrl,
    avatarColor = null,
)

private fun CaliumInviteTarget.copyValue(): String = when (this) {
    is CaliumInviteTarget.Url -> value
    is CaliumInviteTarget.Code -> value
}
