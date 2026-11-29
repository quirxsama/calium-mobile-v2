package com.nuvio.app.features.player

import com.nuvio.app.navigation.CaliumRoomCreateRoute
import com.nuvio.app.navigation.CaliumRoomRoute
import com.nuvio.app.navigation.DetailRoute
import com.nuvio.app.navigation.PartyRoute
import com.nuvio.app.navigation.PlayerRoute
import com.nuvio.app.navigation.SettingsPageRoute
import com.nuvio.app.navigation.StreamRoute
import com.nuvio.app.navigation.TabsRoute
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlaybackOrientationPolicyTest {
    @Test
    fun playerRouteOwnsLandscape() {
        assertTrue(PlayerRoute(launchId = 1).keepsPlaybackLandscape(listOf(PlayerRoute(launchId = 1))))
    }

    @Test
    fun streamListOpenedFromDetailsKeepsPortrait() {
        val backStack = listOf(
            TabsRoute,
            DetailRoute(type = "series", id = "example"),
            StreamRoute(launchId = 2),
        )
        assertFalse(StreamRoute(launchId = 2).keepsPlaybackLandscape(backStack))
    }

    @Test
    fun roomCreatedFromPlayerKeepsLandscapeAcrossLobbyAndSourceChooser() {
        val backStack = listOf(
            TabsRoute,
            PlayerRoute(launchId = 3),
            CaliumRoomCreateRoute(launchId = 4),
        )
        assertTrue(CaliumRoomCreateRoute(launchId = 4).keepsPlaybackLandscape(backStack))
        assertTrue(
            StreamRoute(launchId = 5).keepsPlaybackLandscape(
                backStack + StreamRoute(launchId = 5),
            ),
        )
    }

    @Test
    fun roomOpenedFromSocialKeepsPortrait() {
        val backStack = listOf(TabsRoute, CaliumRoomRoute(code = "ABC123"))
        assertFalse(CaliumRoomRoute(code = "ABC123").keepsPlaybackLandscape(backStack))
    }

    @Test
    fun shellDestinationOverPlayerDoesNotKeepLandscape() {
        val backStack = listOf(
            TabsRoute,
            PlayerRoute(launchId = 6),
            SettingsPageRoute(pageName = "Account", title = "Account"),
        )
        assertFalse(
            SettingsPageRoute(pageName = "Account", title = "Account")
                .keepsPlaybackLandscape(backStack),
        )
    }

    @Test
    fun hostedPartyRouteFromPlayerKeepsLandscape() {
        val backStack = listOf(TabsRoute, PlayerRoute(launchId = 7), PartyRoute(code = "ABCD"))
        assertTrue(PartyRoute(code = "ABCD").keepsPlaybackLandscape(backStack))
    }
}
