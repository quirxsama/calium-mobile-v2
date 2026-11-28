package com.nuvio.app.features.caliumaccount

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.roundToLong

/**
 * Wire contracts for Calium `/api/sync/history` and `/api/sync/favorites`.
 *
 * Field names, optionality and ranges are taken from the original server:
 * - `src/app/api/sync/history/route.ts` (`HistoryItemSchema`, GET select, DELETE body)
 * - `src/app/api/sync/favorites/route.ts` (`FavoriteItemSchema`, GET select, DELETE body)
 * - `prisma/schema.prisma` models `HistoryItem` / `Favorite`
 *
 * Server facts encoded here:
 * - timestamps are epoch milliseconds (`DateTime.getTime()`), not ISO strings;
 * - `progress` and `duration` are `Float` columns, so JSON numbers; the server stores
 *   them verbatim and never interprets them (see [caliumHistoryPositionMs]);
 * - `animeName` 1..300 chars, `episodeId`/`animeId` 1..64 chars, `episodeName` 1..300;
 * - POST bodies carry at most 500 rows; GET history returns at most 100 rows, newest
 *   first; favorites GET has no cap;
 * - favorites are upsert-only and `addedAt` is written only on create, so a rename
 *   keeps the original `addedAt`;
 * - on DELETE, `{"all":true}` wins over `animeIds`, duplicate ids are collapsed and an
 *   empty body is a successful no-op;
 * - history POST clamps `updatedAt` to `min(updatedAt, serverNow)` and skips rows whose
 *   stored `updatedAt` is greater than or equal to the incoming one.
 */
internal val caliumSyncJson: Json = Json {
    ignoreUnknownKeys = true
}

/** Server-side row cap on `GET /api/sync/history`. */
internal const val CALIUM_HISTORY_CAP = 100

/** Server-side row cap on the `history` / `favorites` arrays of a POST body. */
internal const val CALIUM_SYNC_PUSH_LIMIT = 500

/** One `history[]` row. `updatedAt` is the last-write-wins version, in epoch milliseconds. */
@Serializable
internal data class CaliumHistoryWire(
    val animeId: String,
    val animeName: String,
    val poster: String? = null,
    val episodeId: String,
    val episodeName: String,
    val episodeNumber: Int? = null,
    val seasonNumber: Int? = null,
    /** Seconds of playback position. The Calium web player and this client write seconds. */
    val progress: Double,
    /** Seconds, on both clients. */
    val duration: Double,
    val completedEpisodes: Int? = null,
    val totalEpisodes: Int? = null,
    val pendingNext: Boolean = false,
    val updatedAt: Long,
) : CaliumSyncRecord {
    override val syncId: String get() = animeId
    override val syncVersion: Long get() = updatedAt
}

/** One `favorites[]` row; `id` is the raw Calium anime id. */
@Serializable
internal data class CaliumFavoriteWire(
    val id: String,
    val name: String,
    val poster: String? = null,
    val addedAt: Long,
) : CaliumSyncRecord {
    override val syncId: String get() = id
    override val syncVersion: Long get() = addedAt
}

@Serializable
internal data class CaliumHistoryPushRequest(
    val history: List<CaliumHistoryWire>,
)

@Serializable
internal data class CaliumFavoritesPushRequest(
    val favorites: List<CaliumFavoriteWire>,
)

/** Shared body of `DELETE /api/sync/history` and `DELETE /api/sync/favorites`. */
@Serializable
internal data class CaliumSyncDeleteRequest(
    val animeIds: List<String> = emptyList(),
    val all: Boolean = false,
)

@Serializable
internal data class CaliumHistoryResponse(
    val success: Boolean,
    val error: String? = null,
    val history: List<CaliumHistoryWire> = emptyList(),
)

@Serializable
internal data class CaliumFavoritesResponse(
    val success: Boolean,
    val error: String? = null,
    val favorites: List<CaliumFavoriteWire> = emptyList(),
)

/** Envelope used by `POST` and `DELETE` on both sync routes. */
@Serializable
internal data class CaliumSyncAckResponse(
    val success: Boolean,
    val error: String? = null,
)

