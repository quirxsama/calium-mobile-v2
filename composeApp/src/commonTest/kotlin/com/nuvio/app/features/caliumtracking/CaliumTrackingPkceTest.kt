package com.nuvio.app.features.caliumtracking

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CaliumTrackingPkceTest {
    @Test
    fun `verifier is 43 unreserved characters and challenge is base64url`() {
        val material = createCaliumPkceMaterial(
            verifierEntropy = ByteArray(32) { it.toByte() },
            sha256 = { ByteArray(32) { 0x2a } },
        )

        assertEquals("AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8", material.verifier)
        assertEquals(43, material.verifier.length)
        assertTrue(material.verifier.all { it.isLetterOrDigit() || it in "-._~" })
        assertEquals("KioqKioqKioqKioqKioqKioqKioqKioqKioqKioqKio", material.challenge)
        assertEquals(43, material.challenge.length)
        assertFalse('=' in material.challenge)
        assertFalse('+' in material.challenge)
        assertFalse('/' in material.challenge)
    }

    @Test
    fun `verifier entropy must be at least 32 bytes`() {
        val failed = try {
            createCaliumPkceMaterial(ByteArray(16), sha256 = { it })
            false
        } catch (_: IllegalArgumentException) {
            true
        }
        assertTrue(failed)
    }

    @Test
    fun `material toString redacts the verifier`() {
        val material = createCaliumPkceMaterial(
            verifierEntropy = ByteArray(32) { it.toByte() },
            sha256 = { ByteArray(32) { 0x2a } },
        )

        val rendered = material.toString()
        assertFalse(material.verifier in rendered)
        assertTrue("<redacted>" in rendered)
    }

    @Test
    fun `verifier validation rejects short and reserved values`() {
        assertTrue(isValidCaliumPkceVerifier("A".repeat(43)))
        assertFalse(isValidCaliumPkceVerifier("A".repeat(42)))
        assertFalse(isValidCaliumPkceVerifier("A".repeat(43) + "="))
        assertFalse(isValidCaliumPkceVerifier("A".repeat(43) + "/"))
    }
}
