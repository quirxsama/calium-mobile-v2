package com.nuvio.app.features.details

/**
 * Season-independent episode search used by the details episode header.
 *
 * A query may combine an optional season constraint, an episode number and free
 * title words. An exact bare number ("100") is an episode lookup in every
 * season. A bare number inside free text ("100 Years") keeps the numeric+title
 * interpretation and also tries a title-only fallback, so a real title that
 * contains the number can match at a different episode index. Explicit S/E
 * syntax stays strictly numeric. Long-running catalogs (One Piece and similar)
 * drive the season-independent default. The matcher is a single linear pass over
 * the already loaded season videos; it never touches the provider or the
 * download engine. It has no Compose dependency, so another episode surface
 * (for example in-player search) can reuse the parser, matcher and cache
 * without duplicating the rules.
 */
internal data class EpisodeSearchQuery(
    val folded: String,
    val titleTokens: List<String>,
    val seasonNumber: Int?,
    val episodeNumber: Int?,
    /**
     * Tokens for the title-only fallback of bare mixed text such as
     * "100 Years". Empty for exact bare numbers and explicit S/E syntax.
     */
    val titleOnlyTokens: List<String> = emptyList(),
) {
    val hasCriteria: Boolean
        get() = seasonNumber != null ||
            episodeNumber != null ||
            titleTokens.isNotEmpty() ||
            titleOnlyTokens.isNotEmpty()

    /** Canonical identity so semantically equal queries share one cached result. */
    val cacheKey: String
        get() = buildString {
            append(seasonNumber ?: -1)
            append('|')
            append(episodeNumber ?: -1)
            append('|')
            append(titleTokens.sorted().joinToString(" "))
            append('|')
            append(titleOnlyTokens.sorted().joinToString(" "))
        }
}

private val seasonEpisodeQueryRegex = Regex("""\bs\s*(\d{1,4})\s*[ex]\s*(\d{1,5})\b""")
private val crossSeasonEpisodeQueryRegex = Regex("""\b(\d{1,4})\s*x\s*(\d{1,5})\b""")
private val episodeQueryRegex = Regex("""\b(?:episode|ep|e|bolum)\s*[.:]?\s*(\d{1,5})\b""")
private val seasonQueryRegex = Regex("""\b(?:season|sezon|s)\s*[.:]?\s*(\d{1,4})\b""")
private val bareNumberQueryRegex = Regex("""\b(\d{1,5})\b""")

/**
 * Lowercases and removes the Turkish characters that would otherwise make a
 * title search miss: "Kılıç" and "kilic" must find one another, and "İ" must not
 * survive as "i" + combining dot.
 */
internal fun foldEpisodeSearchText(value: String): String {
    val builder = StringBuilder(value.length)
    value.forEach { character ->
        val folded = when (character) {
            'İ', 'I', 'ı' -> 'i'
            'Ş', 'ş' -> 's'
            'Ğ', 'ğ' -> 'g'
            'Ü', 'ü' -> 'u'
            'Ö', 'ö' -> 'o'
            'Ç', 'ç' -> 'c'
            'Â', 'â' -> 'a'
            'Î', 'î' -> 'i'
            'Û', 'û' -> 'u'
            '\'', '’' -> null
            '\u0307' -> null
            else -> character.lowercaseChar()
        }
        if (folded != null) builder.append(folded)
    }
    return builder.toString()
}

private fun episodeSearchTitleTokens(value: String): List<String> =
    value
        .split(Regex("""\s+"""))
        .map { token -> token.trim { character -> !character.isLetterOrDigit() } }
        .filter { it.isNotEmpty() }

