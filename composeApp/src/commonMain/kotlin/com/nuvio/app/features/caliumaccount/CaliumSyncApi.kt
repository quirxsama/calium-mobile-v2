package com.nuvio.app.features.caliumaccount

/**
 * Calium `/api/sync/history` and `/api/sync/favorites` calls over the injected request
 * boundary. Responses keep the server envelope (`success`/`error`) so the ledger can enforce
 * "success is authoritative" before reconciling anything.
 */
internal class CaliumSyncApi(
    private val executor: CaliumRequestExecutor,
) {
    suspend fun pullHistory(token: String): CaliumHistoryResponse {
        val response = execute(token, CaliumHttpMethod.Get, CaliumPaths.HISTORY)
        return decodeOrThrow {
            caliumSyncJson.decodeFromString<CaliumHistoryResponse>(response.body)
        }
    }

    suspend fun pushHistory(token: String, request: CaliumHistoryPushRequest) {
        executeJson(
            token = token,
            method = CaliumHttpMethod.Post,
            path = CaliumPaths.HISTORY,
            body = caliumSyncJson.encodeToString(CaliumHistoryPushRequest.serializer(), request),
        )
    }

    suspend fun deleteHistory(token: String, request: CaliumSyncDeleteRequest) {
        executeJson(
            token = token,
            method = CaliumHttpMethod.Delete,
            path = CaliumPaths.HISTORY,
            body = caliumSyncJson.encodeToString(CaliumSyncDeleteRequest.serializer(), request),
        )
    }

    suspend fun pullFavorites(token: String): CaliumFavoritesResponse {
        val response = execute(token, CaliumHttpMethod.Get, CaliumPaths.FAVORITES)
        return decodeOrThrow {
            caliumSyncJson.decodeFromString<CaliumFavoritesResponse>(response.body)
        }
    }

    suspend fun pushFavorites(token: String, request: CaliumFavoritesPushRequest) {
        executeJson(
            token = token,
            method = CaliumHttpMethod.Post,
            path = CaliumPaths.FAVORITES,
            body = caliumSyncJson.encodeToString(CaliumFavoritesPushRequest.serializer(), request),
        )
    }

    suspend fun deleteFavorites(token: String, request: CaliumSyncDeleteRequest) {
        executeJson(
            token = token,
            method = CaliumHttpMethod.Delete,
            path = CaliumPaths.FAVORITES,
            body = caliumSyncJson.encodeToString(CaliumSyncDeleteRequest.serializer(), request),
        )
    }

    private suspend fun execute(
        token: String,
        method: CaliumHttpMethod,
        path: String,
        body: String? = null,
    ): CaliumResponse {
        val response = executor.executeSafely(
            CaliumRequest(method = method, path = path, body = body, bearerToken = token),
        )
        if (response.status == 401) {
            throw CaliumAccountException.Unauthorized(errorMessage(response))
        }
        if (response.status !in 200..299) {
            throw CaliumAccountException.Http(
                response.status,
                errorMessage(response) ?: "Calium isteği başarısız.",
            )
        }
        return response
    }

    private suspend fun executeJson(
        token: String,
        method: CaliumHttpMethod,
        path: String,
        body: String,
    ) {
        val response = execute(token, method, path, body)
        val ack = decodeOrThrow { caliumSyncJson.decodeFromString<CaliumSyncAckResponse>(response.body) }
        if (!ack.success) {
            throw CaliumAccountException.Http(
                response.status,
                ack.error?.takeIf { it.isNotBlank() } ?: "Calium senkronizasyonu başarısız.",
            )
        }
    }

    private inline fun <T> decodeOrThrow(block: () -> T): T = try {
        block()
    } catch (error: Throwable) {
        if (error is CaliumAccountException) throw error
        throw CaliumAccountException.InvalidResponse(
            error.message?.takeIf { it.isNotBlank() } ?: "Calium yanıtı okunamadı.",
        )
    }

    private fun errorMessage(response: CaliumResponse): String? =
        runCatching { caliumSyncJson.decodeFromString<CaliumSyncAckResponse>(response.body).error }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
}
