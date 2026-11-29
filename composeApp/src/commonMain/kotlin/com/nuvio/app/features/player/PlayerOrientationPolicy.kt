package com.nuvio.app.features.player

import androidx.navigation3.runtime.NavKey
import com.nuvio.app.navigation.AppRoute
import com.nuvio.app.navigation.CaliumRoomCreateRoute
import com.nuvio.app.navigation.CaliumRoomRoute
import com.nuvio.app.navigation.PartyRoute
import com.nuvio.app.navigation.PlayerRoute
import com.nuvio.app.navigation.StreamRoute

/**
 * True when the current top route still belongs to a playback flow that started in the player.
 *
 * A room is pushed over the player rather than replacing it, so the player entry stays in the
 * back stack while the room lobby or its source chooser is visible. The shell must keep the
 * landscape request alive for those routes: releasing it as soon as the player stops composing
 * rotates the room lobby to portrait and rotates back for Watch. Routes opened from the shell
 * (Social rooms, a source list opened from Details) have no player ancestor and keep portrait.
 */
internal fun AppRoute?.keepsPlaybackLandscape(backStack: List<NavKey>): Boolean {
    if (this is PlayerRoute) return true
    if (this !is StreamRoute &&
        this !is PartyRoute &&
        this !is CaliumRoomRoute &&
        this !is CaliumRoomCreateRoute
    ) {
        return false
    }
    return backStack.any { it is PlayerRoute }
}
