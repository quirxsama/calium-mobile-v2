package com.nuvio.app

import android.app.Application
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import com.nuvio.app.core.ui.CaliumTvWindow
import com.nuvio.app.core.ui.LocalCaliumTv
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.home.CaliumTvHome
import com.nuvio.app.features.home.HomeUiState
import com.nuvio.app.features.home.MetaPreview
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "en-rUS-w960dp-h540dp-land")
class CaliumTvTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun selectedTabGetsFocusAndDpadChangesDestination() {
        var selection: AppScreenTab? = null
        compose.setContent {
            CaliumTvWindow {
                NuvioTheme {
                    CaliumTvTabs(AppScreenTab.Home, active = true, unread = 0) { selection = it }
                }
            }
        }
        compose.onNodeWithText("Home").assertIsFocused().performKeyInput { pressKey(Key.DirectionRight) }
        compose.onNodeWithText("Search").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.runOnIdle { assertEquals(AppScreenTab.Search, selection) }
    }

    @Test
    fun featuredCardCanOpenWithRemoteOnly() {
        val preview = MetaPreview("calium:42", "series", "Fixture")
        var opened: MetaPreview? = null
        compose.setContent {
            CaliumTvWindow {
                NuvioTheme {
                    CaliumTvHome(
                        modifier = Modifier,
                        listState = rememberLazyListState(),
                        home = HomeUiState(heroItems = listOf(preview)),
                        shortcuts = emptyList(),
                        watching = emptyList(),
                        upcoming = emptyList(),
                        onResume = null,
                        onResumeLongClick = null,
                        onPoster = { opened = it },
                        onPosterLongClick = null,
                        onCatalog = null,
                        onRetry = {},
                    )
                }
            }
        }
        compose.onNodeWithText("Fixture")
            .performSemanticsAction(SemanticsActions.RequestFocus) { it() }
            .assertIsFocused()
            .performKeyInput { pressKey(Key.DirectionCenter) }
        compose.runOnIdle { assertEquals(preview, opened) }
    }

    @Test
    fun tvModeIsScopedToTheTelevisionWindow() {
        var outer: Boolean? = null
        var inner: Boolean? = null
        compose.setContent {
            outer = LocalCaliumTv.current
            CaliumTvWindow { inner = LocalCaliumTv.current }
        }
        compose.runOnIdle {
            assertEquals(false, outer)
            assertEquals(true, inner)
        }
    }
}
