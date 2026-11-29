package com.nuvio.app.core.calium

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The pool expiry is origin-specific and both values are pinned by measured/proven evidence:
 * 4 s for the direct fixture server (checkpoint 12 failure, checkpoint 13 fix) and 30 s for the
 * release edge (connection still alive after 30 s idle). Selecting them the wrong way round
 * either reintroduces the EOF failure or the post-pause handshake.
 */
class CaliumPoolSelectionHostTest {

    @Test
    fun `direct fixture origin keeps the proven four second expiry`() {
        val fixture = CaliumEnvironment.debugFixtureForEmulator()

        assertEquals(4L, caliumConnectionPoolKeepAliveSeconds(fixture))
    }

    @Test
    fun `loopback fixture origin also keeps the proven short expiry`() {
        val fixture = CaliumEnvironment.debugFixtureForLoopback()

        assertEquals(4L, caliumConnectionPoolKeepAliveSeconds(fixture))
    }

    @Test
    fun `release edge origin uses the measured thirty second expiry`() {
        val release = CaliumEnvironment.release(CaliumProductionEndpoint.API_ORIGIN)

        assertEquals(30L, caliumConnectionPoolKeepAliveSeconds(release))
    }
}
