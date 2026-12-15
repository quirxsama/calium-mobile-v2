package com.nuvio.app.features.caliumcontent

import com.nuvio.app.core.time.EpisodeReleaseDatePlatform
import com.nuvio.app.core.time.parseEpisodeReleaseEpochMs
import com.nuvio.app.core.time.parseEpisodeReleaseExactEpochMs
import com.nuvio.app.core.time.parseEpisodeReleaseLocalDate
import com.nuvio.app.core.time.parseIsoCalendarDate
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
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

internal val caliumWireJson: Json = Json {
    ignoreUnknownKeys = true
    isLenient = true
    explicitNulls = false
}

/**
 * Typed decode of the Anizium payloads exposed through the Calium proxy.
 * Only fields the content features consume are modelled; unknown keys are
 * ignored so backend additions stay backward compatible.
 */
internal class CaliumWireApi(
    private val transport: CaliumContentTransport,
) {
    suspend fun top(page: Int): CaliumCatalogPage =
        get(
            path = "/api/anizium/top",
            parameters = mapOf("page" to page.coerceAtLeast(1).toString()),
            serializer = CaliumAnimePageWire.serializer(),
        ).toCatalogPage()

    suspend fun latest(page: Int): CaliumCatalogPage =
        get(
            path = "/api/anizium/latest",
            parameters = mapOf("page" to page.coerceAtLeast(1).toString()),
            serializer = CaliumAnimePageWire.serializer(),
        ).toCatalogPage()

    suspend fun catalog(
        kind: CaliumContentKind,
        genreId: String?,
        page: Int,
    ): CaliumCatalogPage {
        val parameters = buildMap {
            put("kind", kind.wire)
            if (kind == CaliumContentKind.GENRE) {
                require(!genreId.isNullOrBlank()) { "genreId is required for genre catalogs" }
                put("id", genreId)
            }
            put("page", page.coerceAtLeast(1).toString())
        }
        return get(
            path = "/api/anizium/catalog",
            parameters = parameters,
            serializer = CaliumAnimePageWire.serializer(),
        ).toCatalogPage()
    }

    suspend fun search(query: String, page: Int): CaliumCatalogPage =
        get(
            path = "/api/anizium/search",
            parameters = mapOf(
                "q" to query.trim(),
                "page" to page.coerceAtLeast(1).toString(),
            ),
            serializer = CaliumAnimePageWire.serializer(),
        ).toCatalogPage()

    suspend fun detail(animeId: String, language: String? = null, summaryOnly: Boolean = false): CaliumAnimeDetail {
        require(animeId.isNotBlank()) { "animeId is required" }
        val response = get(
            path = "/api/anizium/anime/${animeId.encodePathSegment()}",
            parameters = buildMap {
                if (!summaryOnly) put("externalIds", "1")
                if (language != null) put("language", language)
                if (summaryOnly) put("summary", "1")
            },
            serializer = CaliumDetailWireResponse.serializer(),
        )
        val detail = response.data
        if (!response.success || detail == null) {
            throw CaliumContentException(
                status = 200,
                message = response.error ?: "Calium detail unavailable",
            )
        }
        return detail.toDomain()
    }

    suspend fun similar(animeId: String): CaliumCatalogPage =
        get(
            path = "/api/anizium/anime/${animeId.encodePathSegment()}/similar",
            serializer = CaliumAnimePageWire.serializer(),
        ).toCatalogPage()

    /**
     * Cast credits for a numeric TMDB id.
     *
     * Backend contract (`Calium/src/app/api/anizium/tmdb-credits/route.ts`):
     * query parameter `tmdb_id` (not `tmdbId`); response
     * `{ success, cast: [{ id: number, name, character, profile_path }] }`;
     * failures answer 400/502 with `{ success: false, error, cast: [] }`.
     */
    suspend fun credits(tmdbId: Int, language: String, isMovie: Boolean): List<CaliumCastMember> {
        require(tmdbId > 0) { "tmdbId must be a positive TMDB id" }
        val response = get(
            path = "/api/anizium/tmdb-credits",
            parameters = mapOf(
                "tmdb_id" to tmdbId.toString(),
                "language" to language,
                "type" to if (isMovie) "movie" else "tv",
            ),
            serializer = CaliumCreditsWireResponse.serializer(),
        )
        if (!response.success) {
            throw CaliumContentException(
                status = 200,
                message = response.error ?: "Calium credits unavailable",
            )
        }
        return response.cast
            .mapNotNull(CaliumCastWire::toDomain)
            .take(CAST_LIMIT)
    }

    suspend fun calendar(): CaliumCalendar {
        val response = get(
            path = "/api/anizium/calendar",
            serializer = CaliumCalendarWireResponse.serializer(),
        )
        if (!response.success) {
            throw CaliumContentException(
                status = 200,
                message = response.error ?: "Calium calendar unavailable",
            )
        }
        return response.toDomain()
    }

    suspend fun episodeSources(
        animeId: String,
        season: Int,
        episode: Int,
    ): CaliumEpisodeSources {
        val response = get(
            path = "/api/anizium/episode",
            parameters = mapOf(
                "animeId" to animeId,
                "season" to season.toString(),
                "episode" to episode.toString(),
            ),
            serializer = CaliumEpisodeSourcesWire.serializer(),
        )
        if (!response.success) {
            throw CaliumContentException(
                status = 200,
                message = response.error ?: "Calium episode sources unavailable",
            )
        }
        return response.toDomain()
    }

    suspend fun introSong(
        animeId: String,
        episodeId: String,
        season: Int?,
        episode: Int?,
    ): CaliumIntroSong? {
        val parameters = buildMap {
            put("animeId", animeId)
            put("episodeId", episodeId)
            if (season != null) put("season", season.toString())
            if (episode != null) put("episode", episode.toString())
        }
        val response = get(
            path = "/api/anime/intro-song",
            parameters = parameters,
            serializer = CaliumIntroSongWireResponse.serializer(),
        )
        if (!response.success || !response.found) return null
        val song = response.song ?: return null
        return CaliumIntroSong(
            title = song.title,
            artist = song.artist,
            coverUrl = song.coverUrl,
            spotifyUrl = song.spotifyUrl,
        )
    }

    private suspend fun <T> get(
        path: String,
        parameters: Map<String, String> = emptyMap(),
        serializer: KSerializer<T>,
    ): T {
        val response = transport.get(path, parameters)
        if (response.status == 401 || response.status == 403) {
            throw CaliumContentException(
                status = response.status,
                message = "Calium session is not authorized",
            )
        }
        if (response.status !in 200..299) {
            throw CaliumContentException(
                status = response.status,
                message = "Calium request failed (${response.status})",
            )
        }
        return try {
            caliumWireJson.decodeFromString(serializer, response.body)
        } catch (error: Throwable) {
            throw CaliumContentException(
                status = response.status,
                message = error.message ?: "Calium response could not be decoded",
            )
        }
    }
}

