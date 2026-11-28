package com.nuvio.app.features.caliumnotifications

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/** HTTP result for the two read-only Calium notification endpoints. */
internal data class CaliumNotificationHttpResponse(
    val status: Int,
    val body: String,
)

/**
 * Signed GET. [bearerToken] is captured by the caller before the request, never resolved from
 * whatever session happens to be active when the request is dispatched.
 */
internal fun interface CaliumNotificationTransport {
    suspend fun get(path: String, bearerToken: String): CaliumNotificationHttpResponse
}

internal sealed class CaliumNotificationException(message: String) : Exception(message) {
    class Unauthorized : CaliumNotificationException("Calium session rejected")
    class Http(val status: Int) : CaliumNotificationException("Calium HTTP $status")
    class InvalidResponse(message: String) : CaliumNotificationException(message)
}

/**
 * Reads the two payloads the original Calium mobile client polled:
 *
 * - `GET /api/notifications` → `{success, unreadCount, items:[{id,type,payload,readAt,createdAt}]}`
 * - `GET /api/anizium/latest` → `{success, page:{data:[{ID,name,poster,season,episode}]}}`
 *
 * No origin or cookie lives here; every call carries the exact token captured by the poller.
 */
internal class CaliumNotificationsApi(
    private val transport: CaliumNotificationTransport,
    private val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
    },
) {
    suspend fun notifications(token: String): List<CaliumSocialNotice> {
        val envelope = decode(
            body = get("/api/notifications", token),
            serializer = CaliumNotificationsWire.serializer(),
        )
        if (!envelope.success) throw CaliumNotificationException.InvalidResponse("Notifications rejected")
        return envelope.items.mapNotNull { item ->
            val id = item.id.trim().takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            CaliumSocialNotice(
                id = id,
                type = item.type.trim(),
                payload = item.payload,
                readAt = item.readAt,
                createdAt = item.createdAt,
            )
        }
    }

    suspend fun latestEpisodes(token: String): List<CaliumEpisodeRelease> {
        val envelope = decode(
            body = get("/api/anizium/latest", token),
            serializer = CaliumLatestEpisodesWire.serializer(),
        )
        if (!envelope.success) throw CaliumNotificationException.InvalidResponse("Latest episodes rejected")
        return envelope.page.data.mapNotNull { item ->
            val animeId = item.id.trim().takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            CaliumEpisodeRelease(
                animeId = animeId,
                animeTitle = item.name.trim().takeIf { it.isNotEmpty() } ?: animeId,
                season = item.season?.takeIf { it > 0 } ?: 1,
                episode = item.episode?.takeIf { it > 0 } ?: 1,
                poster = item.poster?.trim()?.takeIf { it.isNotEmpty() },
            )
        }
    }

    private suspend fun get(path: String, token: String): String {
        if (token.isBlank()) throw CaliumNotificationException.Unauthorized()
        val response = transport.get(path, token)
        if (response.status == 401) throw CaliumNotificationException.Unauthorized()
        if (response.status !in 200..299) throw CaliumNotificationException.Http(response.status)
        return response.body
    }

    private fun <T> decode(body: String, serializer: KSerializer<T>): T = try {
        json.decodeFromString(serializer, body)
    } catch (error: Throwable) {
        if (error is CaliumNotificationException) throw error
        throw CaliumNotificationException.InvalidResponse(
            error.message?.takeIf { it.isNotBlank() } ?: "Calium notification response could not be read",
        )
    }
}

@Serializable
private data class CaliumNotificationsWire(
    val success: Boolean = true,
    val items: List<CaliumNotificationWire> = emptyList(),
)

@Serializable
private data class CaliumNotificationWire(
    val id: String = "",
    val type: String = "",
    val payload: JsonObject = JsonObject(emptyMap()),
    val readAt: String? = null,
    val createdAt: String? = null,
)

@Serializable
private data class CaliumLatestEpisodesWire(
    val success: Boolean = true,
    val page: CaliumLatestEpisodePageWire = CaliumLatestEpisodePageWire(),
)

@Serializable
private data class CaliumLatestEpisodePageWire(
    val data: List<CaliumLatestEpisodeWire> = emptyList(),
)

@Serializable
private data class CaliumLatestEpisodeWire(
    @SerialName("ID")
    @Serializable(with = CaliumNotificationFlexibleStringSerializer::class)
    val id: String = "",
    val name: String = "",
    val poster: String? = null,
    @Serializable(with = CaliumNotificationFlexibleIntSerializer::class)
    val season: Int? = null,
    @Serializable(with = CaliumNotificationFlexibleIntSerializer::class)
    val episode: Int? = null,
)

/** Anizium ids are numbers or numeric strings depending on the upstream page. */
private object CaliumNotificationFlexibleStringSerializer : KSerializer<String> {
    override val descriptor = PrimitiveSerialDescriptor("CaliumNotificationFlexibleString", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: String) = encoder.encodeString(value)

    override fun deserialize(decoder: Decoder): String {
        val jsonDecoder = decoder as? JsonDecoder ?: return decoder.decodeString()
        return when (val element = jsonDecoder.decodeJsonElement()) {
            JsonNull -> ""
            is JsonPrimitive -> element.contentOrNull.orEmpty()
            else -> ""
        }
    }
}

/**
 * The calendar/latest payload mixes numbers and numeric strings and may return null; this keeps
 * the decoder tolerant without treating a missing number as episode 0.
 */
@OptIn(ExperimentalSerializationApi::class)
private object CaliumNotificationFlexibleIntSerializer : KSerializer<Int?> {
    override val descriptor = PrimitiveSerialDescriptor("CaliumNotificationFlexibleInt", PrimitiveKind.INT)

    override fun serialize(encoder: Encoder, value: Int?) {
        if (value == null) encoder.encodeNull() else encoder.encodeInt(value)
    }

    override fun deserialize(decoder: Decoder): Int? {
        val jsonDecoder = decoder as? JsonDecoder ?: return decoder.decodeInt()
        return when (val element = jsonDecoder.decodeJsonElement()) {
            JsonNull -> null
            is JsonPrimitive -> element.intOrNull ?: element.contentOrNull?.toIntOrNull()
            else -> null
        }
    }
}
