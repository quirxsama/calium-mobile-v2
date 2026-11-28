package com.nuvio.app.features.player

import com.nuvio.app.features.downloads.DownloadItem
import com.nuvio.app.features.downloads.DownloadRenditionPreference
import com.nuvio.app.features.downloads.DownloadStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Automatic offline rendition selection for Calium.
 *
 * Pins the same priority network selection uses: the audio that is playing first, its exact
 * quality next, then the best quality in that audio, then the profile-scoped Calium defaults.
 * The download store's comparator cannot express this in one preference, so the player applies
 * the ordered preference chain to the store's own playback order.
 */
class CaliumOfflineRenditionSelectionTest {

    @Test
    fun exactCurrentAudioAndQualityBeatsAHigherQualityRow() {
        val available = listOf(
            rendition(id = "orig-2160", audio = "Japonca (Orijinal)", quality = "2160P"),
            rendition(id = "tr-1080", audio = "Türkçe Dublaj", quality = "1080P"),
            rendition(id = "tr-720", audio = "Türkçe Dublaj", quality = "720P"),
        )

        val chosen = select(available, currentAudio = "Türkçe Dublaj", currentQuality = "720P")

        assertEquals("tr-720", chosen?.id)
    }

    @Test
    fun sameAudioFallsBackToItsBestQualityBeforeAnyOtherAudio() {
        val available = listOf(
            rendition(id = "orig-2160", audio = "Japonca (Orijinal)", quality = "2160P"),
            rendition(id = "tr-1080", audio = "Türkçe Dublaj", quality = "1080P"),
            rendition(id = "tr-720", audio = "Türkçe Dublaj", quality = "720P"),
        )

        // The current 480p dub was not downloaded: keep the dub, take its best quality.
        val chosen = select(available, currentAudio = "Türkçe Dublaj", currentQuality = "480P")

        assertEquals("tr-1080", chosen?.id)
    }

    @Test
    fun missingCurrentAudioFallsBackToTheProfileQualityInsideProfileAudio() {
        val available = listOf(
            rendition(id = "orig-1080", audio = "Japonca (Orijinal)", quality = "1080P"),
            rendition(id = "tr-1080", audio = "Türkçe Dublaj", quality = "1080P"),
        )

        val chosen = select(
            available,
            currentAudio = "Almanca",
            currentQuality = "1080P",
            settings = playerSettings(
                audio = CaliumAudioPreference.ORIGINAL,
                quality = CaliumQualityPreference.P720,
            ),
        )

        // The exact 720p original row does not exist, so the best original quality stays.
        assertEquals("orig-1080", chosen?.id)
    }

    @Test
    fun profileExactQualityWinsOverABetterProfileQuality() {
        val available = listOf(
            rendition(id = "tr-1080", audio = "Türkçe Dublaj", quality = "1080P"),
            rendition(id = "tr-720", audio = "Türkçe Dublaj", quality = "720P"),
        )

        val chosen = select(
            available,
            currentAudio = null,
            currentQuality = null,
            settings = playerSettings(
                audio = CaliumAudioPreference.TURKISH,
                quality = CaliumQualityPreference.P720,
            ),
        )

        assertEquals("tr-720", chosen?.id)
    }

    @Test
    fun profileBestKeepsTheProfileAudioAtItsBestQuality() {
        val available = listOf(
            rendition(id = "orig-2160", audio = "Japonca (Orijinal)", quality = "2160P"),
            rendition(id = "tr-1080", audio = "Türkçe Dublaj", quality = "1080P"),
        )

        val chosen = select(
            available,
            currentAudio = null,
            currentQuality = null,
            settings = playerSettings(
                audio = CaliumAudioPreference.TURKISH,
                quality = CaliumQualityPreference.BEST,
            ),
        )

        assertEquals("tr-1080", chosen?.id)
    }

    @Test
    fun missingTurkishDubUsesTheOriginalGroupLikeNetworkSelection() {
        val available = listOf(
            rendition(
                id = "orig-1080",
                audio = "Japonca (Orijinal)",
                quality = "1080P",
                key = "calium:original",
            ),
        )

        val chosen = select(
            available,
            currentAudio = null,
            currentQuality = null,
            settings = playerSettings(audio = CaliumAudioPreference.TURKISH),
        )

        assertEquals("orig-1080", chosen?.id)
    }

