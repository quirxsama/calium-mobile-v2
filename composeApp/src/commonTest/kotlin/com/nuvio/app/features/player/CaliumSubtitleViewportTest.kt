package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The Calium default subtitle size must follow the original `media_kit_video` viewport factor,
 * and the Turkish default language must never override an explicit choice.
 */
class CaliumSubtitleViewportTest {

    @Test
    fun phoneViewportShrinksTheReferenceSizeLikeTheOriginalSubtitleView() {
        // Typical phone in either orientation: ~393 x 873 logical pixels.
        val scale = caliumSubtitleViewportScale(widthDp = 393f, heightDp = 873f)

        assertEquals(0.4067f, scale, 0.002f)
        assertEquals(
            16,
            CaliumDefaultSubtitleStyle.withCaliumViewportScale(enabled = true, viewportScale = scale).fontSizeSp,
        )
    }

    @Test
    fun referenceAndLargerSurfacesKeepTheFullSize() {
        assertEquals(1f, caliumSubtitleViewportScale(1920f, 1080f), 0.0001f)
        assertEquals(1f, caliumSubtitleViewportScale(2560f, 1440f), 0.0001f)
        assertEquals(
            CaliumDefaultSubtitleStyle.fontSizeSp,
            CaliumDefaultSubtitleStyle.withCaliumViewportScale(enabled = true, viewportScale = 1f).fontSizeSp,
        )
    }

    @Test
    fun unknownSizeFallsBackToTheReferenceSize() {
        assertEquals(1f, caliumSubtitleViewportScale(0f, 0f))
        assertEquals(1f, caliumSubtitleViewportScale(-1f, 500f))
    }

    @Test
    fun customisedStylesAreNeverRescaled() {
        val custom = CaliumDefaultSubtitleStyle.copy(fontSizeSp = 28)

        assertEquals(
            custom,
            custom.withCaliumViewportScale(enabled = false, viewportScale = 0.4f, fontScale = 1.3f),
        )
    }

    @Test
    fun referenceSizeIgnoresThePlatformFontScaleLikeTheOriginal() {
        val scaled = CaliumDefaultSubtitleStyle.withCaliumViewportScale(
            enabled = true,
            viewportScale = caliumSubtitleViewportScale(393f, 873f),
            fontScale = 1.3f,
        )

        // 40 * 0.4067 / 1.3 = 12.5 -> 13 sp; at font scale 1.3 that renders ~16.9 dp.
        assertEquals(13, scaled.fontSizeSp)
        assertEquals(16.9f, scaled.fontSizeSp * 1.3f, 0.5f)
    }

    @Test
    fun veryLargeFontScaleKeepsALegibilityFloor() {
        val scaled = CaliumDefaultSubtitleStyle.withCaliumViewportScale(
            enabled = true,
            viewportScale = 0.4067f,
            fontScale = 2f,
        )

        // 16.3 / 2 = 8.1 sp, raised to the control's 12 sp minimum.
        assertEquals(subtitleFontSizeRangeSp.first, scaled.fontSizeSp)
    }

    @Test
    fun scaledSizeStaysInsideTheUserFacingRange() {
        val tiny = CaliumDefaultSubtitleStyle.withCaliumViewportScale(
            enabled = true,
            viewportScale = 0.01f,
        )

        assertEquals(subtitleFontSizeRangeSp.first, tiny.fontSizeSp)
    }

    @Test
    fun turkishDefaultOnlyAppliesToCaliumWithoutAnExplicitChoice() {
        assertTrue(usesCaliumSubtitleLanguageDefault(isCaliumPlayback = true, preferenceExplicit = false))
        assertFalse(usesCaliumSubtitleLanguageDefault(isCaliumPlayback = true, preferenceExplicit = true))
        assertFalse(usesCaliumSubtitleLanguageDefault(isCaliumPlayback = false, preferenceExplicit = false))
        assertEquals("tr", CALIUM_DEFAULT_SUBTITLE_LANGUAGE)
    }

    @Test
    fun turkishProviderSubtitleIsRecognisedByCodeOrName() {
        fun subtitle(language: String, display: String) = AddonSubtitle(
            id = "sub-$language-$display",
            url = "https://example.com/$language.srt",
            language = language,
            display = display,
        )

        assertTrue(subtitle("tr", "Türkçe").isCaliumTurkishSubtitle())
        assertTrue(subtitle("unknown", "Türkçe").isCaliumTurkishSubtitle())
        assertTrue(subtitle("", "Turkish").isCaliumTurkishSubtitle())
        assertFalse(subtitle("en", "English").isCaliumTurkishSubtitle())
    }
}
