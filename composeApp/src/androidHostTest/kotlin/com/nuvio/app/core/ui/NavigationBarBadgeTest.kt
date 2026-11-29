package com.nuvio.app.core.ui

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.jelly.JellyMotion
import com.nuvio.app.core.ui.jelly.JellyTabTargets
import com.nuvio.app.core.ui.jelly.jellyLabelFontSizeSp
import com.nuvio.app.core.ui.jelly.jellyLabelHorizontalPaddingDp
import com.nuvio.app.core.ui.jelly.jellyLabelLineHeightSp
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Presentation-lane coverage for the upcoming five-tab bar: unread badges stay hidden at zero,
 * carry the real count to accessibility, and five Turkish labels keep >=48.dp targets at 360.dp
 * without changing the four-tab geometry.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class NavigationBarBadgeTest {
    @get:Rule
    val compose = createComposeRule()

    private val fiveLabels = listOf("Ana sayfa", "Ara", "Kitaplık", "Sosyal", "Ayarlar")

    @Test
    fun zeroAndNegativeCountsKeepTheBadgeHidden() {
        assertNull(navBadgeText(0))
        assertNull(navBadgeText(-3))
        assertNull(navTabDescription(null, 4))
    }

    @Test
    fun badgeTextShowsTheRealCountUpToTheDisplayCap() {
        assertEquals("1", navBadgeText(1))
        assertEquals("7", navBadgeText(7))
        assertEquals("99", navBadgeText(99))
        assertEquals("99+", navBadgeText(100))
    }

    @Test
    fun accessibilityKeepsTheExactCountBeyondTheDisplayCap() {
        assertEquals("Sosyal", navTabDescription("Sosyal", 0))
        assertEquals("Sosyal, 7", navTabDescription("Sosyal", 7))
        assertEquals("Sosyal, 250", navTabDescription("Sosyal", 250))
    }

    @Test
    fun denseLabelsStartAtFiveItemsAndLeaveFourItemHostsAlone() {
        assertEquals(13, jellyLabelFontSizeSp(4, compactSize = false))
        assertEquals(12, jellyLabelFontSizeSp(4, compactSize = true))
        assertEquals(11, jellyLabelFontSizeSp(5, compactSize = false))
        assertEquals(11, jellyLabelFontSizeSp(5, compactSize = true))
        assertEquals(16, jellyLabelLineHeightSp(4, compactSize = false))
        assertEquals(14, jellyLabelLineHeightSp(5, compactSize = false))
        assertEquals(4, jellyLabelHorizontalPaddingDp(4))
        assertEquals(2, jellyLabelHorizontalPaddingDp(5))
    }

    @Test
    fun fiveTargetsStayAtLeast48DpOnA360DpPhone() {
        setJellyBar(itemCount = 5, trackWidthDp = 304)
        fiveLabels.forEach { label ->
            val bounds = compose.onNodeWithContentDescription(label).fetchSemanticsNode().boundsInRoot
            assertTrue(bounds.width >= 48f, "$label target must stay >= 48.dp, was ${bounds.width}")
            assertTrue(bounds.height >= 48f, "$label target must stay >= 48.dp tall, was ${bounds.height}")
        }
        val sosyalWidth = compose.onNodeWithContentDescription("Sosyal").fetchSemanticsNode().boundsInRoot.width
        assertTrue(abs(sosyalWidth - 59.2f) <= 0.6f, "five-tab slot must be 59.2.dp, was $sosyalWidth")
    }

    @Test
    fun fourItemGeometryStaysAtTheExisting74Dp() {
        setJellyBar(itemCount = 4, trackWidthDp = 304)
        listOf("Ana sayfa", "Ara", "Kitaplık", "Sosyal").forEach { label ->
            assertTrue(
                abs(compose.onNodeWithContentDescription(label).fetchSemanticsNode().boundsInRoot.width - 74f) <= 0.6f,
                "$label must keep the four-tab 74.dp slot",
            )
        }
    }

    @Test
    fun jellyTargetsAnnounceTheRealUnreadCount() {
        setJellyBar(itemCount = 5, trackWidthDp = 304, badgeCount = 250)
        compose.onNodeWithContentDescription("Sosyal, 250").assertExists()
        compose.onAllNodesWithContentDescription("Sosyal").assertCountEquals(0)
    }

    @Test
    fun zeroBadgeLeavesThePlainTabDescription() {
        setJellyBar(itemCount = 5, trackWidthDp = 304, badgeCount = 0)
        compose.onNodeWithContentDescription("Sosyal").assertExists()
        compose.onAllNodesWithContentDescription("Sosyal, 0").assertCountEquals(0)
    }

    @Test
    fun classicFiveItemBarKeeps48DpTargetsAndDrawsTheBadge() {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                NuvioTheme {
                    Box(Modifier.size(360.dp, 120.dp)) {
                        NuvioClassicNavigationBar {
                            fiveLabels.forEachIndexed { index, label ->
                                NavItem(
                                    selected = index == 0,
                                    onClick = {},
                                    icon = Icons.Filled.Home,
                                    contentDescription = label,
                                    badgeCount = if (label == "Sosyal") 250 else 0,
                                )
                            }
                        }
                    }
                }
            }
        }
        val bounds = compose.onNodeWithContentDescription("Sosyal, 250").fetchSemanticsNode().boundsInRoot
        assertTrue(bounds.width >= 48f, "classic target width was ${bounds.width}")
        assertTrue(bounds.height >= 48f, "classic target height was ${bounds.height}")
        assertTrue(bounds.width in 48f..64.6f, "classic five-tab slot outside 48..64.6 dp, was ${bounds.width}")
        compose.onNodeWithText("99+", useUnmergedTree = true).assertExists()
    }

    private fun setJellyBar(itemCount: Int, trackWidthDp: Int, badgeCount: Int = 0) {
        val items = fiveLabels.take(itemCount).mapIndexed { index, label ->
            FloatingNavigationItem(
                label = label,
                selected = index == 0,
                onClick = {},
                badgeCount = if (label == "Sosyal") badgeCount else 0,
            )
        }
        val motion = JellyMotion(0, itemCount).apply { resize(trackWidthDp.toFloat(), 64f, itemCount) }
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                NuvioTheme {
                    Box(Modifier.size(trackWidthDp.dp, 64.dp)) {
                        JellyTabTargets(items, 1f, motion, false, Modifier.matchParentSize())
                    }
                }
            }
        }
    }
}
