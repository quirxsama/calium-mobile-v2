package com.nuvio.app.features.caliumsocial

import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Pure state rules of the social hub: day buckets, responsive width breakpoints and the
 * active/ended room gate the Together section uses before offering a return action.
 */
class CaliumSocialHubStateTest {
    @Test
    fun dayNumberRejectsMalformedDates() {
        assertNotNull(isoDayNumber("2026-11-29"))
        assertNull(isoDayNumber("2026-13-29"))
        assertNull(isoDayNumber("2026-11-32"))
        assertNull(isoDayNumber("2026-11"))
        assertNull(isoDayNumber(null))
    }

    @Test
    fun notificationDayUsesTodayYesterdayEarlierAndDoesNotInventTheFuture() {
        val today = "2026-11-29"

        assertEquals(CaliumNotificationDay.Today, caliumNotificationDay("2026-11-29", today))
        assertEquals(CaliumNotificationDay.Yesterday, caliumNotificationDay("2026-11-28", today))
        assertEquals(CaliumNotificationDay.Earlier, caliumNotificationDay("2026-11-27", today))
        assertEquals(CaliumNotificationDay.Earlier, caliumNotificationDay(null, today))
        assertEquals(CaliumNotificationDay.Today, caliumNotificationDay("2026-11-30", today))
    }

    @Test
    fun notificationGroupsKeepOrderAndDropEmptyBuckets() {
        val notifications = listOf(
            notification(id = "today", createdAt = "2026-11-29T10:00:00Z"),
            notification(id = "earlier", createdAt = "2026-11-20T10:00:00Z"),
            notification(id = "yesterday", createdAt = "2026-11-28T10:00:00Z"),
            notification(id = "unknown", createdAt = null),
        )

        val groups = groupCaliumNotificationsByDay(notifications, "2026-11-29") { createdAt ->
            createdAt?.substringBefore('T')
        }

        assertEquals(
            listOf(
                CaliumNotificationDay.Today,
                CaliumNotificationDay.Yesterday,
                CaliumNotificationDay.Earlier,
            ),
            groups.map { it.day },
        )
        assertEquals(listOf("today"), groups[0].notifications.map { it.id })
        assertEquals(listOf("yesterday"), groups[1].notifications.map { it.id })
        assertEquals(listOf("earlier", "unknown"), groups[2].notifications.map { it.id })
        assertTrue(groupCaliumNotificationsByDay(emptyList(), "2026-11-29").isEmpty())
    }

    @Test
    fun contentWidthAndColumnsFollowTheApprovedBreakpoints() {
        assertEquals(400.dp, caliumSocialHubContentWidth(400.dp))
        assertEquals(600.dp, caliumSocialHubContentWidth(600.dp))
        assertEquals(640.dp, caliumSocialHubContentWidth(700.dp))
        assertEquals(640.dp, caliumSocialHubContentWidth(839.dp))
        assertEquals(840.dp, caliumSocialHubContentWidth(840.dp))
        assertEquals(880.dp, caliumSocialHubContentWidth(900.dp))

        assertEquals(1, caliumSocialHubRoomColumns(839.dp))
        assertEquals(2, caliumSocialHubRoomColumns(840.dp))
    }

    @Test
    fun onlyALiveRoomIsReturnable() {
        assertFalse(null.isActiveCaliumRoom())
        assertTrue(CaliumRoomDetail().isActiveCaliumRoom())
        assertFalse(CaliumRoomDetail().isEndedCaliumRoom())

        val ended = CaliumRoomDetail(endedAt = "2026-11-29T10:00:00Z")
        assertFalse(ended.isActiveCaliumRoom())
        assertTrue(ended.isEndedCaliumRoom())

        val hostLeft = CaliumRoomDetail(hostLeftAt = "2026-11-29T10:00:00Z")
        assertFalse(hostLeft.isActiveCaliumRoom())
        assertTrue(hostLeft.isEndedCaliumRoom())
    }

    private fun notification(id: String, createdAt: String?): CaliumNotification =
        CaliumNotification(
            id = id,
            type = "follow",
            createdAt = createdAt,
        )
}
