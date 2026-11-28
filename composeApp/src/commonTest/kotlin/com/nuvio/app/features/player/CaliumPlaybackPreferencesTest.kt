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
    fun storedValuesAreStableAndUnknownValuesAreRejected() {
        assertEquals(CaliumAudioPreference.ORIGINAL, CaliumAudioPreference.fromStoredValue(" ORIGINAL "))
        assertEquals(CaliumAudioPreference.TURKISH, CaliumAudioPreference.fromStoredValue("tr"))
        assertNull(CaliumAudioPreference.fromStoredValue("calium:tr"))

        assertEquals(CaliumQualityPreference.P1080, CaliumQualityPreference.fromStoredValue("1080p"))
        assertEquals(CaliumQualityPreference.BEST, CaliumQualityPreference.fromStoredValue("BEST"))
        assertNull(CaliumQualityPreference.fromStoredValue("2160p"))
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
        assertNull(
            CaliumAudioGroup("calium:en", "İngilizce Dublaj", emptyList()).audioPreference(),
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
    fun nextEpisodeKeepsTheCurrentLanguageAndFallsBackToItsBestQuality() {
        val variants = listOf(
            variant("japanese", "Japonca (Orijinal)", "1080p", "https://next/orig1080.mp4"),
            variant("tr", "Türkçe Dublaj", "1080p", "https://next/tr1080.mp4"),
        )

        assertEquals(
            "https://next/tr1080.mp4",
            variants.selectProvidedEpisodeVariant(
                groupKey = "calium:tr",
                qualityLabel = "720p",
                fallbackAudioPreference = CaliumAudioPreference.ORIGINAL,
                fallbackQualityPreference = CaliumQualityPreference.P1080,
            )?.url,
        )
    }
}
