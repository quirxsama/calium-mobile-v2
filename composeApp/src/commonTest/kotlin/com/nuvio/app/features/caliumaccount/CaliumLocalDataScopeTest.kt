package com.nuvio.app.features.caliumaccount

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CaliumLocalDataScopeTest {

    private fun user(id: String) = CaliumAccountUser(id = id, username = id)

    private fun signedIn(id: String, offline: Boolean = false) = CaliumAccountState(
        status = CaliumSessionStatus.SignedIn,
        user = user(id),
        offline = offline,
    )

    @Test
    fun `guest keeps legacy keys and each account gets its own namespace`() {
        CaliumLocalDataScope.reset()
        assertEquals("library_payload_1", CaliumLocalDataScope.scopedKey("library_payload_1"))

        assertTrue(CaliumLocalDataScope.updateFrom(signedIn("alice")))
        val alicePrefix = CaliumLocalDataScope.prefix()
        assertEquals("calium_account_alice_library_payload_1", CaliumLocalDataScope.scopedKey("library_payload_1"))

        assertTrue(CaliumLocalDataScope.updateFrom(signedIn("bob")))
        assertNotEquals(alicePrefix, CaliumLocalDataScope.prefix())
        assertEquals("calium_account_bob_library_payload_1", CaliumLocalDataScope.scopedKey("library_payload_1"))

        assertTrue(CaliumLocalDataScope.updateFrom(CaliumAccountState(status = CaliumSessionStatus.SignedOut)))
        assertNull(CaliumLocalDataScope.prefix())
        assertEquals("library_payload_1", CaliumLocalDataScope.scopedKey("library_payload_1"))
    }

    @Test
    fun `same account state changes do not reload repositories`() {
        CaliumLocalDataScope.reset()
        assertTrue(CaliumLocalDataScope.updateFrom(signedIn("alice")))
        val prefix = CaliumLocalDataScope.prefix()

        assertFalse(CaliumLocalDataScope.updateFrom(signedIn("alice", offline = true)))

        assertEquals(prefix, CaliumLocalDataScope.prefix())
    }

    @Test
    fun `expired keeps the stored account namespace`() {
        CaliumLocalDataScope.reset()
        CaliumLocalDataScope.updateFrom(signedIn("alice"))
        val prefix = CaliumLocalDataScope.prefix()

        assertFalse(
            CaliumLocalDataScope.updateFrom(
                CaliumAccountState(
                    status = CaliumSessionStatus.Expired,
                    user = user("alice"),
                    offline = true,
                ),
            ),
        )

        assertEquals(prefix, CaliumLocalDataScope.prefix())
    }

    @Test
    fun `old and current account keys never collide across a switch`() {
        CaliumLocalDataScope.reset()
        CaliumLocalDataScope.updateFrom(signedIn("alice"))
        val aliceLibrary = CaliumLocalDataScope.scopedKey("library_payload_1")
        val aliceProgress = CaliumLocalDataScope.scopedKey("watch_progress_payload_1")

        CaliumLocalDataScope.updateFrom(signedIn("bob"))
        val bobLibrary = CaliumLocalDataScope.scopedKey("library_payload_1")
        val bobProgress = CaliumLocalDataScope.scopedKey("watch_progress_payload_1")

        assertNotEquals(aliceLibrary, bobLibrary)
        assertNotEquals(aliceProgress, bobProgress)
        assertEquals(aliceLibrary, CaliumLocalDataScope.scopedKey("library_payload_1", "calium_account_alice_"))
        assertEquals(aliceProgress, CaliumLocalDataScope.scopedKey("watch_progress_payload_1", "calium_account_alice_"))

        CaliumLocalDataScope.updateFrom(CaliumAccountState(status = CaliumSessionStatus.SignedOut))
        assertEquals("library_payload_1", CaliumLocalDataScope.scopedKey("library_payload_1"))
        assertEquals("watch_progress_payload_1", CaliumLocalDataScope.scopedKey("watch_progress_payload_1"))
    }

    @Test
    fun `captured prefix still targets the old account after the state flips`() {
        CaliumLocalDataScope.reset()
        CaliumLocalDataScope.updateFrom(signedIn("alice"))
        val captured = CaliumLocalDataScope.prefix()

        CaliumLocalDataScope.updateFrom(CaliumAccountState(status = CaliumSessionStatus.SignedOut))

        assertEquals(
            "calium_account_alice_watched_payload_1",
            CaliumLocalDataScope.scopedKey("watched_payload_1", captured),
        )
        assertEquals("watched_payload_1", CaliumLocalDataScope.scopedKey("watched_payload_1"))
    }
}
