package com.nuvio.app.features.caliumcontent

import com.nuvio.app.features.details.MetaCompany
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaPerson
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.PosterShape
import com.nuvio.app.features.streams.StreamBehaviorHints
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.streams.StreamSubtitle
import com.nuvio.app.features.streams.normalizeStreamType
import kotlinx.coroutines.CancellationException
import kotlin.math.roundToInt

private val mediaUrlIdentity: (String) -> String = { it }

/**
 * Resolves one media reference, returning null when it is blank or rejected.
 *
 * The installed resolver is strict (it rejects malformed or credential-bearing
 * URLs) and must stay strict; this wrapper only keeps a single bad optional
 * field, subtitle or rendition from failing its whole payload. Cancellation is
 * never converted into a silent null.
 */
internal fun resolveCaliumMediaOrNull(
    resolve: (String) -> String,
    value: String?,
): String? {
    val raw = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return try {
        resolve(raw)
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        null
    }
}

/**
 * The original Calium-mobile carousel displayed the actor and character only;
 * it had no person navigation. `tmdbId` stays null so Nuvio's cast row renders
 * non-clickable avatars instead of opening a TMDB person screen that may not be
 * configured in a Calium build.
 */
private fun CaliumCastMember.toMetaPerson(): MetaPerson? {
    val personName = name.trim().takeIf { it.isNotEmpty() } ?: return null
    return MetaPerson(
        name = personName,
        role = character?.trim()?.takeIf { it.isNotEmpty() },
        photo = profilePhotoUrl(),
        tmdbId = null,
    )
}

/** TMDB profile paths are relative; the original client rendered them from this host. */
private fun CaliumCastMember.profilePhotoUrl(): String? {
    val path = profilePath?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    if (path.startsWith("http://", ignoreCase = true) ||
        path.startsWith("https://", ignoreCase = true)
    ) {
        return path
    }
    val normalized = if (path.startsWith("/")) path else "/$path"
    return "https://image.tmdb.org/t/p/w185$normalized"
}

fun CaliumAnimeSummary.toMetaPreview(
    resolveMedia: (String) -> String = mediaUrlIdentity,
): MetaPreview {
    val poster = resolveCaliumMediaOrNull(resolveMedia, poster)
    val banner = resolveCaliumMediaOrNull(resolveMedia, banner)
    return MetaPreview(
        id = CaliumContentIds.contentId(id),
        type = metaType(),
        name = name,
        poster = poster,
        banner = banner,
        logo = resolveCaliumMediaOrNull(resolveMedia, logo),
        posterShape = PosterShape.Poster,
        description = overview?.takeIf { it.isNotBlank() },
        releaseInfo = releaseYear?.toString(),
        status = status?.takeIf { it.isNotBlank() },
        imdbRating = imdbPoint.ratingText(),
        genres = localizedGenres.ifEmpty { genres.map { it.name }.filter { it.isNotBlank() } },
        rawPosterUrl = poster,
        landscapePoster = banner,
        rawLandscapePosterUrl = banner,
    )
}

fun CaliumAnimeDetail.toMetaDetails(
    similar: List<CaliumAnimeSummary>,
    cast: List<CaliumCastMember> = emptyList(),
    resolveMedia: (String) -> String = mediaUrlIdentity,
): MetaDetails {
    val contentId = CaliumContentIds.contentId(id)
    val metaType = metaType()
    val videos = seasons.flatMapIndexed { seasonIndex, season ->
        val seasonNumber = season.number?.takeIf { it > 0 } ?: (seasonIndex + 1)
        season.episodes.mapIndexed { episodeIndex, episode ->
            val episodeNumber = episode.number?.takeIf { it > 0 } ?: (episodeIndex + 1)
            MetaVideo(
                id = CaliumContentIds.episodeVideoId(contentId, seasonNumber, episodeNumber),
                title = episode.name.trim().ifBlank { "Episode $episodeNumber" },
                released = episode.releaseDate?.trim()?.takeIf { it.isNotEmpty() },
                available = true,
                thumbnail = resolveCaliumMediaOrNull(resolveMedia, episode.bannerLink),
                season = seasonNumber,
                episode = episodeNumber,
                overview = episode.overview?.takeIf { it.isNotBlank() },
                runtime = episode.duration
                    ?.takeIf { it > 0 }
                    ?.let { seconds -> (seconds / 60.0).roundToInt().coerceAtLeast(1) },
                streams = emptyList(),
                filler = episode.filler == true,
            )
        }
    }
    val lastAirDate = videos.mapNotNull(MetaVideo::released).maxOrNull()

    return MetaDetails(
        id = contentId,
        type = metaType,
        name = name,
        poster = resolveCaliumMediaOrNull(resolveMedia, poster),
        background = resolveCaliumMediaOrNull(resolveMedia, detailsBanner ?: banner),
        // Detail heroes render either a logo or the title. A source-language logo hides translated text.
        logo = if (localizedTitle) null else resolveCaliumMediaOrNull(resolveMedia, logo),
        description = overview?.takeIf { it.isNotBlank() },
        releaseInfo = releaseYear?.toString(),
        lastAirDate = lastAirDate,
        status = status?.takeIf { it.isNotBlank() },
        imdbRating = imdbPoint.ratingText(),
        imdbId = com.nuvio.app.features.details.validImdbId(imdbId),
        runtime = videos.firstOrNull()?.runtime?.takeIf { metaType == "movie" }?.toString(),
        genres = localizedGenres.ifEmpty { genres.map { it.name }.filter { it.isNotBlank() } },
        cast = cast
            .mapNotNull { member -> member.toMetaPerson() }
            .distinctBy { person -> "${person.name}|${person.role.orEmpty()}" },
        productionCompanies = studios.map { studio ->
            MetaCompany(
                name = studio.name,
                logo = resolveCaliumMediaOrNull(resolveMedia, studio.logo),
            )
        },
        defaultVideoId = videos.firstOrNull()?.id,
        moreLikeThis = similar
            .filter { it.id != id }
            .distinctBy(CaliumAnimeSummary::id)
            .map { it.toMetaPreview(resolveMedia) },
        videos = videos,
    )
}