@Serializable
internal data class CaliumPageWire<T>(
    val page: Int = 1,
    @SerialName("next_page") val nextPage: Int? = null,
    @SerialName("total_pages") val totalPages: Int = 0,
    val data: List<T> = emptyList(),
)

@Serializable
internal data class CaliumAnimePageWire(
    val success: Boolean = true,
    val page: CaliumPageWire<CaliumAnimeSummaryWire> = CaliumPageWire(),
    val error: String? = null,
)

@Serializable
internal data class CaliumAnimeSummaryWire(
    @SerialName("ID") val id: String,
    val name: String,
    val type: String? = null,
    val poster: String? = null,
    val banner: String? = null,
    val logo: String? = null,
    val overview: String? = null,
    @Serializable(with = CaliumFlexibleDoubleSerializer::class)
    @SerialName("imdb_point") val imdbPoint: Double? = null,
    val genre: List<CaliumGenreWire> = emptyList(),
    @Serializable(with = CaliumFlexibleIntSerializer::class)
    @SerialName("release_year") val releaseYear: Int? = null,
    val status: String? = null,
)

@Serializable
internal data class CaliumGenreWire(
    @SerialName("ID") val id: String,
    val name: String,
)

@Serializable
internal data class CaliumStudioWire(
    @SerialName("ID") val id: String,
    val name: String,
    val logo: String? = null,
)

