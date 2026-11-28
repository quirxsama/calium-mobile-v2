package com.nuvio.app.features.caliumtracking

import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * RFC 7636 Appendix B vector for the S256 challenge. This is the same digest the backend
 * verifies in `validVerifier`, so a regression here would make every mobile exchange fail.
 */
class CaliumPkceJvmTest {
    @Test
    fun `S256 challenge matches the RFC 7636 vector`() {
        val verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"
        val challenge = createCaliumPkceChallenge(verifier) { value ->
            MessageDigest.getInstance("SHA-256").digest(value)
        }

        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", challenge)
    }
}
