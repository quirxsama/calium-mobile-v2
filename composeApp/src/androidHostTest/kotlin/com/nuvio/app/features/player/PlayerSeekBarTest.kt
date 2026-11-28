package com.nuvio.app.features.player

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioTheme
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.player_seek_position
import org.jetbrains.compose.resources.stringResource
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The legacy layout seek bar must report the position the finger released on, not the last composed one. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w640dp-h360dp-land")
class PlayerSeekBarTest {
    @get:Rule
    val compose = createComposeRule()

    private val changes = mutableListOf<Long>()
    private val finished = mutableListOf<Long>()
    private var seekBarDescription = ""

    private fun showSeekBar(durationMs: Long = 100_000L, displayedPositionMs: Long = 10_000L) {
        compose.setContent {
            NuvioTheme {
                seekBarDescription = stringResource(Res.string.player_seek_position)
                Box(Modifier.size(480.dp, 120.dp)) {
                    PlayerSeekBar(
                        durationMs = durationMs,
                        displayedPositionMs = displayedPositionMs,
                        metrics = PlayerLayoutMetrics.fromWidth(800.dp),
                        onScrubChange = { changes += it },
                        onScrubFinished = { finished += it },
                    )
                }
            }
        }
    }

    private fun seekBar() = compose.onNodeWithContentDescription(seekBarDescription)

    @Test
    fun singleTapFinishesOnTheTappedPosition() {
        showSeekBar()
        seekBar().performTouchInput { click(Offset(width * 0.75f, centerY)) }
        compose.runOnIdle {
            assertEquals(1, finished.size)
            val target = finished.single()
            assertTrue(target in 60_000L..90_000L, "expected a seek near 75000 ms, got $target")
        }
    }

    @Test
    fun finishingReportsTheScrubbedPositionInsteadOfTheDisplayedOne() {
        showSeekBar()
        seekBar().performSemanticsAction(SemanticsActions.SetProgress) { it(75_000f) }
        compose.runOnIdle {
            assertEquals(75_000L, changes.single())
            assertEquals(75_000L, finished.single())
        }
    }

    @Test
    fun eachGestureReportsItsOwnTarget() {
        showSeekBar()
        seekBar().performSemanticsAction(SemanticsActions.SetProgress) { it(80_000f) }
        compose.runOnIdle { assertEquals(listOf(80_000L), finished) }
        seekBar().performSemanticsAction(SemanticsActions.SetProgress) { it(25_000f) }
        compose.runOnIdle { assertEquals(listOf(80_000L, 25_000L), finished) }
    }
}
