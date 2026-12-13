package com.nuvio.app.features.caliumcalendar

import com.nuvio.app.core.time.isoEpochDay
import com.nuvio.app.core.time.parseEpisodeReleaseLocalDate
import com.nuvio.app.core.time.parseIsoCalendarDate
import com.nuvio.app.features.caliumcontent.CaliumCalendarDay
import kotlin.math.roundToInt

/** Relative position of a calendar row, mirroring the Calium mobile day tabs. */
internal enum class CaliumCalendarRelativeDay {
    TODAY,
    TOMORROW,
    YESTERDAY,
}

/**
 * Index of the day the calendar opens on.
 *
 * Calium mobile first looks for a row containing an item released today and
 * only then falls back to a row whose backend label names today (the wire
 * labels are Turkish, e.g. "Çarşamba" / "Bugün"), finally opening the first
 * row. Keep the same order so the selected tab matches the mobile app.
 */
internal fun findInitialCalendarDayIndex(
    days: List<CaliumCalendarDay>,
    todayIsoDate: String,
): Int {
    if (days.isEmpty()) return 0
    val today = parseIsoCalendarDate(todayIsoDate) ?: return 0

    val releasedToday = days.indexOfFirst { day ->
        day.items.any { item -> parseEpisodeReleaseLocalDate(item.releaseDate) == today }
    }
    if (releasedToday >= 0) return releasedToday

    // Compare whole words: Pazar starts Pazartesi and Cuma starts Cumartesi.
    val labels = days.map { day ->
        listOfNotNull(day.dayName, day.title).flatMap { label ->
            label.replace('İ', 'i').replace('I', 'ı').lowercase().split(labelSeparators)
        }
    }
    val todayLabel = labels.indexOfFirst { "bugün" in it }
    if (todayLabel >= 0) return todayLabel
    val weekday = turkishWeekdayName(today) ?: return 0
    return labels.indexOfFirst { weekday in it }.coerceAtLeast(0)
}

/** Local release date of the first dated item in a day, like the mobile tab title. */
internal fun calendarDayLocalDate(day: CaliumCalendarDay): String? =
    day.items.firstNotNullOfOrNull { item ->
        parseEpisodeReleaseLocalDate(item.releaseDate)
    }

/** Today/tomorrow/yesterday marker for a day row, or null for other dates. */
internal fun calendarRelativeDay(
    day: CaliumCalendarDay,
    todayIsoDate: String,
): CaliumCalendarRelativeDay? {
    val today = parseIsoCalendarDate(todayIsoDate) ?: return null
    val date = calendarDayLocalDate(day) ?: return null
    return when (isoEpochDay(date) - isoEpochDay(today)) {
        0L -> CaliumCalendarRelativeDay.TODAY
        1L -> CaliumCalendarRelativeDay.TOMORROW
        -1L -> CaliumCalendarRelativeDay.YESTERDAY
        else -> null
    }
}

/**
 * Index reached by stepping [delta] rows from [index], or null when the step
 * would leave the calendar. Used by the day header's previous/next actions.
 */
internal fun calendarDayStepTarget(index: Int, delta: Int, dayCount: Int): Int? {
    if (dayCount <= 0) return null
    val target = index + delta
    return target.takeIf { it in 0 until dayCount }
}

/**
 * Scroll offset that centers a day chip, clamped to the strip's scroll range.
 *
 * Mirrors Flutter's `_tabScrollOffset` in the mobile tab bar: the offset is the
 * chip center minus half the viewport, clamped to `0..maxScrollPx`, and the RTL
 * case measures from the opposite edge.
 */
internal fun calendarDaySelectorTargetOffset(
    chipCenterPx: Float,
    viewportPx: Int,
    maxScrollPx: Int,
    isRtl: Boolean,
): Int {
    if (viewportPx <= 0 || maxScrollPx <= 0) return 0
    val rawOffset = if (isRtl) {
        maxScrollPx + viewportPx / 2f - chipCenterPx
    } else {
        chipCenterPx - viewportPx / 2f
    }
    return rawOffset.roundToInt().coerceIn(0, maxScrollPx)
}

private val labelSeparators = Regex("[^a-zçğıöşü]+")

private val TurkishWeekdays = listOf(
    "pazartesi",
    "salı",
    "çarşamba",
    "perşembe",
    "cuma",
    "cumartesi",
    "pazar",
)

/** Weekday name used by the Calium calendar wire labels (1970-01-01 was a Thursday). */
private fun turkishWeekdayName(isoDate: String): String? {
    val epochDay = isoEpochDay(isoDate)
    val mondayBasedIndex = (epochDay + 3).mod(7L).toInt()
    return TurkishWeekdays.getOrNull(mondayBasedIndex)
}
