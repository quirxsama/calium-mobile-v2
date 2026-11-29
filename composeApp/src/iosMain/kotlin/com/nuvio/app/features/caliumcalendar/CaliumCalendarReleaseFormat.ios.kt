package com.nuvio.app.features.caliumcalendar

import com.nuvio.app.core.time.parseEpisodeReleaseEpochMs
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSTimeZone
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.timeZoneForSecondsFromGMT

internal actual fun caliumCalendarLocalClockTime(epochMs: Long): String? = runCatching {
    val formatter = NSDateFormatter().apply {
        dateFormat = "HH:mm"
    }
    formatter.stringFromDate(
        NSDate.dateWithTimeIntervalSince1970(epochMs.toDouble() / 1_000.0),
    )
}.getOrNull()

internal actual fun caliumCalendarLocalWeekdayLabel(isoDate: String): String? {
    // A plain ISO date is zone-free here: pin the formatter to UTC so a device
    // west of UTC cannot shift the weekday to the previous day.
    val epochMs = parseEpisodeReleaseEpochMs(isoDate) ?: return null
    return runCatching {
        val formatter = NSDateFormatter().apply {
            timeZone = NSTimeZone.timeZoneForSecondsFromGMT(0)
            setLocalizedDateFormatFromTemplate("EEEE")
        }
        formatter.stringFromDate(
            NSDate.dateWithTimeIntervalSince1970(epochMs.toDouble() / 1_000.0),
        )
    }.getOrNull()
}
