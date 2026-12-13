package com.nuvio.app.features.details

internal const val SeasonDownloadLimit = 50

/**
 * Pure helpers for the episode ordering and batch-selection controls.
 *
 * They intentionally operate on the already loaded video list so the ordering
 * toggle stays a display concern and the selected batch keeps the provider's
 * canonical episode order.
 */
internal fun <T> List<T>.inEpisodeOrder(reversed: Boolean): List<T> =
    if (reversed) asReversed() else this

/**
 * Episode ids that "select all" may add for one explicit season. The set
 * de-duplicates repeated ids and never crosses into another season; pass the
 * already filtered query results as [episodes] to scope it to a search.
 */
internal fun selectableEpisodeIds(episodes: List<MetaVideo>, season: Int?): Set<String> =
    episodes.asSequence()
        .filter { episode -> episode.season == season }
        .mapTo(linkedSetOf(), MetaVideo::id)

/**
 * Fills the current season up to the download limit, keeping manual choices
 * and selections from other seasons. Deselecting clears this season only.
 */
internal fun toggleEpisodeSelection(
    selectedIds: Set<String>,
    scopedIds: Set<String>,
    selectAll: Boolean,
): Set<String> {
    if (!selectAll) return selectedIds - scopedIds
    val remaining = (SeasonDownloadLimit - selectedIds.count { it in scopedIds }).coerceAtLeast(0)
    return selectedIds + scopedIds.asSequence().filterNot { it in selectedIds }.take(remaining)
}

/**
 * Materialises the confirmed batch in the provider's episode order, keeping the
 * first occurrence of a repeated id. Display order (newest first) never leaks
 * into the queued batch.
 */
internal fun selectedEpisodesForConfirm(
    eligibleEpisodes: List<MetaVideo>,
    selectedIds: Set<String>,
): List<MetaVideo> =
    eligibleEpisodes
        .asSequence()
        .filter { episode -> episode.id in selectedIds }
        .distinctBy(MetaVideo::id)
        .toList()
