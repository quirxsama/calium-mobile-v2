package com.nuvio.app.features.caliumsocial

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Calium room and social wire models.
 *
 * Shapes are read from `Calium/src/app/api/rooms/`, `Calium/src/lib/social/rooms.ts`,
 * `Calium/src/app/api/users/`, `Calium/src/app/api/follow/` and
 * `Calium/src/app/api/notifications/route.ts`. Unknown keys are ignored; every optional
 * field has a default so a partial or older response never fails the whole screen.
 */
internal val caliumRoomJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
}

@Serializable
internal data class CaliumRoomUser(
    val id: String = "",
    val username: String = "",
    val displayName: String? = null,
    val avatarUrl: String? = null,
    val role: String? = null,
)

@Serializable
internal data class CaliumRoomMember(
    val userId: String = "",
    val role: String = "guest",
    val joinedAt: String? = null,
    val user: CaliumRoomUser = CaliumRoomUser(),
) {
    val isHost: Boolean
        get() = role == "host"
}

@Serializable
internal data class CaliumRoomCount(
    val members: Int = 0,
)

@Serializable
internal data class CaliumRoomSummary(
    val id: String = "",
    val code: String = "",
    val hostId: String? = null,
    val animeId: String = "",
    val animeName: String = "",
    val episodeId: String = "",
    val episodeName: String? = null,
    val poster: String? = null,
    val isPublic: Boolean = false,
    val lastActiveAt: String? = null,
    @SerialName("_count") val count: CaliumRoomCount? = null,
    val host: CaliumRoomUser? = null,
) {
    val memberCount: Int
        get() = count?.members ?: 0

    fun toDetail(): CaliumRoomDetail = CaliumRoomDetail(
        id = id,
        code = code,
        hostId = hostId.orEmpty(),
        animeId = animeId,
        animeName = animeName,
        episodeId = episodeId,
        episodeName = episodeName,
        poster = poster,
        isPublic = isPublic,
        host = host,
    )
}

@Serializable
internal data class CaliumRoomDetail(
    val id: String = "",
    val code: String = "",
    val hostId: String = "",
    val animeId: String = "",
    val animeName: String = "",
    val episodeId: String = "",
    val episodeName: String? = null,
    val poster: String? = null,
    val isPublic: Boolean = false,
    val endedAt: String? = null,
    val hostLeftAt: String? = null,
    val host: CaliumRoomUser? = null,
    val members: List<CaliumRoomMember> = emptyList(),
) {
    val hostMember: CaliumRoomMember?
        get() = members.firstOrNull { it.userId == hostId }

    val activeMembers: List<CaliumRoomMember>
        get() = members.filter { it.userId.isNotBlank() }
}

@Serializable
internal data class CaliumRoomCreated(
    val id: String = "",
    val code: String = "",
)

@Serializable
internal data class CaliumRoomJoined(
    val id: String = "",
    val code: String = "",
    val inviteUrl: String? = null,
)

@Serializable
internal data class CaliumRoomInvite(
    val roomId: String = "",
    val roomCode: String = "",
    val inviteUrl: String? = null,
    val inviteId: String? = null,
    val username: String? = null,
)

internal enum class CaliumRoomAccess {
    Host,
    Member,
    Invited,
    Public,
    Forbidden,
    Banned,
    Ended,
    NotFound,
    Unknown,
    ;

    companion object {
        fun fromWire(value: String?): CaliumRoomAccess = when (value) {
            "host" -> Host
            "member" -> Member
            "invited" -> Invited
            "public" -> Public
            "forbidden" -> Forbidden
            "banned" -> Banned
            "ended" -> Ended
            "not_found" -> NotFound
            else -> Unknown
        }
    }
}

internal data class CaliumRoomCreateRequest(
    val animeId: String,
    val animeName: String,
    val episodeId: String,
    val episodeName: String? = null,
    val poster: String? = null,
    val isPublic: Boolean = false,
)

internal data class CaliumRoomChat(
    val id: String,
    val userId: String,
    val text: String,
    val sentAtMs: Long,
    val mine: Boolean = false,
    val failed: Boolean = false,
)

internal enum class CaliumRoomConnection {
    Idle,
    Connecting,
    Connected,
    Reconnecting,
}

internal enum class CaliumRoomError {
    Unauthorized,
    NotFound,
    Forbidden,
    Ended,
    RateLimited,
    Network,
    InvalidResponse,
    Unsupported,
    Unknown,
}

internal data class CaliumRoomUiState(
    val rooms: List<CaliumRoomSummary> = emptyList(),
    val publicRooms: List<CaliumRoomSummary> = emptyList(),
    val room: CaliumRoomDetail? = null,
    val isHost: Boolean = false,
    val access: CaliumRoomAccess = CaliumRoomAccess.Unknown,
    val messages: List<CaliumRoomChat> = emptyList(),
    val connection: CaliumRoomConnection = CaliumRoomConnection.Idle,
    val busy: Boolean = false,
    val loadingRooms: Boolean = false,
    val loadingPublicRooms: Boolean = false,
    val error: CaliumRoomError? = null,
    val errorDetail: String? = null,
    val publicRoomsError: CaliumRoomError? = null,
    val publicRoomsErrorDetail: String? = null,
    val inviteUrl: String? = null,
    val notice: String? = null,
    val chatSendFailed: Boolean = false,
)

