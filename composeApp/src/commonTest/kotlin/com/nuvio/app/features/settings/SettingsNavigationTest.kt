package com.nuvio.app.features.settings

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SettingsNavigationTest {
    @Test
    fun layoutChildrenReturnToLayout() {
        listOf(
            SettingsPage.Homescreen,
            SettingsPage.MetaScreen,
            SettingsPage.ContinueWatching,
            SettingsPage.PosterCustomization,
            SettingsPage.Streams,
        ).forEach { page ->
            assertEquals(SettingsPage.Layout, page.previousPage())
            assertEquals(SettingsCategory.Look, page.category)
        }
        assertEquals(SettingsPage.Root, SettingsPage.Layout.previousPage())
    }

    @Test
    fun playbackChildrenReturnToPlaybackInTheWatchGroup() {
        PlaybackSection.entries.forEach { section ->
            assertEquals(SettingsPage.Playback, section.page.previousPage())
            assertEquals(SettingsCategory.Watch, section.page.category)
        }
        assertEquals(SettingsPage.Root, SettingsPage.Playback.previousPage())
    }

    @Test
    fun bufferOptionsFollowThePlatformAndShell() {
        val android = visiblePlaybackSections(ios = false, p2pVisible = true)
        val ios = visiblePlaybackSections(ios = true, p2pVisible = true)
        assertTrue(PlaybackSection.Buffer in android)
        assertFalse(PlaybackSection.Buffer in ios)
        // Calium resolves sources itself: add-on stream selection and P2P pages are not offered.
        assertFalse(PlaybackSection.StreamSelection in android)
        assertFalse(PlaybackSection.P2p in android)
        assertTrue(PlaybackSection.Interface in android)
        assertTrue(PlaybackSection.Interface in ios)
    }

    @Test
    fun nonCaliumShellKeepsStreamSelectionAndP2p() {
        val sections = visiblePlaybackSections(ios = false, p2pVisible = true, calium = false)
        assertTrue(PlaybackSection.StreamSelection in sections)
        assertTrue(PlaybackSection.P2p in sections)
        assertFalse(
            PlaybackSection.P2p in
                visiblePlaybackSections(ios = false, p2pVisible = false, calium = false),
        )
    }

    @Test
    fun oldTabletCategoriesRestoreToTheirNewGroups() {
        assertEquals(SettingsCategory.You, settingsCategoryForName("Account"))
        assertEquals(SettingsCategory.Look, settingsCategoryForName("General"))
        assertEquals(SettingsCategory.System, settingsCategoryForName("About"))
        assertEquals(SettingsCategory.System, settingsCategoryForName("Advanced"))
        assertEquals(SettingsCategory.Services, settingsCategoryForName("Services"))
        assertEquals(SettingsCategory.Look, settingsCategoryForName("unknown"))
    }
}