/**
 * Normalizes the timing already returned with the episode source response.
 * No clock value is synthesized and no extra request is made.
 */
fun CaliumEpisodeSources.toPlaybackMetadata(): CaliumPlaybackMetadata? {
    val source = content ?: return null
    val metadata = CaliumPlaybackMetadata(
        introStart = source.opening?.start?.trim()?.takeIf { it.isNotEmpty() },
        introEnd = source.opening?.end?.trim()?.takeIf { it.isNotEmpty() },
        nextEpisodePromptAt = source.nextEpisode?.trim()?.takeIf { it.isNotEmpty() },
        nextSeason = source.nextEpisodeData?.season,
        nextEpisode = source.nextEpisodeData?.episode,
    )
    return metadata.takeIf {
        it.introStart != null ||
            it.introEnd != null ||
            it.nextEpisodePromptAt != null ||
            it.nextSeason != null ||
            it.nextEpisode != null
    }
}

/**
 * Maps Calium audio groups and their quality variants to Nuvio stream items.
 *
 * One `StreamItem` is one group/quality pair. The audio group stays visible
 * through `sourceName` and `description`, and the binge group keeps the same
 * audio track selected across episodes. URLs stay in memory.
 *
 * Player handoff (matches `PlayerScreenRuntimeCaliumAudio`):
 * `addonId = "calium"`, `sourceName` = audio group label, `name` = quality
 * label, `behaviorHints.bingeGroup` = `calium:<groupKey>`, and the same
 * subtitle list on every variant.
 */
fun CaliumEpisodeSources.toStreamItems(
    resolveMedia: (String) -> String = mediaUrlIdentity,
): List<StreamItem> {
    // A rejected subtitle link drops that track only; the playable renditions
    // and the remaining tracks stay available.
    val subtitleTracks = subtitles.mapNotNull { subtitle ->
        val url = resolveCaliumMediaOrNull(resolveMedia, subtitle.link) ?: return@mapNotNull null
        StreamSubtitle(
            url = url,
            language = subtitle.group?.takeIf { it.isNotBlank() } ?: subtitle.name,
            name = subtitle.name.takeIf { it.isNotBlank() },
            isCaliumBuiltIn = true,
        )
    }

    return groups.flatMap { group -> group.toStreamItems(subtitleTracks, resolveMedia) }
}

private fun CaliumSourceGroup.toStreamItems(
    subtitles: List<StreamSubtitle>,
    resolveMedia: (String) -> String,
): List<StreamItem> {
    val groupKey = group?.takeIf { it.isNotBlank() }
        ?: name?.takeIf { it.isNotBlank() }
        ?: "original"
    val groupLabel = name?.takeIf { it.isNotBlank() }
        ?: group?.takeIf { it.isNotBlank() }
        ?: CaliumContentIds.PROVIDER_NAME

    return items
        .sortedByDescending { item -> caliumQualityRank(item.quality) }
        .mapNotNull { item -> item.toStreamItem(groupKey, groupLabel, subtitles, resolveMedia) }
}

private fun CaliumSourceItem.toStreamItem(
    groupKey: String,
    groupLabel: String,
    subtitles: List<StreamSubtitle>,
    resolveMedia: (String) -> String,
): StreamItem? {
    // One rejected rendition is dropped without discarding its group or the
    // other sources; an all-invalid payload surfaces as no streams upstream.
    val streamUrl = resolveCaliumMediaOrNull(resolveMedia, link) ?: return null
    return StreamItem(
        name = qualityLabel(quality),
        description = groupLabel,
        url = streamUrl,
        sourceName = groupLabel,
        addonName = CaliumContentIds.PROVIDER_NAME,
        addonId = CaliumContentIds.PROVIDER_ID,
        streamType = normalizeStreamType(type),
        behaviorHints = StreamBehaviorHints(
            bingeGroup = "calium:$groupKey",
        ),
        externalSubtitles = subtitles,
    )
}

private fun qualityLabel(rawQuality: String?): String? {
    val value = rawQuality?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val lower = value.lowercase()
    return if (lower.endsWith("p") || lower.endsWith("k")) value else "${value}p"
}

private fun CaliumAnimeSummary.metaType(): String = caliumMetaType(type)

private fun CaliumAnimeDetail.metaType(): String = caliumMetaType(type)

private fun caliumMetaType(rawType: String?): String =
    when (rawType?.trim()?.lowercase()) {
        "movie", "film" -> "movie"
        else -> "series"
    }

private fun Double?.ratingText(): String? =
    this?.takeIf { it > 0.0 }?.let { rating ->
        if (rating % 1.0 == 0.0) rating.toInt().toString() else rating.toString()
    }