@Serializable
internal data class CaliumDetailWire(
    @SerialName("ID") val id: String,
    val name: String,
    val type: String? = null,
    val banner: String? = null,
    @SerialName("details_banner") val detailsBanner: String? = null,
    val logo: String? = null,
    val poster: String? = null,
    @SerialName("name_jp") val nameJp: String? = null,
    @SerialName("name_tr") val nameTr: String? = null,
    val overview: String? = null,
    @Serializable(with = CaliumFlexibleIntSerializer::class)
    @SerialName("release_year") val releaseYear: Int? = null,
    val genre: List<CaliumGenreWire> = emptyList(),
    @Serializable(with = CaliumFlexibleDoubleSerializer::class)
    @SerialName("imdb_point") val imdbPoint: Double? = null,
    @SerialName("localized_title") val localizedTitle: Boolean = false,
    @SerialName("localized_genres") val localizedGenres: List<String> = emptyList(),
    val studios: List<CaliumStudioWire> = emptyList(),
    val seasons: List<CaliumSeasonWire> = emptyList(),
    val status: String? = null,
    /**
     * Accepted if a deploy sends it, but the current Calium proxy's
     * `AnimeDetailsSchema` strips `total_episodes`, so this stays null today.
     * Use the loaded season episodes for a verified total.
     */
    @Serializable(with = CaliumFlexibleIntSerializer::class)
    @SerialName("total_episodes") val totalEpisodes: Int? = null,
    /** TMDB id, sent by the backend as a number or numeric string. */
    @Serializable(with = CaliumFlexibleIntSerializer::class)
    @SerialName("tmdb_id") val tmdbId: Int? = null,
    @SerialName("imdb_id") val imdbId: String? = null,
)

@Serializable
internal data class CaliumCreditsWireResponse(
    val success: Boolean = false,
    val cast: List<CaliumCastWire> = emptyList(),
    val error: String? = null,
)

@Serializable
internal data class CaliumCastWire(
    /** TMDB person id: a JSON number in the backend schema. */
    @Serializable(with = CaliumFlexibleIntSerializer::class) val id: Int? = null,
    val name: String = "",
    val character: String? = null,
    @SerialName("profile_path") val profilePath: String? = null,
    @Serializable(with = CaliumFlexibleIntSerializer::class) val order: Int? = null,
)

@Serializable
internal data class CaliumDetailWireResponse(
    val success: Boolean = true,
    val data: CaliumDetailWire? = null,
    val error: String? = null,
)

@Serializable
internal data class CaliumSeasonWire(
    @SerialName("ID") val id: String,
    val name: String,
    @Serializable(with = CaliumFlexibleIntSerializer::class) val number: Int? = null,
    val episodes: List<CaliumEpisodeWire> = emptyList(),
)

@Serializable
internal data class CaliumEpisodeWire(
    @SerialName("ID") val id: String,
    val name: String,
    @Serializable(with = CaliumFlexibleIntSerializer::class) val number: Int? = null,
    val overview: String? = null,
    @SerialName("banner_link") val bannerLink: String? = null,
    @Serializable(with = CaliumFlexibleBooleanSerializer::class) val filler: Boolean? = null,
    @Serializable(with = CaliumFlexibleIntSerializer::class) val duration: Int? = null,
    @Serializable(with = CaliumFlexibleStringSerializer::class)
    @SerialName("release_date") val releaseDate: String? = null,
)

@Serializable
internal data class CaliumCalendarWireResponse(
    val success: Boolean = true,
    val data: List<CaliumCalendarDayWire> = emptyList(),
    val error: String? = null,
)

@Serializable
internal data class CaliumCalendarDayWire(
    val id: String,
    val title: String,
    @SerialName("month_name") val monthName: String? = null,
    @SerialName("day_name") val dayName: String? = null,
    val contents: List<CaliumCalendarContentWire> = emptyList(),
)

@Serializable
internal data class CaliumCalendarContentWire(
    @SerialName("_id") val id: String? = null,
    @Serializable(with = CaliumFlexibleStringSerializer::class)
    @SerialName("ID") val contentId: String? = null,
    @Serializable(with = CaliumFlexibleStringSerializer::class)
    @SerialName("content_id") val animeId: String? = null,
    @SerialName("content_type") val contentType: String? = null,
    val name: String? = null,
    val title: String? = null,
    @SerialName("episode_name") val episodeName: String? = null,
    @Serializable(with = CaliumFlexibleIntSerializer::class) val season: Int? = null,
    @Serializable(with = CaliumFlexibleIntSerializer::class) val episode: Int? = null,
    val active: Boolean = true,
    val category: List<String> = emptyList(),
    @SerialName("on_air") val onAir: Boolean = false,
    @Serializable(with = CaliumFlexibleStringSerializer::class)
    @SerialName("release_date") val releaseDate: String? = null,
    val revise: Boolean? = null,
    val content: CaliumCalendarMediaWire? = null,
)

