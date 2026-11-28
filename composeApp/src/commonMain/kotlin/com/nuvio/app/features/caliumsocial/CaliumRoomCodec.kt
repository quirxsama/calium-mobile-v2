package com.nuvio.app.features.caliumsocial

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlin.math.roundToLong

/** Limits enforced by `src/server/ws/handlers.mjs`. */
object CaliumRoomLimits {
    /** `MAX_CHAT_LEN` in handlers.mjs. */
    const val MAX_CHAT_CHARS = 500

    /** `String(msg.action).slice(0, 32)` in handlers.mjs. */
    const val MAX_ACTION_CHARS = 32

    /** The server closes the socket for inbound frames over 64 KB. */
    const val MAX_FRAME_BYTES = 64 * 1024
}

enum class CaliumRoomAction(val wireValue: String) {
    Play("play"),
    Pause("pause"),
    Seek("seek"),
    Rate("rate"),
    Sync("sync"),
    EpisodeChange("episode-change"),
    ;

    companion object {
        fun fromWire(value: String?): CaliumRoomAction? =
            entries.firstOrNull { it.wireValue == value }
    }
}

enum class CaliumRoomMemberEvent(val wireValue: String) {
    Join("join"),
    Leave("leave"),
    ;

    companion object {
        fun fromWire(value: String?): CaliumRoomMemberEvent? =
            entries.firstOrNull { it.wireValue == value }
    }
}

/**
 * The `data` object of `room.playback`.
 *
 * `time` is positional **seconds** (`player.currentTime`), `sentAt` is epoch milliseconds
 * and `rate` is optional because the web client declares it but never emits it. Absent and
 * JSON-null `episodeName` both decode to null, which is how the web client treats them.
 */
data class CaliumRoomPlaybackData(
    val timeSeconds: Double? = null,
    val rate: Double? = null,
    val paused: Boolean? = null,
    val sentAtMs: Long? = null,
    val episodeId: String? = null,
    val episodeName: String? = null,
) {
    val timeMs: Long?
        get() = timeSeconds?.let(::caliumSecondsToMs)
}

fun caliumSecondsToMs(seconds: Double): Long =
    if (!seconds.isFinite()) 0L else (seconds * 1000.0).roundToLong().coerceAtLeast(0L)

sealed interface CaliumRoomFrame {
    data class Hello(val userId: String) : CaliumRoomFrame

    data object Pong : CaliumRoomFrame

    data class Joined(val roomId: String) : CaliumRoomFrame

    data class Member(
        val roomId: String,
        val userId: String,
        val event: CaliumRoomMemberEvent,
    ) : CaliumRoomFrame

    data class Chat(
        val roomId: String,
        val userId: String,
        val text: String,
        val tsMs: Long,
    ) : CaliumRoomFrame

    /**
     * A host intent. [action] is null when the server forwarded an action this contract
     * does not know; [from] is the server-stamped sender id and is never trusted as a
     * host identity by itself.
     */
    data class Playback(
        val roomId: String,
        val action: CaliumRoomAction?,
        val data: CaliumRoomPlaybackData,
        val from: String?,
    ) : CaliumRoomFrame

    data class Updated(
        val roomId: String,
        val episodeId: String,
        val episodeName: String?,
        val sentAtMs: Long?,
    ) : CaliumRoomFrame

    data class Kicked(val roomId: String, val banned: Boolean) : CaliumRoomFrame

    data class Closed(val roomId: String) : CaliumRoomFrame

    data class Error(val code: String, val message: String) : CaliumRoomFrame

    data class Unknown(val type: String) : CaliumRoomFrame
}

sealed interface CaliumRoomDecodeResult {
    data class Frame(val frame: CaliumRoomFrame) : CaliumRoomDecodeResult

    data class Malformed(val reason: String) : CaliumRoomDecodeResult
}

