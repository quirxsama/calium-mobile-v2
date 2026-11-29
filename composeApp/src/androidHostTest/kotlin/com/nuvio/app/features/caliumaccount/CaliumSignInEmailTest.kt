package com.nuvio.app.features.caliumaccount

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The Calium login API resolves by email, so the sign-in form accepts an email only.
 * These cases pin the identifier gate the inline hint and the submit button share.
 */
class CaliumSignInEmailTest {
    @Test
    fun emailIdentifierIsAccepted() {
        assertTrue(caliumSignInEmailAccepted("qa_953449181_a@example.invalid"))
    }

    @Test
    fun surroundingWhitespaceDoesNotRejectAnEmail() {
        assertTrue(caliumSignInEmailAccepted("  qa_953449181_a@example.invalid  "))
    }

    @Test
    fun usernameIsRejected() {
        assertFalse(caliumSignInEmailAccepted("qa_953449181_a"))
    }

    @Test
    fun blankInputIsRejected() {
        assertFalse(caliumSignInEmailAccepted(""))
        assertFalse(caliumSignInEmailAccepted("   "))
    }
}
