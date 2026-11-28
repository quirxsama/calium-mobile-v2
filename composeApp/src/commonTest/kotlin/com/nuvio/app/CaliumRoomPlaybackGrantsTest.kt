package com.nuvio.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Route/account/room rules for room playback authority.
 *
 * The regression these tests pin: an ordinary playback of the same episode must never inherit
 * room control just because it shares the canonical video id.
 */
class CaliumRoomPlaybackGrantsTest {

    private val video = "calium:123:1:4"

    @Test
    fun preparedLaunchKeepsRoomAuthorityAcrossChooserAndReload() {
        val grants = prepared()

        assertEquals(7L, grants.validGrant(7L, video, "user-1", "room-a")?.launchId)
        // Reading does not consume the grant: the stream chooser, cached retry and player reload
        // all read the same launch.
        assertEquals(7L, grants.validGrant(7L, video, "user-1", "room-a")?.launchId)
    }

    @Test
    fun anotherLaunchOfTheSameEpisodeGetsNoAuthority() {
        val grants = prepared()

        assertNull(grants.validGrant(8L, video, "user-1", "room-a"))
    }

    @Test
    fun grantDiesWhenTheRoomIsGoneOrReplaced() {
        val grants = prepared()

        assertNull(grants.validGrant(7L, video, "user-1", currentRoomId = null))
        assertNull(grants.validGrant(7L, video, "user-1", currentRoomId = "room-b"))
    }

    @Test
    fun grantDiesWhenTheAccountChanges() {
        val grants = prepared()

        assertNull(grants.validGrant(7L, video, accountKey = "user-2", currentRoomId = "room-a"))
        assertNull(grants.validGrant(7L, video, accountKey = null, currentRoomId = "room-a"))
    }

    @Test
    fun grantRequiresThePreparedVideo() {
        val grants = prepared()

        assertNull(grants.validGrant(7L, "calium:123:1:5", "user-1", "room-a"))
    }

    @Test
    fun prepareFailsOutsideTheJoinedRoomAndForGuests() {
        val grants = CaliumRoomPlaybackGrants()

        assertFalse(grants.prepare(7L, "room-a", "user-1", video, currentRoomId = null))
        assertFalse(grants.prepare(7L, "room-a", "user-1", video, currentRoomId = "room-b"))
        assertFalse(grants.prepare(7L, "room-a", null, video, currentRoomId = "room-a"))
        assertFalse(
            grants.prepare(7L, roomId = null, accountKey = "user-1", videoId = video, currentRoomId = "room-a"),
        )
        assertFalse(grants.prepare(7L, "room-a", "user-1", videoId = "  ", currentRoomId = "room-a"))
    }

    @Test
    fun clearRevokesTheGrant() {
        val grants = prepared()

        grants.clear()

        assertNull(grants.validGrant(7L, video, "user-1", "room-a"))
    }

    private fun prepared(): CaliumRoomPlaybackGrants = CaliumRoomPlaybackGrants().also { grants ->
        assertTrue(
            grants.prepare(
                launchId = 7L,
                roomId = "room-a",
                accountKey = "user-1",
                videoId = video,
                currentRoomId = "room-a",
            ),
        )
    }
}
