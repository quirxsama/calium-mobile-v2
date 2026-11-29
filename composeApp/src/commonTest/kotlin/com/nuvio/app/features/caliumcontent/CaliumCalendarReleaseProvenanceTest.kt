package com.nuvio.app.features.caliumcontent

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * QA grouped the following shapes into one backend section: a 4 January
 * date-only row, a numeric day marker `1767571200` (5 January UTC midnight), an
 * explicit 6 January midnight, an explicit `2026-01-06T23:30:00Z`, and
 * truncated timestamps.
 *
 * Release dates must stay stable (date-only as supplied, numeric day markers in
 * UTC), only fully specified timestamps may carry a clock, and malformed values
 * must never produce a fabricated midnight clock.
 */
class CaliumCalendarReleaseProvenanceTest {

    @Test
    fun `calendar release clock provenance distinguishes day markers from timestamps`() = runTest {
        val transport = CaliumContentTransport { path, _ ->
            check(path == "/api/anizium/calendar") { "Unexpected Calium path $path" }
            CaliumTransportResponse(
                status = 200,
                body = """
                    {
                      "success": true,
                      "data": [
                        {
                          "id": "day-2026-01-04",
                          "title": "4 Ocak",
                          "day_name": "Pazar",
                          "contents": [
                            {
                              "_id": "date-only",
                              "content_id": "1",
                              "release_date": "2026-01-04",
                              "content": { "name": "Date Only" }
                            },
                            {
                              "_id": "numeric-day",
                              "content_id": "2",
                              "release_date": 1767571200,
                              "content": { "name": "Numeric Day" }
                            },
                            {
                              "_id": "explicit-midnight",
                              "content_id": "3",
                              "release_date": "2026-01-06T00:00:00Z",
                              "content": { "name": "Explicit Midnight" }
                            },
                            {
                              "_id": "explicit-clock",
                              "content_id": "4",
                              "release_date": "2026-01-06T23:30:00Z",
                              "content": { "name": "Explicit Clock" }
                            },
                            {
                              "_id": "space-truncated",
                              "content_id": "5",
                              "release_date": "2026-01-06 20:30",
                              "content": { "name": "Space Truncated" }
                            },
                            {
                              "_id": "no-seconds",
                              "content_id": "6",
                              "release_date": "2026-01-06T20:30",
                              "content": { "name": "No Seconds" }
                            },
                            {
                              "_id": "overflow-seconds",
                              "content_id": "7",
                              "release_date": -9223372036854775808,
                              "content": { "name": "Overflow Seconds" }
                            }
                          ]
                        }
                      ]
                    }
                """.trimIndent(),
            )
        }
        val calendar = CaliumContentSourceImpl(api = CaliumWireApi(transport)).calendar()

        val items = calendar.days.single().items
        assertEquals(7, items.size)

        val jan4UtcMidnight = 1_767_484_800_000L
        val jan5UtcMidnight = 1_767_571_200_000L
        val jan6UtcMidnight = 1_767_657_600_000L

        // Date-only strings keep their date; the QA numeric day marker is
        // 5 January in UTC, so it must stay 5 January in every viewer zone.
        assertEquals("2026-01-04", items[0].releaseDate)
        assertEquals(jan4UtcMidnight, items[0].releaseEpochMs)
        assertEquals("2026-01-05", items[1].releaseDate)
        assertEquals(jan5UtcMidnight, items[1].releaseEpochMs)
        assertFalse(items[0].releaseHasClockTime)
        assertFalse(items[1].releaseHasClockTime)

        // Only fully specified timestamps carry a clock; explicit midnight is
        // still an explicit instant.
        assertEquals(jan6UtcMidnight, items[2].releaseEpochMs)
        assertTrue(items[2].releaseHasClockTime)
        assertEquals(
            jan6UtcMidnight + 23 * 60 * 60 * 1_000L + 30 * 60 * 1_000L,
            items[3].releaseEpochMs,
        )
        assertTrue(items[3].releaseHasClockTime)

        // Truncated values keep the date fallback but never become a clock,
        // even though the fallback epoch is UTC midnight.
        assertEquals("2026-01-06", items[4].releaseDate)
        assertEquals(jan6UtcMidnight, items[4].releaseEpochMs)
        assertFalse(items[4].releaseHasClockTime)
        assertEquals("2026-01-06", items[5].releaseDate)
        assertEquals(jan6UtcMidnight, items[5].releaseEpochMs)
        assertFalse(items[5].releaseHasClockTime)

        // A value that would overflow seconds->millis is not a usable date.
        assertNull(items[6].releaseDate)
        assertNull(items[6].releaseEpochMs)
        assertFalse(items[6].releaseHasClockTime)
    }
}

