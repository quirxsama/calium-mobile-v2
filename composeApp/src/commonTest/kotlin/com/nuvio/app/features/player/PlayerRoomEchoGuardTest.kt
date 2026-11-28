package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlayerRoomEchoGuardTest {

    @Test
    fun localChangesArePublishedOutsideRemoteEffectsOnly() {
        val guard = PlayerRoomEchoGuard()

        assertTrue(guard.shouldPublishLocalChange())
        guard.whileApplyingRemote {
            assertTrue(guard.isApplyingRemoteEffect)
            assertFalse(guard.shouldPublishLocalChange())
        }
        assertFalse(guard.isApplyingRemoteEffect)
        assertTrue(guard.shouldPublishLocalChange())
    }

    @Test
    fun nestedRemoteEffectsKeepSuppressionUntilTheOutermostReturns() {
        val guard = PlayerRoomEchoGuard()

        guard.whileApplyingRemote {
            guard.whileApplyingRemote {
                assertFalse(guard.shouldPublishLocalChange())
            }
            assertFalse(guard.shouldPublishLocalChange())
        }
        assertTrue(guard.shouldPublishLocalChange())
    }

    @Test
    fun aThrowingRemoteEffectStillRestoresPublishing() {
        val guard = PlayerRoomEchoGuard()

        runCatching {
            guard.whileApplyingRemote<Unit> {
                throw IllegalStateException("boom")
            }
        }

        assertEquals(false, guard.isApplyingRemoteEffect)
        assertTrue(guard.shouldPublishLocalChange())
    }
}
