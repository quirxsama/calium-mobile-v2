package com.nuvio.app.features.party

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.time.EpisodeReleaseDatePlatform
import com.nuvio.app.core.ui.NuvioScreen
import com.nuvio.app.core.ui.SkeletonBlock
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioConsumePointerEvents
import com.nuvio.app.features.caliumsocial.CaliumClearNotificationsDialog
import com.nuvio.app.features.caliumsocial.CaliumNotification
import com.nuvio.app.features.caliumsocial.CaliumRoomRepository
import com.nuvio.app.features.caliumsocial.CaliumRoomUiState
import com.nuvio.app.features.caliumsocial.CaliumSocialGuestScreen
import com.nuvio.app.features.caliumsocial.CaliumSocialHubHeaderBar
import com.nuvio.app.features.caliumsocial.CaliumSocialHubSegment
import com.nuvio.app.features.caliumsocial.CaliumSocialHubWidth
import com.nuvio.app.features.caliumsocial.CaliumSocialInlineError
import com.nuvio.app.features.caliumsocial.CaliumSocialRefreshBar
import com.nuvio.app.features.caliumsocial.CaliumSocialRepository
import com.nuvio.app.features.caliumsocial.CaliumSocialSegmentBar
import com.nuvio.app.features.caliumsocial.CaliumSocialSkeletonRow
import com.nuvio.app.features.caliumsocial.CaliumSocialTogetherSkeleton
import com.nuvio.app.features.caliumsocial.caliumActivitySection
import com.nuvio.app.features.caliumsocial.caliumFriendsSection
import com.nuvio.app.features.caliumsocial.caliumSocialErrorText
import com.nuvio.app.features.caliumsocial.caliumTogetherSection
import com.nuvio.app.features.caliumsocial.isActiveCaliumRoom
import kotlinx.coroutines.launch

/**
 * Calium social hub: user search, merged friends/following, follow requests, day-grouped
 * notifications and the Together block (active room, public-room rail, code join).
 *
 * Entry points:
 * - Root tab (`onBack = null`): the navbar stays visible and [NuvioScreen] supplies the
 *   bottom-navigation padding. Pass [roomRepository] so Together reads real room state.
 * - Pushed route (legacy `CaliumSocialRoute`): keep passing [onBack]; every new parameter has a
 *   default, so existing call sites compile unchanged.
 *
 * Guest mode composes only [CaliumSocialGuestScreen] when no session repository is supplied;
 * no social or room request is started before sign-in.
 *
 * [refreshSignal] is the shell's "refreshed or re-selected" counter: every change re-runs the
 * social refresh and scrolls the hub to the top. [initialSegment] lets a deep link open Activity
 * directly. [scrollToTopRequests] is a separate monotonic shortcut that selects Activity and
 * scrolls to its top, where follow requests are rendered first. [onCreateRoom] must open the
 * shell's real title/episode picker; the hub never creates a room from placeholder title data.
 */