/**
 * Wire contract for the Calium `/ws` room protocol.
 *
 * Mirrors `src/server/ws/handlers.mjs` and `src/lib/realtime/room.ts` of the Calium web
 * client. Frames are JSON objects keyed by `t`. Playback frames carry intent only:
 * [CaliumRoomPlaybackData] is a whitelist, so stream URLs, headers, cookies, tokens and
 * download paths can neither be decoded nor encoded here. Each member resolves its own
 * stream outside this contract.
 *
 * `data` values are typed the way the web client reads them (`typeof value === "number"`),
 * which means string-encoded numbers are ignored rather than coerced. Unknown top-level
 * types decode to [CaliumRoomFrame.Unknown] and unknown playback actions decode to a null
 * action, matching the web client's switch that silently drops them.
 */
object CaliumRoomCodec {
    private val json = Json {
        ignoreUnknownKeys = true
    }

    fun decode(raw: String): CaliumRoomDecodeResult {
        if (raw.encodeToByteArray().size > CaliumRoomLimits.MAX_FRAME_BYTES) {
            return CaliumRoomDecodeResult.Malformed("frame_too_large")
        }
        val element = runCatching { json.parseToJsonElement(raw) }.getOrNull()
            ?: return CaliumRoomDecodeResult.Malformed("invalid_json")
        val obj = element as? JsonObject
            ?: return CaliumRoomDecodeResult.Malformed("not_an_object")
        val type = obj.string("t")
            ?: return CaliumRoomDecodeResult.Malformed("missing_type")

        return when (type) {
            "hello" -> {
                val userId = obj.requiredString("userId") ?: return malformed("missing_user_id")
                CaliumRoomDecodeResult.Frame(CaliumRoomFrame.Hello(userId))
            }

            "pong" -> CaliumRoomDecodeResult.Frame(CaliumRoomFrame.Pong)

            "room.joined" -> {
                val roomId = obj.requiredString("roomId") ?: return malformed("missing_room_id")
                CaliumRoomDecodeResult.Frame(CaliumRoomFrame.Joined(roomId))
            }

            "room.member" -> {
                val roomId = obj.requiredString("roomId") ?: return malformed("missing_room_id")
                val userId = obj.requiredString("userId") ?: return malformed("missing_user_id")
                val event = CaliumRoomMemberEvent.fromWire(obj.string("event"))
                    ?: return malformed("bad_member_event")
                CaliumRoomDecodeResult.Frame(CaliumRoomFrame.Member(roomId, userId, event))
            }

            "room.chat" -> {
                val roomId = obj.requiredString("roomId") ?: return malformed("missing_room_id")
                val userId = obj.requiredString("userId") ?: return malformed("missing_user_id")
                CaliumRoomDecodeResult.Frame(
                    CaliumRoomFrame.Chat(
                        roomId = roomId,
                        userId = userId,
                        text = obj.string("text").orEmpty(),
                        tsMs = obj.long("ts") ?: 0L,
                    ),
                )
            }

            "room.playback" -> {
                val roomId = obj.requiredString("roomId") ?: return malformed("missing_room_id")
                CaliumRoomDecodeResult.Frame(
                    CaliumRoomFrame.Playback(
                        roomId = roomId,
                        action = CaliumRoomAction.fromWire(obj.string("action")),
                        data = playbackData(obj["data"] as? JsonObject),
                        from = obj.string("from"),
                    ),
                )
            }

            "room.update" -> {
                val roomId = obj.requiredString("roomId") ?: return malformed("missing_room_id")
                val episodeId = obj.requiredString("episodeId") ?: return malformed("missing_episode_id")
                CaliumRoomDecodeResult.Frame(
                    CaliumRoomFrame.Updated(
                        roomId = roomId,
                        episodeId = episodeId,
                        episodeName = obj.string("episodeName"),
                        sentAtMs = obj.long("sentAt"),
                    ),
                )
            }

            "room.kicked" -> {
                val roomId = obj.requiredString("roomId") ?: return malformed("missing_room_id")
                CaliumRoomDecodeResult.Frame(
                    CaliumRoomFrame.Kicked(roomId, obj.boolean("banned") ?: false),
                )
            }

            "room.closed" -> {
                val roomId = obj.requiredString("roomId") ?: return malformed("missing_room_id")
                CaliumRoomDecodeResult.Frame(CaliumRoomFrame.Closed(roomId))
            }

            "error" -> CaliumRoomDecodeResult.Frame(
                CaliumRoomFrame.Error(
                    code = obj.string("code").orEmpty(),
                    message = obj.string("message").orEmpty(),
                ),
            )

            else -> CaliumRoomDecodeResult.Frame(CaliumRoomFrame.Unknown(type))
        }
    }

