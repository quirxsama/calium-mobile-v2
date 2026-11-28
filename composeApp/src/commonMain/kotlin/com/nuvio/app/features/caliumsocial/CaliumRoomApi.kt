package com.nuvio.app.features.caliumsocial

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal object CaliumRoomPaths {
    const val ROOMS = "/api/rooms"
    const val JOIN_BY_CODE = "/api/rooms/invite"

    fun room(roomId: String): String = "$ROOMS/$roomId"

    fun join(roomId: String): String = "${room(roomId)}/join"

    fun leave(roomId: String): String = "${room(roomId)}/leave"

    fun invite(roomId: String): String = "${room(roomId)}/invite"
}

/** Server code normalisation: trim, uppercase, keep A-Z/0-9, max 12. */
internal fun normalizeCaliumRoomCode(code: String): String =
    code.trim()
        .uppercase()
        .filter { it in 'A'..'Z' || it in '0'..'9' }
        .take(12)

internal class CaliumRoomApi(
    private val http: CaliumHttp,
    private val query: CaliumRoomQuery? = null,
) {
    suspend fun rooms(): List<CaliumRoomSummary> {
        val body = http.execute(CaliumRoomHttpMethod.Get, CaliumRoomPaths.ROOMS)
        val envelope = http.decode(body, CaliumRoomsEnvelope.serializer())
        ensureSuccess(envelope.success, envelope.error)
        return envelope.rooms.filter { it.id.isNotBlank() }
    }

    /**
     * `PATCH /api/rooms?mode=public`. Despite the design name, the server filters to public
     * rooms the caller hosts or actively belongs to; it is not a global directory. Its
     * select also omits `isPublic` (the model default false is not a membership signal).
     */
    suspend fun publicRooms(): List<CaliumRoomSummary> {
        val query = this.query
            ?: throw CaliumRoomException.Unsupported("Herkese açık oda keşfi kullanılamıyor.")
        val body = http.executeQuery(
            query = query,
            method = CaliumRoomHttpMethod.Patch,
            path = CaliumRoomPaths.ROOMS,
            queryParams = mapOf("mode" to "public"),
        )
        val envelope = http.decode(body, CaliumRoomsEnvelope.serializer())
        ensureSuccess(envelope.success, envelope.error)
        return envelope.rooms.filter { it.id.isNotBlank() }
    }

    suspend fun create(request: CaliumRoomCreateRequest): CaliumRoomCreated {
        val body = http.execute(
            method = CaliumRoomHttpMethod.Post,
            path = CaliumRoomPaths.ROOMS,
            body = buildJsonObject {
                put("animeId", request.animeId)
                put("animeName", request.animeName)
                put("episodeId", request.episodeId)
                request.episodeName?.let { put("episodeName", it) }
                request.poster?.let { put("poster", it) }
                put("isPublic", request.isPublic)
            }.toString(),
        )
        val envelope = http.decode(body, CaliumRoomCreatedEnvelope.serializer())
        ensureSuccess(envelope.success, envelope.error)
        val room = envelope.room ?: throw CaliumRoomException.InvalidResponse("Oda oluşturulamadı.")
        if (room.id.isBlank()) throw CaliumRoomException.InvalidResponse("Oda kimliği boş.")
        return room
    }

    suspend fun detail(roomId: String): CaliumRoomDetailEnvelope {
        val body = http.execute(CaliumRoomHttpMethod.Get, CaliumRoomPaths.room(roomId))
        val envelope = http.decode(body, CaliumRoomDetailEnvelope.serializer())
        ensureSuccess(envelope.success, envelope.error)
        return envelope
    }

    suspend fun join(roomId: String, code: String? = null) {
        val normalized = code?.let(::normalizeCaliumRoomCode)?.takeIf { it.isNotEmpty() }
        val body = http.execute(
            method = CaliumRoomHttpMethod.Post,
            path = CaliumRoomPaths.join(roomId),
            body = buildJsonObject {
                normalized?.let { put("code", it) }
            }.toString(),
        )
        val envelope = http.decode(body, CaliumRoomLeaveEnvelope.serializer())
        ensureSuccess(envelope.success, envelope.error)
    }

    suspend fun joinByCode(code: String): CaliumRoomJoined {
        val normalized = normalizeCaliumRoomCode(code)
        if (normalized.length < 4) throw CaliumRoomException.Http(400, "Geçersiz oda kodu.")
        val body = http.execute(
            method = CaliumRoomHttpMethod.Post,
            path = CaliumRoomPaths.JOIN_BY_CODE,
            body = buildJsonObject { put("code", normalized) }.toString(),
        )
        val envelope = http.decode(body, CaliumRoomJoinedEnvelope.serializer())
        ensureSuccess(envelope.success, envelope.error)
        return envelope.room ?: throw CaliumRoomException.InvalidResponse("Oda bulunamadı.")
    }

    /** Returns true when the server started the host grace period. */
    suspend fun leave(roomId: String): Boolean {
        val body = http.execute(CaliumRoomHttpMethod.Post, CaliumRoomPaths.leave(roomId))
        val envelope = http.decode(body, CaliumRoomLeaveEnvelope.serializer())
        ensureSuccess(envelope.success, envelope.error)
        return envelope.grace
    }

    suspend fun invite(
        roomId: String,
        friendId: String? = null,
        username: String? = null,
    ): CaliumRoomInvite? {
        val body = http.execute(
            method = CaliumRoomHttpMethod.Post,
            path = CaliumRoomPaths.invite(roomId),
            body = buildJsonObject {
                friendId?.takeIf { it.isNotBlank() }?.let { put("friendId", it) }
                username?.takeIf { it.isNotBlank() }?.let { put("username", it) }
            }.toString(),
        )
        val envelope = http.decode(body, CaliumRoomInviteEnvelope.serializer())
        ensureSuccess(envelope.success, envelope.error)
        return envelope.invite
    }

    private fun ensureSuccess(success: Boolean, error: String?) {
        if (!success) {
            throw CaliumRoomException.Http(
                status = 200,
                detail = error?.takeIf { it.isNotBlank() } ?: "Calium isteği başarısız.",
            )
        }
    }
}