@Serializable
internal data class CaliumCalendarMediaWire(
    val name: String? = null,
    val logo: String? = null,
    val banner: String? = null,
    @SerialName("details_banner") val detailsBanner: String? = null,
    val poster: String? = null,
)

@Serializable
internal data class CaliumEpisodeSourcesWire(
    val success: Boolean = true,
    val content: CaliumSourceContentWire? = null,
    val subtitles: List<CaliumSubtitleWire> = emptyList(),
    val groups: List<CaliumSourceGroupWire> = emptyList(),
    val error: String? = null,
)

@Serializable
internal data class CaliumSourceContentWire(
    val name: String? = null,
    val type: String? = null,
    @Serializable(with = CaliumFlexibleIntSerializer::class) val season: Int? = null,
    @Serializable(with = CaliumFlexibleIntSerializer::class) val episode: Int? = null,
    /** Backend schema: `next_episode: z.string().optional().nullable()`. */
    @SerialName("next_episode") val nextEpisode: String? = null,
    val opening: CaliumOpeningWire? = null,
    @SerialName("next_episode_data") val nextEpisodeData: CaliumNextEpisodeWire? = null,
)

@Serializable
internal data class CaliumOpeningWire(
    val start: String? = null,
    val end: String? = null,
)

@Serializable
internal data class CaliumNextEpisodeWire(
    @Serializable(with = CaliumFlexibleIntSerializer::class) val season: Int? = null,
    @Serializable(with = CaliumFlexibleIntSerializer::class) val episode: Int? = null,
    val link: String? = null,
)

@Serializable
internal data class CaliumSourceGroupWire(
    val platform: String? = null,
    val group: String? = null,
    val name: String? = null,
    val type: String? = null,
    val items: List<CaliumSourceItemWire> = emptyList(),
    @Serializable(with = CaliumFlexibleIntSerializer::class) val row: Int? = null,
)

@Serializable
internal data class CaliumSourceItemWire(
    @Serializable(with = CaliumFlexibleStringSerializer::class) val quality: String? = null,
    val link: String,
    val type: String? = null,
)

@Serializable
internal data class CaliumSubtitleWire(
    val group: String? = null,
    val name: String,
    val link: String,
    @Serializable(with = CaliumFlexibleIntSerializer::class) val row: Int? = null,
)

@Serializable
internal data class CaliumIntroSongWireResponse(
    val success: Boolean = false,
    val found: Boolean = false,
    val song: CaliumIntroSongWire? = null,
)

@Serializable
internal data class CaliumIntroSongWire(
    val title: String = "",
    val artist: String = "",
    val coverUrl: String? = null,
    val spotifyUrl: String = "",
)

internal fun CaliumAnimePageWire.toCatalogPage(): CaliumCatalogPage {
    val currentPage = page.page.coerceAtLeast(1)
    val hasNext = page.nextPage != null ||
        (page.totalPages > 0 && currentPage < page.totalPages)
    return CaliumCatalogPage(
        items = page.data.map(CaliumAnimeSummaryWire::toDomain),
        page = currentPage,
        hasNext = hasNext,
    )
}

internal fun CaliumAnimeSummaryWire.toDomain(): CaliumAnimeSummary =
    CaliumAnimeSummary(
        id = id,
        name = name,
        type = type,
        poster = poster,
        banner = banner,
        logo = logo,
        overview = overview,
        imdbPoint = imdbPoint,
        genres = genre.map { CaliumGenre(id = it.id, name = it.name) },
        releaseYear = releaseYear,
        status = status,
    )

internal fun CaliumDetailWire.toDomain(): CaliumAnimeDetail =
    CaliumAnimeDetail(
        id = id,
        name = name,
        type = type,
        banner = banner,
        detailsBanner = detailsBanner,
        logo = logo,
        poster = poster,
        nameJp = nameJp,
        nameTr = nameTr,
        overview = overview,
        releaseYear = releaseYear,
        genres = genre.map { CaliumGenre(id = it.id, name = it.name) },
        imdbPoint = imdbPoint,
        localizedTitle = localizedTitle,
        localizedGenres = localizedGenres.filter { it.isNotBlank() },
        studios = studios.map { CaliumStudio(id = it.id, name = it.name, logo = it.logo) },
        seasons = seasons.map { season ->
            CaliumSeason(
                id = season.id,
                name = season.name,
                number = season.number,
                episodes = season.episodes.map { episode ->
                    CaliumEpisode(
                        id = episode.id,
                        name = episode.name,
                        number = episode.number,
                        overview = episode.overview,
                        bannerLink = episode.bannerLink,
                        filler = episode.filler,
                        duration = episode.duration,
                        releaseDate = episode.releaseDate,
                    )
                },
            )
        },
        status = status,
        totalEpisodes = totalEpisodes,
        tmdbId = tmdbId?.takeIf { it > 0 },
        imdbId = imdbId,
    )

