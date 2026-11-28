package com.nuvio.app.features.caliumtracking

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Typed Calium tracking API.
 *
 * All entry writes are versioned. The server enforces the version too; the client performs the
 * same guard before spending a request so a stale local row produces [CaliumTrackingErrorCode
 * .VERSION_CONFLICT] without a write, and a server 409 still maps to the same typed code after
 * a refresh.
 */
internal class CaliumTrackingApi(
    private val transport: CaliumTrackingTransport,
    private val sessionSource: CaliumTrackingSessionSource = CaliumTrackingSessionSource { null },
) {
    suspend fun snapshot(
        fence: CaliumTrackingSessionFence? = null,
    ): CaliumTrackingSnapshot {
        val response = call(
            CaliumTrackingHttpMethod.Get,
            CaliumTrackingPaths.INTEGRATIONS,
            null,
            fence = fence,
        )
        ensureSuccess(response)
        return decode<CaliumTrackingIntegrationsWire>(response).toDomain()
    }

    /**
     * Public provider configuration for the signed-out Calium sign-in panel.
     * `GET /api/integrations` computes `configured` from the server env and does not require a
     * session, so this call never wires an OAuth callback for an unconfigured provider.
     */
    suspend fun connections(): List<CaliumTrackingConnection> {
        val response = call(
            CaliumTrackingHttpMethod.Get,
            CaliumTrackingPaths.INTEGRATIONS,
            null,
            captureSession = false,
        )
        ensureSuccess(response)
        return decode<CaliumTrackingIntegrationsWire>(response)
            .connections
            .map { it.toDomain() }
    }

    suspend fun entries(
        fence: CaliumTrackingSessionFence? = null,
    ): List<CaliumTrackingEntry> {
        val response = call(
            CaliumTrackingHttpMethod.Get,
            CaliumTrackingPaths.TRACKING_ENTRIES,
            null,
            fence = fence,
        )
        ensureSuccess(response)
        return decode<CaliumTrackingEntriesWire>(response).entries.map { it.toDomain() }
    }

    suspend fun saveEntry(
        create: CaliumTrackingEntryCreate,
        fence: CaliumTrackingSessionFence? = null,
    ): CaliumTrackingEntry {
        create.validateForWrite()
        val response = call(
            CaliumTrackingHttpMethod.Patch,
            CaliumTrackingPaths.TRACKING_ENTRIES,
            create.toJson().toString(),
            fence = fence,
        )
        ensureSuccess(response)
        return decodeEntry(response)
    }

    suspend fun saveEntry(
        update: CaliumTrackingEntryUpdate,
        fence: CaliumTrackingSessionFence? = null,
    ): CaliumTrackingEntry {
        update.validateForWrite()
        val response = call(
            CaliumTrackingHttpMethod.Patch,
            CaliumTrackingPaths.TRACKING_ENTRIES,
            update.toJson().toString(),
            fence = fence,
        )
        ensureSuccess(response)
        return decodeEntry(response)
    }

    suspend fun updateProgress(
        entryId: String,
        version: Int,
        completedEpisodes: Int,
        fence: CaliumTrackingSessionFence? = null,
    ): CaliumTrackingEntry {
        if (entryId.isBlank()) throw invalidTrackingRequest("entryId must not be blank")
        if (version <= 0) throw invalidTrackingRequest("version must be positive")
        if (completedEpisodes !in 0..100_000) {
            throw invalidTrackingRequest("completedEpisodes must be between 0 and 100000")
        }
        val body = buildJsonObject {
            put("entryId", entryId)
            put("version", version)
            put("completedEpisodes", completedEpisodes)
        }.toString()
        val response = call(
            CaliumTrackingHttpMethod.Post,
            CaliumTrackingPaths.TRACKING_PROGRESS,
            body,
            fence = fence,
        )
        ensureSuccess(response)
        return decodeEntry(response)
    }

    suspend fun deleteEntry(
        entryId: String,
        version: Int,
        fence: CaliumTrackingSessionFence? = null,
    ) {
        if (entryId.isBlank()) throw invalidTrackingRequest("entryId must not be blank")
        if (version <= 0) throw invalidTrackingRequest("version must be positive")
        val body = buildJsonObject {
            put("id", entryId)
            put("version", version)
        }.toString()
        val response = call(
            CaliumTrackingHttpMethod.Delete,
            CaliumTrackingPaths.TRACKING_ENTRIES,
            body,
            fence = fence,
        )
        ensureSuccess(response)
        val envelope = decode<CaliumTrackingMutationWire>(response)
        if (envelope.success == false) {
            throw CaliumTrackingException(CaliumTrackingErrorCode.UNKNOWN, response.status)
        }
    }

    suspend fun resolveConflict(
        entryId: String,
        provider: CaliumTrackingProvider,
        conflictVersion: Int,
        entryVersion: Int,
        choice: CaliumTrackingChoice,
        confirmDeletion: Boolean = false,
        fence: CaliumTrackingSessionFence? = null,
    ) {
        if (entryId.isBlank()) throw invalidTrackingRequest("entryId must not be blank")
        if (conflictVersion < 0) throw invalidTrackingRequest("conflict version must not be negative")
        if (entryVersion <= 0) throw invalidTrackingRequest("entry version must be positive")
        val body = buildJsonObject {
            put("entryId", entryId)
            put("provider", provider.wireValue)
            put("version", conflictVersion)
            put("entryVersion", entryVersion)
            put("choice", choice.wireValue)
            if (confirmDeletion) put("confirmDeletion", true)
        }.toString()
        val response = call(
            CaliumTrackingHttpMethod.Post,
            CaliumTrackingPaths.TRACKING_CONFLICTS_RESOLVE,
            body,
            fence = fence,
        )
        ensureSuccess(response)
        val envelope = decode<CaliumTrackingMutationWire>(response)
        if (envelope.resolved == false) {
            throw CaliumTrackingException(CaliumTrackingErrorCode.UNKNOWN, response.status)
        }
    }

    suspend fun requestSync(
        fence: CaliumTrackingSessionFence? = null,
    ) {
        val response = call(
            CaliumTrackingHttpMethod.Post,
            CaliumTrackingPaths.INTEGRATIONS_SYNC,
            null,
            fence = fence,
        )
        ensureSuccess(response)
    }

    suspend fun disconnect(
        provider: CaliumTrackingProvider,
        password: String? = null,
        reauthToken: String? = null,
        fence: CaliumTrackingSessionFence? = null,
    ) {
        val body = buildJsonObject {
            password?.takeIf { it.isNotEmpty() }?.let { put("password", it) }
            reauthToken?.takeIf { it.isNotEmpty() }?.let { put("reauthToken", it) }
        }.toString()
        val response = call(
            CaliumTrackingHttpMethod.Delete,
            CaliumTrackingPaths.integration(provider),
            body,
            fence = fence,
        )
        ensureSuccess(response)
        val envelope = decode<CaliumTrackingMutationWire>(response)
        if (envelope.disconnected == false) {
            throw CaliumTrackingException(CaliumTrackingErrorCode.UNKNOWN, response.status)
        }
    }

    private suspend fun call(
        method: CaliumTrackingHttpMethod,
        path: String,
        body: String?,
        fence: CaliumTrackingSessionFence? = null,
        captureSession: Boolean = true,
    ): CaliumTrackingHttpResponse {
        val expected = fence ?: if (captureSession) sessionSource.current() else null
        if (expected != null && !expected.isCurrent()) {
            throw sessionChanged()
        }
        val response = try {
            if (expected != null) {
                transport.executeFenced(
                    method = method,
                    path = path,
                    body = body,
                    fence = expected,
                )
            } else {
                transport.execute(method = method, path = path, body = body)
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: CaliumTrackingException) {
            throw error
        } catch (error: Throwable) {
            throw CaliumTrackingException(
                code = CaliumTrackingErrorCode.NETWORK,
                message = error.message?.takeIf { it.isNotBlank() } ?: "Calium tracking request failed.",
                cause = error,
            )
        }
        if (expected != null && !expected.isCurrent()) {
            throw sessionChanged()
        }
        return response
    }

    private fun CaliumTrackingSessionFence.isCurrent(): Boolean =
        sessionSource.current() == this

    private fun sessionChanged(): CaliumTrackingException = CaliumTrackingException(
        code = CaliumTrackingErrorCode.CANCELLED,
        message = "Calium session changed during the tracking request.",
    )

    private fun ensureSuccess(response: CaliumTrackingHttpResponse) {
        if (response.status in 200..299) return
        throw trackingError(response)
    }

    private fun decodeEntry(response: CaliumTrackingHttpResponse): CaliumTrackingEntry {
        val envelope = decode<CaliumTrackingEntryEnvelopeWire>(response)
        val entry = envelope.entry
            ?: throw CaliumTrackingException(
                CaliumTrackingErrorCode.INVALID_RESPONSE,
                response.status,
                "Calium tracking response has no entry",
            )
        return entry.toDomain()
    }

    private inline fun <reified T> decode(response: CaliumTrackingHttpResponse): T = try {
        caliumTrackingJson.decodeFromString<T>(response.body)
    } catch (error: Throwable) {
        throw CaliumTrackingException(
            code = CaliumTrackingErrorCode.INVALID_RESPONSE,
            status = response.status,
            message = "Calium tracking response could not be decoded.",
            cause = error,
        )
    }

    private fun trackingError(response: CaliumTrackingHttpResponse): CaliumTrackingException {
        val wire = runCatching {
            caliumTrackingJson.decodeFromString<CaliumTrackingErrorWire>(response.body).error
        }.getOrNull()
        val code = CaliumTrackingErrorCode.fromWire(wire)
            ?: defaultErrorCode(response.status)
        return CaliumTrackingException(code = code, status = response.status)
    }

    private fun defaultErrorCode(status: Int): CaliumTrackingErrorCode = when (status) {
        400 -> CaliumTrackingErrorCode.INVALID_REQUEST
        401 -> CaliumTrackingErrorCode.UNAUTHORIZED
        404 -> CaliumTrackingErrorCode.NOT_FOUND
        409 -> CaliumTrackingErrorCode.CONFLICT
        410 -> CaliumTrackingErrorCode.EXPIRED
        429 -> CaliumTrackingErrorCode.RATE_LIMITED
        503 -> CaliumTrackingErrorCode.NOT_CONFIGURED
        else -> CaliumTrackingErrorCode.UNKNOWN
    }
}

@kotlinx.serialization.Serializable
internal data class CaliumTrackingMutationWire(
    val success: Boolean? = null,
    val resolved: Boolean? = null,
    val disconnected: Boolean? = null,
    val queued: Boolean? = null,
    val error: String? = null,
)

private fun CaliumTrackingEntryCreate.validateForWrite() {
    if (title.isBlank()) throw invalidTrackingRequest("title must not be blank")
    if (title.length > 500) throw invalidTrackingRequest("title is too long")
    if (sourceId != null && sourceId.length > 200) throw invalidTrackingRequest("sourceId is too long")
    if (sourceId.isNullOrBlank() && malId == null && anilistId == null) {
        throw invalidTrackingRequest("an entry needs a sourceId or an external mapping")
    }
    if (totalEpisodes != null && totalEpisodes !in 1..100_000) {
        throw invalidTrackingRequest("totalEpisodes must be between 1 and 100000")
    }
    if (malId != null && malId <= 0) throw invalidTrackingRequest("malId must be positive")
    if (anilistId != null && anilistId <= 0) throw invalidTrackingRequest("anilistId must be positive")
    if ((malId != null || anilistId != null) && !confirmMapping) {
        throw CaliumTrackingException(CaliumTrackingErrorCode.MAPPING_CONFIRMATION_REQUIRED)
    }
    value.validate()
}

private fun CaliumTrackingEntryUpdate.validateForWrite() {
    if (id.isBlank()) throw invalidTrackingRequest("id must not be blank")
    if (version <= 0) throw invalidTrackingRequest("version must be positive")
    value.validate()
}

private fun CaliumTrackingEntryCreate.toJson(): JsonObject = buildJsonObject {
    put("title", title)
    if (!sourceId.isNullOrBlank()) put("sourceId", sourceId)
    totalEpisodes?.let { put("totalEpisodes", it) }
    malId?.let { put("malId", it) }
    anilistId?.let { put("anilistId", it) }
    if (confirmMapping) put("confirmMapping", true)
    if (!value.isEmpty()) put("value", value.toJson())
}

private fun CaliumTrackingEntryUpdate.toJson(): JsonObject = buildJsonObject {
    put("id", id)
    put("version", version)
    if (!value.isEmpty()) put("value", value.toJson())
}

internal fun CaliumTrackingValuePatch.isEmpty(): Boolean =
    status == null &&
        progress == null &&
        score == null &&
        repeat == null &&
        rewatching == null &&
        startedAt == null &&
        completedAt == null &&
        poster == null &&
        !clearStartedAt &&
        !clearCompletedAt &&
        !clearPoster

internal fun CaliumTrackingValuePatch.toJson(): JsonObject = buildJsonObject {
    status?.let { put("status", it.wireValue) }
    progress?.let { put("progress", it) }
    score?.let { put("score", it) }
    repeat?.let { put("repeat", it) }
    rewatching?.let { put("rewatching", it) }
    when {
        clearStartedAt -> put("startedAt", JsonNull)
        startedAt != null -> put("startedAt", startedAt)
    }
    when {
        clearCompletedAt -> put("completedAt", JsonNull)
        completedAt != null -> put("completedAt", completedAt)
    }
    when {
        clearPoster -> put("poster", JsonNull)
        poster != null -> put("poster", poster)
    }
}
