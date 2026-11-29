package com.nuvio.app.features.player

import androidx.compose.ui.graphics.Color
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * The default Calium subtitle appearance must match the original Flutter player for every
 * attribute the Compose overlay can express, and user changes must remain authoritative.
 */
class CaliumSubtitleStyleTest {

    @Test
    fun defaultsMatchTheOriginalFlutterPlayerForSupportedAttributes() {
        val style = CaliumDefaultSubtitleStyle

        assertEquals(Color.White, style.textColor)
        assertEquals(Color(0xBB000000), style.backgroundColor)
        assertFalse(style.outlineEnabled)
        assertFalse(style.bold)
        assertEquals(600, style.appearance.fontWeight) // Flutter w600, rendered exactly.
        assertEquals(40, style.fontSizeSp)
        assertEquals("default", style.appearance.fontId)
        assertEquals(0, style.appearance.backgroundRadius)
        assertFalse(style.appearance.shadowEnabled)
    }

    @Test
    fun behaviourTogglesDoNotChangeTheVisualSignature() {
        val style = CaliumDefaultSubtitleStyle
        val withBehaviourChanges = style.copy(
            stripSdh = true,
            useForcedSubtitles = false,
            showOnlyPreferredLanguages = true,
        )

        assertEquals(style.visualSignature(), withBehaviourChanges.visualSignature())
        assertEquals(style.fontSizeSp, withBehaviourChanges.fontSizeSp)
    }

    @Test
    fun aUserVisualChangeIsDetectedAndKept() {
        val style = CaliumDefaultSubtitleStyle
        val custom = style.copy(fontSizeSp = 22, textColor = Color.Yellow)

        assertNotEquals(style.visualSignature(), custom.visualSignature())
        assertEquals(22, custom.fontSizeSp)
        assertEquals(Color.Yellow, custom.textColor)
    }

    @Test
    fun caliumDefaultBuilderOnlyReplacesBehaviourToggles() {
        val style = caliumDefaultSubtitleStyle(
            stripSdh = true,
            useForcedSubtitles = false,
            showOnlyPreferredLanguages = true,
        )

        assertEquals(CaliumDefaultSubtitleStyle.visualSignature(), style.visualSignature())
        assertTrue(style.stripSdh)
        assertFalse(style.useForcedSubtitles)
        assertTrue(style.showOnlyPreferredLanguages)
    }

    @Test
    fun storedCustomisationWinsAndLegacyProfilesAreInferred() {
        val default = SubtitleStyleState.DEFAULT
        val custom = default.copy(fontSizeSp = 26)

        assertFalse(inferSubtitleStyleCustomized(storedCustomized = null, storedStyle = default))
        assertTrue(inferSubtitleStyleCustomized(storedCustomized = null, storedStyle = custom))
        assertTrue(inferSubtitleStyleCustomized(storedCustomized = true, storedStyle = default))
        assertFalse(inferSubtitleStyleCustomized(storedCustomized = false, storedStyle = custom))
    }

    @Test
    fun caliumDefaultOnlyAppliesToTheCaliumShellWithoutACustomChoice() {
        assertTrue(useCaliumDefaultSubtitleStyle(caliumShellEnabled = true, customized = false))
        assertFalse(useCaliumDefaultSubtitleStyle(caliumShellEnabled = true, customized = true))
        assertFalse(useCaliumDefaultSubtitleStyle(caliumShellEnabled = false, customized = false))
    }
}
