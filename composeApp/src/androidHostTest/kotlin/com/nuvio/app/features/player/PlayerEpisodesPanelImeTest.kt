package com.nuvio.app.features.player

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import com.nuvio.app.core.ui.NuvioTheme
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test

/**
 * The landscape keyboard leaves only a small band above the IME. With the IME open the Episodes
 * panel must drop the title header and result count so at least the first result row stays
 * visible; with the IME closed the normal panel is unchanged.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w640dp-h360dp-land")
class PlayerEpisodesPanelImeTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun closedKeyboardKeepsTheNormalHeaderAndSearchField() {
        showPanel(imeVisible = false)

        compose.onNodeWithText("Episodes").assertIsDisplayed()
        compose.onNodeWithText("Title or episode number").assertIsDisplayed()
    }

    @Test
    fun openKeyboardUsesTheCompactSearchRow() {
        showPanel(imeVisible = true)

        compose.onNodeWithText("Episodes").assertDoesNotExist()
        compose.onNodeWithText("Title or episode number").assertIsDisplayed()
        compose.onNodeWithContentDescription("Close").assertIsDisplayed()
    }

    private fun showPanel(imeVisible: Boolean) {
        compose.setContent {
            NuvioTheme {
                PlayerEpisodesPanelBody(
                    visible = true,
                    episodes = emptyList(),
                    parentMetaType = "series",
                    parentMetaId = "series:1",
                    currentSeason = 1,
                    currentEpisode = 1,
                    progressByVideoId = emptyMap(),
                    watchedKeys = emptySet(),
                    blurUnwatchedEpisodes = false,
                    episodeStreamsState = EpisodeStreamsPanelState(),
                    onSeasonSelected = {},
                    onEpisodeSelected = {},
                    onEpisodeStreamFilterSelected = {},
                    onEpisodeStreamSelected = { _, _ -> },
                    onBackToEpisodes = {},
                    onReloadEpisodeStreams = {},
                    onDismiss = {},
                    imeVisible = imeVisible,
                )
            }
        }
    }
}
