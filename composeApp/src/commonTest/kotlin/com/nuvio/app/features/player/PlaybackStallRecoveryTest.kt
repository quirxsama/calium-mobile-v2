package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals

class PlaybackStallRecoveryTest {

    private fun recovery() = PlaybackStallRecovery()

    @Test
    fun reopensOnlyAfterTheThresholdOfFrozenBuffering() {
        val recovery = recovery()

        assertEquals(PlaybackStallDecision.None, recovery.observe(true, true, 90_000L, 0L))
        assertEquals(PlaybackStallDecision.None, recovery.observe(true, true, 90_000L, 7_000L))
        assertEquals(PlaybackStallDecision.Reopen, recovery.observe(true, true, 90_000L, 8_000L))
        assertEquals(1, recovery.attempts)
    }

    @Test
    fun attemptsAreBoundedAndExhaustionIsReportedOnce() {
        val recovery = recovery()

        assertEquals(PlaybackStallDecision.None, recovery.observe(true, true, 90_000L, 0L))
        assertEquals(PlaybackStallDecision.Reopen, recovery.observe(true, true, 90_000L, 8_000L))
        // Every attempt gets its own frozen-buffer window before it counts.
        assertEquals(PlaybackStallDecision.None, recovery.observe(true, true, 90_000L, 16_000L))
        assertEquals(PlaybackStallDecision.Reopen, recovery.observe(true, true, 90_000L, 24_000L))
        assertEquals(PlaybackStallDecision.None, recovery.observe(true, true, 90_000L, 32_000L))
        assertEquals(PlaybackStallDecision.Reopen, recovery.observe(true, true, 90_000L, 40_000L))
        assertEquals(3, recovery.attempts)

        assertEquals(PlaybackStallDecision.None, recovery.observe(true, true, 90_000L, 48_000L))
        assertEquals(PlaybackStallDecision.Exhausted, recovery.observe(true, true, 90_000L, 56_000L))
        assertEquals(PlaybackStallDecision.None, recovery.observe(true, true, 90_000L, 64_000L))
        assertEquals(3, recovery.attempts)
    }

    @Test
    fun movingPlaybackRestartsTheFrozenWindow() {
        val recovery = recovery()

        assertEquals(PlaybackStallDecision.None, recovery.observe(true, true, 90_000L, 0L))
        assertEquals(PlaybackStallDecision.None, recovery.observe(true, true, 90_000L, 5_000L))
        // Playback resumed: the next buffer window is normal again.
        assertEquals(PlaybackStallDecision.None, recovery.observe(true, true, 95_000L, 6_000L))
        assertEquals(PlaybackStallDecision.None, recovery.observe(true, true, 95_000L, 13_000L))
        assertEquals(PlaybackStallDecision.None, recovery.observe(true, true, 95_000L, 20_000L))
        assertEquals(PlaybackStallDecision.Reopen, recovery.observe(true, true, 95_000L, 21_000L))
    }

    @Test
    fun leavingTheBufferingStateClearsTheWindowWithoutRefundingAttempts() {
        val recovery = recovery()

        assertEquals(PlaybackStallDecision.None, recovery.observe(true, true, 90_000L, 0L))
        assertEquals(PlaybackStallDecision.Reopen, recovery.observe(true, true, 90_000L, 8_000L))
        assertEquals(1, recovery.attempts)

        assertEquals(PlaybackStallDecision.None, recovery.observe(true, false, 90_000L, 9_000L))
        assertEquals(PlaybackStallDecision.None, recovery.observe(true, true, 90_000L, 10_000L))
        assertEquals(PlaybackStallDecision.Reopen, recovery.observe(true, true, 90_000L, 18_000L))
        assertEquals(2, recovery.attempts)
    }

    @Test
    fun ineligiblePlaybackNeverTriggersAndSourceResetRestoresTheBudget() {
        val recovery = recovery()

        assertEquals(PlaybackStallDecision.None, recovery.observe(false, true, 90_000L, 0L))
        assertEquals(PlaybackStallDecision.None, recovery.observe(false, true, 90_000L, 60_000L))
        assertEquals(0, recovery.attempts)

        assertEquals(PlaybackStallDecision.None, recovery.observe(true, true, 90_000L, 61_000L))
        assertEquals(PlaybackStallDecision.Reopen, recovery.observe(true, true, 90_000L, 69_000L))
        recovery.resetAttempts()
        assertEquals(0, recovery.attempts)
    }

    @Test
    fun onlyPlainNetworkSourcesAreReopenable() {
        assertEquals(true, isReopenableNetworkSource("https://example.com/video.m3u8"))
        assertEquals(true, isReopenableNetworkSource("http://127.0.0.1:8123/video.mp4"))
        assertEquals(false, isReopenableNetworkSource("file:///data/user/0/app/file.mp4"))
        assertEquals(false, isReopenableNetworkSource("/data/user/0/app/file.mp4"))
        assertEquals(false, isReopenableNetworkSource("torrent://abc?index=0"))
        assertEquals(false, isReopenableNetworkSource(null))
    }
}
