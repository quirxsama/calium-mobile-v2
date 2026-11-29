package com.nuvio.app.features.player

import com.nuvio.app.features.streams.StreamBehaviorHints
import com.nuvio.app.features.streams.StreamItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Which provider stream may replace a failed Calium source.
 *
 * Calium ships one URL per language and quality, so the recovery rule is the whole policy: a
 * re-signed link for the rendition that failed changes nothing the user can see, and every other
 * pick is a visible rendition change that needs the caller's permission and may never fall through
 * the provider's own language order.
 */
class CaliumRecoverySelectionTest {

    @Test
    fun aReSignedRenditionKeepsTheLanguageAndQualityThatFailed() {
        val renewed = stream("tr", "1080p", "https://cdn.example/tr-1080-new")

        val candidate = select(
            streams = listOf(
                renewed,
                stream("tr", "720p", "https://cdn.example/tr-720"),
                stream("en", "1080p", "https://cdn.example/en-1080"),
            ),
            failedGroupKey = "calium:tr",
            failedQualityLabel = "1080p",
            allowAnotherRendition = false,
        )

        assertNotNull(candidate)
        assertEquals(renewed.url, candidate.stream.url)
        assertTrue(candidate.sameRendition)
    }

    @Test
    fun anotherQualityOfTheSameLanguageComesBeforeAnotherLanguage() {
        val candidate = select(
            streams = listOf(
                stream("en", "1080p", "https://cdn.example/en-1080"),
                stream("tr", "720p", "https://cdn.example/tr-720"),
                stream("tr", "480p", "https://cdn.example/tr-480"),
            ),
            failedGroupKey = "calium:tr",
            failedQualityLabel = "1080p",
            allowAnotherRendition = true,
        )

        assertNotNull(candidate)
        assertEquals("https://cdn.example/tr-720", candidate.stream.url)
        assertFalse(candidate.sameRendition)
    }

    @Test
    fun aRenditionChangeNeedsTheCallersPermission() {
        // Mid-playback, or after an explicit pick, only the same rendition may be renewed.
        assertNull(
            select(
                streams = listOf(stream("tr", "720p", "https://cdn.example/tr-720")),
                failedGroupKey = "calium:tr",
                failedQualityLabel = "1080p",
                allowAnotherRendition = false,
            ),
        )
    }

    @Test
    fun thePreferredLanguageIsOnlyUsedWhenTheFailedOneIsGone() {
        val candidate = select(
            streams = listOf(
                stream("en", "1080p", "https://cdn.example/en-1080"),
                stream("en", "720p", "https://cdn.example/en-720"),
                stream("ja", "1080p", "https://cdn.example/ja-1080"),
            ),
            failedGroupKey = "calium:tr",
            failedQualityLabel = "1080p",
            allowAnotherRendition = true,
            audioPreference = CaliumAudioPreference.ENGLISH,
            qualityPreference = CaliumQualityPreference.P720,
        )

        assertNotNull(candidate)
        assertEquals("https://cdn.example/en-720", candidate.stream.url)
        assertFalse(candidate.sameRendition)
    }

    @Test
    fun withoutAPreferenceTheProviderOrderNeverPicksALanguage() {
        assertNull(
            select(
                streams = listOf(stream("ja", "1080p", "https://cdn.example/ja-1080")),
                failedGroupKey = "calium:tr",
                failedQualityLabel = "1080p",
                allowAnotherRendition = true,
            ),
        )
    }

    @Test
    fun anUnknownLanguageIsNotGuessedWhenAnotherRenditionIsNotAllowed() {
        assertNull(
            select(
                streams = listOf(stream("tr", "1080p", "https://cdn.example/tr-1080")),
                failedGroupKey = null,
                failedQualityLabel = null,
                allowAnotherRendition = false,
            ),
        )
    }

    @Test
    fun urlsThatAlreadyFailedOrWereTriedAreNeverOfferedAgain() {
        val streams = listOf(
            stream("tr", "1080p", "https://cdn.example/tr-1080-a"),
            stream("tr", "1080p", "https://cdn.example/tr-1080-b"),
        )

        val repeat = select(
            streams = streams,
            failedGroupKey = "calium:tr",
            failedQualityLabel = "1080p",
            allowAnotherRendition = true,
            failedUrl = "https://cdn.example/tr-1080-a",
            excludedUrls = setOf("https://cdn.example/tr-1080-b"),
        )
        assertNull(repeat)

        val next = select(
            streams = streams,
            failedGroupKey = "calium:tr",
            failedQualityLabel = "1080p",
            allowAnotherRendition = true,
            failedUrl = "https://cdn.example/tr-1080-a",
        )
        assertNotNull(next)
        assertEquals("https://cdn.example/tr-1080-b", next.stream.url)
    }

    @Test
    fun anUnknownFailedQualityRenewsTheBestOfItsLanguage() {
        val candidate = select(
            streams = listOf(
                stream("tr", "1080p", "https://cdn.example/tr-1080"),
                stream("tr", "720p", "https://cdn.example/tr-720"),
            ),
            failedGroupKey = "calium:tr",
            failedQualityLabel = null,
            allowAnotherRendition = false,
        )

        assertNotNull(candidate)
        assertEquals("https://cdn.example/tr-1080", candidate.stream.url)
        assertTrue(candidate.sameRendition)
    }

    @Test
    fun onlyProviderStreamsAreConsidered() {
        val addonStream = StreamItem(
            name = "1080p",
            url = "https://cdn.example/addon-1080",
            addonName = "Some Addon",
            addonId = "some-addon",
        )

        assertNull(
            select(
                streams = listOf(addonStream),
                failedGroupKey = "calium:tr",
                failedQualityLabel = "1080p",
                allowAnotherRendition = true,
                audioPreference = CaliumAudioPreference.ORIGINAL,
                qualityPreference = CaliumQualityPreference.BEST,
            ),
        )
    }

    private fun select(
        streams: List<StreamItem>,
        failedGroupKey: String?,
        failedQualityLabel: String?,
        allowAnotherRendition: Boolean,
        failedUrl: String = FAILED_URL,
        excludedUrls: Set<String> = emptySet(),
        audioPreference: CaliumAudioPreference? = null,
        qualityPreference: CaliumQualityPreference? = null,
    ): CaliumRecoveryCandidate? = selectCaliumRecoveryCandidate(
        streams = streams,
        failedUrl = failedUrl,
        failedGroupKey = failedGroupKey,
        failedQualityLabel = failedQualityLabel,
        allowAnotherRendition = allowAnotherRendition,
        excludedUrls = excludedUrls,
        audioPreference = audioPreference,
        qualityPreference = qualityPreference,
    )

    private fun stream(
        language: String,
        quality: String,
        url: String,
    ) = StreamItem(
        name = quality,
        description = language,
        url = url,
        sourceName = language,
        addonName = "Calium",
        addonId = CALIUM_PLAYER_PROVIDER_ID,
        behaviorHints = StreamBehaviorHints(bingeGroup = "calium:$language"),
    )

    private companion object {
        const val FAILED_URL = "https://cdn.example/tr-1080-expired"
    }
}
