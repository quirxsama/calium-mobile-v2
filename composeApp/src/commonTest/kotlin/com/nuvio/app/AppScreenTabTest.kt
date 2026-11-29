package com.nuvio.app

import kotlin.test.Test
import kotlin.test.assertEquals

class AppScreenTabTest {

    @Test
    fun socialIsTheFifthPeerRootTabBetweenLibraryAndSettings() {
        assertEquals(
            listOf("Home", "Search", "Library", "Social", "Settings"),
            AppScreenTab.entries.map { it.name },
        )
    }

    @Test
    fun socialNameAndNativeTabRoundTrip() {
        assertEquals(AppScreenTab.Social, AppScreenTab.fromName("social"))
        AppScreenTab.entries.forEach { tab ->
            assertEquals(tab, AppScreenTab.fromName(tab.name))
            assertEquals(tab, tab.toNativeNavigationTab().toAppScreenTab())
        }
    }
}
