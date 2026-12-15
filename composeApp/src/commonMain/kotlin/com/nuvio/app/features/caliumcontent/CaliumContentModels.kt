package com.nuvio.app.features.caliumcontent

import kotlin.concurrent.Volatile

enum class CaliumContentKind(val wire: String) {
    SERIES("series"),
    MOVIE("movie"),
    TRDUB("trdub"),
    GENRE("genre"),
}

enum class CaliumHomeRowKey {
    TOP_RANKED,
    LATEST,
    SEASONAL,
    TRDUB,
    ACTION,
    ISEKAI,
    MOVIES,
    CONTINUE,
}

data class CaliumHomeRow(
    val key: CaliumHomeRowKey,
    val title: String,
    val items: List<CaliumAnimeSummary>,
)

data class CaliumHomeFeed(
    val hero: List<CaliumAnimeSummary>,
    val rows: List<CaliumHomeRow>,
)

data class CaliumCatalogPage(
    val items: List<CaliumAnimeSummary>,
    val page: Int,
    val hasNext: Boolean,
)

data class CaliumAnimeSummary(
    val id: String,
    val name: String,
    val type: String? = null,
    val poster: String? = null,
    val banner: String? = null,
    val logo: String? = null,
    val overview: String? = null,
    val imdbPoint: Double? = null,
    val genres: List<CaliumGenre> = emptyList(),
    val releaseYear: Int? = null,
    val status: String? = null,
    val localizedGenres: List<String> = emptyList(),
)

data class CaliumGenre(
    val id: String,
    val name: String,
)

data class CaliumStudio(
    val id: String,
    val name: String,
    val logo: String? = null,
)

data class CaliumEpisode(
    val id: String,
    val name: String,
    val number: Int? = null,
    val overview: String? = null,
    val bannerLink: String? = null,
    val filler: Boolean? = null,
    val duration: Int? = null,
    val releaseDate: String? = null,
)

data class CaliumSeason(
    val id: String,
    val name: String,
    val number: Int? = null,
    val episodes: List<CaliumEpisode> = emptyList(),
)

data class CaliumAnimeDetail(
    val id: String,
    val name: String,
    val type: String? = null,
    val banner: String? = null,
    val detailsBanner: String? = null,
    val logo: String? = null,
    val poster: String? = null,
    val nameJp: String? = null,
    val nameTr: String? = null,
    val overview: String? = null,
    val releaseYear: Int? = null,
    val genres: List<CaliumGenre> = emptyList(),
    val imdbPoint: Double? = null,
    val studios: List<CaliumStudio> = emptyList(),
    val seasons: List<CaliumSeason> = emptyList(),
    val status: String? = null,
    val totalEpisodes: Int? = null,
    /** Numeric TMDB id from the detail payload, when the backend has one. */
    val tmdbId: Int? = null,
    val imdbId: String? = null,
    val localizedTitle: Boolean = false,
    val localizedGenres: List<String> = emptyList(),
)

/**
 * One TMDB billing credit as returned by `GET /api/anizium/tmdb-credits`.
 * `id` is the numeric TMDB person id; `profilePath` stays the relative TMDB
 * path so no provider-specific image URL is handed across the boundary.
 */
data class CaliumCastMember(
    val id: Int,
    val name: String,
    val character: String? = null,
    val profilePath: String? = null,
)

data class CaliumSourceItem(
    val quality: String? = null,
    val link: String,
    val type: String? = null,
)

data class CaliumSourceGroup(
    val platform: String? = null,
    val group: String? = null,
    val name: String? = null,
    val type: String? = null,
    val items: List<CaliumSourceItem> = emptyList(),
    val row: Int? = null,
)

data class CaliumSubtitle(
    val group: String? = null,
    val name: String,
    val link: String,
    val row: Int? = null,
)

data class CaliumOpening(
    val start: String? = null,
    val end: String? = null,
)

data class CaliumNextEpisodeData(
    val season: Int? = null,
    val episode: Int? = null,
    val link: String? = null,
)

data class CaliumSourceContent(
    val name: String? = null,
    val type: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    /** Backend `next_episode` is a clock string (`HH:mm:ss`), not a number. */
    val nextEpisode: String? = null,
    val opening: CaliumOpening? = null,
    val nextEpisodeData: CaliumNextEpisodeData? = null,
)

data class CaliumPlaybackMetadata(
    val introStart: String? = null,
    val introEnd: String? = null,
    /** Calium `content.next_episode` clock string. */
    val nextEpisodePromptAt: String? = null,
    val nextSeason: Int? = null,
    val nextEpisode: Int? = null,
)

data class CaliumEpisodeSources(
    val content: CaliumSourceContent? = null,
    val subtitles: List<CaliumSubtitle> = emptyList(),
    val groups: List<CaliumSourceGroup> = emptyList(),
)

