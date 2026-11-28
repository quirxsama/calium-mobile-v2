package com.nuvio.app.features.caliumsocial

import kotlinx.coroutines.flow.Flow

/**
 * The single Calium transport seam for watch rooms and social.
 *
 * Gate 0 / the account client own the real HTTP and WebSocket implementation: the same
 * Ktor client, the same token source, the `calium_session` cookie, the bearer header and the
 * browser-required `Origin`/`Referer` on mutations. This interface exists so the room lane
 * neither opens a second client nor reads tokens itself. One implementation is wired at the
 * composition root and shared by [CaliumRoomApi], [CaliumSocialApi] and
 * [CaliumRoomRepository].
 *
 * Contract for an executor:
 * - prefix [path] with the configured Calium origin;
 * - attach `Authorization: Bearer <token>` and `Cookie: calium_session=<token>` when a
 *   session exists, and `Origin`/`Referer` on `POST`/`PATCH`/`DELETE`;
 * - return every HTTP response with its status and body, throwing only on transport failure;
 * - never log tokens, cookies, request bodies or auth responses;
 * - [connect] opens `ws(s)://<origin>/ws` with the cookie handshake, exposes raw text frames
 *   and closes without leaking the cookie into the payload.
 *
 * No URL, header, cookie or token is ever placed into a room frame; media stays per member.
 */
internal enum class CaliumRoomHttpMethod {
    Get,
    Post,
    Patch,
    Delete,
}

internal data class CaliumRoomHttpResponse(
    val status: Int,
    val body: String,
)

internal interface CaliumRoomSocket {
    /** Raw text frames until the socket closes or the flow fails. */
    val frames: Flow<String>

    /** False when the socket is already closed; never throws for a normal disconnect. */
    suspend fun send(raw: String): Boolean

    suspend fun close()
}

internal interface CaliumRoomGateway {
    suspend fun request(
        method: CaliumRoomHttpMethod,
        path: String,
        body: String? = null,
    ): CaliumRoomHttpResponse

    suspend fun connect(): CaliumRoomSocket
}

/**
 * Query-capable variant of the same data boundary, for endpoints such as
 * `PATCH /api/rooms?mode=public` that cannot express their query in a bare path.
 * The transport lane's adapter does not expose this yet; [CaliumDataRoomQuery] wraps the
 * same [CaliumDataClient] (auth, cookie, Origin/Referer and CSRF rules included) without
 * creating a second HTTP client.
 */
internal interface CaliumRoomQuery {
    suspend fun request(
        method: CaliumRoomHttpMethod,
        path: String,
        query: Map<String, String> = emptyMap(),
        body: String? = null,
    ): CaliumRoomHttpResponse
}
