package com.nuvio.app.features.caliumtracking

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Typed Calium tracking (AniList / MyAnimeList) models.
 *
 * The contracts mirror the local Calium backend:
 * - `GET /api/integrations` -> `{connections, entries, conflicts}`
 * - `GET /api/tracking/entries` -> `{entries}`
 * - `PATCH /api/tracking/entries` -> `{entry}`
 * - `POST /api/tracking/progress` -> `{entry}`
 * - `POST /api/tracking/conflicts/resolve` -> `{resolved}`
 * - `DELETE /api/tracking/entries` -> `{success}`
 *
 * Entries are versioned by the server; every write that targets an existing entry carries the
 * version it was read from. Scores are always POINT_100 (AniList native, MAL score x 10) and
 * progress is a completed-episode count, never a percentage.
 */

internal enum class CaliumTrackingProvider(
    val wireValue: String,
    val displayName: String,
) {
    ANILIST("anilist", "AniList"),
    MAL("mal", "MyAnimeList");

    companion object {
        fun fromWire(value: String?): CaliumTrackingProvider? {
            val normalized = value?.trim()?.lowercase() ?: return null
            return entries.firstOrNull { it.wireValue == normalized }
        }
    }
}

internal enum class CaliumTrackingStatus(val wireValue: String) {
    WATCHING("watching"),
    COMPLETED("completed"),
    ON_HOLD("on_hold"),
    DROPPED("dropped"),
    PLAN_TO_WATCH("plan_to_watch");

    companion object {
        fun fromWire(value: String?): CaliumTrackingStatus? {
            val normalized = value?.trim()?.lowercase() ?: return null
            return entries.firstOrNull { it.wireValue == normalized }
        }
    }
}

internal enum class CaliumTrackingIntent(val wireValue: String) {
    LOGIN("login"),
    LINK("link"),
    REAUTH("reauth"),
}

internal enum class CaliumTrackingChoice(val wireValue: String) {
    LOCAL("local"),
    REMOTE("remote"),
}

internal enum class CaliumTrackingConnectionStatus(val wireValue: String) {
    CONNECTED("connected"),
    DISCONNECTED("disconnected"),
    RETRYING("retrying"),
    REAUTH_REQUIRED("reauth_required"),
    DISABLED("disabled"),
    UNKNOWN("unknown");

    companion object {
        fun fromWire(value: String?): CaliumTrackingConnectionStatus {
            val normalized = value?.trim()?.lowercase() ?: return UNKNOWN
            return entries.firstOrNull { it.wireValue == normalized } ?: UNKNOWN
        }
    }
}

internal data class CaliumTrackingCapabilities(
    val datesWrite: Boolean = true,
    val scoreStep: Int = 1,
) {
    init {
        require(scoreStep in 1..100) { "Score step must be between 1 and 100" }
    }

    /** Rounds a POINT_100 score to the provider's write resolution (MAL uses 10). */
    fun normalizeScore(score: Int): Int {
        val bounded = score.coerceIn(0, 100)
        if (scoreStep <= 1) return bounded
        return (((bounded + scoreStep / 2) / scoreStep) * scoreStep).coerceAtMost(100)
    }
}

internal data class CaliumTrackingValue(
    val status: CaliumTrackingStatus? = null,
    val progress: Int = 0,
    val score: Int = 0,
    val repeat: Int = 0,
    val rewatching: Boolean = false,
    val startedAt: String? = null,
    val completedAt: String? = null,
    val poster: String? = null,
)

/**
 * Partial value for a create or update. `null` means "omit"; the clear flags send an explicit
 * JSON null so the server can clear a previously stored date or poster.
 */
internal data class CaliumTrackingValuePatch(
    val status: CaliumTrackingStatus? = null,
    val progress: Int? = null,
    val score: Int? = null,
    val repeat: Int? = null,
    val rewatching: Boolean? = null,
    val startedAt: String? = null,
    val completedAt: String? = null,
    val poster: String? = null,
    val clearStartedAt: Boolean = false,
    val clearCompletedAt: Boolean = false,
    val clearPoster: Boolean = false,
)

internal data class CaliumTrackingEntry(
    val id: String,
    val sourceId: String? = null,
    val malId: Int? = null,
    val anilistId: Int? = null,
    val title: String,
    val totalEpisodes: Int? = null,
    val mapping: String = "unmapped",
    val value: CaliumTrackingValue = CaliumTrackingValue(),
    val version: Int = 1,
    val deleted: Boolean = false,
    val updatedAt: String? = null,
) {
    val mappingConfirmed: Boolean get() = mapping == "confirmed"
}

internal data class CaliumTrackingConnection(
    val provider: CaliumTrackingProvider?,
    val providerWireValue: String,
    val connected: Boolean = false,
    val username: String? = null,
    val status: CaliumTrackingConnectionStatus = CaliumTrackingConnectionStatus.UNKNOWN,
    val lastSyncedAt: String? = null,
    val error: String? = null,
    val configured: Boolean = false,
    val capabilities: CaliumTrackingCapabilities = CaliumTrackingCapabilities(),
) {
    val isUsable: Boolean
        get() = connected && status != CaliumTrackingConnectionStatus.REAUTH_REQUIRED

    val requiresReauth: Boolean
        get() = status == CaliumTrackingConnectionStatus.REAUTH_REQUIRED || error == "reauth_required"
}

