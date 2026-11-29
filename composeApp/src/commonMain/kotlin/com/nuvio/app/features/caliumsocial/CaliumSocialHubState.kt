package com.nuvio.app.features.caliumsocial

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.time.EpisodeReleaseDatePlatform
import com.nuvio.app.core.time.parseEpisodeReleaseExactEpochMs

/** Content segments of the social hub. Together is a section above them, not a segment. */
internal enum class CaliumSocialHubSegment {
    Friends,
    Activity,
}

/** Day buckets for the activity feed, oldest bucket last. */
internal enum class CaliumNotificationDay {
    Today,
    Yesterday,
    Earlier,
}

internal data class CaliumNotificationDayGroup(
    val day: CaliumNotificationDay,
    val notifications: List<CaliumNotification>,
)

/**
 * Breakpoints approved for the social hub: below 560 dp the content is the screen width,
 * 560–839 dp keeps a centred reading column and 840 dp and wider switches the public-room
 * rail to a two-column grid. The column is always clamped to the screen, so a 560 dp window
 * simply keeps the full width until it is wider than the column cap.
 */
internal val CaliumSocialHubTabletBreakpoint: Dp = 560.dp
internal val CaliumSocialHubWideBreakpoint: Dp = 840.dp
internal val CaliumSocialHubColumnWidth: Dp = 640.dp
internal val CaliumSocialHubWideColumnWidth: Dp = 880.dp

internal fun caliumSocialHubContentWidth(maxWidth: Dp): Dp = when {
    maxWidth >= CaliumSocialHubWideBreakpoint -> minOf(maxWidth, CaliumSocialHubWideColumnWidth)
    maxWidth >= CaliumSocialHubTabletBreakpoint -> minOf(maxWidth, CaliumSocialHubColumnWidth)
    else -> maxWidth
}

internal fun caliumSocialHubRoomColumns(maxWidth: Dp): Int =
    if (maxWidth >= CaliumSocialHubWideBreakpoint) 2 else 1

/** A room the caller can still return to: present, not ended and not abandoned by its host. */
internal fun CaliumRoomDetail?.isActiveCaliumRoom(): Boolean {
    val room = this ?: return false
    return room.endedAt.isNullOrBlank() && room.hostLeftAt.isNullOrBlank()
}

/** A room that was shown before its session closed. It keeps its info but loses the return CTA. */
internal fun CaliumRoomDetail?.isEndedCaliumRoom(): Boolean {
    val room = this ?: return false
    return !room.endedAt.isNullOrBlank() || !room.hostLeftAt.isNullOrBlank()
}

/**
 * Calendar ordinal of a `yyyy-MM-dd` date (days since 1970-01-01), so day buckets do not need a
 * timezone database. Returns null for a malformed or out-of-range value.
 */
internal fun isoDayNumber(isoDate: String?): Int? {
    val value = isoDate?.trim() ?: return null
    if (value.length < 10) return null
    val year = value.substring(0, 4).toIntOrNull() ?: return null
    val month = value.substring(5, 7).toIntOrNull() ?: return null
    val day = value.substring(8, 10).toIntOrNull() ?: return null
    if (month !in 1..12 || day !in 1..31) return null
    val adjustedYear = if (month <= 2) year - 1 else year
    val era = (if (adjustedYear >= 0) adjustedYear else adjustedYear - 399) / 400
    val yearOfEra = adjustedYear - era * 400
    val dayOfYear = (153 * (if (month > 2) month - 3 else month + 9) + 2) / 5 + day - 1
    val dayOfEra = yearOfEra * 365 + yearOfEra / 4 - yearOfEra / 100 + dayOfYear
    return era * 146_097 + dayOfEra - 719_468
}

/**
 * Bucket of a notification timestamp relative to [todayIsoDate]. A timestamp that cannot be
 * parsed, or one that is ahead of the device clock, stays in [CaliumNotificationDay.Today]
 * instead of inventing an older group.
 */
internal fun caliumNotificationDay(
    createdAtIsoDate: String?,
    todayIsoDate: String,
): CaliumNotificationDay {
    val today = isoDayNumber(todayIsoDate) ?: return CaliumNotificationDay.Earlier
    val created = isoDayNumber(createdAtIsoDate) ?: return CaliumNotificationDay.Earlier
    return when (today - created) {
        0 -> CaliumNotificationDay.Today
        1 -> CaliumNotificationDay.Yesterday
        else -> if (created > today) CaliumNotificationDay.Today else CaliumNotificationDay.Earlier
    }
}

/** Viewer-local calendar date of a notification `createdAt` timestamp. */
internal fun caliumNotificationLocalIsoDate(createdAt: String?): String? {
    val epochMs = parseEpisodeReleaseExactEpochMs(createdAt) ?: return null
    return EpisodeReleaseDatePlatform.localIsoDateAtEpochMs(epochMs)
}

/**
 * Groups notifications into Today / Yesterday / Earlier, keeping the server order inside each
 * bucket and dropping empty buckets. [localIsoDateOf] is injectable so the bucketing can be
 * tested without a device clock.
 */
internal fun groupCaliumNotificationsByDay(
    notifications: List<CaliumNotification>,
    todayIsoDate: String,
    localIsoDateOf: (String?) -> String? = ::caliumNotificationLocalIsoDate,
): List<CaliumNotificationDayGroup> {
    if (notifications.isEmpty()) return emptyList()
    val buckets = LinkedHashMap<CaliumNotificationDay, MutableList<CaliumNotification>>()
    notifications.forEach { notification ->
        val day = caliumNotificationDay(localIsoDateOf(notification.createdAt), todayIsoDate)
        buckets.getOrPut(day) { mutableListOf() }.add(notification)
    }
    return CaliumNotificationDay.entries.mapNotNull { day ->
        buckets[day]?.takeIf { it.isNotEmpty() }?.let { CaliumNotificationDayGroup(day, it) }
    }
}
