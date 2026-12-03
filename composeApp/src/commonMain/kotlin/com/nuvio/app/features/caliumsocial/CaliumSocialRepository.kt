package com.nuvio.app.features.caliumsocial

import com.nuvio.app.features.caliumclips.CaliumClip
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Friends, pending follow requests and notifications for the Calium social entry.
 *
 * Loads are independent: one failing endpoint does not wipe the other lists, so the entry
 * can show friends while notifications are offline. `loading` covers the combined refresh;
 * `busy` covers actions. Errors carry a typed [CaliumRoomError] so the UI can localise them.
 */
internal class CaliumSocialRepository(
    private val api: CaliumSocialApi,
) {
    private val _state = MutableStateFlow(CaliumSocialUiState())
    val state: StateFlow<CaliumSocialUiState> = _state.asStateFlow()

    private val _profileState = MutableStateFlow(CaliumProfileUiState())
    val profileState: StateFlow<CaliumProfileUiState> = _profileState.asStateFlow()

    private val _publicListState = MutableStateFlow(CaliumPublicListUiState())
    val publicListState: StateFlow<CaliumPublicListUiState> = _publicListState.asStateFlow()

    private val searchLock = Mutex()
    private var searchVersion = 0L

    private val profileLock = Mutex()
    private var profileVersion = 0L

    private val publicListLock = Mutex()
    private var publicListVersion = 0L

    fun clearError() {
        _state.update { it.copy(error = null, errorDetail = null) }
    }

    suspend fun refresh() {
        _state.update { it.copy(loading = true, error = null, errorDetail = null) }
        var firstError: Throwable? = null
        coroutineScope {
            // Mutual friends plus the people the caller follows, merged like the original app.
            val friends = async { runCatching { api.friendsAndFollowing() } }
            val requests = async { runCatching { api.requests() } }
            val notifications = async { runCatching { api.notifications() } }

            val friendsResult = friends.await()
            val requestsResult = requests.await()
            val notificationsResult = notifications.await()

            firstError = friendsResult.exceptionOrNull()
                ?: requestsResult.exceptionOrNull()
                ?: notificationsResult.exceptionOrNull()

            _state.update { current ->
                current.copy(
                    friends = friendsResult.getOrNull() ?: current.friends,
                    requests = requestsResult.getOrNull() ?: current.requests,
                    notifications = notificationsResult.getOrNull()?.items ?: current.notifications,
                    unreadCount = notificationsResult.getOrNull()?.unreadCount ?: current.unreadCount,
                    loading = false,
                    error = firstError?.toCaliumRoomError(),
                    errorDetail = firstError?.toCaliumRoomDetail("Sosyal veriler yüklenemedi."),
                )
            }
        }
    }

    suspend fun search(query: String) {
        val trimmed = query.trim()
        val version = searchLock.withLock { ++searchVersion }
        if (trimmed.length < 2) {
            _state.update {
                it.copy(
                    searchResults = emptyList(),
                    searching = false,
                    completedSearchQuery = null,
                    error = null,
                    errorDetail = null,
                )
            }
            return
        }
        _state.update {
            it.copy(
                searchResults = emptyList(),
                searching = true,
                completedSearchQuery = null,
                error = null,
                errorDetail = null,
            )
        }
        try {
            val users = api.search(trimmed)
            if (!isCurrentSearch(version)) return
            _state.update {
                it.copy(
                    searchResults = users,
                    searching = false,
                    completedSearchQuery = trimmed,
                )
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            if (!isCurrentSearch(version)) return
            _state.update {
                it.copy(
                    searchResults = emptyList(),
                    searching = false,
                    completedSearchQuery = null,
                    error = error.toCaliumRoomError(),
                    errorDetail = error.toCaliumRoomDetail("Kullanıcı aranamadı."),
                )
            }
        }
    }

    private suspend fun isCurrentSearch(version: Long): Boolean =
        searchLock.withLock { version == searchVersion }

    suspend fun follow(user: CaliumSocialUser): Boolean = mutate("Takip edilemedi.") {
        val status = api.follow(user.username)
        _state.update { current ->
            current.copy(
                searchResults = current.searchResults.map {
                    if (it.id == user.id) it.copy(followStatus = status.name.lowercase()) else it
                },
            )
        }
        true
    }

    suspend fun unfollow(user: CaliumSocialUser): Boolean = mutate("Takipten çıkılamadı.") {
        api.unfollow(user.username)
        _state.update { current ->
            current.copy(
                friends = current.friends.filterNot { it.id == user.id },
                searchResults = current.searchResults.map {
                    if (it.id == user.id) it.copy(followStatus = "none") else it
                },
            )
        }
        true
    }

    suspend fun respondToRequest(request: CaliumFollowRequest, accept: Boolean): Boolean =
        mutate(if (accept) "İstek kabul edilemedi." else "İstek reddedilemedi.") {
            api.respondToRequest(request.requester.username, accept)
            _state.update { current ->
                current.copy(
                    requests = current.requests.filterNot { it.id == request.id },
                    friends = if (accept) {
                        (current.friends + request.requester).distinctBy { it.id }
                    } else {
                        current.friends
                    },
                )
            }
            true
        }

    suspend fun markAllNotificationsRead(): Boolean = mutate("Bildirimler işaretlenemedi.") {
        api.markAllNotificationsRead()
        _state.update { current ->
            current.copy(
                unreadCount = 0,
                notifications = current.notifications.map {
                    if (it.readAt == null) it.copy(readAt = "read") else it
                },
            )
        }
        true
    }

    suspend fun markNotificationRead(notification: CaliumNotification): Boolean {
        if (!notification.unread) return true
        return mutate("Bildirim işaretlenemedi.") {
            api.markNotificationsRead(listOf(notification.id))
            _state.update { current ->
                val updated = current.notifications.map {
                    if (it.id == notification.id) it.copy(readAt = "read") else it
                }
                current.copy(
                    notifications = updated,
                    unreadCount = updated.count { it.unread },
                )
            }
            true
        }
    }

    /**
     * Permanently deletes every notification (`DELETE /api/notifications`). The caller is
     * expected to show the confirmation dialog first; the endpoint cannot be undone.
     */
    suspend fun clearAllNotifications(): Boolean = mutate("Bildirimler temizlenemedi.") {
        api.clearAllNotifications()
        _state.update { it.copy(notifications = emptyList(), unreadCount = 0) }
        true
    }

    fun clearProfileError() {
        _profileState.update { it.copy(error = null, errorDetail = null, commentsError = null) }
    }

    /**
     * Loads `GET /api/users/{username}` and then the first comments page.
     *
     * A blank [username], or `me` / `@me`, resolves the signed-in account via `/api/auth/me`
     * (the profile route has no `me` alias). A comment failure stays inline in
     * [CaliumProfileUiState.commentsError] and never hides a profile that loaded.
     */
    suspend fun loadProfile(username: String?) {
        val version = profileLock.withLock { ++profileVersion }
        _profileState.value = CaliumProfileUiState(loading = true, username = username.orEmpty())
        try {
            val requested = username?.trim()?.takeIf { it.isNotEmpty() }
            val resolved = if (requested == null || requested == "me" || requested == "@me") {
                api.currentUsername()
            } else {
                requested
            }
            if (!isCurrentProfile(version)) return
            val profile = api.profile(resolved)
            if (!isCurrentProfile(version)) return
            _profileState.update {
                it.copy(
                    username = resolved,
                    profile = profile,
                    loading = false,
                    error = null,
                    errorDetail = null,
                )
            }
            coroutineScope {
                launch { resolveProfileListLikes(profile, version) }
                loadFirstProfileComments(resolved, version)
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            if (!isCurrentProfile(version)) return
            _profileState.update {
                it.copy(
                    loading = false,
                    error = error.toCaliumRoomError(),
                    errorDetail = error.toCaliumRoomDetail("Profil yüklenemedi."),
                )
            }
        }
    }

    fun onProfileClipChanged(clip: CaliumClip, removed: Boolean) {
        _profileState.update { state ->
            val profile = state.profile ?: return@update state
            if (!profile.isOwner) return@update state
            val clips = profile.clips.mapNotNull { current ->
                when {
                    current.id != clip.id -> current
                    removed -> null
                    else -> current.copy(isPublic = !clip.isPublic)
                }
            }
            state.copy(profile = profile.copy(clips = clips))
        }
    }

    suspend fun refreshProfile() {
        val username = _profileState.value.username.takeIf { it.isNotBlank() }
            ?: _profileState.value.profile?.username
        loadProfile(username)
    }

    suspend fun loadMoreProfileComments() {
        val current = _profileState.value
        val cursor = current.nextCursor ?: return
        if (current.loadingMoreComments || current.profile == null) return
        val version = profileLock.withLock { profileVersion }
        if (current.username.isBlank()) return
        _profileState.update { it.copy(loadingMoreComments = true, commentsError = null) }
        try {
            val page = api.profileComments(current.username, cursor)
            if (!isCurrentProfile(version)) return
            _profileState.update { state ->
                val known = state.comments.mapTo(HashSet()) { it.id }
                state.copy(
                    comments = state.comments + page.comments.filterNot { it.id in known },
                    nextCursor = page.nextCursor,
                    commentsVisible = page.visible,
                    loadingMoreComments = false,
                )
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            if (!isCurrentProfile(version)) return
            _profileState.update {
                it.copy(
                    loadingMoreComments = false,
                    commentsError = error.toCaliumRoomDetail("Yorumlar yüklenemedi."),
                )
            }
        }
    }

    /**
     * Follow, cancel the pending request, or unfollow through the same
     * `POST|DELETE /api/users/{username}/follow` contract. The follower count is adjusted only
     * when the relation actually enters or leaves `following`; a private-account request does
     * not change the count.
     */
    suspend fun toggleProfileFollow(): Boolean {
        val current = _profileState.value
        val profile = current.profile ?: return false
        if (profile.isOwner) return false
        val username = profile.username.trim().takeIf { it.isNotEmpty() } ?: return false
        return mutateProfile("Takip işlemi başarısız.") {
            val wasFollowing = profile.followStatus == CaliumFollowState.Following
            val wasRequested = profile.followStatus == CaliumFollowState.Requested
            val result = if (wasFollowing || wasRequested) {
                api.unfollow(username)
                CaliumFollowState.None
            } else {
                api.follow(username)
            }
            val delta = when {
                wasFollowing && result != CaliumFollowState.Following -> -1
                !wasFollowing && result == CaliumFollowState.Following -> 1
                else -> 0
            }
            _profileState.update { state ->
                val loaded = state.profile ?: return@update state
                if (loaded.username != username) return@update state
                state.copy(
                    profile = loaded.copy(
                        followStatus = result,
                        user = loaded.user.copy(
                            count = loaded.user.count.copy(
                                followers = (loaded.user.count.followers + delta).coerceAtLeast(0),
                            ),
                        ),
                    ),
                )
            }
            true
        }
    }

    /**
     * Toggles `POST|DELETE /api/lists/{id}/like` for a list shown on the profile.
     *
     * The profile route does not report the viewer like state, so the first toggle resolves it
     * through `GET /api/lists/{id}` before deciding which method to send. The count is updated
     * only for a known transition, so an idempotent server response cannot drift it.
     */
    suspend fun toggleProfileListLike(listId: String): Boolean {
        val current = _profileState.value
        val list = current.profile?.lists?.firstOrNull { it.id == listId } ?: return false
        if (current.likeBusyListId != null) return false
        _profileState.update {
            it.copy(likeBusyListId = listId, error = null, errorDetail = null)
        }
        return try {
            val resolved = list.liked ?: api.listDetail(listId).liked
            val liked = api.setListLiked(listId, !resolved)
            val delta = when {
                liked && !resolved -> 1
                !liked && resolved -> -1
                else -> 0
            }
            _profileState.update { state ->
                val loaded = state.profile
                if (loaded == null || loaded.username != current.username) {
                    state.copy(likeBusyListId = null)
                } else {
                    state.copy(
                        profile = loaded.copy(
                            lists = loaded.lists.map { row ->
                                if (row.id == listId) row.withLike(liked, row.likeCount + delta) else row
                            },
                        ),
                        likeBusyListId = null,
                    )
                }
            }
            true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            _profileState.update {
                it.copy(
                    likeBusyListId = null,
                    error = error.toCaliumRoomError(),
                    errorDetail = error.toCaliumRoomDetail("Liste beğenisi güncellenemedi."),
                )
            }
            false
        }
    }

    /**
     * Loads one list via `GET /api/lists/{id}`.
     *
     * The version fence is keyed by [listId] as well as the request generation: a slow response
     * for list A can never populate a route that has already moved to list B. Private lists are
     * owner-gated by the server (403), which becomes [CaliumRoomError.Forbidden] without any item
     * content; the UI renders the localized private state from that typed error.
     */
    suspend fun loadPublicList(listId: String) {
        val key = listId.trim()
        val version = publicListLock.withLock { ++publicListVersion }
        _publicListState.value = CaliumPublicListUiState(listId = key, loading = true)
        if (key.isEmpty()) {
            _publicListState.value = CaliumPublicListUiState(
                listId = key,
                loading = false,
                error = CaliumRoomError.NotFound,
                errorDetail = "Liste bulunamadı.",
            )
            return
        }
        try {
            val detail = api.listDetail(key)
            if (!isCurrentPublicList(version, key)) return
            _publicListState.update {
                it.copy(
                    detail = detail,
                    loading = false,
                    error = null,
                    errorDetail = null,
                )
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            if (!isCurrentPublicList(version, key)) return
            _publicListState.update {
                it.copy(
                    detail = null,
                    loading = false,
                    error = error.toCaliumRoomError(),
                    errorDetail = error.toCaliumRoomDetail("Liste yüklenemedi."),
                )
            }
        }
    }

    suspend fun refreshPublicList() {
        val listId = _publicListState.value.listId
        if (listId.isNotBlank()) loadPublicList(listId)
    }

    /**
     * Toggles `POST|DELETE /api/lists/{id}/like` for the loaded public list.
     *
     * Owner lists return `false` without a request: the server allows the call, but liking your
     * own list is not a meaningful action and the screen hides the control for owners.
     */
    suspend fun togglePublicListLike(): Boolean {
        val current = _publicListState.value
        val detail = current.detail ?: return false
        if (detail.isOwner) return false
        val listId = current.listId.takeIf { it.isNotBlank() } ?: return false
        val version = publicListLock.withLock { publicListVersion }
        _publicListState.update {
            it.copy(busy = true, error = null, errorDetail = null)
        }
        return try {
            val target = !detail.liked
            val liked = api.setListLiked(listId, target)
            if (!isCurrentPublicList(version, listId)) {
                false
            } else {
                val delta = when {
                    liked && !detail.liked -> 1
                    !liked && detail.liked -> -1
                    else -> 0
                }
                _publicListState.update { state ->
                    val loaded = state.detail
                    if (loaded == null || state.listId != listId) {
                        state.copy(busy = false)
                    } else {
                        state.copy(
                            busy = false,
                            detail = loaded.copy(
                                liked = liked,
                                list = loaded.list.copy(
                                    count = CaliumProfileListCount(
                                        items = loaded.list.itemCount,
                                        likes = (loaded.list.likeCount + delta).coerceAtLeast(0),
                                    ),
                                ),
                            ),
                        )
                    }
                }
                true
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            if (isCurrentPublicList(version, listId)) {
                _publicListState.update {
                    it.copy(
                        busy = false,
                        error = error.toCaliumRoomError(),
                        errorDetail = error.toCaliumRoomDetail("Liste beğenisi güncellenemedi."),
                    )
                }
            }
            false
        }
    }

    private suspend fun isCurrentPublicList(version: Long, listId: String): Boolean =
        publicListLock.withLock {
            version == publicListVersion && _publicListState.value.listId == listId
        }

    /**
     * The profile route does not include the viewer like state, so resolve it from
     * `GET /api/lists/{id}` for the first [MAX_PROFILE_LIKE_PROBES] public lists. A failed probe
     * leaves that row unknown and its like button will resolve on demand instead.
     */
    private suspend fun resolveProfileListLikes(profile: CaliumProfile, version: Long) {
        if (profile.isOwner || profile.lists.isEmpty()) return
        val targets = profile.lists.filter { it.liked == null }.take(MAX_PROFILE_LIKE_PROBES)
        if (targets.isEmpty()) return
        val resolved = coroutineScope {
            targets.map { list ->
                async {
                    val detail = try {
                        api.listDetail(list.id)
                    } catch (cancellation: CancellationException) {
                        throw cancellation
                    } catch (_: Throwable) {
                        null
                    }
                    list.id to detail
                }
            }.map { it.await() }
        }
        if (!isCurrentProfile(version)) return
        val byId = resolved.mapNotNull { (id, detail) -> detail?.let { id to it } }.toMap()
        if (byId.isEmpty()) return
        _profileState.update { state ->
            val loaded = state.profile ?: return@update state
            if (loaded.username != profile.username) return@update state
            state.copy(
                profile = loaded.copy(
                    lists = loaded.lists.map { row ->
                        val detail = byId[row.id] ?: return@map row
                        row.copy(
                            liked = detail.liked,
                            count = CaliumProfileListCount(
                                items = row.itemCount,
                                likes = detail.list.likeCount,
                            ),
                        )
                    },
                ),
            )
        }
    }

    private suspend fun loadFirstProfileComments(username: String, version: Long) {
        try {
            val page = api.profileComments(username)
            if (!isCurrentProfile(version)) return
            _profileState.update {
                it.copy(
                    comments = page.comments,
                    nextCursor = page.nextCursor,
                    commentsVisible = page.visible,
                    commentsError = null,
                )
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            if (!isCurrentProfile(version)) return
            _profileState.update {
                it.copy(
                    comments = emptyList(),
                    nextCursor = null,
                    commentsError = error.toCaliumRoomDetail("Yorumlar yüklenemedi."),
                )
            }
        }
    }

    private suspend fun isCurrentProfile(version: Long): Boolean =
        profileLock.withLock { version == profileVersion }

    private suspend fun mutateProfile(fallback: String, block: suspend () -> Boolean): Boolean {
        _profileState.update { it.copy(busy = true, error = null, errorDetail = null) }
        return try {
            val result = block()
            _profileState.update { it.copy(busy = false) }
            result
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            _profileState.update {
                it.copy(
                    busy = false,
                    error = error.toCaliumRoomError(),
                    errorDetail = error.toCaliumRoomDetail(fallback),
                )
            }
            false
        }
    }

    private suspend fun mutate(fallback: String, block: suspend () -> Boolean): Boolean {
        _state.update { it.copy(busy = true, error = null, errorDetail = null) }
        return try {
            val result = block()
            _state.update { it.copy(busy = false) }
            result
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            _state.update {
                it.copy(
                    busy = false,
                    error = error.toCaliumRoomError(),
                    errorDetail = error.toCaliumRoomDetail(fallback),
                )
            }
            false
        }
    }

    private companion object {
        /** Bounds the profile like-state probes so a large list collection cannot fan out. */
        const val MAX_PROFILE_LIKE_PROBES = 20
    }
}
