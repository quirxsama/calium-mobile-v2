package com.nuvio.app

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Transport authority for one room-bound player session.
 *
 * Pins the regression where a closed room left `canControlPlayback` false, and the follow-up
 * leak where a retained session could re-acquire host authority after a later room was joined.
 */
class CaliumRoomSessionAuthorityTest {

    private val owningRoom = "room-a"

    @Test
    fun guestCannotControlWhileTheRoomIsJoined() {
        assertFalse(canControlRoomPlayback(owningRoom, currentRoomId = owningRoom, isHost = false))
    }

    @Test
    fun hostControlsWhileTheRoomIsJoined() {
        assertTrue(canControlRoomPlayback(owningRoom, currentRoomId = owningRoom, isHost = true))
    }

    @Test
    fun guestRegainsLocalControlAfterTheRoomCloses() {
        // No room left: the session is no longer authoritative, so ordinary local controls return.
        assertTrue(canControlRoomPlayback(owningRoom, currentRoomId = null, isHost = false))
    }

    @Test
    fun retainedSessionReleasesControlInALaterRoom() {
        // A different room is held by the repository: the old session must not look authoritative.
        assertTrue(canControlRoomPlayback(owningRoom, currentRoomId = "room-b", isHost = true))
    }

    @Test
    fun retainedSessionNeverPublishesIntoALaterRoom() {
        assertTrue(isRoomSessionLane(owningRoom, currentRoomId = owningRoom))
        assertTrue(isRoomSessionLane(owningRoom, currentRoomId = null))
        assertFalse(isRoomSessionLane(owningRoom, currentRoomId = "room-b"))
    }
}
