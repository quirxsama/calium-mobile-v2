package com.nuvio.app.features.details

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Exact external-id rules for Calium. The provider supplies `tmdb_id`; the supported TMDB
 * external-id lookup returns the IMDb id. Nothing here matches titles by name.
 */
class CaliumExternalIdsTest {

    @Test
    fun caliumTypeMapsOnlyToTheSupportedTmdbMediaTypes() {
        assertEquals("movie", caliumTmdbMediaType("movie"))
        assertEquals("movie", caliumTmdbMediaType("Film"))
        assertEquals("series", caliumTmdbMediaType("series"))
        assertEquals("series", caliumTmdbMediaType("anime"))
        assertNull(caliumTmdbMediaType(null))
        assertNull(caliumTmdbMediaType("  "))
        assertNull(caliumTmdbMediaType("unknown"))
    }

    @Test
    fun onlyRealImdbShapesAreAccepted() {
        assertEquals("tt1234567", validImdbId(" tt1234567 "))
        assertEquals("tt1234567890", validImdbId("tt1234567890"))
        assertNull(validImdbId("tt123"))
        assertNull(validImdbId("1234567"))
        assertNull(validImdbId("nm1234567"))
        assertNull(validImdbId("tt1234567:extra"))
        assertNull(validImdbId(null))
    }
}
