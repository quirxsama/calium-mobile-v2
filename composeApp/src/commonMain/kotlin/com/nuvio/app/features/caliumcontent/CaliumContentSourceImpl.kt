package com.nuvio.app.features.caliumcontent

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString

/** Extra page feeds used by Calium home rows; keeps the frozen source interface intact. */
interface CaliumFeedPager {
    suspend fun top(page: Int = 1): CaliumCatalogPage

    suspend fun latest(page: Int = 1): CaliumCatalogPage
}

/**
 * Native Calium provider over the typed Anizium proxy payloads.
 *
 * This class owns no HTTP client: authentication, origin and retry policy stay
 * in the installed [CaliumContentTransport]. It composes typed calls into the
 * Nuvio feature contract and keeps raw Anizium ids inside this package.
 */
internal class CaliumContentSourceImpl(
    private val api: CaliumWireApi,
    private val resolveMediaUrl: (String) -> String = { it },
) : CaliumContentSource, CaliumFeedPager {
    override suspend fun home(): CaliumHomeFeed = home(onPartial = {})

    /**
     * Progressive variant of [home].
     *
     * The seven row feeds and the hero seeds are fetched concurrently as before; the resulting
     * [CaliumHomeFeed] is published at once through [onPartial], and only then are the six hero
     * detail documents fetched. Hero identity and order are unchanged between the two feeds (the
     * preview uses the summary fields, the final feed fills banner/logo/genres/rating/status), so
     * the caller can render first paint without waiting on the enrichment requests. Detail
     * enrichment stays optional: a failed detail keeps its summary, exactly as before.
     */
    override suspend fun home(
        onPartial: suspend (CaliumHomeFeed) -> Unit,
    ): CaliumHomeFeed = coroutineScope {
        val language = caliumDetailLanguage()
        val top = async { safePage { api.top(1) } }
        val latest = async { safePage { api.latest(1) } }
        val seasonal = async { safePage { api.catalog(CaliumContentKind.SERIES, null, 1) } }
        val trdub = async { safePage { api.catalog(CaliumContentKind.TRDUB, null, 1) } }
        val action = async {
            safePage { api.catalog(CaliumContentKind.GENRE, CaliumGenres.ACTION_ID, 1) }
        }
        val isekai = async {
            safePage { api.catalog(CaliumContentKind.GENRE, CaliumGenres.ISEKAI_ID, 1) }
        }
        val movies = async { safePage { api.catalog(CaliumContentKind.MOVIE, null, 1) } }

        val topPage = top.await()?.withResolvedMedia(resolveMediaUrl)
        val latestPage = latest.await()?.withResolvedMedia(resolveMediaUrl)
        val heroSeeds = (
            topPage?.items.orEmpty().ifEmpty { latestPage?.items.orEmpty() }
            )
            .distinctBy(CaliumAnimeSummary::id)
            .take(HOME_HERO_LIMIT)

        CaliumHomeFeed(
            hero = heroSeeds,
            rows = listOf(
                CaliumHomeRow(
                    CaliumHomeRowKey.TOP_RANKED,
                    getString(Res.string.calium_home_top_ranked),
                    topPage?.items.orEmpty(),
                ),
                CaliumHomeRow(
                    CaliumHomeRowKey.LATEST,
                    getString(Res.string.calium_home_latest),
                    latestPage?.items.orEmpty(),
                ),
                CaliumHomeRow(
                    CaliumHomeRowKey.SEASONAL,
                    getString(Res.string.calium_home_seasonal),
                    seasonal.await()?.withResolvedMedia(resolveMediaUrl)?.items.orEmpty(),
                ),
                CaliumHomeRow(
                    CaliumHomeRowKey.TRDUB,
                    getString(Res.string.calium_home_trdub),
                    trdub.await()?.withResolvedMedia(resolveMediaUrl)?.items.orEmpty(),
                ),
                CaliumHomeRow(
                    CaliumHomeRowKey.ACTION,
                    getString(Res.string.calium_home_action),
                    action.await()?.withResolvedMedia(resolveMediaUrl)?.items.orEmpty(),
                ),
                CaliumHomeRow(
                    CaliumHomeRowKey.ISEKAI,
                    getString(Res.string.calium_home_isekai),
                    isekai.await()?.withResolvedMedia(resolveMediaUrl)?.items.orEmpty(),
                ),
                CaliumHomeRow(
                    CaliumHomeRowKey.MOVIES,
                    getString(Res.string.media_movies),
                    movies.await()?.withResolvedMedia(resolveMediaUrl)?.items.orEmpty(),
                ),
            ),
        ).publishPreviewThenEnrich(
            publishPreview = onPartial,
            enrich = { summary -> summary.withDetailEnrichment(language) },
        )
    }

    override suspend fun discover(
        kind: CaliumContentKind,
        genreId: String?,
        page: Int,
    ): CaliumCatalogPage =
        api.catalog(
            kind = kind,
            genreId = genreId,
            page = page,
        ).withResolvedMedia(resolveMediaUrl)

    override suspend fun search(query: String, page: Int): CaliumCatalogPage {
        val term = query.trim()
        return (if (term.isEmpty()) api.top(page) else api.search(term, page))
            .withResolvedMedia(resolveMediaUrl)
    }

    override suspend fun details(contentId: String): CaliumAnimeDetail =
        api.detail(contentId.animeIdForRequest()).withResolvedMedia(resolveMediaUrl)

    override suspend fun details(contentId: String, language: String): CaliumAnimeDetail =
        api.detail(contentId.animeIdForRequest(), language).withResolvedMedia(resolveMediaUrl)

    override suspend fun episodeSources(
        contentId: String,
        season: Int,
        episode: Int,
    ): CaliumEpisodeSources =
        api.episodeSources(
            animeId = contentId.animeIdForRequest(),
            season = season,
            episode = episode,
        ).withResolvedMedia(resolveMediaUrl)

    override suspend fun introSong(
        contentId: String,
        season: Int,
        episode: Int,
        episodeId: String?,
    ): CaliumIntroSong? {
        val animeId = contentId.animeIdForRequest()
        val resolvedEpisodeId = episodeId?.trim()?.takeIf { it.isNotEmpty() }
            ?: try {
                api.detail(animeId)
                    .seasons
                    .firstOrNull { seasonRecord -> seasonRecord.number == season }
                    ?.episodes
                    ?.firstOrNull { episodeRecord -> episodeRecord.number == episode }
                    ?.id
            } catch (error: CancellationException) {
                throw error
            } catch (_: Throwable) {
                null
            }
        if (resolvedEpisodeId.isNullOrBlank()) return null

        return api.introSong(
            animeId = animeId,
            episodeId = resolvedEpisodeId,
            season = season,
            episode = episode,
        )
    }

    /**
     * Credits are optional enrichment: a failed or malformed credits response
     * yields no cast instead of failing the detail surface. Cancellation is
     * never swallowed.
     */
    override suspend fun cast(tmdbId: Int): List<CaliumCastMember> =
        cast(tmdbId, caliumDetailLanguage(), isMovie = false)

    override suspend fun cast(tmdbId: Int, language: String, isMovie: Boolean): List<CaliumCastMember> {
        if (tmdbId <= 0) return emptyList()
        return try {
            api.credits(tmdbId, language, isMovie)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            emptyList()
        }
    }

    override suspend fun similar(contentId: String): List<CaliumAnimeSummary> {
        val animeId = contentId.animeIdForRequest()
        val primary = safePage { api.similar(animeId) }?.withResolvedMedia(resolveMediaUrl)?.items.orEmpty()
        val items = primary.ifEmpty {
            safePage { api.top(1) }?.withResolvedMedia(resolveMediaUrl)?.items.orEmpty()
        }
        return items
            .filter { summary -> summary.id != animeId }
            .distinctBy(CaliumAnimeSummary::id)
            .take(SIMILAR_LIMIT)
    }

    override suspend fun calendar(): CaliumCalendar =
        api.calendar().withResolvedMedia(resolveMediaUrl)

    override suspend fun top(page: Int): CaliumCatalogPage =
        api.top(page).withResolvedMedia(resolveMediaUrl)

    override suspend fun latest(page: Int): CaliumCatalogPage =
        api.latest(page).withResolvedMedia(resolveMediaUrl)

    private suspend fun CaliumAnimeSummary.withDetailEnrichment(language: String): CaliumAnimeSummary {
        val detail = try {
            api.detail(id, language, summaryOnly = true).withResolvedMedia(resolveMediaUrl)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Throwable) {
            return this
        }
        return copy(
            name = detail.name.ifBlank { name },
            type = detail.type?.takeIf { it.isNotBlank() } ?: type,
            poster = firstNonBlank(detail.poster, poster),
            banner = firstNonBlank(detail.banner, detail.detailsBanner, banner),
            logo = if (detail.localizedTitle) null else firstNonBlank(detail.logo, logo),
            overview = firstNonBlank(detail.overview, overview),
            imdbPoint = detail.imdbPoint ?: imdbPoint,
            genres = detail.genres.ifEmpty { genres },
            localizedGenres = detail.localizedGenres,
            releaseYear = detail.releaseYear ?: releaseYear,
            status = firstNonBlank(detail.status, status),
        )
    }

    private suspend fun safePage(
        block: suspend () -> CaliumCatalogPage,
    ): CaliumCatalogPage? =
        try {
            block()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Throwable) {
            null
        }
}

