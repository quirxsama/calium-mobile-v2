package com.nuvio.app.features.details

import android.app.Application
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.caliumcontent.CaliumVideoRef
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "en-rUS")
class CaliumSubtitleCardTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun sourceRowsExpandAndFailIndependently() {
        val community = mutableStateOf<SubtitlePreview>(SubtitlePreview.Ready(listOf(
            SubtitleLanguageCount("en", 8), SubtitleLanguageCount("de", 1),
            SubtitleLanguageCount("fr", 2), SubtitleLanguageCount("es", 3),
        )))
        var retries = 0
        val state = CaliumSubtitleCardState(
            target = CaliumVideoRef("calium:42", "42", 2, 3),
            selectedId = "calium:42:2:3",
            onSelect = {},
            builtIn = SubtitleSourceState(mutableStateOf(SubtitlePreview.Ready(listOf(SubtitleLanguageCount("tr", 1))))) {},
            community = SubtitleSourceState(community) { retries++ },
            audio = null,
            subtitle = null,
        )
        val meta = MetaDetails("calium:42", "series", "Fixture")
        compose.setContent {
            NuvioTheme { CaliumEpisodeLanguageNotice(meta, state) }
        }
        compose.onNodeWithText("S2 E3").assertIsDisplayed()
        compose.onNodeWithText("Built-in").assertIsDisplayed()
        compose.onNodeWithText("Turkish").assertIsDisplayed()
        compose.onNodeWithText("OpenSubtitles").assertIsDisplayed()
        compose.onNodeWithText("English (8)", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Spanish", substring = true).assertDoesNotExist()
        compose.onNodeWithText("+1").performClick()
        compose.onNodeWithText("Spanish (3)", substring = true).assertIsDisplayed()
        compose.runOnIdle { community.value = SubtitlePreview.Failed }
        compose.onNodeWithText("Retry").performClick()
        compose.runOnIdle {
            assertEquals(1, retries)
            community.value = SubtitlePreview.Disabled
        }
        compose.onNodeWithText("Off").assertIsDisplayed()
        compose.onNodeWithText("English (8)", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Turkish").assertIsDisplayed()
    }

    @Test
    fun episodeSelectorUsesTheChosenEpisodeIdAcrossSeasons() {
        val first = MetaVideo("calium:42:1:1", "First", season = 1, episode = 1)
        val next = MetaVideo("calium:42:2:1", "Return", season = 2, episode = 1)
        val meta = MetaDetails("calium:42", "series", "Fixture", videos = listOf(first, next))
        var chosen: String? = null
        val state = CaliumSubtitleCardState(
            target = CaliumVideoRef(meta.id, "42", 1, 1),
            selectedId = first.id,
            onSelect = { chosen = it },
            builtIn = SubtitleSourceState(mutableStateOf(SubtitlePreview.Ready(emptyList()))) {},
            community = SubtitleSourceState(mutableStateOf(SubtitlePreview.MissingId)) {},
            audio = null,
            subtitle = null,
        )
        compose.setContent {
            NuvioTheme { CaliumEpisodeLanguageNotice(meta, state) }
        }
        compose.onNodeWithText("No subtitles found").assertIsDisplayed()
        compose.onNodeWithText("IMDb ID unavailable").assertIsDisplayed()
        compose.onNodeWithText("S1 E1").performClick()
        compose.onNodeWithText("Return", substring = true).performClick()
        compose.runOnIdle { assertEquals(next.id, chosen) }
    }
}