internal data class CaliumTrackingConflict(
    val entryId: String,
    val provider: CaliumTrackingProvider?,
    val providerWireValue: String,
    val version: Int,
    val fields: List<String> = emptyList(),
    val base: CaliumTrackingValue? = null,
    val remote: CaliumTrackingValue? = null,
) {
    val isDeletion: Boolean get() = "deletion" in fields
}

internal data class CaliumTrackingSnapshot(
    val connections: List<CaliumTrackingConnection> = emptyList(),
    val entries: List<CaliumTrackingEntry> = emptyList(),
    val conflicts: List<CaliumTrackingConflict> = emptyList(),
) {
    fun connection(provider: CaliumTrackingProvider): CaliumTrackingConnection? =
        connections.firstOrNull { it.provider == provider }
}

internal data class CaliumTrackingEntryCreate(
    val title: String,
    val sourceId: String? = null,
    val totalEpisodes: Int? = null,
    val malId: Int? = null,
    val anilistId: Int? = null,
    val value: CaliumTrackingValuePatch = CaliumTrackingValuePatch(),
    val confirmMapping: Boolean = false,
)

internal data class CaliumTrackingEntryUpdate(
    val id: String,
    val version: Int,
    val value: CaliumTrackingValuePatch,
)

internal enum class CaliumTrackingErrorCode(val wireValue: String) {
    UNAUTHORIZED("unauthorized"),
    INVALID_REQUEST("invalid_request"),
    INVALID_ORIGIN("invalid_origin"),
    NOT_CONFIGURED("integration_not_configured"),
    RATE_LIMITED("rate_limited"),
    NOT_FOUND("not_found"),
    CONFLICT("conflict"),
    VERSION_CONFLICT("version_conflict"),
    MAPPING_CONFIRMATION_REQUIRED("mapping_confirmation_required"),
    MAPPING_IN_USE("mapping_in_use"),
    MAPPING_ALREADY_EXISTS("mapping_already_exists"),
    DELETION_CONFIRMATION_REQUIRED("deletion_confirmation_required"),
    REAUTH_REQUIRED("reauth_required"),
    LAST_LOGIN_METHOD("last_login_method"),
    INTEGRATION_BUSY("integration_busy"),
    ALREADY_LINKED("already_linked"),
    PROVIDER_ALREADY_CONNECTED("provider_already_connected"),
    IDENTITY_MISMATCH("identity_mismatch"),
    INVALID_TRANSACTION("invalid_transaction"),
    EXPIRED("expired"),
    ALREADY_CONSUMED("already_consumed"),
    AUTHORIZATION_DENIED("authorization_denied"),
    AUTHORIZATION_FAILED("authorization_failed"),
    PENDING("pending"),
    CANCELLED("cancelled"),
    NETWORK("network"),
    TIMEOUT("timeout"),
    INVALID_RESPONSE("invalid_response"),
    BUSY("busy"),
    UNKNOWN("unknown");

    companion object {
        fun fromWire(value: String?): CaliumTrackingErrorCode? =
            entries.firstOrNull { it.wireValue == value?.trim()?.lowercase() }
    }
}

internal class CaliumTrackingException(
    val code: CaliumTrackingErrorCode,
    val status: Int = 0,
    message: String = code.wireValue,
    cause: Throwable? = null,
) : Exception(message, cause) {
    override fun toString(): String =
        "CaliumTrackingException(code=${code.wireValue}, status=$status)"
}

internal data class CaliumTrackingFailure(
    val code: CaliumTrackingErrorCode,
    val status: Int = 0,
)

internal fun CaliumTrackingException.toFailure(): CaliumTrackingFailure =
    CaliumTrackingFailure(code = code, status = status)

internal sealed interface CaliumTrackingResult<out T> {
    data class Success<T>(val value: T) : CaliumTrackingResult<T>
    data class Failure(val error: CaliumTrackingException) : CaliumTrackingResult<Nothing>
}

internal fun CaliumTrackingException.asFailure(): CaliumTrackingResult.Failure =
    CaliumTrackingResult.Failure(this)

internal fun isValidCaliumTrackingDate(value: String?): Boolean {
    if (value == null) return true
    return CALIUM_TRACKING_DATE.matches(value)
}

internal fun CaliumTrackingValuePatch.validate() {
    progress?.let {
        if (it !in 0..100_000) throw invalidTrackingRequest("progress must be between 0 and 100000")
    }
    score?.let {
        if (it !in 0..100) throw invalidTrackingRequest("score must be between 0 and 100")
    }
    repeat?.let {
        if (it !in 0..10_000) throw invalidTrackingRequest("repeat must be between 0 and 10000")
    }
    if (!isValidCaliumTrackingDate(startedAt)) {
        throw invalidTrackingRequest("startedAt must be YYYY, YYYY-MM or YYYY-MM-DD")
    }
    if (!isValidCaliumTrackingDate(completedAt)) {
        throw invalidTrackingRequest("completedAt must be YYYY, YYYY-MM or YYYY-MM-DD")
    }
}

