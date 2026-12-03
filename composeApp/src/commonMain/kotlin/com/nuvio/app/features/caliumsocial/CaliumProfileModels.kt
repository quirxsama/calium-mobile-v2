package com.nuvio.app.features.caliumsocial

import com.nuvio.app.features.caliumclips.CaliumClip
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Public profile wire models for `GET /api/users/{username}`,
 * `GET /api/users/{username}/comments`, `GET /api/lists/{id}` and
 * `POST|DELETE /api/lists/{id}/like`.
 *
 * Shapes are taken from `Calium/src/app/api/users/[username]/route.ts`,
 * `Calium/src/app/api/users/[username]/comments/route.ts`,
 * `Calium/src/app/api/lists/[id]/route.ts`, `.../like/route.ts` and
 * `Calium/src/lib/comments/service.ts`. Every optional field has a default so a partial or
 * older response never fails the whole screen.
 */
@Serializable
internal data class CaliumProfileEnvelope(
    val success: Boolean = false,
    val user: CaliumProfileUser? = null,
    val isOwner: Boolean = false,
    val followStatus: String? = null,
    val lists: List<CaliumProfileList> = emptyList(),
    val recentHistory: List<CaliumProfileHistoryItem> = emptyList(),
    val clips: List<CaliumClip> = emptyList(),
    val historyVisible: Boolean = false,
    val restricted: Boolean = false,
    val error: String? = null,
)

@Serializable
internal data class CaliumProfileUser(
    val id: String = "",
    val username: String = "",
    val displayName: String? = null,
    val avatarUrl: String? = null,
    val bio: String? = null,
    val profilePublic: Boolean = true,
    val listsPublic: Boolean = true,
    val historyPublic: Boolean = true,
    val commentsPublic: Boolean = true,
    val isPrivate: Boolean = false,
    val createdAt: String? = null,
    @SerialName("_count") val count: CaliumProfileCount = CaliumProfileCount(),
)

@Serializable
internal data class CaliumProfileCount(
    val favorites: Int = 0,
    val lists: Int = 0,
    val followers: Int = 0,
    val following: Int = 0,
    val friends: Int = 0,
)

/** A `UserList` as returned by the profile route (public lists of another user). */
@Serializable
internal data class CaliumProfileList(
    val id: String = "",
    val userId: String? = null,
    val name: String = "",
    val description: String? = null,
    val isPublic: Boolean = true,
    val createdAt: String? = null,
    val updatedAt: String? = null,
    @SerialName("_count") val count: CaliumProfileListCount? = null,
    /**
     * Present on `GET /api/lists/{id}` only. Profile list rows leave it empty and use
     * `_count.items` instead.
     */
    val items: List<CaliumProfileListItem> = emptyList(),
    /** Present on `GET /api/lists/{id}` only. */
    val user: CaliumProfileListOwner? = null,
    /**
     * Only `GET /api/lists/{id}` reports a viewer like state. The profile route omits it, so
     * `null` means "not resolved yet" and the row resolves it before toggling.
     */
    val liked: Boolean? = null,
) {
    /** `_count.items` for profile rows; the actual detail array for `GET /api/lists/{id}`. */
    val itemCount: Int
        get() = if (items.isNotEmpty()) items.size else count?.items ?: 0

    val likeCount: Int
        get() = count?.likes ?: 0

    fun withLike(liked: Boolean, likeCount: Int): CaliumProfileList =
        copy(liked = liked, count = CaliumProfileListCount(items = itemCount, likes = likeCount.coerceAtLeast(0)))
}

@Serializable
internal data class CaliumProfileListCount(
    val items: Int = 0,
    val likes: Int = 0,
)

@Serializable
internal data class CaliumProfileListItem(
    val id: String = "",
    val listId: String? = null,
    val animeId: String = "",
    val name: String = "",
    val poster: String? = null,
    val addedAt: String? = null,
)

@Serializable
internal data class CaliumProfileListOwner(
    val username: String = "",
    val displayName: String? = null,
    val avatarUrl: String? = null,
)

/** One row of `recentHistory`; `updatedAt` is epoch milliseconds on the Calium backend. */
@Serializable
internal data class CaliumProfileHistoryItem(
    val animeId: String = "",
    val animeName: String = "",
    val poster: String? = null,
    val episodeId: String = "",
    val episodeName: String = "",
    val episodeNumber: Int? = null,
    val seasonNumber: Int? = null,
    val progress: Double = 0.0,
    val duration: Double = 0.0,
    val updatedAt: Long? = null,
) {
    val progressFraction: Float
        get() = if (duration > 0.0) (progress / duration).coerceIn(0.0, 1.0).toFloat() else 0f
}

/** A comment authored by the profile owner, from `GET /api/users/{username}/comments`. */
@Serializable
internal data class CaliumProfileComment(
    val id: String = "",
    val animeId: String = "",
    val episodeId: String? = null,
    val body: String = "",
    val createdAt: String? = null,
    val canDelete: Boolean = false,
    val user: CaliumProfileCommentAuthor = CaliumProfileCommentAuthor(),
) {
    val isEpisodeComment: Boolean
        get() = !episodeId.isNullOrBlank()

    val authorName: String
        get() = user.displayName?.takeIf { it.isNotBlank() } ?: user.username.ifBlank { "?" }
}

