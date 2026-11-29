package com.nuvio.app.core.time

import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSLocale
import platform.Foundation.NSTimeZone
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.timeIntervalSince1970
import platform.Foundation.timeZoneForSecondsFromGMT

internal actual object EpisodeReleaseDatePlatform {
    actual fun nowEpochMs(): Long = (NSDate().timeIntervalSince1970 * 1_000.0).toLong()

    actual fun localIsoDateAtEpochMs(epochMs: Long): String? {
        val formatter = NSDateFormatter().apply {
            dateFormat = "yyyy-MM-dd"
        }
        return formatter.stringFromDate(
            NSDate.dateWithTimeIntervalSince1970(epochMs.toDouble() / 1_000.0),
        )
    }

    actual fun localDateTimeToEpochMs(normalizedIsoDateTime: String): Long? {
        val formatter = NSDateFormatter().apply {
            dateFormat = "yyyy-MM-dd'T'HH:mm:ss.SSS"
        }
        return formatter.dateFromString(normalizedIsoDateTime)
            ?.timeIntervalSince1970
            ?.times(1_000.0)
            ?.toLong()
    }

    actual fun utcIsoDateAtEpochMs(epochMs: Long): String? = runCatching {
        val formatter = NSDateFormatter().apply {
            // POSIX locale keeps the date Gregorian with ASCII digits; the UTC
            // timezone makes the result independent of the viewer.
            locale = NSLocale(localeIdentifier = "en_US_POSIX")
            timeZone = NSTimeZone.timeZoneForSecondsFromGMT(0)
            dateFormat = "yyyy-MM-dd"
        }
        formatter.stringFromDate(
            NSDate.dateWithTimeIntervalSince1970(epochMs.toDouble() / 1_000.0),
        )
    }.getOrNull()
}