data class CaliumIntroSong(
    val title: String,
    val artist: String,
    val coverUrl: String? = null,
    val spotifyUrl: String = "",
)

data class CaliumCalendar(
    val days: List<CaliumCalendarDay> = emptyList(),
)

data class CaliumCalendarDay(
    val id: String,
    val title: String,
    val dayName: String? = null,
    val monthName: String? = null,
    val items: List<CaliumCalendarItem> = emptyList(),
)

data class CaliumCalendarItem(
    val id: String,
    val animeId: String,
    val title: String,
    val poster: String? = null,
    val banner: String? = null,
    val logo: String? = null,
    val contentType: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    /** ISO calendar date normalized from the backend number/string timestamp. */
    val releaseDate: String? = null,
    val releaseEpochMs: Long? = null,
    /**
     * True only when the raw `release_date` value carried a clock time.
     *
     * Plain date strings and numeric calendar day markers stay false even when
     * their epoch lands on UTC midnight, so the calendar never invents a
     * timezone-shifted placeholder clock for a date-only release.
     */
    val releaseHasClockTime: Boolean = false,
    val category: List<String> = emptyList(),
    val isOnAir: Boolean = false,
)

/**
 * Content contract consumed by the existing Nuvio features. Raw Anizium ids
 * and signed media URLs never cross this boundary.
 */
interface CaliumContentSource {
    suspend fun home(): CaliumHomeFeed

    /**
     * Progressive home: the complete catalog snapshot (every row plus hero previews) is handed
     * to [onPartial] before the optional per-hero detail enrichment runs, then the enriched feed
     * is returned.
     *
     * Both feeds carry the same hero identities in the same order; enrichment only fills
     * optional fields, so a host that already rendered the preview does not reorder or reset the
     * hero. The default implementation keeps the single-publish contract for sources that do no
     * enrichment.
     */
    suspend fun home(onPartial: suspend (CaliumHomeFeed) -> Unit): CaliumHomeFeed {
        val feed = home()
        onPartial(feed)
        return feed
    }

    suspend fun discover(
        kind: CaliumContentKind,
        genreId: String? = null,
        page: Int = 1,
    ): CaliumCatalogPage

    suspend fun search(query: String, page: Int = 1): CaliumCatalogPage

    suspend fun details(contentId: String): CaliumAnimeDetail

    suspend fun details(contentId: String, language: String): CaliumAnimeDetail = details(contentId)

    suspend fun episodeSources(
        contentId: String,
        season: Int,
        episode: Int,
    ): CaliumEpisodeSources

    /**
     * Exact intro-song lookup: `GET /api/anime/intro-song` with
     * `animeId`, `episodeId`, optional `season`/`episode`.
     * Returns null when the proxy reports `found=false` or has no song.
     */
    suspend fun introSong(
        contentId: String,
        season: Int,
        episode: Int,
        episodeId: String?,
    ): CaliumIntroSong?

    suspend fun similar(contentId: String): List<CaliumAnimeSummary>

    /**
     * Best-effort cast for a title's numeric TMDB id.
     *
     * `GET /api/anizium/tmdb-credits?tmdb_id=<id>`. The detail payload owns the
     * id ([CaliumAnimeDetail.tmdbId]); callers pass it here so no second detail
     * fetch is needed. Failures return an empty list so detail rendering never
     * depends on the credits endpoint.
     *
     * Default keeps lightweight test/alternate implementations source-compatible.
     */
    suspend fun cast(tmdbId: Int): List<CaliumCastMember> = emptyList()

    suspend fun cast(tmdbId: Int, language: String, isMovie: Boolean): List<CaliumCastMember> = cast(tmdbId)

    /**
     * Release calendar: `GET /api/anizium/calendar`.
     * Empty [CaliumCalendar.days] is a real empty result, not an error.
     *
     * Default keeps lightweight test/alternate implementations source-compatible;
     * the native provider overrides it.
     */
    suspend fun calendar(): CaliumCalendar = CaliumCalendar()
}

/**
 * Content-owned timing for the episode just resolved at the stream seam.
 *
 * The values are the raw Calium clock strings from the same `episodeSources`
 * response used to build StreamItems, so a first PlayerLaunch can attach them
 * without another network request. Mapping to the player's timing type belongs
 * to the shell/player owner.
 */
object CaliumPlaybackMetadataStore {
    @Volatile
    private var entries: Map<String, CaliumPlaybackMetadata> = emptyMap()

    fun put(videoId: String?, metadata: CaliumPlaybackMetadata?) {
        val id = videoId?.trim()?.takeIf { it.isNotEmpty() } ?: return
        entries = if (metadata == null) entries - id else entries + (id to metadata)
    }

    fun timingFor(videoId: String?): CaliumPlaybackMetadata? {
        val id = videoId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return entries[id]
    }

    fun clear() {
        entries = emptyMap()
    }
}
