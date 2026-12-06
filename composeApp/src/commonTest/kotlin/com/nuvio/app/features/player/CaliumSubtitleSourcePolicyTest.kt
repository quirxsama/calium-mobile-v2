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
    fun requestsUseTheImdbEpisodeAndKeepUnhashedFallback() {
        val id = caliumOpenSubtitlesVideoId("series", "tt0388629", 1, 2)
        assertEquals("tt0388629:1:2", id)
        val requests = caliumOpenSubtitlesRequests(
            "series", assertNotNull(id),
            SubtitleRequestExtras(filename = "private-filename.mkv", videoSize = 123, videoHash = "0123456789abcdef"),
        )
        assertEquals(2, requests.size)
        assertEquals(
            "https://opensubtitles-v3.strem.io/subtitles/series/tt0388629%3A1%3A2.json",
            requests.last().url,
        )
        assertTrue("videoHash=0123456789abcdef" in requests.first().url)
        assertTrue(requests.none { "private-filename" in it.url })
        assertEquals("tt0245429", caliumOpenSubtitlesVideoId("movie", "tt0245429", null, null))
        assertNull(caliumOpenSubtitlesVideoId("series", "tt0388629", 1, null))
        assertNull(caliumOpenSubtitlesVideoId("movie", "calium:42", null, null))
    }

    @Test
    fun missingImdbDoesNotSendAnUnmatchableOrSensitiveRequest() {
        assertTrue(caliumOpenSubtitlesRequests("series", " ").isEmpty())
        assertTrue(caliumOpenSubtitlesRequests("series", "calium:1:1:1",
            SubtitleRequestExtras(filename = "secret.mkv", videoHash = "malformed")).isEmpty())
        assertEquals(1, caliumOpenSubtitlesRequests("movie", "calium:1",
            SubtitleRequestExtras(videoHash = "0123456789abcdef")).size)
    }

    @Test
    fun downloadUrlsStayOnTheSubtitleProvider() {
        assertTrue(isOpenSubtitlesDownloadUrl("https://subs5.strem.io/path/123.srt"))
        assertFalse(isOpenSubtitlesDownloadUrl("http://subs5.strem.io/path/123.srt"))
        assertFalse(isOpenSubtitlesDownloadUrl("file:///tmp/subtitle.srt"))
        assertFalse(isOpenSubtitlesDownloadUrl("https://subs5.strem.io.example.test/123.srt"))
        assertFalse(isOpenSubtitlesDownloadUrl("https://user@subs5.strem.io/123.srt"))
    }
}