internal fun invalidTrackingRequest(message: String): CaliumTrackingException =
    CaliumTrackingException(
        code = CaliumTrackingErrorCode.INVALID_REQUEST,
        message = message,
    )

internal val caliumTrackingJson = Json {
    ignoreUnknownKeys = true
    isLenient = false
}

private val CALIUM_TRACKING_DATE =
    Regex("^\\d{4}(-(0[1-9]|1[0-2])(-(0[1-9]|[12]\\d|3[01]))?)?$")

// --- Wire models -------------------------------------------------------------------------

@Serializable
internal data class CaliumTrackingValueWire(
    val status: String? = null,
    val progress: Int = 0,
    val score: Int = 0,
    val repeat: Int = 0,
    val rewatching: Boolean = false,
    val startedAt: String? = null,
    val completedAt: String? = null,
    val poster: String? = null,
)

@Serializable
internal data class CaliumTrackingEntryWire(
    val id: String,
    val sourceId: String? = null,
    val malId: Int? = null,
    val anilistId: Int? = null,
    val title: String,
    val totalEpisodes: Int? = null,
    val mapping: String = "unmapped",
    val value: CaliumTrackingValueWire = CaliumTrackingValueWire(),
    val version: Int = 1,
    val deleted: Boolean = false,
    val updatedAt: String? = null,
)

@Serializable
internal data class CaliumTrackingCapabilitiesWire(
    val datesWrite: Boolean = true,
    val scoreStep: Int = 1,
)

@Serializable
internal data class CaliumTrackingConnectionWire(
    val provider: String,
    val connected: Boolean = false,
    val username: String? = null,
    val status: String = "disconnected",
    val lastSyncedAt: String? = null,
    val error: String? = null,
    val configured: Boolean = false,
    val capabilities: CaliumTrackingCapabilitiesWire? = null,
)

@Serializable
internal data class CaliumTrackingConflictWire(
    val entryId: String,
    val provider: String,
    val version: Int = 0,
    val fields: List<String> = emptyList(),
    val base: CaliumTrackingValueWire? = null,
    val remote: CaliumTrackingValueWire? = null,
)

@Serializable
internal data class CaliumTrackingIntegrationsWire(
    val connections: List<CaliumTrackingConnectionWire> = emptyList(),
    val entries: List<CaliumTrackingEntryWire> = emptyList(),
    val conflicts: List<CaliumTrackingConflictWire> = emptyList(),
)

@Serializable
internal data class CaliumTrackingEntriesWire(
    val entries: List<CaliumTrackingEntryWire> = emptyList(),
)

@Serializable
internal data class CaliumTrackingEntryEnvelopeWire(
    val entry: CaliumTrackingEntryWire? = null,
    val success: Boolean? = null,
    val error: String? = null,
)

@Serializable
internal data class CaliumTrackingErrorWire(val error: String? = null)

internal fun CaliumTrackingValueWire.toDomain(): CaliumTrackingValue = CaliumTrackingValue(
    status = CaliumTrackingStatus.fromWire(status),
    progress = progress,
    score = score,
    repeat = repeat,
    rewatching = rewatching,
    startedAt = startedAt,
    completedAt = completedAt,
    poster = poster,
)

internal fun CaliumTrackingEntryWire.toDomain(): CaliumTrackingEntry = CaliumTrackingEntry(
    id = id,
    sourceId = sourceId,
    malId = malId,
    anilistId = anilistId,
    title = title,
    totalEpisodes = totalEpisodes,
    mapping = mapping,
    value = value.toDomain(),
    version = version.coerceAtLeast(1),
    deleted = deleted,
    updatedAt = updatedAt,
)

internal fun CaliumTrackingConnectionWire.toDomain(): CaliumTrackingConnection =
    CaliumTrackingConnection(
        provider = CaliumTrackingProvider.fromWire(provider),
        providerWireValue = provider,
        connected = connected,
        username = username,
        status = CaliumTrackingConnectionStatus.fromWire(status),
        lastSyncedAt = lastSyncedAt,
        error = error,
        configured = configured,
        capabilities = capabilities?.let {
            CaliumTrackingCapabilities(datesWrite = it.datesWrite, scoreStep = it.scoreStep)
        } ?: CaliumTrackingCapabilities(),
    )

internal fun CaliumTrackingConflictWire.toDomain(): CaliumTrackingConflict =
    CaliumTrackingConflict(
        entryId = entryId,
        provider = CaliumTrackingProvider.fromWire(provider),
        providerWireValue = provider,
        version = version,
        fields = fields,
        base = base?.toDomain(),
        remote = remote?.toDomain(),
    )

internal fun CaliumTrackingIntegrationsWire.toDomain(): CaliumTrackingSnapshot =
    CaliumTrackingSnapshot(
        connections = connections.map { it.toDomain() },
        entries = entries.map { it.toDomain() },
        conflicts = conflicts.map { it.toDomain() },
    )
