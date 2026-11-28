package com.nuvio.app.core.ui

import android.app.Application
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.jelly.JellyMotion
import com.nuvio.app.core.ui.jelly.JellyTabTargets
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/**
 * Regression coverage for the run14 hit-test failure: a Continue Watching card that scrolls
 * underneath the floating tab bar won the tap for Home/Search/Library.
 *
 * The bar must claim a press that starts on its chrome during the Initial pass, before the Main
 * pass reaches any pointer handler painted underneath. These tests observe the same down event
 * from an underlay node, so they do not depend on sibling z-order.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class NavChromeHitArbitrationTest {
    @get:Rule
    val compose = createComposeRule()

    private val clicks = mutableListOf<Int>()
    private var underlaySawUnconsumedDown = false
    private var underlayClicks = 0

    private fun setContent(barItems: List<FloatingNavigationItem>) {
        val motion = JellyMotion(0, barItems.size).apply { resize(320f, 64f, barItems.size) }
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                NuvioTheme {
                    Box(Modifier.size(320.dp, 240.dp)) {
                        // Content painted underneath the floating bar, as the Home list is.
                        Box(
                            Modifier
                                .align(Alignment.BottomCenter)
                                .size(320.dp, 64.dp)
                                .clickable { underlayClicks++ }
                                .pointerInput(Unit) {
                                    awaitPointerEventScope {
                                        while (true) {
                                            val event = awaitPointerEvent(PointerEventPass.Main)
                                            // changedToDown() is false once the down was consumed.
                                            if (event.changes.any { it.changedToDown() }) {
                                                underlaySawUnconsumedDown = true
                                            }
                                        }
                                    }
                                },
                        )
                        Box(
                            Modifier
                                .align(Alignment.BottomCenter)
                                .size(320.dp, 64.dp)
                                .pointerInput(Unit) {
                                    detectJellyTabGestures(motion, 1f, { barItems }, { false })
                                },
                        ) {
                            JellyTabTargets(barItems, 1f, motion, false, Modifier.matchParentSize())
                        }
                    }
                }
            }
        }
    }

    private fun plainItems(): List<FloatingNavigationItem> = List(4) { index ->
        FloatingNavigationItem(
            label = "Tab $index",
            selected = index == 0,
            onClick = { clicks += index },
        )
    }

    @Test
    fun barClaimsPressBeforeUnderlyingHandlersSeeTheMainPass() {
        setContent(plainItems())
        compose.onNodeWithContentDescription("Tab 2").performTouchInput { click() }
        compose.runOnIdle {
            assertEquals(listOf(2), clicks)
            assertEquals(0, underlayClicks)
            assertFalse(underlaySawUnconsumedDown, "the floating bar must own presses inside its chrome")
        }
    }

    @Test
    fun tappingEachPlainTabNavigatesOnce() {
        setContent(plainItems())
        for (index in listOf(2, 1, 0)) {
            compose.onNodeWithContentDescription("Tab $index").performTouchInput { click() }
        }
        compose.runOnIdle {
            assertEquals(listOf(2, 1, 0), clicks)
            assertEquals(0, underlayClicks)
        }
    }

    @Test
    fun tabWithCustomContentStillDrivesItsOwnClickable() {
        val items = List(4) { index ->
            if (index == 3) {
                FloatingNavigationItem(
                    label = "Tab $index",
                    selected = false,
                    onClick = { clicks += index },
                    content = { onClick ->
                        Box(Modifier.size(28.dp).clickable(onClick = onClick))
                    },
                )
            } else {
                FloatingNavigationItem(
                    label = "Tab $index",
                    selected = index == 0,
                    onClick = { clicks += index },
                )
            }
        }
        setContent(items)
        compose.onNodeWithContentDescription("Tab 3").performTouchInput { click() }
        compose.runOnIdle {
            assertEquals(listOf(3), clicks, "custom-content tabs must dispatch exactly once")
        }
    }
}
