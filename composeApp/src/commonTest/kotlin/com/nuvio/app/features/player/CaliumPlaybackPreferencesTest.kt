package com.nuvio.app.features.player

import com.nuvio.app.features.streams.StreamBehaviorHints
import com.nuvio.app.features.streams.StreamItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CaliumPlaybackPreferencesTest {

    private fun stream(
        groupKey: String,
        label: String,
        quality: String,
        url: String,
    ) = StreamItem(
        name = quality,
        description = label,
        url = url,
        sourceName = label,
        addonName = "Calium",
        addonId = "calium",
        behaviorHints = StreamBehaviorHints(bingeGroup = "calium:$groupKey"),
    )

    private fun variant(
        groupKey: String,
        label: String,
        quality: String,
        url: String,
    ) = CaliumAudioVariant(
        groupKey = "calium:$groupKey",
        groupLabel = label,
        qualityLabel = quality,
        url = url,
    )

    @Test
    fun bestAnd2160pRecognize4kWithoutChangingExplicitLowerQuality() {
        val streams = listOf("1080p", "4K", "720p").map {
            stream("tr", "Türkçe", it, "https://cdn.example/$it.mp4")
        }
        fun selected(quality: CaliumQualityPreference) =
            streams.selectCaliumDefaultStream(CaliumAudioPreference.TURKISH, quality)?.name
        assertEquals("4K", selected(CaliumQualityPreference.BEST))
        assertEquals("4K", selected(CaliumQualityPreference.P2160))
        assertEquals("720p", selected(CaliumQualityPreference.P720))
    }

    @Test
    fun storedValuesAreStableAndUnknownValuesAreRejected() {
        assertEquals(CaliumAudioPreference.ORIGINAL, CaliumAudioPreference.fromStoredValue(" ORIGINAL "))
        assertEquals(CaliumAudioPreference.TURKISH, CaliumAudioPreference.fromStoredValue("tr"))
        assertNull(CaliumAudioPreference.fromStoredValue("calium:tr"))

        assertEquals(CaliumQualityPreference.P1080, CaliumQualityPreference.fromStoredValue("1080p"))
        assertEquals(CaliumQualityPreference.BEST, CaliumQualityPreference.fromStoredValue("BEST"))
        assertEquals(CaliumQualityPreference.P2160, CaliumQualityPreference.fromStoredValue("2160p"))
        assertEquals(CaliumQualityPreference.P1440, CaliumQualityPreference.fromStoredValue("1440p"))
        assertNull(CaliumQualityPreference.fromStoredValue("4320p"))
        assertEquals(CaliumAudioPreference.ENGLISH, CaliumAudioPreference.fromStoredValue("en"))
        assertEquals(CaliumAudioPreference.JAPANESE, CaliumAudioPreference.fromStoredValue("ja"))
    }

    @Test
    fun groupPreferenceUsesLanguageCodeThenStableLabels() {
        assertEquals(
            CaliumAudioPreference.TURKISH,
            CaliumAudioGroup("calium:tr", "Dublaj", emptyList()).audioPreference(),
        )
        assertEquals(
            CaliumAudioPreference.ORIGINAL,
            CaliumAudioGroup("calium:japanese", "Japonca (Orijinal)", emptyList()).audioPreference(),
        )
        assertEquals(
            CaliumAudioPreference.TURKISH,
            CaliumAudioGroup("calium:1", "Türkçe Dublaj", emptyList()).audioPreference(),
        )
        assertEquals(
            CaliumAudioPreference.ENGLISH,
            CaliumAudioGroup("calium:en", "İngilizce Dublaj", emptyList()).audioPreference(),
        )
        assertEquals(
            CaliumAudioPreference.JAPANESE,
            CaliumAudioGroup("calium:ja", "Japonca", emptyList()).audioPreference(),
        )
        assertNull(
            CaliumAudioGroup("calium:de", "Almanca Dublaj", emptyList()).audioPreference(),
        )
    }

    @Test
    fun originalAt1080pWinsOnInitialPlayback() {
        val streams = listOf(
            stream("japanese", "Japonca (Orijinal)", "2160p", "https://cdn/orig2160.mp4"),
            stream("japanese", "Japonca (Orijinal)", "1080p", "https://cdn/orig1080.mp4"),
            stream("tr", "Türkçe Dublaj", "1080p", "https://cdn/tr1080.mp4"),
        )

        assertEquals(
            "https://cdn/orig1080.mp4",
            streams.selectCaliumDefaultStream(
                CaliumAudioPreference.ORIGINAL,
                CaliumQualityPreference.P1080,
            )?.playableDirectUrl,
        )
        assertEquals(
            "https://cdn/tr1080.mp4",
            streams.selectCaliumDefaultStream(
                CaliumAudioPreference.TURKISH,
                CaliumQualityPreference.P1080,
            )?.playableDirectUrl,
        )
    }

    @Test
    fun missing1080pFallsBackToTheBestQualityOfTheChosenLanguage() {
        val streams = listOf(
            stream("japanese", "Japonca (Orijinal)", "720p", "https://cdn/orig720.mp4"),
            stream("japanese", "Japonca (Orijinal)", "480p", "https://cdn/orig480.mp4"),
            stream("tr", "Türkçe Dublaj", "1080p", "https://cdn/tr1080.mp4"),
        )

        assertEquals(
            "https://cdn/orig720.mp4",
            streams.selectCaliumDefaultStream(
                CaliumAudioPreference.ORIGINAL,
                CaliumQualityPreference.P1080,
            )?.playableDirectUrl,
        )
    }

    @Test
    fun missingTurkishFallsBackToOriginalBeforeProviderOrder() {
        val streams = listOf(
            stream("english", "İngilizce Dublaj", "1080p", "https://cdn/en1080.mp4"),
            stream("japanese", "Japonca (Orijinal)", "1080p", "https://cdn/orig1080.mp4"),
        )

        assertEquals(
            "https://cdn/orig1080.mp4",
            streams.selectCaliumDefaultStream(
                CaliumAudioPreference.TURKISH,
                CaliumQualityPreference.P1080,
            )?.playableDirectUrl,
        )
    }

    @Test
    fun bestQualitySelectsTheHighestAvailableRendition() {
        val streams = listOf(
            stream("japanese", "Japonca (Orijinal)", "1080p", "https://cdn/orig1080.mp4"),
            stream("japanese", "Japonca (Orijinal)", "2160p", "https://cdn/orig2160.mp4"),
        )

        assertEquals(
            "https://cdn/orig2160.mp4",
            streams.selectCaliumDefaultStream(
                CaliumAudioPreference.ORIGINAL,
                CaliumQualityPreference.BEST,
            )?.playableDirectUrl,
        )
    }

    @Test
    fun candidateOrderKeepsTheChosenLanguageFirstForFallback() {
        val streams = listOf(
            stream("tr", "Türkçe Dublaj", "1080p", "https://cdn/tr1080.mp4"),
            stream("japanese", "Japonca (Orijinal)", "1080p", "https://cdn/orig1080.mp4"),
            stream("japanese", "Japonca (Orijinal)", "720p", "https://cdn/orig720.mp4"),
        )

        assertEquals(
            listOf(
                "https://cdn/orig1080.mp4",
                "https://cdn/orig720.mp4",
                "https://cdn/tr1080.mp4",
            ),
            streams.orderCaliumDefaultCandidates(
                CaliumAudioPreference.ORIGINAL,
                CaliumQualityPreference.P1080,
            ).mapNotNull { it.playableDirectUrl },
        )
    }

    @Test
    fun nextEpisodeUsesDefaultsWhenTheCurrentLanguageIsGone() {
        val variants = listOf(
            variant("japanese", "Japonca (Orijinal)", "1080p", "https://next/orig1080.mp4"),
            variant("tr", "Türkçe Dublaj", "720p", "https://next/tr720.mp4"),
        )

        assertEquals(
            "https://next/orig1080.mp4",
            variants.selectProvidedEpisodeVariant(
                groupKey = "calium:de",
                qualityLabel = "720p",
                fallbackAudioPreference = CaliumAudioPreference.ORIGINAL,
                fallbackQualityPreference = CaliumQualityPreference.P1080,
            )?.url,
        )
    }

    @Test
    fun englishAndJapaneseAreSelectableAndKeepTheirOwnQuality() {
        val streams = listOf(
            stream("original", "Fransızca (Orijinal)", "1080p", "https://cdn/orig1080.mp4"),
            stream("en", "İngilizce Dublaj", "1080p", "https://cdn/en1080.mp4"),
            stream("en", "İngilizce Dublaj", "720p", "https://cdn/en720.mp4"),
            stream("ja", "Japonca Dublaj", "1080p", "https://cdn/ja1080.mp4"),
            stream("tr", "Türkçe Dublaj", "1080p", "https://cdn/tr1080.mp4"),
        )

        assertEquals(
            "https://cdn/en1080.mp4",
            streams.selectCaliumDefaultStream(
                CaliumAudioPreference.ENGLISH,
                CaliumQualityPreference.P1080,
            )?.playableDirectUrl,
        )
        assertEquals(
            "https://cdn/en720.mp4",
            streams.selectCaliumDefaultStream(
                CaliumAudioPreference.ENGLISH,
                CaliumQualityPreference.P720,
            )?.playableDirectUrl,
        )
        assertEquals(
            "https://cdn/ja1080.mp4",
            streams.selectCaliumDefaultStream(
                CaliumAudioPreference.JAPANESE,
                CaliumQualityPreference.P1080,
            )?.playableDirectUrl,
        )
        // A Japanese track explicitly marked original satisfies both intents.
        assertEquals(
            "https://cdn/orig1080.mp4",
            streams.selectCaliumDefaultStream(
                CaliumAudioPreference.ORIGINAL,
                CaliumQualityPreference.P1080,
            )?.playableDirectUrl,
        )
    }

    @Test
    fun originalIsNeverInferredFromTheProviderOrderWithoutAMarker() {
        val groups = listOf(
            CaliumAudioGroup("calium:tr", "Türkçe Dublaj", emptyList()),
            CaliumAudioGroup("calium:en", "İngilizce Dublaj", emptyList()),
        )

        // No group claims to be the original, so the preference does not pretend otherwise.
        assertNull(groups.firstOrNull { it.matchesAudioPreference(CaliumAudioPreference.ORIGINAL) })
        // The provider order is still the last-resort fallback for a playable stream.
        assertEquals("calium:tr", groups.selectCaliumAudioGroup(CaliumAudioPreference.ORIGINAL)?.key)
    }

    @Test
    fun missingLanguageFallsBackToTheExplicitOriginalBeforeProviderOrder() {
        val groups = listOf(
            CaliumAudioGroup("calium:en", "İngilizce Dublaj", emptyList()),
            CaliumAudioGroup("calium:original", "Japonca (Orijinal)", emptyList()),
        )

        assertEquals(
            "calium:original",
            groups.selectCaliumAudioGroup(CaliumAudioPreference.JAPANESE)?.key,
        )
    }

    @Test
    fun highResolutionPreferencesOnlyUseExistingRenditions() {
        val streams = listOf(
            stream("original", "Japonca (Orijinal)", "2160p", "https://cdn/orig2160.mp4"),
            stream("original", "Japonca (Orijinal)", "1440p", "https://cdn/orig1440.mp4"),
            stream("original", "Japonca (Orijinal)", "1080p", "https://cdn/orig1080.mp4"),
        )

        assertEquals(
            "https://cdn/orig2160.mp4",
            streams.selectCaliumDefaultStream(
                CaliumAudioPreference.ORIGINAL,
                CaliumQualityPreference.P2160,
            )?.playableDirectUrl,
        )
        assertEquals(
            "https://cdn/orig1440.mp4",
            streams.selectCaliumDefaultStream(
                CaliumAudioPreference.ORIGINAL,
                CaliumQualityPreference.P1440,
            )?.playableDirectUrl,
        )
        // The provider has no 720p rendition: use the best available, never fabricate one.
        assertEquals(
            "https://cdn/orig2160.mp4",
            streams.selectCaliumDefaultStream(
                CaliumAudioPreference.ORIGINAL,
                CaliumQualityPreference.P720,
            )?.playableDirectUrl,
        )
    }

    @Test
    fun anAdvertisedButEmptyHighResolutionVariantIsNotSelected() {
        val streams = listOf(
            stream("original", "Japonca (Orijinal)", "2160p", ""),
            stream("original", "Japonca (Orijinal)", "1080p", "https://cdn/orig1080.mp4"),
        )

        assertEquals(
            "https://cdn/orig1080.mp4",
            streams.selectCaliumDefaultStream(
                CaliumAudioPreference.ORIGINAL,
                CaliumQualityPreference.P2160,
            )?.playableDirectUrl,
        )
    }

    @Test
    fun nextEpisodeKeepsEnglishAndFallsBackWithinTheSameLanguage() {
        val variants = listOf(
            variant("en", "İngilizce Dublaj", "1080p", "https://next/en1080.mp4"),
            variant("en", "İngilizce Dublaj", "480p", "https://next/en480.mp4"),
            variant("tr", "Türkçe Dublaj", "1080p", "https://next/tr1080.mp4"),
        )

        assertEquals(
            "https://next/en1080.mp4",
            variants.selectProvidedEpisodeVariant(
                groupKey = "calium:en",
                qualityLabel = "720p",
                fallbackAudioPreference = CaliumAudioPreference.ORIGINAL,
                fallbackQualityPreference = CaliumQualityPreference.P1080,
            )?.url,
        )
        assertEquals(
            "https://next/en1080.mp4",
            variants.selectProvidedEpisodeVariant(
                groupKey = "calium:de",
                qualityLabel = "720p",
                fallbackAudioPreference = CaliumAudioPreference.ENGLISH,
                fallbackQualityPreference = CaliumQualityPreference.P1080,
            )?.url,
        )
    }
}
