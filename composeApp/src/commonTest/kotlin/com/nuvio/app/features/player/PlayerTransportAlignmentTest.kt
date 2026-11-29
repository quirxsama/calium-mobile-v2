package com.nuvio.app.features.player

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlin.test.Test
import kotlin.test.assertEquals

class PlayerTransportAlignmentTest {
    @Test
    fun centersInPlaybackPaneDespiteSixtyOnePixelInsetDifference() {
        val alignment = PlayerTransportAlignment(startInsetPx = 100, endInsetPx = 39)
        // A 1568 px pane still centers at 784 px after its safe area loses 139 px.
        val row = IntSize(480, 64)
        val safeArea = IntSize(1429, 724)

        assertEquals(IntOffset(444, 330), alignment.align(row, safeArea, LayoutDirection.Ltr))
        assertEquals(IntOffset(505, 330), alignment.align(row, safeArea, LayoutDirection.Rtl))
    }

    @Test
    fun clampsTheWholeRowAtEitherSafeEdge() {
        val alignment = PlayerTransportAlignment(startInsetPx = 220, endInsetPx = 20)
        val row = IntSize(300, 64)
        val safeArea = IntSize(360, 360)

        assertEquals(IntOffset(0, 148), alignment.align(row, safeArea, LayoutDirection.Ltr))
        assertEquals(IntOffset(60, 148), alignment.align(row, safeArea, LayoutDirection.Rtl))
    }
}
