package com.nuvio.app.features.caliumaccount

import com.nuvio.app.features.caliumcontent.CaliumContentIds as CaliumEpisodeContentIds
import com.nuvio.app.features.library.LibraryItem
import com.nuvio.app.features.library.sync.LibraryDeltaEvent
import com.nuvio.app.features.library.sync.LibrarySyncAdapter
import com.nuvio.app.features.library.sync.LibrarySyncKey
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import com.nuvio.app.features.watchprogress.WatchProgressSourceLocal
import com.nuvio.app.features.watchprogress.buildWatchProgressKey
import com.nuvio.app.features.watchprogress.resolvedProgressKey
import com.nuvio.app.features.watching.sync.ProgressDeltaEvent
import com.nuvio.app.features.watching.sync.ProgressSyncAdapter
import com.nuvio.app.features.watching.sync.ProgressSyncRecord
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.roundToLong

/**
 * Content ids: Calium sync keys are raw Anizium anime ids, while the Nuvio shell addresses
 * content as `calium:<animeId>`. The adapters own that translation so the wire contract and
 * the UI model never have to duplicate it.
 */
internal object CaliumContentIds {
    const val PREFIX = "calium:"

    fun libraryId(animeId: String): String =
        if (animeId.startsWith(PREFIX)) animeId else PREFIX + animeId

    fun rawAnimeId(contentId: String): String = contentId.removePrefix(PREFIX)

    fun isCaliumContentId(contentId: String?): Boolean =
        contentId?.trim()?.startsWith(PREFIX, ignoreCase = true) == true
}

internal fun CaliumFavoriteWire.toLibraryItem(): LibraryItem = LibraryItem(
    id = CaliumContentIds.libraryId(id),
    type = "series",
    name = name,
    poster = poster,
    savedAtEpochMs = addedAt,
)

internal fun LibraryItem.toCaliumFavorite(): CaliumFavoriteWire = CaliumFavoriteWire(
    id = CaliumContentIds.rawAnimeId(id),
    name = name,
    poster = poster,
    addedAt = savedAtEpochMs,
)

/**
 * The local identity of one wire history row.
 *
 * The server has one row per anime and no episode key, so the episode identity is rebuilt from
 * the numbers the row carries (`seasonNumber`/`episodeNumber`), which is the same rule the
 * player uses to build `calium:<anime>:<season>:<episode>`. That makes a pulled row and a
 * locally played row share one progress key instead of creating a duplicate Continue Watching
 * entry. When the numbers are missing the raw wire id is kept as a last resort, never invented.
 */
internal data class CaliumHistoryIdentity(
    val videoId: String,
    val progressKey: String,
)

internal fun caliumHistoryIdentity(
    animeId: String,
    seasonNumber: Int?,
    episodeNumber: Int?,
    episodeId: String,
): CaliumHistoryIdentity {
    val contentId = CaliumContentIds.libraryId(animeId)
    val season = seasonNumber?.takeIf { it > 0 }
    val episode = episodeNumber?.takeIf { it > 0 }
    return if (season != null && episode != null) {
        CaliumHistoryIdentity(
            videoId = CaliumEpisodeContentIds.episodeVideoId(contentId, season, episode),
            progressKey = buildWatchProgressKey(contentId, season, episode),
        )
    } else {
        CaliumHistoryIdentity(
            videoId = episodeId,
            progressKey = "$contentId:$episodeId",
        )
    }
}

private fun CaliumHistoryWire.durationMs(): Long =
    if (duration.isFinite() && duration > 0.0) {
        (duration * 1_000.0).roundToLong().coerceAtLeast(0L)
    } else {
        0L
    }

/**
 * Maps a Calium history row into the app's playback record. Returns null only when the row
 * carries no usable position (see [caliumHistoryPositionMs]).
 */
internal fun CaliumHistoryWire.toWatchProgressEntry(): WatchProgressEntry? {
    val durationMs = durationMs()
    val positionMs = caliumHistoryPositionMs(progress, duration, episodeId) ?: return null
    val identity = caliumHistoryIdentity(animeId, seasonNumber, episodeNumber, episodeId)
    val fraction = if (durationMs > 0L) {
        (positionMs.toDouble() / durationMs.toDouble()).coerceIn(0.0, 1.0)
    } else {
        0.0
    }
    return WatchProgressEntry(
        contentType = "series",
        parentMetaId = CaliumContentIds.libraryId(animeId),
        parentMetaType = "series",
        videoId = identity.videoId,
        title = animeName,
        poster = poster,
        seasonNumber = seasonNumber,
        episodeNumber = episodeNumber,
        episodeTitle = episodeName,
        lastPositionMs = positionMs,
        durationMs = durationMs,
        lastUpdatedEpochMs = updatedAt,
        isCompleted = fraction >= 0.999,
        progressPercent = (fraction * 100.0).toFloat(),
        source = WatchProgressSourceLocal,
        progressKey = identity.progressKey,
    )
}

