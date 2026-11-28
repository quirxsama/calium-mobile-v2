package com.nuvio.app.features.downloads

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class DownloadRenditionKeysTest {
    @Test
    fun `episode key preserves the legacy series and movie shapes`() {
        assertEquals("calium:1001|1|3", downloadEpisodeContentKey("calium:1001", 1, 3))
        assertEquals("calium:1001|movie", downloadEpisodeContentKey("calium:1001", null, null))
        // Legacy one-null rows used the movie branch because isEpisode required both.
        assertEquals("calium:1001|movie", downloadEpisodeContentKey("calium:1001", 1, null))
        assertEquals("calium:1001|movie", downloadEpisodeContentKey("calium:1001", null, 3))
    }

    @Test
    fun `non calium identity is unchanged`() {
        assertEquals(
            "tt123|1|3",
            downloadLogicalContentKey(
                parentMetaId = "tt123",
                seasonNumber = 1,
                episodeNumber = 3,
                isCalium = false,
                qualityLabel = "1080p",
                audioLabel = "English",
            ),
        )
    }

    @Test
    fun `calium identity distinguishes quality and audio but normalizes labels`() {
        fun key(quality: String, audio: String) = downloadLogicalContentKey(
            parentMetaId = "calium:1001",
            seasonNumber = 1,
            episodeNumber = 3,
            isCalium = true,
            qualityLabel = quality,
            audioLabel = audio,
        )

        val base = "calium:1001|1|3"
        val tr1080 = key("1080p", "Türkçe Dublaj")
        val tr720 = key("720p", "Türkçe Dublaj")
        val original1080 = key("1080p", "Japonca (Orijinal)")

        assertTrue(tr1080.startsWith(base))
        assertNotEquals(tr1080, tr720)
        assertNotEquals(tr1080, original1080)
        assertEquals(tr1080, key("  1080P  ", "türkçe   dublaj"))
    }

    @Test
    fun `incomplete calium labels keep the legacy episode key`() {
        fun key(quality: String?, audio: String?) = downloadLogicalContentKey(
            parentMetaId = "calium:1001",
            seasonNumber = 1,
            episodeNumber = 3,
            isCalium = true,
            qualityLabel = quality,
            audioLabel = audio,
        )

        assertEquals("calium:1001|1|3", key(null, "Türkçe Dublaj"))
        assertEquals("calium:1001|1|3", key("1080p", null))
        assertEquals("calium:1001|1|3", key("", "   "))
        assertEquals("calium:1001|1|3", key(null, null))
    }

    @Test
    fun `calium movie identity distinguishes renditions without season coordinates`() {
        fun key(quality: String, audio: String) = downloadLogicalContentKey(
            parentMetaId = "calium:movie-1",
            seasonNumber = null,
            episodeNumber = null,
            isCalium = true,
            qualityLabel = quality,
            audioLabel = audio,
        )

        assertEquals("calium:movie-1|movie", downloadEpisodeContentKey("calium:movie-1", null, null))
        assertNotEquals(key("1080p", "Türkçe Dublaj"), key("1080p", "Japonca (Orijinal)"))
        assertNotEquals(key("1080p", "Türkçe Dublaj"), key("720p", "Türkçe Dublaj"))
    }

    @Test
    fun `length prefixed tokens do not collide on separators`() {
        val first = downloadRenditionIdentitySuffix("a|b", "c")
        val second = downloadRenditionIdentitySuffix("a", "b|c")
        assertNotEquals(first, second)
    }

    @Test
    fun `preference requires every supplied field to match`() {
        val preference = DownloadRenditionPreference(
            renditionKey = "calium:tr",
            qualityLabel = "1080p",
            audioLabel = "Türkçe Dublaj",
        )

        assertTrue(
            caliumRenditionMatchesPreference(
                sourceRenditionKey = "calium:tr",
                sourceQualityLabel = "1080p",
                sourceAudioLabel = "türkçe dublaj",
                preference = preference,
            ),
        )
        assertFalse(
            caliumRenditionMatchesPreference(
                sourceRenditionKey = "calium:original",
                sourceQualityLabel = "1080p",
                sourceAudioLabel = "Türkçe Dublaj",
                preference = preference,
            ),
        )
        assertFalse(
            caliumRenditionMatchesPreference(
                sourceRenditionKey = "calium:tr",
                sourceQualityLabel = "720p",
                sourceAudioLabel = "Türkçe Dublaj",
                preference = preference,
            ),
        )
        assertFalse(
            caliumRenditionMatchesPreference(
                sourceRenditionKey = "calium:tr",
                sourceQualityLabel = "1080p",
                sourceAudioLabel = "Japonca (Orijinal)",
                preference = preference,
            ),
        )
        assertFalse(
            caliumRenditionMatchesPreference(
                sourceRenditionKey = "calium:tr",
                sourceQualityLabel = "1080p",
                sourceAudioLabel = "Türkçe Dublaj",
                preference = DownloadRenditionPreference(),
            ),
        )
    }

    @Test
    fun `sort prefers exact match then quality then newest then id`() {
        val keys = listOf(
            DownloadRenditionSortKey(false, 2160, 10L, "z"),
            DownloadRenditionSortKey(true, 720, 1L, "match"),
            DownloadRenditionSortKey(false, 1080, 30L, "b"),
            DownloadRenditionSortKey(false, 1080, 20L, "c"),
            DownloadRenditionSortKey(false, 1080, 30L, "a"),
        )

        assertEquals(
            listOf("match", "z", "a", "b", "c"),
            keys.sortedWith(downloadRenditionSortComparator).map { it.id },
        )
    }

    @Test
    fun `legacy labels rank below explicit renditions`() {
        assertEquals(0, downloadRenditionQualityRank(null))
        assertEquals(0, downloadRenditionQualityRank(""))
        assertEquals(1080, downloadRenditionQualityRank(" 1080P "))
        assertEquals(2160, downloadRenditionQualityRank("2160p"))
        assertEquals(4000, downloadRenditionQualityRank("4K"))
    }
}
