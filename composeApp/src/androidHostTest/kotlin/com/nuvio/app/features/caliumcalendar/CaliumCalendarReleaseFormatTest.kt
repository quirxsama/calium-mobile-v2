package com.nuvio.app.features.caliumcalendar

import android.app.Application
import com.nuvio.app.core.time.EpisodeReleaseDatePlatform
import java.util.Locale
import java.util.TimeZone
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The calendar formats its own date parts from the ISO release date, so the
 * month/weekday and the clock must follow the app locale and device zone rather
 * than the Turkish wire labels.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class CaliumCalendarReleaseFormatTest {

    private lateinit var originalLocale: Locale
    private lateinit var originalTimeZone: TimeZone

    @BeforeTest
    fun captureDefaults() {
        originalLocale = Locale.getDefault()
        originalTimeZone = TimeZone.getDefault()
    }

    @AfterTest
    fun restoreDefaults() {
        Locale.setDefault(originalLocale)
        TimeZone.setDefault(originalTimeZone)
    }

    @Test
    fun weekdayFollowsAppLocale() {
        Locale.setDefault(Locale.forLanguageTag("tr-TR"))
        assertEquals("Perşembe", caliumCalendarLocalWeekdayLabel("2026-01-01"))

        Locale.setDefault(Locale.forLanguageTag("en-US"))
        assertEquals("Thursday", caliumCalendarLocalWeekdayLabel("2026-01-01"))
    }

    @Test
    fun clockUsesDeviceTimeZone() {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        assertEquals("00:00", caliumCalendarLocalClockTime(1_767_225_600_000L))

        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Istanbul"))
        assertEquals("03:00", caliumCalendarLocalClockTime(1_767_225_600_000L))
    }

    @Test
    fun numericDayMarkerDateIsViewerIndependent() {
        val jan5UtcMidnight = 1_767_571_200_000L

        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Istanbul"))
        assertEquals("2026-01-05", EpisodeReleaseDatePlatform.utcIsoDateAtEpochMs(jan5UtcMidnight))
        assertEquals("2026-01-05", EpisodeReleaseDatePlatform.localIsoDateAtEpochMs(jan5UtcMidnight))

        TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"))
        assertEquals("2026-01-05", EpisodeReleaseDatePlatform.utcIsoDateAtEpochMs(jan5UtcMidnight))
        // Local conversion would report 4 January west of UTC; the UTC method
        // is what keeps the numeric day marker stable.
        assertEquals("2026-01-04", EpisodeReleaseDatePlatform.localIsoDateAtEpochMs(jan5UtcMidnight))
    }
}