/**
 * Publishes the fully available catalog snapshot, then enriches the hero in place.
 *
 * The preview and the returned feed share hero identity and order: [enrich] only fills optional
 * fields through `copy`, and `awaitAll` preserves the seed order, so a host that already rendered
 * the preview never sees the hero reorder. [publishPreview] runs exactly once, before any
 * enrichment starts. Cancellation (a newer home request, app teardown) cancels the enrichment
 * and propagates; nothing is published after cancellation.
 */
internal suspend fun CaliumHomeFeed.publishPreviewThenEnrich(
    publishPreview: suspend (CaliumHomeFeed) -> Unit,
    enrich: suspend (CaliumAnimeSummary) -> CaliumAnimeSummary,
): CaliumHomeFeed = coroutineScope {
    publishPreview(this@publishPreviewThenEnrich)
    if (hero.isEmpty()) return@coroutineScope this@publishPreviewThenEnrich
    val enriched = hero
        .map { summary -> async { enrich(summary) } }
        .awaitAll()
    copy(hero = enriched)
}

/**
 * Artwork is optional: one rejected URL must not fail the whole feed, detail
 * or calendar. A null result means "no usable artwork" and the UI falls back.
 */
private fun CaliumCatalogPage.withResolvedMedia(
    resolve: (String) -> String,
): CaliumCatalogPage =
    copy(items = items.map { summary -> summary.withResolvedMedia(resolve) })

