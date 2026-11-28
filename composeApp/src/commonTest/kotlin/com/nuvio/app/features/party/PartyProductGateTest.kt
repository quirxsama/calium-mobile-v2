package com.nuvio.app.features.party

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PartyProductGateTest {

    @Test
    fun `Calium product keeps the hosted watch party closed`() {
        assertFalse(
            isHostedPartyAvailable(
                caliumSessionEnabled = true,
                serverCapability = true,
                enabled = true,
            ),
        )
    }

    @Test
    fun `upstream product still follows server capability and enabled state`() {
        assertTrue(
            isHostedPartyAvailable(
                caliumSessionEnabled = false,
                serverCapability = true,
                enabled = true,
            ),
        )
        assertFalse(
            isHostedPartyAvailable(
                caliumSessionEnabled = false,
                serverCapability = false,
                enabled = true,
            ),
        )
        assertFalse(
            isHostedPartyAvailable(
                caliumSessionEnabled = false,
                serverCapability = true,
                enabled = false,
            ),
        )
    }
}
