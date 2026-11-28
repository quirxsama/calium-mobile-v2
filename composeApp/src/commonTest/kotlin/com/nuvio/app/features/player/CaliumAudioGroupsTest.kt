package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CaliumAudioGroupsTest {

    private fun variant(group: String, label: String, quality: String, url: String) =
        CaliumAudioVariant(groupKey = group, groupLabel = label, qualityLabel = quality, url = url)

    @Test
    fun groupsKeepProviderOrderAndDropEmptyOrDuplicateUrls() {
        val groups = listOf(
            variant("calium:original", "Japonca (Orijinal)", "1080p", "https://cdn/orig1080.mp4"),
            variant("calium:original", "Japonca (Orijinal)", "720p", "https://cdn/orig720.mp4"),
            variant("calium:tr", "Türkçe Dublaj", "1080p", "https://cdn/tr1080.mp4"),
            variant("calium:tr", "Türkçe Dublaj", "1080p", "https://cdn/tr1080.mp4"),
            variant("calium:en", "İngilizce Dublaj (boş)", "1080p", ""),
        ).toCaliumAudioGroups()

        assertEquals(listOf("calium:original", "calium:tr"), groups.map { it.key })
        assertEquals("Japonca (Orijinal)", groups[0].label)
        assertEquals(2, groups[0].variants.size)
        assertEquals(1, groups[1].variants.size)
    }

    @Test
    fun languageCodeIsTakenFromTheTailOfTheGroupKey() {
        assertEquals("tr", CaliumAudioGroup("calium:tr", "Türkçe Dublaj", emptyList()).languageCodeOrNull())
        assertEquals("en", CaliumAudioGroup("en", "English", emptyList()).languageCodeOrNull())
        assertEquals(null, CaliumAudioGroup("calium:original", "Japonca", emptyList()).languageCodeOrNull())
    }

    @Test
    fun qualityIsRetainedWhenTheOtherLanguageOffersIt() {
        val group = CaliumAudioGroup(
            key = "calium:tr",
            label = "Türkçe Dublaj",
            variants = listOf(
                variant("calium:tr", "Türkçe Dublaj", "1080p", "https://cdn/tr1080.mp4"),
                variant("calium:tr", "Türkçe Dublaj", "720p", "https://cdn/tr720.mp4"),
                variant("calium:tr", "Türkçe Dublaj", "480p", "https://cdn/tr480.mp4"),
            ),
        )

        assertEquals("https://cdn/tr720.mp4", group.variantMatching("720p").url)
        assertEquals("https://cdn/tr720.mp4", group.variantMatching("720").url)
        assertEquals("https://cdn/tr720.mp4", group.variantMatching("720P").url)
        assertEquals("https://cdn/tr1080.mp4", group.variantMatching("2160p").url)
        assertEquals("https://cdn/tr1080.mp4", group.variantMatching(null).url)
    }

    @Test
    fun groupLabelsFallBackToTheKey() {
        val groups = listOf(
            variant("calium:tr", "", "1080p", "https://cdn/tr1080.mp4"),
        ).toCaliumAudioGroups()

        assertEquals("calium:tr", groups.single().label)
        assertTrue(groups.single().variants.isNotEmpty())
    }

    @Test
    fun nextEpisodeVariantKeepsLanguageAndQuality() {
        val variants = listOf(
            variant("calium:original", "Japonca (Orijinal)", "1080p", "https://next/o1080.mp4"),
            variant("calium:original", "Japonca (Orijinal)", "480p", "https://next/o480.mp4"),
            variant("calium:tr", "Türkçe Dublaj", "1080p", "https://next/tr1080.mp4"),
            variant("calium:tr", "Türkçe Dublaj", "480p", "https://next/tr480.mp4"),
        )

        assertEquals(
            "https://next/tr480.mp4",
            variants.selectProvidedEpisodeVariant("calium:tr", "480p")?.url,
        )
        // Missing quality in the same language falls back to its highest, not to another language.
        assertEquals(
            "https://next/tr1080.mp4",
            variants.selectProvidedEpisodeVariant("calium:tr", "720p")?.url,
        )
        // Unknown language falls back to the provider's list.
        assertEquals(
            "https://next/o1080.mp4",
            variants.selectProvidedEpisodeVariant("calium:de", "1080p")?.url,
        )
        assertEquals(null, emptyList<CaliumAudioVariant>().selectProvidedEpisodeVariant(null, null))
    }
}
