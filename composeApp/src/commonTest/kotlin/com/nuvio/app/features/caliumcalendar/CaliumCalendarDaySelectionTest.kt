package com.nuvio.app.features.caliumcalendar

import com.nuvio.app.features.caliumcontent.CaliumCalendarDay
import com.nuvio.app.features.caliumcontent.CaliumCalendarItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * The day selector opens on today's row exactly like the Calium mobile
 * calendar: item release date first, backend "today"/weekday label second,
 * first row last.
 */
class CaliumCalendarDaySelectionTest {

    private fun item(id: String, releaseDate: String?) = CaliumCalendarItem(
        id = id,
        animeId = "anime-$id",
        title = "Item $id",
        releaseDate = releaseDate,
    )

    private fun day(
        id: String,
        title: String,
        dayName: String? = null,
        releaseDates: List<String?> = emptyList(),
    ) = CaliumCalendarDay(
        id = id,
        title = title,
        dayName = dayName,
        items = releaseDates.mapIndexed { index, date ->
            item(id = "$id-$index", releaseDate = date)
        },
    )

    @Test
    fun `row with an item released today wins over a matching label`() {
        val days = listOf(
            day("saturday", "5 Aralık", "Cumartesi", listOf("2026-12-05")),
            day("today", "28 Kasım", "Cumartesi", listOf("2026-11-28")),
        )

        assertEquals(1, findInitialCalendarDayIndex(days, todayIsoDate = "2026-11-28"))
    }

    @Test
    fun `falls back to the backend weekday label`() {
        val days = listOf(
            day("monday", "Pazartesi", "Pazartesi"),
            day("saturday", "Cumartesi", "Cumartesi"),
        )

        assertEquals(1, findInitialCalendarDayIndex(days, todayIsoDate = "2026-11-28"))
    }

    @Test
    fun `falls back to the backend bugun label`() {
        val days = listOf(
            day("later", "Yaklaşan 4K"),
            day("today", "Bugün"),
        )

        assertEquals(1, findInitialCalendarDayIndex(days, todayIsoDate = "2026-11-28"))
    }

    @Test
    fun `opens on the first row when nothing names today`() {
        val days = listOf(
            day("one", "2 Ocak", "Cuma", listOf("2026-01-02")),
            day("two", "3 Ocak", "Pazartesi", listOf("2026-01-03")),
        )

        assertEquals(0, findInitialCalendarDayIndex(days, todayIsoDate = "2026-11-28"))
    }

    @Test
    fun `empty calendar opens on zero`() {
        assertEquals(0, findInitialCalendarDayIndex(emptyList(), todayIsoDate = "2026-11-28"))
    }

    @Test
    fun `relative marker follows the first dated item`() {
        val today = "2026-11-28"

        assertEquals(
            CaliumCalendarRelativeDay.YESTERDAY,
            calendarRelativeDay(day("d0", "27 Kasım", releaseDates = listOf("2026-11-27")), today),
        )
        assertEquals(
            CaliumCalendarRelativeDay.TODAY,
            calendarRelativeDay(day("d1", "28 Kasım", releaseDates = listOf("2026-11-28")), today),
        )
        assertEquals(
            CaliumCalendarRelativeDay.TOMORROW,
            calendarRelativeDay(day("d2", "29 Kasım", releaseDates = listOf("2026-11-29")), today),
        )
        assertNull(
            calendarRelativeDay(day("d3", "5 Aralık", releaseDates = listOf("2026-12-05")), today),
        )
    }

    @Test
    fun `day date skips undated and unparseable rows`() {
        val day = day(
            id = "mixed",
            title = "28 Kasım",
            releaseDates = listOf(null, "not-a-date", "2026-11-28"),
        )

        assertEquals("2026-11-28", calendarDayLocalDate(day))
    }

    @Test
    fun `selector centers the chip inside the scroll range`() {
        assertEquals(
            200,
            calendarDaySelectorTargetOffset(
                chipCenterPx = 300f,
                viewportPx = 200,
                maxScrollPx = 1000,
                isRtl = false,
            ),
        )
        assertEquals(
            0,
            calendarDaySelectorTargetOffset(
                chipCenterPx = 40f,
                viewportPx = 200,
                maxScrollPx = 1000,
                isRtl = false,
            ),
        )
        assertEquals(
            1000,
            calendarDaySelectorTargetOffset(
                chipCenterPx = 1100f,
                viewportPx = 200,
                maxScrollPx = 1000,
                isRtl = false,
            ),
        )
    }

    @Test
    fun `selector measures from the opposite edge in RTL`() {
        assertEquals(
            800,
            calendarDaySelectorTargetOffset(
                chipCenterPx = 300f,
                viewportPx = 200,
                maxScrollPx = 1000,
                isRtl = true,
            ),
        )
        assertEquals(
            0,
            calendarDaySelectorTargetOffset(
                chipCenterPx = 1150f,
                viewportPx = 200,
                maxScrollPx = 1000,
                isRtl = true,
            ),
        )
        assertEquals(
            1000,
            calendarDaySelectorTargetOffset(
                chipCenterPx = 50f,
                viewportPx = 200,
                maxScrollPx = 1000,
                isRtl = true,
            ),
        )
    }

    @Test
    fun `selector stays at zero when the strip does not scroll`() {
        assertEquals(
            0,
            calendarDaySelectorTargetOffset(
                chipCenterPx = 300f,
                viewportPx = 200,
                maxScrollPx = 0,
                isRtl = false,
            ),
        )
    }
}
