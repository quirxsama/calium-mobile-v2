package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals

class PlayerRoomTimeUnitsTest {

    @Test
    fun millisecondsBecomeSecondsWithoutChangingTheValue() {
        assertEquals(90.0, positionMsToRoomSeconds(90_000L))
        assertEquals(0.0, positionMsToRoomSeconds(-5_000L))
        assertEquals(0.0, positionMsToRoomSeconds(0L))
        assertEquals(12.345, positionMsToRoomSeconds(12_345L), absoluteTolerance = 1e-9)
    }

    @Test
    fun secondsBecomeMillisecondsWithRounding() {
        assertEquals(90_000L, roomSecondsToPositionMs(90.0))
        assertEquals(12_345L, roomSecondsToPositionMs(12.3446))
        assertEquals(0L, roomSecondsToPositionMs(-1.0))
        assertEquals(0L, roomSecondsToPositionMs(Double.NaN))
        assertEquals(0L, roomSecondsToPositionMs(Double.POSITIVE_INFINITY))
    }

    @Test
    fun roundTripIsStableAtPlayerPrecision() {
        val originalMs = 123_456L
        assertEquals(originalMs, roomSecondsToPositionMs(positionMsToRoomSeconds(originalMs)))
    }
}