internal sealed interface CaliumRoomEvent {
    data class SwitchEpisode(
        val episodeId: String,
        val episodeName: String?,
    ) : CaliumRoomEvent

    data object PrepareForPlayerReload : CaliumRoomEvent

    data object Kicked : CaliumRoomEvent

    data object Closed : CaliumRoomEvent

    data object HostLeft : CaliumRoomEvent
}

// --- envelopes ---------------------------------------------------------------------

@Serializable
internal data class CaliumRoomsEnvelope(
    val success: Boolean = false,
    val rooms: List<CaliumRoomSummary> = emptyList(),
    val error: String? = null,
)

@Serializable
internal data class CaliumRoomDetailEnvelope(
    val success: Boolean = false,
    val room: CaliumRoomDetail? = null,
    val isHost: Boolean = false,
    val access: String? = null,
    val error: String? = null,
)

@Serializable
internal data class CaliumRoomCreatedEnvelope(
    val success: Boolean = false,
    val room: CaliumRoomCreated? = null,
    val error: String? = null,
)

@Serializable
internal data class CaliumRoomJoinedEnvelope(
    val success: Boolean = false,
    val room: CaliumRoomJoined? = null,
    val error: String? = null,
)

@Serializable
internal data class CaliumRoomInviteEnvelope(
    val success: Boolean = false,
    val invite: CaliumRoomInvite? = null,
    val error: String? = null,
)

@Serializable
internal data class CaliumRoomLeaveEnvelope(
    val success: Boolean = false,
    val grace: Boolean = false,
    val error: String? = null,
)

@Serializable
internal data class CaliumErrorEnvelope(
    val success: Boolean = false,
    val error: String? = null,
)

// --- social ------------------------------------------------------------------------

@Serializable
internal data class CaliumSocialUser(
    val id: String = "",
    val username: String = "",
    val displayName: String? = null,
    val avatarUrl: String? = null,
    val isPrivate: Boolean = false,
    val followStatus: String? = null,
    val allowOfflineInvites: Boolean = false,
    /** Present in some Calium responses; `null` means the backend sent no presence signal. */
    val isOnline: Boolean? = null,
    /** Optional live-watch activity supplied by the friends/following feed. */
    val activity: CaliumSocialActivity? = null,
) {
    val activityTitle: String?
        get() = activity?.animeTitle?.takeIf { it.isNotBlank() }
}

/** Live activity attached to a friend row when the backend provides it. */
@Serializable
internal data class CaliumSocialActivity(
    val animeId: String? = null,
    val episodeId: String? = null,
    val animeTitle: String? = null,
    val roomId: String? = null,
)

@Serializable
internal data class CaliumSocialUsersEnvelope(
    val success: Boolean = false,
    val items: List<CaliumSocialUser> = emptyList(),
    val nextCursor: String? = null,
    val error: String? = null,
)

@Serializable
internal data class CaliumFollowRequest(
    val id: String = "",
    val createdAt: String? = null,
    val requester: CaliumSocialUser = CaliumSocialUser(),
)

@Serializable
internal data class CaliumFollowRequestsEnvelope(
    val success: Boolean = false,
    val requests: List<CaliumFollowRequest> = emptyList(),
    val error: String? = null,
)

@Serializable
internal data class CaliumNotification(
    val id: String = "",
    val type: String = "",
    val payload: JsonObject = JsonObject(emptyMap()),
    val readAt: String? = null,
    val createdAt: String? = null,
) {
    val unread: Boolean
        get() = readAt == null

    fun payloadString(key: String): String? =
        (payload[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    fun payloadDisplayName(): String? =
        payloadString("displayName") ?: payloadString("username")
}

@Serializable
internal data class CaliumNotificationsEnvelope(
    val success: Boolean = false,
    val unreadCount: Int = 0,
    val items: List<CaliumNotification> = emptyList(),
    val error: String? = null,
)

@Serializable
internal data class CaliumFollowEnvelope(
    val success: Boolean = false,
    val status: String? = null,
    val error: String? = null,
)

@Serializable
internal data class CaliumOkEnvelope(
    val success: Boolean = false,
    val status: String? = null,
    val error: String? = null,
)

internal enum class CaliumFollowState {
    Self,
    Following,
    Requested,
    None,
    Unknown,
    ;

    companion object {
        fun fromWire(value: String?): CaliumFollowState = when (value) {
            "self" -> Self
            "following" -> Following
            "requested" -> Requested
            "none", "not_following" -> None
            else -> Unknown
        }
    }
}

internal data class CaliumSocialUiState(
    val friends: List<CaliumSocialUser> = emptyList(),
    val requests: List<CaliumFollowRequest> = emptyList(),
    val notifications: List<CaliumNotification> = emptyList(),
    val unreadCount: Int = 0,
    val searchResults: List<CaliumSocialUser> = emptyList(),
    val searching: Boolean = false,
    /** Latest query whose request completed successfully; null during/after a failure. */
    val completedSearchQuery: String? = null,
    val loading: Boolean = false,
    val busy: Boolean = false,
    val error: CaliumRoomError? = null,
    val errorDetail: String? = null,
) {
    val hasContent: Boolean
        get() = friends.isNotEmpty() || requests.isNotEmpty() || notifications.isNotEmpty()
}