internal fun CaliumCastWire.toDomain(): CaliumCastMember? {
    val personId = id?.takeIf { it > 0 } ?: return null
    val personName = name.trim().takeIf { it.isNotEmpty() } ?: return null
    return CaliumCastMember(
        id = personId,
        name = personName,
        character = character?.trim()?.takeIf { it.isNotEmpty() },
        profilePath = profilePath?.trim()?.takeIf { it.isNotEmpty() },
    )
}

internal fun CaliumCalendarWireResponse.toDomain(): CaliumCalendar =
    CaliumCalendar(
        days = data.map { day ->
            CaliumCalendarDay(
                id = day.id,
                title = day.title,
                dayName = day.dayName,
                monthName = day.monthName,
                items = day.contents.mapNotNull(CaliumCalendarContentWire::toDomain),
            )
        },
    )

internal fun CaliumCalendarContentWire.toDomain(): CaliumCalendarItem? {
    val resolvedAnimeId = animeId?.trim()?.takeIf { it.isNotEmpty() }
        ?: contentId?.trim()?.takeIf { it.isNotEmpty() }
        ?: id?.trim()?.takeIf { it.isNotEmpty() }
        ?: return null
    val resolvedTitle = content?.name?.trim()?.takeIf { it.isNotEmpty() }
        ?: name?.trim()?.takeIf { it.isNotEmpty() }
        ?: title?.trim()?.takeIf { it.isNotEmpty() }
        ?: return null
    val release = releaseDate.calendarRelease()

    return CaliumCalendarItem(
        id = (id ?: contentId ?: resolvedAnimeId).toString(),
        animeId = resolvedAnimeId,
        title = resolvedTitle,
        poster = content?.poster ?: content?.detailsBanner ?: content?.banner,
        banner = content?.banner,
        logo = content?.logo,
        contentType = contentType,
        season = season,
        episode = episode,
        releaseDate = release.date,
        releaseEpochMs = release.epochMs,
        releaseHasClockTime = release.hasClockTime,
        category = category,
        isOnAir = onAir || active,
    )
}

private data class CalendarRelease(
    val date: String?,
    val epochMs: Long?,
    val hasClockTime: Boolean,
)

private const val CalendarNumericSecondsThreshold = 10_000_000_000L

private fun String?.calendarRelease(): CalendarRelease {
    val raw = this?.trim()?.takeIf { it.isNotEmpty() }
        ?: return CalendarRelease(date = null, epochMs = null, hasClockTime = false)
    val numeric = raw.toLongOrNull()
    if (numeric != null) {
        // Fixtures use numeric values as day markers (for example `1767571200`
        // is 5 January UTC midnight) and nothing guarantees a clock. Bound the
        // seconds->millis conversion before multiplying, then resolve the day
        // in UTC — never through the viewer timezone.
        val epochMs = if (numeric < CalendarNumericSecondsThreshold) {
            if (numeric < Long.MIN_VALUE / 1_000L) {
                return CalendarRelease(date = null, epochMs = null, hasClockTime = false)
            }
            numeric * 1_000L
        } else {
            numeric
        }
        val utcDate = EpisodeReleaseDatePlatform.utcIsoDateAtEpochMs(epochMs)
            ?.takeIf { parseIsoCalendarDate(it) != null }
            ?: return CalendarRelease(date = null, epochMs = null, hasClockTime = false)
        return CalendarRelease(
            date = utcDate,
            epochMs = epochMs,
            hasClockTime = false,
        )
    }
    // Provenance comes only from a fully specified timestamp. Date-only strings
    // and truncated timestamps keep their date and no clock.
    val exactEpochMs = parseEpisodeReleaseExactEpochMs(raw)
    if (exactEpochMs != null) {
        return CalendarRelease(
            date = EpisodeReleaseDatePlatform.localIsoDateAtEpochMs(exactEpochMs)
                ?: parseEpisodeReleaseLocalDate(raw),
            epochMs = exactEpochMs,
            hasClockTime = true,
        )
    }
    return CalendarRelease(
        date = parseEpisodeReleaseLocalDate(raw) ?: raw,
        epochMs = parseEpisodeReleaseEpochMs(raw),
        hasClockTime = false,
    )
}

