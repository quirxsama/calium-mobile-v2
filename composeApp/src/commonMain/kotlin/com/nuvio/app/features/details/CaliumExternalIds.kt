package com.nuvio.app.features.details

private val imdbIdPattern = Regex("^tt\\d{7,10}$")

/**
 * Calium's detail payload labels the title type as `movie`/`film` or a series-like value. Return
 * null for an unknown type instead of guessing the TMDB endpoint; the caller then keeps the title
 * without an IMDb bridge.
 */
internal fun caliumTmdbMediaType(rawType: String?): String? =
    when (rawType?.trim()?.lowercase()) {
        "movie", "film" -> "movie"
        "tv", "series", "show", "tvshow", "anime" -> "series"
        else -> null
    }

/** Accepts only a real IMDb id shape returned by the TMDB external-id lookup. */
internal fun validImdbId(value: String?): String? =
    value?.trim()?.takeIf { imdbIdPattern.matches(it) }
