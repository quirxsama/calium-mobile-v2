package com.nuvio.app.features.details

import com.nuvio.app.features.caliumcontent.CaliumContentIds
import com.nuvio.app.features.caliumcontent.CaliumEpisodeSources
import com.nuvio.app.features.caliumcontent.CaliumSubtitle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CaliumSubtitlePreviewTest {
    @Test
    fun requestsFollowSelectedEpisodeAndNeverContainCaliumIds() {
        val target = assertNotNull(CaliumContentIds.resolvePlayback("calium:791674752:2:3", null, null, null))
        assertEquals(
            "https://opensubtitles-v3.strem.io/subtitles/series/tt2560140%3A2%3A3.json",
            detailSubtitleRequest(true, "series", "tt2560140", target)?.url,
        )
        assertEquals(
            "https://opensubtitles-v3.strem.io/subtitles/movie/tt0245429.json",
            detailSubtitleRequest(true, "movie", "tt0245429", target)?.url,
        )
        assertNull(detailSubtitleRequest(false, "series", "tt2560140", target))
        assertNull(detailSubtitleRequest(true, "series", null, target))
        assertNull(detailSubtitleRequest(true, "series", target.contentId, target))
    }

    @Test
    fun differentReleasesCountOncePerUrlAndPreferredLanguageComesFirst() {
        val languages = subtitleLanguageCounts(
            listOf("a" to "eng", "a" to "en", "b" to "pob", "c" to "tur", "d" to "en", "" to "fr"),
            preferred = "tr",
        )
        assertEquals(listOf(
            SubtitleLanguageCount("tr", 1), SubtitleLanguageCount("en", 2), SubtitleLanguageCount("pt-br", 1),
        ), languages)
    }

    @Test
    fun builtInTracksDoNotDependOnAudioGroupsOrCommunityResults() {
        val data = CaliumEpisodeSources(subtitles = listOf(
            CaliumSubtitle("tr", "Türkçe", "signed-1"),
            CaliumSubtitle("en", "İngilizce", "signed-2"),
            CaliumSubtitle(null, "English", "signed-3"),
        ))
        val summary = data.builtInPreview(null, "en", null)
        assertEquals("en", summary.languages.first().code)
        assertEquals(2, summary.languages.first().count)
        assertFalse(summary.missingBuiltIn)
        assertTrue(data.builtInPreview(null, "es", null).missingBuiltIn)
        assertFalse(summary.toString().contains("signed-"))
    }

    @Test
    fun failedLookupIsDistinctFromNoResultsAndCancellationPropagates() = runTest {
        val empty = SubtitlePreview.Ready(emptyList())
        assertEquals(empty, loadSubtitlePreview { empty })
        assertEquals(SubtitlePreview.Failed, loadSubtitlePreview { error("offline") })
        assertEquals(SubtitlePreview.Failed, loadSubtitlePreview { delay(9_000L); empty })
        assertFailsWith<CancellationException> { loadSubtitlePreview { throw CancellationException("new episode") } }
    }
}