internal fun parseEpisodeSearchQuery(rawQuery: String): EpisodeSearchQuery {
    val folded = foldEpisodeSearchText(rawQuery).trim()
    if (folded.isEmpty()) {
        return EpisodeSearchQuery(
            folded = "",
            titleTokens = emptyList(),
            seasonNumber = null,
            episodeNumber = null,
        )
    }

    var residual = folded
    var seasonNumber: Int? = null
    var episodeNumber: Int? = null
    var titleOnlyTokens: List<String> = emptyList()

    fun consume(match: MatchResult, seasonGroup: Int? = null, episodeGroup: Int? = null) {
        seasonGroup?.let { group ->
            match.groupValues.getOrNull(group)?.toIntOrNull()?.let { seasonNumber = it }
        }
        episodeGroup?.let { group ->
            match.groupValues.getOrNull(group)?.toIntOrNull()?.let { episodeNumber = it }
        }
        residual = residual.replaceRange(match.range, " ")
    }

    seasonEpisodeQueryRegex.find(residual)?.let {
        consume(it, seasonGroup = 1, episodeGroup = 2)
    }
    if (episodeNumber == null) {
        crossSeasonEpisodeQueryRegex.find(residual)?.let {
            consume(it, seasonGroup = 1, episodeGroup = 2)
        }
    }
    if (episodeNumber == null) {
        episodeQueryRegex.find(residual)?.let {
            consume(it, episodeGroup = 1)
        }
    }
    if (seasonNumber == null) {
        seasonQueryRegex.find(residual)?.let {
            consume(it, seasonGroup = 1)
        }
    }
    if (episodeNumber == null) {
        val numbers = bareNumberQueryRegex.findAll(residual).toList()
        if (numbers.size == 1) {
            val match = numbers.single()
            val number = match.groupValues.firstOrNull()?.toIntOrNull()
            if (number != null) {
                // A bare number alone is an episode lookup. A bare number inside
                // free text ("100 Years") keeps the title+numeric interpretation
                // and adds a title-only fallback so a title containing the number
                // can still match at a different episode.
                val tokensWithNumber = episodeSearchTitleTokens(residual)
                val residualWithoutNumber = residual.replaceRange(match.range, " ")
                val remainingTokens = episodeSearchTitleTokens(residualWithoutNumber)
                episodeNumber = number
                residual = residualWithoutNumber
                if (remainingTokens.isNotEmpty()) {
                    titleOnlyTokens = tokensWithNumber
                }
            }
        }
    }

    return EpisodeSearchQuery(
        folded = folded,
        titleTokens = episodeSearchTitleTokens(residual),
        seasonNumber = seasonNumber,
        episodeNumber = episodeNumber,
        titleOnlyTokens = titleOnlyTokens,
    )
}

/**
 * True when [this] episode satisfies the numeric/title interpretation in
 * [query], or the title-only fallback of bare mixed text. The season constraint
 * applies to both interpretations; explicit S/E syntax never gets a fallback.
 */
internal fun MetaVideo.matchesEpisodeSearch(query: EpisodeSearchQuery): Boolean {
    if (!query.hasCriteria) return false
    query.seasonNumber?.let { requestedSeason ->
        if (normalizeSeasonNumber(season) != requestedSeason) return false
    }
    val foldTitle = foldEpisodeSearchText(title)
    val primaryMatches = (query.episodeNumber == null || episode == query.episodeNumber) &&
        query.titleTokens.all { token -> foldTitle.contains(token) }
    if (primaryMatches) return true
    return query.titleOnlyTokens.isNotEmpty() &&
        query.titleOnlyTokens.all { token -> foldTitle.contains(token) }
}

/**
 * Small source/query keyed memo. The details screen keeps one instance per
 * title, so typing a character does not rescan the catalog and revisiting a
 * query (Backspace, retyping) is constant time. Results are computed lazily
 * from a sequence and only materialised once per distinct query.
 */
internal class EpisodeSearchCache(private val maxEntries: Int = 12) {
    private var source: List<MetaVideo>? = null
    private var orderedSource: List<MetaVideo>? = null
    private val results = LinkedHashMap<String, List<MetaVideo>>()

    /** Test/diagnostic counter; number of linear matcher passes actually run. */
    internal var matcherPasses: Int = 0
        private set

    fun search(episodes: List<MetaVideo>, rawQuery: String): List<MetaVideo> {
        val query = parseEpisodeSearchQuery(rawQuery)
        if (!query.hasCriteria) return emptyList()

        if (episodes !== source) {
            source = episodes
            orderedSource = episodes.sortedWith(metaVideoSeasonEpisodeComparator)
            results.clear()
        }
        results[query.cacheKey]?.let { return it }

        matcherPasses++
        val matches = orderedSource
            .orEmpty()
            .asSequence()
            .filter { episode -> episode.matchesEpisodeSearch(query) }
            .toList()

        if (results.size >= maxEntries && results.isNotEmpty()) {
            results.remove(results.keys.first())
        }
        results[query.cacheKey] = matches
        return matches
    }
}
