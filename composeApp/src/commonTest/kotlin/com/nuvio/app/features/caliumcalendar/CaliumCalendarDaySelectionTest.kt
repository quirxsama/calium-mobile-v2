package com.nuvio.app.features.caliumcalendar

import com.nuvio.app.features.caliumcontent.CaliumCalendarDay
import com.nuvio.app.features.caliumcontent.CaliumCalendarItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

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
    fun weekdayMustMatchAWholeWordAndTodayTakesPrecedence() {
        val monday = day("mon", "Pazartesi")
        val sunday = day("sun", "13 Aralık (Pazar)")
        assertEquals(1, findInitialCalendarDayIndex(listOf(monday, sunday), "2026-12-13"))
        val days = listOf(day("sat", "Cumartesi"), day("fri", "CUMA"))
        assertEquals(1, findInitialCalendarDayIndex(days, "2026-12-11"))
        assertEquals(2, findInitialCalendarDayIndex(days + day("now", "Bugün", "Cuma"), "2026-12-11"))
        assertEquals(1, findInitialCalendarDayIndex(listOf(monday, day("tue", "SALI")), "2026-12-15"))
    }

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

    @Test
    fun `day steps stay inside the calendar`() {
        assertEquals(1, calendarDayStepTarget(index = 0, delta = 1, dayCount = 3))
        assertEquals(1, calendarDayStepTarget(index = 2, delta = -1, dayCount = 3))
        assertNull(calendarDayStepTarget(index = 0, delta = -1, dayCount = 3))
        assertNull(calendarDayStepTarget(index = 2, delta = 1, dayCount = 3))
        assertNull(calendarDayStepTarget(index = 0, delta = 1, dayCount = 0))
        assertNull(calendarDayStepTarget(index = 0, delta = 3, dayCount = 3))
        assertEquals(2, calendarDayStepTarget(index = 0, delta = 2, dayCount = 3))
    }

    @Test
    fun `episode code joins available numbering`() {
        assertEquals("S2 E5", calendarEpisodeCode(season = 2, episode = 5))
        assertEquals("S2", calendarEpisodeCode(season = 2, episode = null))
        assertEquals("E5", calendarEpisodeCode(season = null, episode = 5))
        assertNull(calendarEpisodeCode(season = null, episode = null))
    }

    @Test
    fun `row names its own date only when it differs from the section`() {
        assertFalse(calendarRowShowsOwnDate(sectionDate = "2026-01-04", itemDate = "2026-01-04"))
        assertTrue(calendarRowShowsOwnDate(sectionDate = "2026-01-04", itemDate = "2026-01-05"))
        assertTrue(calendarRowShowsOwnDate(sectionDate = "2026-01-04", itemDate = "2026-01-07"))
        assertTrue(calendarRowShowsOwnDate(sectionDate = null, itemDate = "2026-01-07"))
        assertFalse(calendarRowShowsOwnDate(sectionDate = "2026-01-04", itemDate = null))
    }

    @Test
    fun `clock provenance gates the local time`() {
        // Date-only strings and numeric day markers carry no clock, even though
        // their epoch normalizes to UTC midnight.
        assertNull(calendarReleaseClockLabel(hasClockTime = false, epochMs = 1_767_744_000_000L))
        assertNull(calendarReleaseClockLabel(hasClockTime = true, epochMs = null))
    }

    @Test
    fun `explicit clock renders a local time`() {
        val label = assertNotNull(
            calendarReleaseClockLabel(
                hasClockTime = true,
                epochMs = 1_767_744_000_000L + 20 * 60 * 60 * 1_000L,
            ),
        )
        assertTrue(':' in label)
    }
}
