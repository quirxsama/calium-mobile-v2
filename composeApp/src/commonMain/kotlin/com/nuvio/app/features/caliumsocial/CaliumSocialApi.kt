package com.nuvio.app.features.caliumsocial

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal object CaliumSocialPaths {
    const val FRIENDS = "/api/users/me/friends"
    const val FOLLOWING = "/api/users/me/following"
    const val FOLLOW_REQUESTS = "/api/follow/requests"
    const val NOTIFICATIONS = "/api/notifications"
    const val USER_SEARCH = "/api/users/search"
    const val ME = "/api/auth/me"

    fun follow(username: String): String = "/api/users/${caliumPathSegment(username)}/follow"

    fun followRequest(username: String): String =
        "$FOLLOW_REQUESTS/${caliumPathSegment(username)}"

    fun user(username: String): String = "/api/users/${caliumPathSegment(username)}"

    fun userComments(username: String): String = "${user(username)}/comments"

    fun list(listId: String): String = "/api/lists/${caliumPathSegment(listId)}"

    fun listLike(listId: String): String = "${list(listId)}/like"
}

/** Percent-encodes a path segment or query value without pulling Ktor into this layer. */
internal fun caliumPathSegment(value: String): String {
    val bytes = value.encodeToByteArray()
    val out = StringBuilder(bytes.size)
    for (byte in bytes) {
        val code = byte.toInt() and 0xFF
        val char = code.toChar()
        if (char in 'a'..'z' || char in 'A'..'Z' || char in '0'..'9' ||
            char == '-' || char == '_' || char == '.' || char == '~'
        ) {
            out.append(char)
        } else {
            out.append('%')
            out.append(HEX[code shr 4])
            out.append(HEX[code and 0x0F])
        }
    }
    return out.toString()
}

private const val HEX = "0123456789ABCDEF"

/**
 * Merges the mutual-friend feed with the following feed the way the original Calium mobile
 * client does: friends win identity fields, while a following row fills in optional live
 * activity or presence when the friend row did not carry it.
 */
internal fun mergeCaliumSocialUsers(
    friends: List<CaliumSocialUser>,
    following: List<CaliumSocialUser>,
): List<CaliumSocialUser> {
    val merged = LinkedHashMap<String, CaliumSocialUser>()
    friends.forEach { user ->
        val key = user.mergeKey()
        if (key != null) merged[key] = user
    }
    following.forEach { user ->
        val key = user.mergeKey() ?: return@forEach
        val existing = merged[key]
        merged[key] = if (existing == null) {
            user
        } else {
            existing.copy(
                displayName = existing.displayName?.takeIf { it.isNotBlank() } ?: user.displayName,
                avatarUrl = existing.avatarUrl?.takeIf { it.isNotBlank() } ?: user.avatarUrl,
                isPrivate = existing.isPrivate || user.isPrivate,
                isOnline = existing.isOnline ?: user.isOnline,
                activity = existing.activity ?: user.activity,
                allowOfflineInvites = existing.allowOfflineInvites || user.allowOfflineInvites,
            )
        }
    }
    return merged.values.toList()
}

private fun CaliumSocialUser.mergeKey(): String? =
    id.trim().takeIf { it.isNotEmpty() } ?: username.trim().takeIf { it.isNotEmpty() }

