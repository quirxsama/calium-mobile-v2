package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Subtitle source policy: Calium tracks only by default, the existing OpenSubtitles integration
 * only after an explicit opt-in, and no credential is ever part of the request.
 */
class CaliumSubtitleSourcePolicyTest {

    @Test
    fun caliumPlaybackIsCaliumOnlyUntilOptIn() {
        assertFalse(caliumAddonSubtitleSearchEnabled(isCaliumPlayback = true, experimentalEnabled = false))
        assertTrue(caliumAddonSubtitleSearchEnabled(isCaliumPlayback = true, experimentalEnabled = true))
    }

    @Test
    fun nonCaliumPlaybackKeepsTheExistingAddonSearch() {
        assertTrue(caliumAddonSubtitleSearchEnabled(isCaliumPlayback = false, experimentalEnabled = false))
    }

    @Test
    fun openSubtitlesNeedsCaliumOptInAndAVideoId() {
        assertFalse(shouldSearchCaliumOpenSubtitles(true, false, "calium:1:1:1"))
        assertFalse(shouldSearchCaliumOpenSubtitles(false, true, "calium:1:1:1"))
        assertFalse(shouldSearchCaliumOpenSubtitles(true, true, null))
        assertFalse(shouldSearchCaliumOpenSubtitles(true, true, "   "))
        assertTrue(shouldSearchCaliumOpenSubtitles(true, true, "calium:1:1:1"))
    }

    @Test
    fun requestUsesTheExistingPublicAddonEndpointWithoutSecrets() {
        val request = caliumOpenSubtitlesRequest(
            type = "series",
            videoId = "calium:123:1:2",
            extras = null,
        )

        assertNotNull(request)
        assertEquals(
            "https://opensubtitles-v3.strem.io/subtitles/series/calium%3A123%3A1%3A2.json",
            request.url,
        )
        assertEquals(CALIUM_OPEN_SUBTITLES_ADDON_ID, request.addonId)
        assertEquals(CALIUM_OPEN_SUBTITLES_ADDON_NAME, request.addonName)
        assertFalse(request.url.contains("api_key", ignoreCase = true))
        assertFalse(request.url.contains("apikey", ignoreCase = true))
        assertFalse(request.url.contains("token", ignoreCase = true))
        assertFalse(request.url.contains("calium_session", ignoreCase = true))
        assertFalse(request.url.contains("authorization", ignoreCase = true))
        assertFalse(request.url.contains("cookie", ignoreCase = true))
        assertEquals(
            "opensubtitles-v3.strem.io",
            request.url.substringAfter("://").substringBefore('/'),
        )
    }

    @Test
    fun requestCarriesTheHashExtrasThePlayerAlreadyComputes() {
        val request = caliumOpenSubtitlesRequest(
            type = "movie",
            videoId = "calium:77",
            extras = SubtitleRequestExtras(
                videoHash = "a1b2c3",
                videoSize = 734003200L,
                filename = "movie.mkv",
            ),
        )

        assertNotNull(request)
        assertEquals(
            "https://opensubtitles-v3.strem.io/subtitles/movie/calium%3A77/" +
                "videoHash=a1b2c3&videoSize=734003200&filename=movie.mkv.json",
            request.url,
        )
    }

    @Test
    fun blankVideoIdNeverBuildsASearchRequest() {
        assertNull(caliumOpenSubtitlesRequest("series", "  ", null))
    }
}