@Composable
internal fun CaliumSocialScreen(
    repository: CaliumSocialRepository? = null,
    onBack: (() -> Unit)? = null,
    onOpenRooms: () -> Unit = {},
    onJoinRoom: (String) -> Unit = {},
    openProfile: ((String) -> Unit)? = null,
    roomRepository: CaliumRoomRepository? = null,
    roomState: CaliumRoomUiState? = null,
    onSignIn: () -> Unit = {},
    initialSegment: CaliumSocialHubSegment = CaliumSocialHubSegment.Friends,
    refreshSignal: Int = 0,
    onCreateRoom: (() -> Unit)? = null,
    scrollToTopRequests: Int = 0,
) {
    if (repository == null) {
        CaliumSocialGuestScreen(onBack = onBack, onSignIn = onSignIn)
        return
    }
    val socialRepository = repository

    val state by socialRepository.state.collectAsStateWithLifecycle()
    val collectedRoomState = if (roomRepository != null) {
        roomRepository.state.collectAsStateWithLifecycle().value
    } else {
        null
    }
    val effectiveRoomState = collectedRoomState ?: roomState

    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val searchFocus = remember { FocusRequester() }

    var segmentIndex by rememberSaveable(initialSegment) {
        mutableStateOf(initialSegment.ordinal)
    }
    var query by rememberSaveable { mutableStateOf("") }
    var showClearNotifications by rememberSaveable { mutableStateOf(false) }
    var hasSettled by remember { mutableStateOf(false) }
    var pendingRequestId by remember { mutableStateOf<String?>(null) }
    var searchFocusSignal by remember { mutableIntStateOf(0) }
    var roomsRequestStarted by remember {
        mutableStateOf(
            roomRepository == null || effectiveRoomState?.let {
                it.publicRooms.isNotEmpty() || it.publicRoomsError != null
            } == true,
        )
    }

    val segment = CaliumSocialHubSegment.entries[
        segmentIndex.coerceIn(0, CaliumSocialHubSegment.entries.lastIndex),
    ]
    val initialLoading = !hasSettled && !state.hasContent
    val todayIsoDate = remember(state.notifications.size) {
        EpisodeReleaseDatePlatform.localIsoDateAtEpochMs(
            EpisodeReleaseDatePlatform.nowEpochMs(),
        ).orEmpty()
    }

    LaunchedEffect(refreshSignal) {
        if (refreshSignal != 0) listState.scrollToItem(0)
        socialRepository.refresh()
        hasSettled = true
    }

    // Discovery is the hub's own concern; a lobby failure is not a social-data failure.
    LaunchedEffect(roomRepository, refreshSignal) {
        val rooms = roomRepository ?: return@LaunchedEffect
        if (rooms.state.value.room.isActiveCaliumRoom()) return@LaunchedEffect
        roomsRequestStarted = true
        rooms.refreshPublicRooms()
    }

    LaunchedEffect(effectiveRoomState?.loadingPublicRooms) {
        if (effectiveRoomState?.loadingPublicRooms == true) roomsRequestStarted = true
    }

    // Monotonic shortcut from the shell: select Activity and scroll to its top, where requests
    // are rendered first. Kept separate from refreshSignal so an ordinary reselect does not jump
    // the user out of Friends.
    LaunchedEffect(scrollToTopRequests) {
        if (scrollToTopRequests > 0) {
            segmentIndex = CaliumSocialHubSegment.Activity.ordinal
            listState.scrollToItem(0)
        }
    }

    val clearError = if (showClearNotifications && state.error != null) {
        state.error?.let { caliumSocialErrorText(it) }
    } else {
        null
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val screenWidth = this.maxWidth
        NuvioScreen(
            listState = listState,
            horizontalPadding = 0.dp,
            modifier = Modifier.fillMaxSize(),
        ) {
            stickyHeader(key = "social_header") {
                CaliumSocialHubHeaderBar(
                    maxWidth = screenWidth,
                    onBack = onBack,
                    onSearch = {
                        segmentIndex = CaliumSocialHubSegment.Friends.ordinal
                        searchFocusSignal += 1
                    },
                    onRefresh = { scope.launch { socialRepository.refresh() } },
                )
            }

            if (initialLoading) {
                item(key = "initial_together_skeleton") {
                    CaliumSocialHubWidth(maxWidth = screenWidth) {
                        CaliumSocialTogetherSkeleton()
                    }
                }
                item(key = "initial_segment_skeleton") {
                    CaliumSocialHubWidth(maxWidth = screenWidth) {
                        SkeletonBlock(
                            modifier = Modifier.fillMaxWidth(),
                            height = 48.dp,
                            cornerRadius = 24.dp,
                        )
                    }
                }
                items(count = 4, key = { "initial_row_$it" }) {
                    CaliumSocialHubWidth(maxWidth = screenWidth) {
                        CaliumSocialSkeletonRow()
                    }
                }
                return@NuvioScreen
            }

            caliumTogetherSection(
                maxWidth = screenWidth,
                roomState = effectiveRoomState,
                roomsRequested = roomsRequestStarted,
                onOpenRooms = onOpenRooms,
                onJoinRoom = onJoinRoom,
                onJoinCode = { code ->
                    val rooms = roomRepository
                    if (rooms != null) {
                        scope.launch {
                            if (rooms.joinByCode(code)) onOpenRooms()
                        }
                    } else {
                        onJoinRoom(code)
                    }
                },
                onCreateRoom = onCreateRoom,
                onRetryRooms = {
                    val rooms = roomRepository
                    if (rooms != null) {
                        scope.launch { rooms.refreshPublicRooms() }
                    } else {
                        onOpenRooms()
                    }
                },
            )

            stickyHeader(key = "social_segments") {
                Box(modifier = Modifier.fillMaxWidth()) {
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .background(MaterialTheme.nuvio.colors.background)
                            .nuvioConsumePointerEvents(),
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        CaliumSocialHubWidth(maxWidth = screenWidth) {
                            CaliumSocialSegmentBar(
                                selected = segment,
                                friendsCount = state.friends.size,
                                activityCount = state.unreadCount,
                                onSelect = { selected ->
                                    segmentIndex = selected.ordinal
                                },
                            )
                        }
                        CaliumSocialRefreshBar(
                            visible = state.loading,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
            }

            val socialError = state.error
            if (socialError != null) {
                item(key = "social_error") {
                    CaliumSocialHubWidth(maxWidth = screenWidth) {
                        CaliumSocialInlineError(
                            message = caliumSocialErrorText(socialError),
                            retryEnabled = !state.loading,
                            onRetry = {
                                scope.launch {
                                    if (segment == CaliumSocialHubSegment.Friends &&
                                        query.trim().length >= 2
                                    ) {
                                        socialRepository.search(query)
                                    } else {
                                        socialRepository.refresh()
                                    }
                                }
                            },
                        )
                    }
                }
            }

            when (segment) {
                CaliumSocialHubSegment.Friends -> caliumFriendsSection(
                    maxWidth = screenWidth,
                    state = state,
                    query = query,
                    onQueryChange = { query = it },
                    onSearch = { scope.launch { socialRepository.search(query) } },
                    onFollow = { user -> scope.launch { socialRepository.follow(user) } },
                    onUnfollow = { user -> scope.launch { socialRepository.unfollow(user) } },
                    openProfile = openProfile,
                    searchFocus = searchFocus,
                    searchFocusSignal = searchFocusSignal,
                    initialLoading = initialLoading,
                )

                CaliumSocialHubSegment.Activity -> caliumActivitySection(
                    maxWidth = screenWidth,
                    state = state,
                    todayIsoDate = todayIsoDate,
                    initialLoading = initialLoading,
                    pendingRequestId = pendingRequestId,
                    onRespond = { request, accept ->
                        pendingRequestId = request.id
                        scope.launch {
                            try {
                                socialRepository.respondToRequest(request, accept)
                            } finally {
                                pendingRequestId = null
                            }
                        }
                    },
                    onMarkAllRead = { scope.launch { socialRepository.markAllNotificationsRead() } },
                    onRequestClearAll = {
                        socialRepository.clearError()
                        showClearNotifications = true
                    },
                    onOpenNotification = { notification ->
                        scope.launch {
                            socialRepository.markNotificationRead(notification)
                            val code = notification.payloadString("roomCode")
                            if (notification.isRoomInvite() && !code.isNullOrBlank()) {
                                onJoinRoom(code)
                            }
                        }
                    },
                )
            }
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
                if (socialRepository.clearAllNotifications()) showClearNotifications = false
            }
        },
    )
}

private fun CaliumNotification.isRoomInvite(): Boolean =
    type == "invite" || type == "offline_invite"