internal class CaliumSocialApi(
    private val http: CaliumHttp,
    private val queryAdapter: CaliumRoomQuery? = null,
) {
    suspend fun friends(): List<CaliumSocialUser> =
        users(http.execute(CaliumRoomHttpMethod.Get, CaliumSocialPaths.FRIENDS))

    suspend fun following(): List<CaliumSocialUser> =
        users(http.execute(CaliumRoomHttpMethod.Get, CaliumSocialPaths.FOLLOWING))

    /**
     * Friends plus the people the caller follows, deduplicated by id/username.
     *
     * The backend has separate feeds and the original app merged them in this order. A single
     * feed failure does not hide the other one; only a total failure is reported.
     */
    suspend fun friendsAndFollowing(): List<CaliumSocialUser> {
        var firstError: Throwable? = null
        val friends = try {
            friends()
        } catch (cancellation: kotlinx.coroutines.CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            firstError = error
            null
        }
        val following = try {
            following()
        } catch (cancellation: kotlinx.coroutines.CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            if (firstError == null) firstError = error
            null
        }
        if (friends == null && following == null) {
            throw firstError ?: CaliumRoomException.InvalidResponse("Sosyal listeler yüklenemedi.")
        }
        return mergeCaliumSocialUsers(friends.orEmpty(), following.orEmpty())
    }

    suspend fun requests(): List<CaliumFollowRequest> {
        val body = http.execute(CaliumRoomHttpMethod.Get, CaliumSocialPaths.FOLLOW_REQUESTS)
        val envelope = http.decode(body, CaliumFollowRequestsEnvelope.serializer())
        ensureSuccess(envelope.success, envelope.error)
        return envelope.requests
    }

    suspend fun notifications(): CaliumNotificationsEnvelope {
        val body = http.execute(CaliumRoomHttpMethod.Get, CaliumSocialPaths.NOTIFICATIONS)
        val envelope = http.decode(body, CaliumNotificationsEnvelope.serializer())
        ensureSuccess(envelope.success, envelope.error)
        return envelope
    }

    suspend fun search(query: String): List<CaliumSocialUser> {
        val trimmed = query.trim()
        if (trimmed.length < 2) return emptyList()
        val body = http.executeQuery(
            query = queryAdapter
                ?: throw CaliumRoomException.Unsupported("Kullanıcı araması kullanılamıyor."),
            method = CaliumRoomHttpMethod.Get,
            path = CaliumSocialPaths.USER_SEARCH,
            queryParams = mapOf("q" to trimmed),
        )
        return users(body)
    }

    suspend fun follow(username: String): CaliumFollowState {
        val body = http.execute(
            CaliumRoomHttpMethod.Post,
            CaliumSocialPaths.follow(username),
        )
        val envelope = http.decode(body, CaliumFollowEnvelope.serializer())
        ensureSuccess(envelope.success, envelope.error)
        return CaliumFollowState.fromWire(envelope.status)
    }

    suspend fun unfollow(username: String) {
        val body = http.execute(
            CaliumRoomHttpMethod.Delete,
            CaliumSocialPaths.follow(username),
        )
        val envelope = http.decode(body, CaliumFollowEnvelope.serializer())
        ensureSuccess(envelope.success, envelope.error)
    }

    suspend fun respondToRequest(username: String, accept: Boolean) {
        val body = http.execute(
            method = CaliumRoomHttpMethod.Patch,
            path = CaliumSocialPaths.followRequest(username),
            body = buildJsonObject {
                put("action", if (accept) "accept" else "decline")
            }.toString(),
        )
        val envelope = http.decode(body, CaliumOkEnvelope.serializer())
        ensureSuccess(envelope.success, envelope.error)
    }

    suspend fun markAllNotificationsRead() {
        val body = http.execute(
            method = CaliumRoomHttpMethod.Patch,
            path = CaliumSocialPaths.NOTIFICATIONS,
            body = buildJsonObject { put("all", true) }.toString(),
        )
        val envelope = http.decode(body, CaliumOkEnvelope.serializer())
        ensureSuccess(envelope.success, envelope.error)
    }

    suspend fun markNotificationsRead(ids: List<String>) {
        val safe = ids.filter { it.isNotBlank() }.take(100)
        if (safe.isEmpty()) return
        val body = http.execute(
            method = CaliumRoomHttpMethod.Patch,
            path = CaliumSocialPaths.NOTIFICATIONS,
            body = buildJsonObject {
                put("ids", buildJsonArray { safe.forEach { add(JsonPrimitive(it)) } })
            }.toString(),
        )
        val envelope = http.decode(body, CaliumOkEnvelope.serializer())
        ensureSuccess(envelope.success, envelope.error)
    }

    /** `DELETE /api/notifications` — the original app asks for confirmation before this call. */
    suspend fun clearAllNotifications() {
        val body = http.execute(CaliumRoomHttpMethod.Delete, CaliumSocialPaths.NOTIFICATIONS)
        val envelope = http.decode(body, CaliumOkEnvelope.serializer())
        ensureSuccess(envelope.success, envelope.error)
    }

    /** Resolves the signed-in username for the "own profile" case (`/api/auth/me`). */
    suspend fun currentUsername(): String {
        val body = http.execute(CaliumRoomHttpMethod.Get, CaliumSocialPaths.ME)
        val envelope = http.decode(body, CaliumMeEnvelope.serializer())
        if (!envelope.success) throw CaliumRoomException.Unauthorized()
        return envelope.user?.username?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw CaliumRoomException.InvalidResponse("Oturum kullanıcısı okunamadı.")
    }

    suspend fun profile(username: String): CaliumProfile {
        val body = http.execute(CaliumRoomHttpMethod.Get, CaliumSocialPaths.user(username))
        val envelope = http.decode(body, CaliumProfileEnvelope.serializer())
        ensureSuccess(envelope.success, envelope.error)
        return envelope.toProfile()
    }

    suspend fun profileComments(
        username: String,
        cursor: String? = null,
        limit: Int = PROFILE_COMMENT_LIMIT,
    ): CaliumProfileCommentsData {
        val params = buildMap {
            put("limit", limit.coerceIn(1, PROFILE_COMMENT_LIMIT_MAX).toString())
            cursor?.trim()?.takeIf { it.isNotEmpty() }?.let { put("cursor", it) }
        }
        val body = http.executeQuery(
            query = queryAdapter
                ?: throw CaliumRoomException.Unsupported("Profil yorumları kullanılamıyor."),
            method = CaliumRoomHttpMethod.Get,
            path = CaliumSocialPaths.userComments(username),
            queryParams = params,
        )
        val envelope = http.decode(body, CaliumProfileCommentsEnvelope.serializer())
        ensureSuccess(envelope.success, envelope.error)
        return envelope.data ?: CaliumProfileCommentsData()
    }

    suspend fun listDetail(listId: String): CaliumSocialListDetail {
        val body = http.execute(CaliumRoomHttpMethod.Get, CaliumSocialPaths.list(listId))
        val envelope = http.decode(body, CaliumSocialListDetailEnvelope.serializer())
        ensureSuccess(envelope.success, envelope.error)
        val list = envelope.list
            ?: throw CaliumRoomException.InvalidResponse("Liste yanıtı okunamadı.")
        return CaliumSocialListDetail(list = list, isOwner = envelope.isOwner, liked = envelope.liked)
    }

    suspend fun setListLiked(listId: String, liked: Boolean): Boolean {
        val method = if (liked) CaliumRoomHttpMethod.Post else CaliumRoomHttpMethod.Delete
        val body = http.execute(method, CaliumSocialPaths.listLike(listId))
        val envelope = http.decode(body, CaliumSocialListLikeEnvelope.serializer())
        ensureSuccess(envelope.success, envelope.error)
        return envelope.liked
    }

    private fun users(body: String): List<CaliumSocialUser> {
        val envelope = http.decode(body, CaliumSocialUsersEnvelope.serializer())
        ensureSuccess(envelope.success, envelope.error)
        return envelope.items
    }

    private fun ensureSuccess(success: Boolean, error: String?) {
        if (!success) {
            throw CaliumRoomException.Http(
                status = 200,
                detail = error?.takeIf { it.isNotBlank() } ?: "Calium isteği başarısız.",
            )
        }
    }

    private companion object {
        const val PROFILE_COMMENT_LIMIT = 10
        const val PROFILE_COMMENT_LIMIT_MAX = 50
    }
}