private fun CaliumAnimeSummary.withResolvedMedia(
    resolve: (String) -> String,
): CaliumAnimeSummary = copy(
    poster = resolveCaliumMediaOrNull(resolve, poster),
    banner = resolveCaliumMediaOrNull(resolve, banner),
    logo = resolveCaliumMediaOrNull(resolve, logo),
)

private fun CaliumAnimeDetail.withResolvedMedia(
    resolve: (String) -> String,
): CaliumAnimeDetail = copy(
    poster = resolveCaliumMediaOrNull(resolve, poster),
    banner = resolveCaliumMediaOrNull(resolve, banner),
    detailsBanner = resolveCaliumMediaOrNull(resolve, detailsBanner),
    logo = resolveCaliumMediaOrNull(resolve, logo),
    studios = studios.map { studio ->
        studio.copy(logo = resolveCaliumMediaOrNull(resolve, studio.logo))
    },
    seasons = seasons.map { season ->
        season.copy(
            episodes = season.episodes.map { episode ->
                episode.copy(bannerLink = resolveCaliumMediaOrNull(resolve, episode.bannerLink))
            },
        )
    },
)

/**
 * Subtitle and rendition links are required per item, so an unusable link
 * drops that item and leaves every other source intact. A group left without
 * renditions is removed instead of surfaced as an empty choice.
 */
private fun CaliumEpisodeSources.withResolvedMedia(
    resolve: (String) -> String,
): CaliumEpisodeSources = copy(
    subtitles = subtitles.mapNotNull { subtitle ->
        val link = resolveCaliumMediaOrNull(resolve, subtitle.link) ?: return@mapNotNull null
        subtitle.copy(link = link)
    },
    groups = groups.mapNotNull { group ->
        val items = group.items.mapNotNull { item ->
            val link = resolveCaliumMediaOrNull(resolve, item.link) ?: return@mapNotNull null
            item.copy(link = link)
        }
        group.copy(items = items).takeIf { items.isNotEmpty() }
    },
)

private fun CaliumCalendar.withResolvedMedia(
    resolve: (String) -> String,
): CaliumCalendar = copy(
    days = days.map { day ->
        day.copy(
            items = day.items.map { item ->
                item.copy(
                    poster = resolveCaliumMediaOrNull(resolve, item.poster),
                    banner = resolveCaliumMediaOrNull(resolve, item.banner),
                    logo = resolveCaliumMediaOrNull(resolve, item.logo),
                )
            },
        )
    },
)

private fun String.animeIdForRequest(): String =
    CaliumContentIds.animeId(this)
        ?: error("Not a Calium content id")

private fun firstNonBlank(vararg values: String?): String? =
    values.firstOrNull { it?.isNotBlank() == true }

private const val HOME_HERO_LIMIT = 6
private const val SIMILAR_LIMIT = 20
