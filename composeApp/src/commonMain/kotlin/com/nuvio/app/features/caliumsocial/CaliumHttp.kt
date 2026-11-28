package com.nuvio.app.features.caliumsocial

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.KSerializer

internal sealed class CaliumRoomException(message: String) : Exception(message) {
    class Unauthorized(message: String? = null) :
        CaliumRoomException(message ?: "Calium session rejected")

    class Http(
        val status: Int,
        val detail: String,
        message: String = detail,
    ) : CaliumRoomException(message)

    class Network(message: String) : CaliumRoomException(message)

    class InvalidResponse(message: String) : CaliumRoomException(message)

    class Unsupported(message: String) : CaliumRoomException(message)
}

internal fun Throwable.toCaliumRoomError(): CaliumRoomError = when (this) {
    is CaliumRoomException.Unauthorized -> CaliumRoomError.Unauthorized
    is CaliumRoomException.Network -> CaliumRoomError.Network
    is CaliumRoomException.InvalidResponse -> CaliumRoomError.InvalidResponse
    is CaliumRoomException.Unsupported -> CaliumRoomError.Unsupported
    is CaliumRoomException.Http -> when (status) {
        401 -> CaliumRoomError.Unauthorized
        403 -> CaliumRoomError.Forbidden
        404 -> CaliumRoomError.NotFound
        410 -> CaliumRoomError.Ended
        429 -> CaliumRoomError.RateLimited
        else -> CaliumRoomError.Unknown
    }

    else -> CaliumRoomError.Unknown
}

internal fun Throwable.toCaliumRoomDetail(fallback: String): String = when (this) {
    is CaliumRoomException.Http -> detail.takeIf { it.isNotBlank() } ?: fallback
    is CaliumRoomException.Unauthorized -> message?.takeIf { it.isNotBlank() } ?: fallback
    is CaliumRoomException.Network -> message?.takeIf { it.isNotBlank() } ?: fallback
    is CaliumRoomException.InvalidResponse -> fallback
    is CaliumRoomException.Unsupported -> message?.takeIf { it.isNotBlank() } ?: fallback
    else -> fallback
}

/**
 * Thin wrapper over [CaliumRoomGateway] that maps transport and HTTP failures once. The
 * gateway owns origin/auth; this class never sees a token.
 */
internal class CaliumHttp(
    private val gateway: CaliumRoomGateway,
) {
    suspend fun execute(
        method: CaliumRoomHttpMethod,
        path: String,
        body: String? = null,
    ): String {
        val response = try {
            gateway.request(method = method, path = path, body = body)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            throw CaliumRoomException.Network(
                error.message?.takeIf { it.isNotBlank() } ?: "Calium isteği başarısız.",
            )
        }
        return mapResponse(response)
    }

    suspend fun executeQuery(
        query: CaliumRoomQuery,
        method: CaliumRoomHttpMethod,
        path: String,
        queryParams: Map<String, String>,
        body: String? = null,
    ): String {
        val response = try {
            query.request(method = method, path = path, query = queryParams, body = body)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            throw CaliumRoomException.Network(
                error.message?.takeIf { it.isNotBlank() } ?: "Calium isteği başarısız.",
            )
        }
        return mapResponse(response)
    }

    private fun mapResponse(response: CaliumRoomHttpResponse): String {
        if (response.status == 401) throw CaliumRoomException.Unauthorized()
        if (response.status !in 200..299) {
            val detail = runCatching {
                caliumRoomJson.decodeFromString(CaliumErrorEnvelope.serializer(), response.body).error
            }.getOrNull().orEmpty()
            throw CaliumRoomException.Http(
                status = response.status,
                detail = detail.takeIf { it.isNotBlank() } ?: "Calium HTTP ${response.status}",
            )
        }
        return response.body
    }

    fun <T> decode(body: String, serializer: KSerializer<T>): T = try {
        caliumRoomJson.decodeFromString(serializer, body)
    } catch (error: Throwable) {
        if (error is CaliumRoomException) throw error
        throw CaliumRoomException.InvalidResponse(
            error.message?.takeIf { it.isNotBlank() } ?: "Calium yanıtı okunamadı.",
        )
    }
}