    @Test
    fun qualityMatchesByRankWhenLabelsDifferInSuffix() {
        val available = listOf(
            rendition(id = "tr-2160", audio = "Türkçe Dublaj", quality = "2160P"),
            rendition(id = "tr-1080", audio = "Türkçe Dublaj", quality = "1080P"),
        )

        // Network selection compares 1080 and 1080p by rank, not by raw label.
        val chosen = select(available, currentAudio = "Türkçe Dublaj", currentQuality = "1080")

        assertEquals("tr-1080", chosen?.id)
    }

    @Test
    fun preferenceChainKeepsExactThenAudioOnlyAndDropsTheProfileDuplicate() {
        val available = listOf(
            rendition(id = "orig-1080", audio = "Japonca (Orijinal)", quality = "1080P"),
        )

        val preferences = caliumOfflineRenditionPreferences(
            settings = playerSettings(audio = CaliumAudioPreference.ORIGINAL),
            currentAudioLabel = "Japonca (Orijinal)",
            currentQualityLabel = "1080P",
            available = available,
        )

        assertEquals(2, preferences.size)
        assertEquals("1080P", preferences[0].qualityLabel)
        assertNull(preferences[1].qualityLabel)
        assertEquals("Japonca (Orijinal)", preferences[1].audioLabel)
    }

    @Test
    fun differingPersistedVideoIdsDoNotReselectThePreferredRendition() {
        // playableRenditionsFor unions exact-video rows and parent/episode rows. A legacy row with
        // a different persisted video id is still a candidate, but the chosen snapshot row must be
        // returned as-is; a video-id-first re-lookup would pick the first row instead.
        val items = listOf(
            download(
                id = "other-video",
                videoId = "calium:123:1:4",
                audio = "Almanca",
                quality = "2160P",
            ),
            download(
                id = "preferred-video",
                videoId = "calium:123:1:4-legacy",
                audio = "Türkçe Dublaj",
                quality = "720P",
            ),
        )

        val chosen = selectCaliumOfflineDownload(
            items = items,
            settings = playerSettings(),
            currentAudioLabel = "Türkçe Dublaj",
            currentQualityLabel = "720P",
        )

        assertEquals("preferred-video", chosen?.id)
        assertEquals("calium:123:1:4-legacy", chosen?.videoId)
    }

    @Test
    fun noLocalRenditionHasNoSelection() {
        assertNull(
            selectCaliumOfflineRendition(
                available = emptyList(),
                preferences = listOf(DownloadRenditionPreference(audioLabel = "tr")),
            ),
        )
    }

    private fun select(
        available: List<CaliumOfflineRendition>,
        currentAudio: String?,
        currentQuality: String?,
        settings: PlayerSettingsUiState = playerSettings(),
    ) = selectCaliumOfflineRendition(
        available = available,
        preferences = caliumOfflineRenditionPreferences(
            settings = settings,
            currentAudioLabel = currentAudio,
            currentQualityLabel = currentQuality,
            available = available,
        ),
    )

    private fun playerSettings(
        audio: CaliumAudioPreference = CaliumAudioPreference.ORIGINAL,
        quality: CaliumQualityPreference = CaliumQualityPreference.P1080,
    ) = PlayerSettingsUiState(
        caliumDefaultAudioGroup = audio,
        caliumDefaultQuality = quality,
    )

    private fun rendition(
        id: String,
        audio: String?,
        quality: String?,
        key: String? = null,
    ) = CaliumOfflineRendition(
        id = id,
        renditionKey = key,
        qualityLabel = quality,
        audioLabel = audio,
    )

    private fun download(
        id: String,
        videoId: String,
        audio: String?,
        quality: String?,
    ) = DownloadItem(
        id = id,
        contentType = "series",
        parentMetaId = "calium:123",
        parentMetaType = "series",
        videoId = videoId,
        title = "Frieren",
        seasonNumber = 1,
        episodeNumber = 4,
        streamTitle = quality ?: "Stream",
        streamSubtitle = audio,
        providerName = "Calium",
        providerAddonId = "calium",
        sourceUrl = "https://cdn.example/$id.mp4",
        sourceQualityLabel = quality,
        sourceAudioLabel = audio,
        fileName = "$id.mkv",
        status = DownloadStatus.Completed,
        createdAtEpochMs = 1L,
        updatedAtEpochMs = 1L,
    )
}