    fun encodeJoin(roomId: String): String = buildJsonObject {
        put("t", "room.join")
        put("roomId", roomId)
    }.toString()

    fun encodeLeave(roomId: String): String = buildJsonObject {
        put("t", "room.leave")
        put("roomId", roomId)
    }.toString()

    fun encodePing(): String = buildJsonObject {
        put("t", "ping")
    }.toString()

    /**
     * Trims and caps chat the way the server does (`slice(0, 500).trim()`), returning null
     * when nothing would be sent. An empty send would be dropped by the server anyway.
     */
    fun encodeChat(roomId: String, text: String): String? {
        val capped = text.take(CaliumRoomLimits.MAX_CHAT_CHARS).trim()
        if (capped.isEmpty()) return null
        return buildJsonObject {
            put("t", "room.chat")
            put("roomId", roomId)
            put("text", capped)
        }.toString()
    }

    fun encodePlayback(
        roomId: String,
        action: CaliumRoomAction,
        data: CaliumRoomPlaybackData,
    ): String = buildJsonObject {
        put("t", "room.playback")
        put("roomId", roomId)
        put("action", action.wireValue)
        put("data", playbackDataJson(data))
    }.toString()

    private fun malformed(reason: String): CaliumRoomDecodeResult =
        CaliumRoomDecodeResult.Malformed(reason)

    private fun playbackData(obj: JsonObject?): CaliumRoomPlaybackData {
        if (obj == null) return CaliumRoomPlaybackData()
        return CaliumRoomPlaybackData(
            timeSeconds = obj.double("time"),
            rate = obj.double("rate"),
            paused = obj.boolean("paused"),
            sentAtMs = obj.long("sentAt"),
            episodeId = obj.string("episodeId"),
            episodeName = obj.string("episodeName"),
        )
    }

    /**
     * Whitelist encoder: only the six intent keys can reach the wire, so an upstream bug
     * cannot leak a stream URL or signed query through a playback frame.
     */
    private fun playbackDataJson(data: CaliumRoomPlaybackData): JsonObject = buildJsonObject {
        data.timeSeconds?.let { putFinite("time", it) }
        data.rate?.let { putFinite("rate", it) }
        data.paused?.let { put("paused", it) }
        data.sentAtMs?.let { put("sentAt", it) }
        data.episodeId?.let { put("episodeId", it) }
        data.episodeName?.let { put("episodeName", it) }
    }
}

private fun JsonObjectBuilder.putFinite(key: String, value: Double) {
    if (value.isFinite()) put(key, value)
}

private fun JsonObject.primitive(key: String): JsonPrimitive? =
    (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }

private fun JsonObject.string(key: String): String? {
    val primitive = primitive(key) ?: return null
    return if (primitive.isString) primitive.content else null
}

private fun JsonObject.requiredString(key: String): String? =
    string(key)?.takeIf { it.isNotEmpty() }

private fun JsonObject.double(key: String): Double? {
    val primitive = primitive(key) ?: return null
    if (primitive.isString) return null
    val value = primitive.doubleOrNull ?: return null
    return value.takeIf { it.isFinite() }
}

private fun JsonObject.long(key: String): Long? {
    val primitive = primitive(key) ?: return null
    if (primitive.isString) return null
    primitive.longOrNull?.let { return it }
    val value = primitive.doubleOrNull ?: return null
    if (!value.isFinite() || value % 1.0 != 0.0) return null
    if (value < Long.MIN_VALUE.toDouble() || value > Long.MAX_VALUE.toDouble()) return null
    return value.toLong()
}

private fun JsonObject.boolean(key: String): Boolean? {
    val primitive = primitive(key) ?: return null
    if (primitive.isString) return null
    return primitive.booleanOrNull
}