@Serializable
internal data class CaliumProfileCommentAuthor(
    val id: String = "",
    val username: String = "",
    val displayName: String? = null,
    val avatarUrl: String? = null,
)

@Serializable
internal data class CaliumProfileCommentsEnvelope(
    val success: Boolean = false,
    val data: CaliumProfileCommentsData? = null,
    val error: String? = null,
)

@Serializable
internal data class CaliumProfileCommentsData(
    val comments: List<CaliumProfileComment> = emptyList(),
    val nextCursor: String? = null,
    val visible: Boolean = true,
)

@Serializable
internal data class CaliumSocialListDetailEnvelope(
    val success: Boolean = false,
    val list: CaliumProfileList? = null,
    val isOwner: Boolean = false,
    val liked: Boolean = false,
    val error: String? = null,
)

@Serializable
internal data class CaliumSocialListLikeEnvelope(
    val success: Boolean = false,
    val liked: Boolean = true,
    val error: String? = null,
)

@Serializable
internal data class CaliumMeEnvelope(
    val success: Boolean = false,
    val user: CaliumProfileUser? = null,
    val error: String? = null,
)

/** Resolved public profile: user stats plus the visibility-gated profile sections. */
internal data class CaliumProfile(
    val user: CaliumProfileUser,
    val isOwner: Boolean,
    val followStatus: CaliumFollowState,
    val lists: List<CaliumProfileList> = emptyList(),
    val recentHistory: List<CaliumProfileHistoryItem> = emptyList(),
    val clips: List<CaliumClip> = emptyList(),
    val historyVisible: Boolean = false,
    val restricted: Boolean = false,
) {
    val id: String get() = user.id
    val username: String get() = user.username
    val displayName: String get() = user.displayName?.takeIf { it.isNotBlank() } ?: user.username
    val avatarUrl: String? get() = user.avatarUrl
    val bio: String? get() = user.bio
    val isPrivate: Boolean get() = user.isPrivate
    val createdAt: String? get() = user.createdAt
    val favoritesCount: Int get() = user.count.favorites
    val listsCount: Int get() = user.count.lists
    val followersCount: Int get() = user.count.followers
    val followingCount: Int get() = user.count.following
    val friendsCount: Int get() = user.count.friends
    val canFollow: Boolean get() = !isOwner
}

internal data class CaliumSocialListDetail(
    val list: CaliumProfileList,
    val isOwner: Boolean = false,
    val liked: Boolean = false,
) {
    val itemCount: Int get() = list.itemCount
    val likeCount: Int get() = list.likeCount
    val ownerName: String
        get() = list.user?.displayName?.takeIf { it.isNotBlank() }
            ?: list.user?.username?.takeIf { it.isNotBlank() }
            ?: ""
    val ownerUsername: String
        get() = list.user?.username.orEmpty()
}

internal fun CaliumProfileEnvelope.toProfile(): CaliumProfile {
    val profileUser = user
        ?: throw CaliumRoomException.InvalidResponse("Profil yanıtı okunamadı.")
    return CaliumProfile(
        user = profileUser,
        isOwner = isOwner,
        followStatus = CaliumFollowState.fromWire(followStatus),
        lists = lists,
        recentHistory = recentHistory,
        clips = clips,
        historyVisible = historyVisible,
        restricted = restricted,
    )
}

/**
 * Profile screen state, independent from the friends/notifications state so a profile load
 * never wipes the social lists and vice versa.
 */
internal data class CaliumProfileUiState(
    val username: String = "",
    val profile: CaliumProfile? = null,
    val comments: List<CaliumProfileComment> = emptyList(),
    val nextCursor: String? = null,
    val commentsVisible: Boolean = true,
    val loading: Boolean = false,
    val loadingMoreComments: Boolean = false,
    val busy: Boolean = false,
    val likeBusyListId: String? = null,
    val error: CaliumRoomError? = null,
    val errorDetail: String? = null,
    val commentsError: String? = null,
) {
    val hasMoreComments: Boolean
        get() = nextCursor != null

    val canFollow: Boolean
        get() = profile != null && !profile.isOwner
}

/**
 * State for one public list route.
 *
 * The repository instance belongs to one signed-in account (`CaliumSocialSessionHolder`), so an
 * account switch replaces the whole repository. Inside the instance, [listId] plus the request
 * version fence a response from a list the user already navigated away from.
 */
internal data class CaliumPublicListUiState(
    val listId: String = "",
    val detail: CaliumSocialListDetail? = null,
    val loading: Boolean = false,
    val busy: Boolean = false,
    val error: CaliumRoomError? = null,
    val errorDetail: String? = null,
) {
    val list: CaliumProfileList? get() = detail?.list
    val isOwner: Boolean get() = detail?.isOwner == true
    val canLike: Boolean get() = detail != null && !detail.isOwner
    val isPrivate: Boolean get() = detail?.list?.isPublic == false
}