/**
 * Converts a server `progress` value into the playback position in milliseconds.
 *
 * Canonical unit: **seconds of position**, because that is what the Calium web player writes
 * (`Calium/src/lib/storage/history.ts` documents `progress` as seconds) and what this client
 * writes from an exact `lastPositionMs`. The server stores the number verbatim, so the read
 * side has to cope with two historical writers:
 *
 * - **Former Nuvio rows** are recognisable: this client used to write a 0..1 fraction together
 *   with a composite `calium:<anime>:<season>:<episode>` episode id. A composite id plus
 *   `progress <= 1` is therefore read as that fraction and preserved. With no usable duration
 *   the fraction cannot be converted, so it is unusable (0) instead of being read as 0..1
 *   seconds.
 * - **Unmarked rows** (`progress <= 1` with a raw backend episode id) are ambiguous: the old
 *   Flutter client wrote fractions there, the web player writes sub-second seconds. There is no
 *   provenance bit on the wire, so the rule is to read them as seconds, subsecond values
 *   included. That fails safe: a legacy fraction resumes at the start instead of jumping up to
 *   a whole episode forward, and a genuine sub-second row is exact.
 *
 * `progress > 1` is always seconds, even with a composite episode id. Percent is never guessed:
 * no shipped Calium path writes 0..100. [explicitPositionMs] wins over every interpretation: an
 * exact position already in milliseconds needs no unit guessing. A position beyond the known
 * duration is clamped; NaN/infinite progress without an explicit position is unusable (`null`)
 * instead of inventing a position.
 */
internal fun caliumHistoryPositionMs(
    rawProgress: Double,
    durationSeconds: Double,
    episodeId: String,
    explicitPositionMs: Long? = null,
): Long? {
    val durationMs = if (durationSeconds.isFinite() && durationSeconds > 0.0) {
        (durationSeconds * 1_000.0).roundToLong().coerceAtLeast(0L)
    } else {
        0L
    }
    val positionMs = when {
        explicitPositionMs != null -> explicitPositionMs.coerceAtLeast(0L)
        !rawProgress.isFinite() -> return null
        rawProgress <= 0.0 -> 0L
        rawProgress > 1.0 -> (rawProgress * 1_000.0).roundToLong()
        // Former Nuvio fraction, proven by the composite episode id it shipped with. Without a
        // duration there is no authoritative position to recover.
        isCaliumCanonicalEpisodeId(episodeId) ->
            if (durationMs > 0L) (rawProgress * durationMs.toDouble()).roundToLong() else 0L
        // Ambiguous provenance: seconds is the rule that can only under-seek.
        else -> (rawProgress * 1_000.0).roundToLong()
    }.coerceAtLeast(0L)
    return if (durationMs > 0L) positionMs.coerceAtMost(durationMs) else positionMs
}

/**
 * Whether [episodeId] is this client's canonical episode video id
 * (`calium:<animeId>:<season>:<episode>`), i.e. the id it wrote while the wire `progress`
 * field was still a 0..1 fraction.
 */
internal fun isCaliumCanonicalEpisodeId(episodeId: String?): Boolean {
    val value = episodeId?.trim()?.takeIf { it.isNotEmpty() } ?: return false
    if (!value.startsWith(CaliumContentIds.PREFIX, ignoreCase = true)) return false
    val parts = value.split(':')
    if (parts.size < 4) return false
    return parts[parts.size - 2].toIntOrNull() != null &&
        parts[parts.size - 1].toIntOrNull() != null
}

/**
 * Normalizes one pending ledger row before it is pushed.
 *
 * Returns the row to send, or `null` to keep it queued for a later sync cycle. Only rows this
 * client itself wrote with a composite episode id are rewritten, and only when the raw backend
 * id can be resolved from the season/episode numbers. A row is never rewritten to a fabricated
 * id: an unresolved row stays local and is retried after the content mapping is available.
 */
internal fun interface CaliumHistoryRowNormalizer {
    suspend fun normalize(row: CaliumHistoryWire): CaliumHistoryWire?
}

