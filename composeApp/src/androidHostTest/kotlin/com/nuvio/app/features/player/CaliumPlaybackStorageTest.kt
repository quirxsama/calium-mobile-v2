package com.nuvio.app.features.player

import android.app.Application
import android.content.Context
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class CaliumPlaybackStorageTest {
    @BeforeTest
    fun initialize() {
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("nuvio_player_settings", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        PlayerSettingsStorage.initialize(context)
    }

    @Test
    fun mainStoryOnlyDefaultsOffAndSurvivesProfileReloads() {
        PlayerSettingsRepository.onProfileChanged()
        assertEquals(false, PlayerSettingsRepository.uiState.value.caliumMainStoryOnly)
        try {
            PlayerSettingsRepository.setCaliumMainStoryOnly(true)
            PlayerSettingsRepository.clearLocalState()
            PlayerSettingsRepository.ensureLoaded()
            assertEquals(true, PlayerSettingsRepository.uiState.value.caliumMainStoryOnly)
        } finally {
            PlayerSettingsRepository.setCaliumMainStoryOnly(false)
        }
        PlayerSettingsRepository.onProfileChanged()
        assertEquals(false, PlayerSettingsRepository.uiState.value.caliumMainStoryOnly)
    }

    @Test
    fun caliumDefaultsSurviveAReload() {
        PlayerSettingsStorage.saveCaliumDefaultAudioGroup("tr")
        PlayerSettingsStorage.saveCaliumDefaultQuality("720p")
        PlayerSettingsStorage.saveCaliumExperimentalSubtitles(true)
        PlayerSettingsStorage.saveSubtitleStyleCustomized(true)

        PlayerSettingsStorage.initialize(RuntimeEnvironment.getApplication())

        assertEquals("tr", PlayerSettingsStorage.loadCaliumDefaultAudioGroup())
        assertEquals("720p", PlayerSettingsStorage.loadCaliumDefaultQuality())
        assertEquals(true, PlayerSettingsStorage.loadCaliumExperimentalSubtitles())
        assertEquals(true, PlayerSettingsStorage.loadSubtitleStyleCustomized())
    }

    @Test
    fun openSubtitlesDefaultsOnAndRemembersExplicitOptOut() {
        assertEquals(true, PlayerSettingsUiState().caliumExperimentalSubtitles)
        PlayerSettingsRepository.onProfileChanged()
        assertEquals(true, PlayerSettingsRepository.uiState.value.caliumExperimentalSubtitles)
        PlayerSettingsRepository.setCaliumExperimentalSubtitles(false)
        PlayerSettingsRepository.clearLocalState()
        PlayerSettingsRepository.ensureLoaded()
        assertEquals(false, PlayerSettingsRepository.uiState.value.caliumExperimentalSubtitles)
        PlayerSettingsRepository.setCaliumExperimentalSubtitles(true)
        PlayerSettingsRepository.onProfileChanged()
        assertEquals(true, PlayerSettingsRepository.uiState.value.caliumExperimentalSubtitles)
    }

    @Test
    fun untouchedProfileHasNoStoredOverrides() {
        assertEquals(null, PlayerSettingsStorage.loadCaliumExperimentalSubtitles())
        assertEquals(null, PlayerSettingsStorage.loadSubtitleStyleCustomized())
    }
}
