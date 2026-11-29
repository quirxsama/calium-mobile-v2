package com.nuvio.app.features.caliumcalendar

/** `S2 E5`, `S2` or `E5`; null when the row has no episode numbering. */
internal fun calendarEpisodeCode(season: Int?, episode: Int?): String? {
    val parts = buildList {
        season?.let { add("S$it") }
        episode?.let { add("E$it") }
    }
    return parts.joinToString(" ").takeIf { it.isNotEmpty() }
}

/**
 * Local `HH:mm` for a release the wire marked as carrying a clock time.
 *
 * Provenance comes from the wire (`releaseHasClockTime`), not from the epoch:
 * plain date strings and numeric calendar day markers normalize to UTC
 * midnight, while an explicit timestamp keeps its clock — including an explicit
 * `00:00`.
 */
internal fun calendarReleaseClockLabel(
    hasClockTime: Boolean,
    epochMs: Long?,
): String? {
    if (!hasClockTime) return null
    val releaseEpochMs = epochMs ?: return null
    return caliumCalendarLocalClockTime(releaseEpochMs)
}

/**
 * A row names its own localized date when it differs from the section date, so
 * a clock belonging to another day cannot read as the selected day's clock.
 */
internal fun calendarRowShowsOwnDate(
    sectionDate: String?,
    itemDate: String?,
): Boolean = !itemDate.isNullOrBlank() && itemDate != sectionDate

internal expect fun caliumCalendarLocalClockTime(epochMs: Long): String?

/**
 * Locale-aware full weekday for a calendar row's ISO date.
 *
 * The wire `day_name` is provider-localized (Turkish) and is only used when
 * the row has no parseable date.
 */
internal expect fun caliumCalendarLocalWeekdayLabel(isoDate: String): String?