/**
 * Encodes a local playback record for the Calium wire.
 *
 * [rawEpisodeId] must be the raw Anizium episode id resolved for this exact episode (or
 * [CALIUM_MOVIE_EPISODE_ID] for a single-feature title). The wire `progress` is the exact local
 * position in seconds, never the local 0..1 fraction.
 */
internal fun WatchProgressEntry.toCaliumHistoryWire(rawEpisodeId: String): CaliumHistoryWire {
    val episodeId = rawEpisodeId.trim()
    require(episodeId.isNotEmpty()) { "Calium history requires a raw episode id" }
    return CaliumHistoryWire(
        animeId = CaliumContentIds.rawAnimeId(parentMetaId),
        animeName = title,
        poster = poster,
        episodeId = episodeId,
        episodeName = episodeTitle?.takeIf { it.isNotBlank() } ?: title,
        episodeNumber = episodeNumber,
        seasonNumber = seasonNumber,
        progress = lastPositionMs.coerceAtLeast(0L) / 1_000.0,
        duration = durationMs.coerceAtLeast(0L) / 1_000.0,
        updatedAt = lastUpdatedEpochMs,
    )
}

internal fun CaliumHistoryWire.toProgressSyncRecord(): ProgressSyncRecord {
    val durationMs = durationMs()
    val positionMs = caliumHistoryPositionMs(progress, duration, episodeId) ?: 0L
    val identity = caliumHistoryIdentity(animeId, seasonNumber, episodeNumber, episodeId)
    return ProgressSyncRecord(
        contentId = CaliumContentIds.libraryId(animeId),
        contentType = "series",
        videoId = identity.videoId,
        season = seasonNumber,
        episode = episodeNumber,
        position = positionMs,
        duration = durationMs,
        lastWatched = updatedAt,
        progressKey = identity.progressKey,
    )
}

/**
 * History writes owned by the Calium account sync lane. Kept narrow so the progress adapter can
 * be exercised without a transport; favorites keep using [CaliumLibrarySyncAdapter] directly.
 */
internal interface CaliumHistorySyncSink {
    suspend fun historySnapshot(): List<CaliumHistoryWire>

    suspend fun upsertHistory(entry: CaliumHistoryWire)

    suspend fun deleteHistory(animeId: String)

    /** Account currently signed in, used to fence deferred writes. */
    fun activeAccountId(): String?
}

/** The raw backend episode id is not known yet; the entry stays local and is retried. */
internal class CaliumHistoryEpisodeIdUnavailableException(animeId: String) :
    Exception("Calium episode id is not resolved yet for anime $animeId")

/**
 * Full-snapshot favorites adapter for the existing library sync seam. Calium has no delta
 * cursor, so snapshots are complete and deltas are empty; [supportsDelta] is false, which makes
 * the repository reconcile the full snapshot on every pull instead of only after bootstrap.
 * The profile id is ignored because one Calium account maps to one library.
 */
internal class CaliumLibrarySyncAdapter(
    private val coordinator: CaliumAccountSyncCoordinator,
) : LibrarySyncAdapter {
    override val supportsDelta: Boolean get() = false

    override suspend fun pullSnapshot(profileId: Int, pageSize: Int): List<LibraryItem> =
        coordinator.favoriteSnapshot().map { it.toLibraryItem() }

    override suspend fun getDeltaCursor(profileId: Int): Long = 0L

    override suspend fun pullDelta(
        profileId: Int,
        sinceEventId: Long,
        limit: Int,
    ): List<LibraryDeltaEvent> = emptyList()

    override suspend fun pushItems(profileId: Int, items: Collection<LibraryItem>) {
        items.forEach { item -> coordinator.upsertFavorite(item.toCaliumFavorite()) }
    }

    override suspend fun deleteItems(profileId: Int, keys: Collection<LibrarySyncKey>) {
        keys.forEach { key -> coordinator.removeFavorite(CaliumContentIds.rawAnimeId(key.contentId)) }
    }
}

