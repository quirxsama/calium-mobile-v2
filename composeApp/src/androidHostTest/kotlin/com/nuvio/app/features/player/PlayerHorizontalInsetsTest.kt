package com.nuvio.app.features.player

import android.app.Application
import android.graphics.Insets
import android.view.View
import android.view.WindowInsets
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.LayoutDirection
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w640dp-h360dp-land")
class PlayerHorizontalInsetsTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var playerView: View
    private var measuredInsets = 0 to 0

    private fun showPlayerInsets(layoutDirection: LayoutDirection = LayoutDirection.Ltr) {
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
                val view = LocalView.current
                val density = LocalDensity.current
                val insets = playerHorizontalSafeInsets()
                SideEffect {
                    playerView = view
                    measuredInsets = with(density) { insets.start.roundToPx() to insets.end.roundToPx() }
                }
            }
        }
    }

    private fun dispatchInsets(cutout: Insets, mandatory: Insets = Insets.NONE) {
        compose.runOnIdle {
            playerView.dispatchApplyWindowInsets(
                WindowInsets.Builder()
                    .setInsets(WindowInsets.Type.systemGestures(), Insets.of(78, 0, 78, 0))
                    .setInsets(WindowInsets.Type.displayCutout(), cutout)
                    .setInsets(WindowInsets.Type.mandatorySystemGestures(), mandatory)
                    .build(),
            )
        }
    }

    @Test
    fun backSwipeInsetDoesNotShrinkHudButCutoutsAndMandatoryInsetsStillDo() {
        showPlayerInsets()
        dispatchInsets(Insets.of(126, 0, 0, 0))
        compose.runOnIdle { assertEquals(126 to 0, measuredInsets) }
        dispatchInsets(Insets.NONE)
        compose.runOnIdle { assertEquals(0 to 0, measuredInsets) }
        dispatchInsets(Insets.of(0, 0, 126, 0), mandatory = Insets.of(24, 0, 0, 0))
        compose.runOnIdle { assertEquals(24 to 126, measuredInsets) }
    }

    @Test
    fun rightEdgeCutoutIsStartInRtl() {
        showPlayerInsets(LayoutDirection.Rtl)
        dispatchInsets(Insets.of(0, 0, 126, 0))
        compose.runOnIdle { assertEquals(126 to 0, measuredInsets) }
    }
}
