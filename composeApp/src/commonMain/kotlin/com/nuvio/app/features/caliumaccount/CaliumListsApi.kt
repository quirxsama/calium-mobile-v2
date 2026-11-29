package com.nuvio.app.features.caliumaccount

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Account-bound Calium list calls over the injected request boundary. Every method takes the
 * session token from [CaliumAuthRepository]; there is no second session or list store.
 */
internal class CaliumListsApi(
    private val executor: CaliumRequestExecutor,
    private val patchExecutor: CaliumPatchExecutor = CaliumRuntimePatchExecutor,
) {
    suspend fun myLists(token: String): List<CaliumListSummary> {
        val envelope = request(token, CaliumHttpMethod.Get, CaliumPaths.LISTS)
        return envelope.lists.map { it.toSummary() }
    }

    /**
     * Lists the viewer liked via the optional `/api/lists/liked` route.
     *
     * The status is checked before decoding because an older server answers with Next's HTML
     * 404, which would otherwise surface as an invalid-response error instead of "unavailable".
     */
    suspend fun likedLists(token: String): List<CaliumListSummary> {
        val response = requestRaw(token, CaliumHttpMethod.Get, CaliumPaths.LIKED_LISTS)
        if (response.status == 404 || response.status == 405) {
            throw CaliumAccountException.Http(
                response.status,
                "Beğenilen listeler bu sunucuda kullanılamıyor.",
            )
        }
        return handleResponse(response).lists.map { it.toSummary() }
    }

    /** Removes the viewer's like. Used by the Library liked section; owned lists are unaffected. */
    suspend fun unlike(token: String, listId: String): Boolean {
        val envelope = handleResponse(
            requestRaw(token, CaliumHttpMethod.Delete, likePath(listId)),
        )
        return envelope.liked == false
    }

    suspend fun detail(token: String, listId: String): CaliumListDetail =
        request(token, CaliumHttpMethod.Get, listPath(listId)).toDetail()

    suspend fun create(
        token: String,
        name: String,
        description: String?,
        isPublic: Boolean,
    ): CaliumListSummary {
        val body = buildJsonObject {
            put("name", name.trim())
            put("description", description?.takeIf { it.isNotBlank() }?.let(::JsonPrimitive) ?: JsonNull)
            put("isPublic", isPublic)
        }.toString()
        val envelope = request(token, CaliumHttpMethod.Post, CaliumPaths.LISTS, body)
        val wire = envelope.list
            ?: throw CaliumAccountException.InvalidResponse("Calium listesi okunamadı.")
        return wire.toSummary()
    }

    suspend fun addItem(
        token: String,
        listId: String,
        animeId: String,
        name: String,
        poster: String?,
    ) {
        val body = buildJsonObject {
            put("animeId", animeId)
            put("name", name)
            put("poster", poster?.let(::JsonPrimitive) ?: JsonNull)
        }.toString()
        request(token, CaliumHttpMethod.Post, itemsPath(listId), body)
    }

    suspend fun removeItem(token: String, listId: String, animeId: String) {
        val body = buildJsonObject {
            put("animeId", animeId)
        }.toString()
        request(token, CaliumHttpMethod.Delete, itemsPath(listId), body)
    }

    suspend fun updateList(
        token: String,
        listId: String,
        name: String,
        description: String?,
        isPublic: Boolean,
    ): CaliumListSummary {
        val body = buildJsonObject {
            put("name", name.trim())
            // PATCH /api/lists/{id} calls description.trim() whenever the key is present, so a
            // JSON null is a 500. Blank means "clear": "" is trimmed to null by the server,
            // while an omitted key would keep the old description.
            put("description", description?.takeIf { it.isNotBlank() } ?: "")
            put("isPublic", isPublic)
        }.toString()
        val envelope = handleResponse(
            patchExecutor.patch(
                path = listPath(listId),
                body = body,
                bearerToken = token,
            ),
        )
        val wire = envelope.list
            ?: throw CaliumAccountException.InvalidResponse("Calium listesi okunamadı.")
        return wire.toSummary()
    }

    suspend fun deleteList(token: String, listId: String) {
        request(token, CaliumHttpMethod.Delete, listPath(listId))
    }

    private suspend fun request(
        token: String,
        method: CaliumHttpMethod,
        path: String,
        body: String? = null,
    ): CaliumListsEnvelope = handleResponse(
        requestRaw(token, method, path, body),
    )

    private suspend fun requestRaw(
        token: String,
        method: CaliumHttpMethod,
        path: String,
        body: String? = null,
    ): CaliumResponse = executor.executeSafely(
        CaliumRequest(method = method, path = path, body = body, bearerToken = token),
    )

    private fun handleResponse(response: CaliumResponse): CaliumListsEnvelope {
        if (response.status == 401) {
            throw CaliumAccountException.Unauthorized(errorMessage(response))
        }
        val envelope = decodeOrThrow(response)
        if (response.status !in 200..299 || !envelope.success) {
            throw CaliumAccountException.Http(
                response.status,
                envelope.error?.takeIf { it.isNotBlank() }
                    ?: errorMessage(response)
                    ?: "Calium listesi işlemi başarısız.",
            )
        }
        return envelope
    }

    private fun decodeOrThrow(response: CaliumResponse): CaliumListsEnvelope = try {
        caliumSyncJson.decodeFromString<CaliumListsEnvelope>(response.body)
    } catch (error: Throwable) {
        throw CaliumAccountException.InvalidResponse(
            error.message?.takeIf { it.isNotBlank() } ?: "Calium listesi okunamadı.",
        )
    }

    private fun errorMessage(response: CaliumResponse): String? =
        runCatching { caliumSyncJson.decodeFromString<CaliumListsEnvelope>(response.body).error }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }

    private fun listPath(listId: String): String = "${CaliumPaths.LISTS}/${requireListId(listId)}"

    private fun likePath(listId: String): String = "${listPath(listId)}/like"

    private fun itemsPath(listId: String): String = "${listPath(listId)}/items"

    private fun requireListId(listId: String): String {
        require(listId.isNotBlank() && listId.all { it.isLetterOrDigit() || it == '-' || it == '_' }) {
            "Invalid Calium list id"
        }
        return listId
    }
}
