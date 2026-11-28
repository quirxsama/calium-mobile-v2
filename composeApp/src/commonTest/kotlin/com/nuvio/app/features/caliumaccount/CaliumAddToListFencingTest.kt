package com.nuvio.app.features.caliumaccount

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CaliumAddToListFencingTest {
    @Test
    fun `sheet fence requires the same non-null Calium account`() {
        assertTrue(caliumAddToListAccountMatches("account-a", "account-a"))
        assertFalse(caliumAddToListAccountMatches("account-a", "account-b"))
        assertFalse(caliumAddToListAccountMatches(null, "account-a"))
        assertFalse(caliumAddToListAccountMatches("account-a", null))
    }
}