/**
 * Full-snapshot watch-progress adapter for the existing progress sync seam. Calium history is
 * last-write-wins per anime, so there are no delta events; the profile id is ignored.
 *
 * Write path: the raw backend episode id is resolved before the row is queued. If it is not
 * known yet (detail not loaded, offline), the entry is deferred under the signed-in account and
 * the push fails so the repository keeps the entry dirty and resumable locally. The deferred
 * write is retried on the next push/pull cycle, and a deferred entry can never be written under
 * a different account.
 */
internal class CaliumProgressSyncAdapter(
    private val sink: CaliumHistorySyncSink,
    private val episodeIds: CaliumHistoryEpisodeIds = CaliumContentHistoryEpisodeIds(),
) : ProgressSyncAdapter {
    private val deferredMutex = Mutex()
    private val deferred = mutableListOf<DeferredHistoryWrite>()

    private data class DeferredHistoryWrite(
        val accountId: String,
        val progressKey: String,
        val entry: WatchProgressEntry,
    )

    override suspend fun pull(
        profileId: Int,
        sinceLastWatched: Long?,
        limit: Int?,
    ): List<ProgressSyncRecord> {
        flushDeferred()
        val records = sink.historySnapshot()
            .map { it.toProgressSyncRecord() }
            .filter { sinceLastWatched == null || it.lastWatched > sinceLastWatched }
            .sortedByDescending(ProgressSyncRecord::lastWatched)
        return if (limit == null) records else records.take(limit)
    }

    override suspend fun getDeltaCursor(profileId: Int): Long = 0L

    override suspend fun pullDelta(
        profileId: Int,
        sinceEventId: Long,
        limit: Int,
    ): List<ProgressDeltaEvent> = emptyList()

    override suspend fun push(
        profileId: Int,
        entries: Collection<WatchProgressEntry>,
    ) {
        flushDeferred()
        entries.forEach { entry ->
            if (!CaliumContentIds.isCaliumContentId(entry.parentMetaId)) return@forEach
            val rawEpisodeId = episodeIds.rawEpisodeId(
                contentId = entry.parentMetaId,
                seasonNumber = entry.seasonNumber,
                episodeNumber = entry.episodeNumber,
            )
            if (rawEpisodeId == null) {
                defer(entry)
                throw CaliumHistoryEpisodeIdUnavailableException(entry.parentMetaId)
            }
            sink.upsertHistory(entry.toCaliumHistoryWire(rawEpisodeId))
        }
    }

    override suspend fun delete(
        profileId: Int,
        entries: Collection<WatchProgressEntry>,
    ) {
        entries.forEach { entry ->
            if (!CaliumContentIds.isCaliumContentId(entry.parentMetaId)) return@forEach
            sink.deleteHistory(CaliumContentIds.rawAnimeId(entry.parentMetaId))
        }
    }

    /** Number of writes waiting for their raw episode id; exposed for tests and diagnostics. */
    internal suspend fun deferredCount(): Int = deferredMutex.withLock { deferred.size }

    private suspend fun flushDeferred() {
        deferredMutex.withLock {
            if (deferred.isEmpty()) return@withLock
            val accountId = sink.activeAccountId()
            val settled = mutableListOf<DeferredHistoryWrite>()
            for (item in deferred) {
                if (accountId == null || item.accountId != accountId) {
                    // The account that queued the write is gone: drop it instead of writing
                    // the position into another account's history.
                    settled += item
                    continue
                }
                val rawEpisodeId = resolveRawEpisodeId(item.entry) ?: continue
                try {
                    sink.upsertHistory(item.entry.toCaliumHistoryWire(rawEpisodeId))
                    settled += item
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (_: Throwable) {
                    // Transport failure: keep it queued for the next cycle.
                }
            }
            deferred.removeAll(settled.toSet())
        }
    }

    private suspend fun defer(entry: WatchProgressEntry) {
        val accountId = sink.activeAccountId() ?: return
        val progressKey = entry.resolvedProgressKey()
        deferredMutex.withLock {
            deferred.removeAll { it.progressKey == progressKey }
            deferred += DeferredHistoryWrite(
                accountId = accountId,
                progressKey = progressKey,
                entry = entry,
            )
        }
    }

    private suspend fun resolveRawEpisodeId(entry: WatchProgressEntry): String? =
        episodeIds.rawEpisodeId(
            contentId = entry.parentMetaId,
            seasonNumber = entry.seasonNumber,
            episodeNumber = entry.episodeNumber,
        )
}
