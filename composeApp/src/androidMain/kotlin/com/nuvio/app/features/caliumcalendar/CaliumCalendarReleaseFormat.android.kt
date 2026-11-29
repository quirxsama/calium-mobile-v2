package com.nuvio.app.features.caliumcalendar

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

private val CalendarClockFormatter = DateTimeFormatter.ofPattern("HH:mm")

internal actual fun caliumCalendarLocalClockTime(epochMs: Long): String? = runCatching {
    Instant.ofEpochMilli(epochMs)
        .atZone(ZoneId.systemDefault())
        .toLocalTime()
        .format(CalendarClockFormatter)
}.getOrNull()

internal actual fun caliumCalendarLocalWeekdayLabel(isoDate: String): String? = runCatching {
    LocalDate.parse(isoDate)
        .dayOfWeek
        .getDisplayName(TextStyle.FULL, Locale.getDefault())
}.getOrNull()