internal fun CaliumEpisodeSourcesWire.toDomain(): CaliumEpisodeSources =
    CaliumEpisodeSources(
        content = content?.let { source ->
            CaliumSourceContent(
                name = source.name,
                type = source.type,
                season = source.season,
                episode = source.episode,
                nextEpisode = source.nextEpisode,
                opening = source.opening?.let { opening ->
                    CaliumOpening(start = opening.start, end = opening.end)
                },
                nextEpisodeData = source.nextEpisodeData?.let { next ->
                    CaliumNextEpisodeData(season = next.season, episode = next.episode, link = next.link)
                },
            )
        },
        subtitles = subtitles.map { subtitle ->
            CaliumSubtitle(
                group = subtitle.group,
                name = subtitle.name,
                link = subtitle.link,
                row = subtitle.row,
            )
        },
        groups = groups.map { group ->
            CaliumSourceGroup(
                platform = group.platform,
                group = group.group,
                name = group.name,
                type = group.type,
                items = group.items.map { item ->
                    CaliumSourceItem(
                        quality = item.quality,
                        link = item.link,
                        type = item.type,
                    )
                },
                row = group.row,
            )
        },
    )

private fun String.encodePathSegment(): String = buildString {
    encodeToByteArray().forEach { byte ->
        val value = byte.toInt() and 0xFF
        val char = value.toChar()
        if (
            char in 'a'..'z' ||
            char in 'A'..'Z' ||
            char in '0'..'9' ||
            char == '-' ||
            char == '_' ||
            char == '.' ||
            char == '~'
        ) {
            append(char)
        } else {
            append('%')
            append(HEX[value shr 4])
            append(HEX[value and 0x0F])
        }
    }
}

private const val HEX = "0123456789ABCDEF"

/** The original Calium-mobile carousel showed at most 15 credits. */
private const val CAST_LIMIT = 15

internal object CaliumFlexibleIntSerializer : KSerializer<Int?> {
    override val descriptor = PrimitiveSerialDescriptor("CaliumFlexibleInt", PrimitiveKind.INT)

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

internal object CaliumFlexibleDoubleSerializer : KSerializer<Double?> {
    override val descriptor = PrimitiveSerialDescriptor("CaliumFlexibleDouble", PrimitiveKind.DOUBLE)

    override fun serialize(encoder: Encoder, value: Double?) {
        if (value == null) encoder.encodeNull() else encoder.encodeDouble(value)
    }

    override fun deserialize(decoder: Decoder): Double? {
        val jsonDecoder = decoder as? JsonDecoder ?: return decoder.decodeDouble()
        return when (val element = jsonDecoder.decodeJsonElement()) {
            JsonNull -> null
            is JsonPrimitive -> element.doubleOrNull ?: element.contentOrNull?.toDoubleOrNull()
            else -> null
        }
    }
}

internal object CaliumFlexibleStringSerializer : KSerializer<String?> {
    override val descriptor = PrimitiveSerialDescriptor("CaliumFlexibleString", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: String?) {
        if (value == null) encoder.encodeNull() else encoder.encodeString(value)
    }

    override fun deserialize(decoder: Decoder): String? {
        val jsonDecoder = decoder as? JsonDecoder ?: return decoder.decodeString()
        return when (val element = jsonDecoder.decodeJsonElement()) {
            JsonNull -> null
            is JsonPrimitive -> element.contentOrNull
            else -> null
        }
    }
}

internal object CaliumFlexibleBooleanSerializer : KSerializer<Boolean?> {
    override val descriptor = PrimitiveSerialDescriptor("CaliumFlexibleBoolean", PrimitiveKind.BOOLEAN)

    override fun serialize(encoder: Encoder, value: Boolean?) {
        if (value == null) encoder.encodeNull() else encoder.encodeBoolean(value)
    }

    override fun deserialize(decoder: Decoder): Boolean? {
        val jsonDecoder = decoder as? JsonDecoder ?: return decoder.decodeBoolean()
        return when (val element = jsonDecoder.decodeJsonElement()) {
            JsonNull -> null
            is JsonPrimitive -> element.booleanOrNull ?: when (element.contentOrNull?.lowercase()) {
                "1", "yes", "evet", "true" -> true
                "0", "no", "hayır", "hayir", "false" -> false
                else -> null
            }
            else -> null
        }
    }
}
