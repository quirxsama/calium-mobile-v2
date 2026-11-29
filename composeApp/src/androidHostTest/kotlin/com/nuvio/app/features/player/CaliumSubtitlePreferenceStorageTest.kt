package com.nuvio.app.features.player

import android.app.Application
import android.content.Context
import androidx.compose.ui.graphics.Color
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Subtitle defaults must never re-enable subtitles for a user who chose a language, including
 * `none`, and the Calium appearance must stay the default until a visual change is saved.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class CaliumSubtitlePreferenceStorageTest {
    @BeforeTest
    fun initialize() {
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("nuvio_player_settings", Context.MODE_PRIVATE).edit().clear().commit()
        PlayerSettingsStorage.initialize(context)
        PlayerSettingsRepository.clearLocalState()
    }

    @AfterTest
    fun clear() {
        PlayerSettingsRepository.clearLocalState()
    }

    @Test
    fun freshProfileHasNoExplicitSubtitleLanguageChoice() {
        PlayerSettingsRepository.ensureLoaded()

        assertFalse(PlayerSettingsRepository.uiState.value.preferredSubtitleLanguageExplicit)
        assertTrue(PlayerSettingsRepository.uiState.value.caliumDefaultSubtitleSizeActive)
    }

    @Test
    fun storedNoneCountsAsAnExplicitChoice() {
        PlayerSettingsStorage.savePreferredSubtitleLanguage(SubtitleLanguageOption.NONE)
        PlayerSettingsRepository.clearLocalState()

        PlayerSettingsRepository.ensureLoaded()

        assertTrue(PlayerSettingsRepository.uiState.value.preferredSubtitleLanguageExplicit)
    }

    @Test
    fun reselectingTheAlreadySelectedNoneIsPersistedAsExplicit() {
        PlayerSettingsRepository.ensureLoaded()

        PlayerSettingsRepository.setPreferredSubtitleLanguage(SubtitleLanguageOption.NONE)

        assertTrue(PlayerSettingsRepository.uiState.value.preferredSubtitleLanguageExplicit)
        PlayerSettingsRepository.clearLocalState()
        PlayerSettingsRepository.ensureLoaded()
        assertTrue(PlayerSettingsRepository.uiState.value.preferredSubtitleLanguageExplicit)
    }

    @Test
    fun choosingASecondaryLanguageIsExplicit() {
        PlayerSettingsRepository.ensureLoaded()

        PlayerSettingsRepository.setSecondaryPreferredSubtitleLanguage("en")

        assertTrue(PlayerSettingsRepository.uiState.value.preferredSubtitleLanguageExplicit)
    }

    @Test
    fun aColourChangeKeepsTheReferenceSizeConversion() {
        PlayerSettingsRepository.ensureLoaded()
        val calium = PlayerSettingsRepository.uiState.value.subtitleStyle

        PlayerSettingsRepository.setSubtitleStyle(calium.copy(textColor = Color.Yellow))

        assertTrue(PlayerSettingsRepository.uiState.value.caliumDefaultSubtitleSizeActive)
        assertEquals(CaliumDefaultSubtitleStyle.fontSizeSp, PlayerSettingsRepository.uiState.value.subtitleStyle.fontSizeSp)
    }

    @Test
    fun aSizeChangeEndsTheReferenceSizeConversionAndSurvivesRestart() {
        PlayerSettingsRepository.ensureLoaded()
        val calium = PlayerSettingsRepository.uiState.value.subtitleStyle

        PlayerSettingsRepository.setSubtitleStyle(calium.copy(fontSizeSp = 22))

        assertFalse(PlayerSettingsRepository.uiState.value.caliumDefaultSubtitleSizeActive)
        PlayerSettingsRepository.clearLocalState()
        PlayerSettingsRepository.ensureLoaded()
        assertFalse(PlayerSettingsRepository.uiState.value.caliumDefaultSubtitleSizeActive)
        assertEquals(22, PlayerSettingsRepository.uiState.value.subtitleStyle.fontSizeSp)
    }

    @Test
    fun theFirstSizeStepStartsFromTheRenderedSizeNotTheReference() {
        // The controls display 16-17sp on a phone; the first +2 step must store and render that
        // displayed size (18-19), never the stored reference 40.
        PlayerSettingsRepository.ensureLoaded()
        val reference = PlayerSettingsRepository.uiState.value.subtitleStyle
        val displayed = reference.withCaliumViewportScale(
            enabled = PlayerSettingsRepository.uiState.value.caliumDefaultSubtitleSizeActive,
            viewportScale = caliumSubtitleViewportScale(393f, 873f),
        )
        val firstStep = displayed.fontSizeSp + 2

        PlayerSettingsRepository.setSubtitleStyle(reference.copy(fontSizeSp = firstStep))

        assertEquals(firstStep, PlayerSettingsRepository.uiState.value.subtitleStyle.fontSizeSp)
        assertFalse(PlayerSettingsRepository.uiState.value.caliumDefaultSubtitleSizeActive)
    }

    @Test
    fun resetRestoresTheReferenceSizeAndConversion() {
        PlayerSettingsRepository.ensureLoaded()
        val calium = PlayerSettingsRepository.uiState.value.subtitleStyle
        PlayerSettingsRepository.setSubtitleStyle(calium.copy(fontSizeSp = 22, textColor = Color.Yellow))

        PlayerSettingsRepository.resetSubtitleAppearance()

        assertEquals(CaliumDefaultSubtitleStyle.fontSizeSp, PlayerSettingsRepository.uiState.value.subtitleStyle.fontSizeSp)
        assertTrue(PlayerSettingsRepository.uiState.value.caliumDefaultSubtitleSizeActive)
        assertEquals(CaliumDefaultSubtitleStyle.textColor, PlayerSettingsRepository.uiState.value.subtitleStyle.textColor)
        PlayerSettingsRepository.clearLocalState()
        PlayerSettingsRepository.ensureLoaded()
        assertTrue(PlayerSettingsRepository.uiState.value.caliumDefaultSubtitleSizeActive)
    }

    @Test
    fun aLegacyColourOnlyProfileStillConvertsTheReferenceSize() {
        // The pre-fix Calium default wrote the reference 40 into the style whenever the user
        // changed a non-size field, without any size marker.
        PlayerSettingsStorage.saveSubtitleStyleCustomized(true)
        PlayerSettingsStorage.saveSubtitleFontSizeSp(CaliumDefaultSubtitleStyle.fontSizeSp)
        PlayerSettingsRepository.clearLocalState()

        PlayerSettingsRepository.ensureLoaded()

        assertTrue(PlayerSettingsRepository.uiState.value.caliumDefaultSubtitleSizeActive)
    }

    @Test
    fun aLegacyProfileWithAChosenSizeKeepsItLiteral() {
        PlayerSettingsStorage.saveSubtitleStyleCustomized(true)
        PlayerSettingsStorage.saveSubtitleFontSizeSp(22)
        PlayerSettingsRepository.clearLocalState()

        PlayerSettingsRepository.ensureLoaded()

        assertFalse(PlayerSettingsRepository.uiState.value.caliumDefaultSubtitleSizeActive)
        assertEquals(22, PlayerSettingsRepository.uiState.value.subtitleStyle.fontSizeSp)
    }
}
