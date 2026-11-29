package com.nuvio.app.features.player

import androidx.compose.ui.graphics.Color
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Default subtitle appearance of the original Calium Flutter player.
 *
 * Source values (`Calium-mobile/lib/features/player/presentation/views/anime_player_view.dart`,
 * `SubtitleViewConfiguration`):
 * - `color: Colors.white`
 * - `backgroundColor: Color(0xbb000000)`
 * - `fontWeight: FontWeight.w600`
 * - `height: 1.35`
 * - `fontSize: 40` (logical pixels, default `AppPreferences.subtitleSize`)
 * - no outline
 * - `padding: EdgeInsets.fromLTRB(24, 0, 24, 32)`, `textAlign: center`
 *
 * This style is applied only when the user has not customised the subtitle appearance and only
 * to the Compose text overlay, which is the renderer that supports these attributes. Native ASS
 * rendering keeps its own style.
 *
 * Honest translation gaps:
 * - The overlay has no line-height control, so `height: 1.35` cannot be expressed.
 * - Horizontal/vertical padding is owned by [StyledSubtitleOverlay] (8dp inner padding, side
 *   inset and a relative bottom offset) rather than exact 24/32dp, so [bottomOffset] uses the
 *   closest equivalent (36 in the overlay's 0..200 scale).
 *
 * `fontSizeSp` keeps the original's logical size. The original `media_kit_video` `SubtitleView`
 * multiplies that size by `sqrt(viewArea / (1920 x 1080))` capped at 1, so the same 40 is about
 * 16 logical pixels on a phone and 40 only on a 1080p-or-larger surface. See
 * [caliumSubtitleViewportScale]; the value stored here is the reference size, not the rendered
 * one. The conversion follows the size choice only: it stays active through colour, weight,
 * background or outline changes, and stops once the user changes the size itself.
 */
internal val CaliumDefaultSubtitleStyle: SubtitleStyleState = SubtitleStyleState(
    textColor = Color.White,
    backgroundColor = Color(0xBB000000),
    outlineColor = Color.Black,
    outlineEnabled = false,
    outlineWidth = SUBTITLE_OUTLINE_WIDTH_DEFAULT,
    bold = false,
    fontSizeSp = 40,
    bottomOffset = 36,
    stripSdh = false,
    useForcedSubtitles = true,
    showOnlyPreferredLanguages = false,
    appearance = SubtitleAppearance(
        fontId = "default",
        backgroundRadius = 0,
        fontWeight = 600,
    ),
)

/**
 * Calium's visual defaults plus the user's non-visual subtitle toggles. Those toggles describe
 * which tracks are offered, not how text looks, so they never count as a style customisation.
 */
internal fun caliumDefaultSubtitleStyle(
    stripSdh: Boolean = false,
    useForcedSubtitles: Boolean = true,
    showOnlyPreferredLanguages: Boolean = false,
): SubtitleStyleState = CaliumDefaultSubtitleStyle.copy(
    stripSdh = stripSdh,
    useForcedSubtitles = useForcedSubtitles,
    showOnlyPreferredLanguages = showOnlyPreferredLanguages,
)

/** Fields that change how subtitles look; behaviour toggles are deliberately excluded. */
internal fun SubtitleStyleState.visualSignature(): List<Any> = listOf(
    textColor,
    backgroundColor,
    outlineColor,
    outlineEnabled,
    outlineWidth,
    bold,
    fontSizeSp,
    bottomOffset,
    appearance,
)

/**
 * Resolves the persisted customisation flag, migrating profiles written before the flag existed.
 * `null` means the profile predates the flag: values that differ from Nuvio's default are kept as
 * a genuine user choice, while default values fall back to the Calium appearance.
 */
internal fun inferSubtitleStyleCustomized(
    storedCustomized: Boolean?,
    storedStyle: SubtitleStyleState,
): Boolean = storedCustomized
    ?: (storedStyle.visualSignature() != SubtitleStyleState.DEFAULT.visualSignature())

/** Calium's appearance is the default only on the Calium shell and until a visual choice is saved. */
internal fun useCaliumDefaultSubtitleStyle(
    caliumShellEnabled: Boolean,
    customized: Boolean,
): Boolean = caliumShellEnabled && !customized

/**
 * Language the original Calium player pre-selected when the provider shipped subtitles:
 * `data.subtitles.firstWhere((s) => s.group == 'tr' || s.name.contains('Türkçe'))`.
 */
internal const val CALIUM_DEFAULT_SUBTITLE_LANGUAGE = "tr"

/**
 * True while the original Calium default (Turkish when the stream has it) applies: Calium
 * playback and no explicit subtitle-language choice from the user. A stored preference, including
 * a stored `none`, always wins.
 */
internal fun usesCaliumSubtitleLanguageDefault(
    isCaliumPlayback: Boolean,
    preferenceExplicit: Boolean,
): Boolean = isCaliumPlayback && !preferenceExplicit

/**
 * Turkish detection for provider subtitles, mirroring the original
 * `s.group == 'tr' || s.name.contains('Türkçe')`. Calium sends the group code as `language`
 * when present and falls back to the display name, so the name is checked as well.
 */
internal fun AddonSubtitle.isCaliumTurkishSubtitle(): Boolean {
    if (SubtitleLanguageMatching.matchesLanguageCode(language, CALIUM_DEFAULT_SUBTITLE_LANGUAGE)) {
        return true
    }
    return listOfNotNull(language, display, addonName, label, title).any { value ->
        val normalized = value.lowercase()
        normalized.contains("türkçe") ||
            normalized.contains("turkce") ||
            normalized.contains("turkish")
    }
}

/** `media_kit_video`'s subtitle reference surface, in logical pixels. */
private const val CALIUM_SUBTITLE_REFERENCE_AREA_DP = 1920f * 1080f

/**
 * The original Calium `SubtitleView` renders `fontSize` in logical pixels scaled by
 * `sqrt(viewportArea / (1920 x 1080))`, clamped to 1. On a phone that is about 0.4, which is why
 * the raw 40 must never be used directly outside a 1080p-or-larger surface.
 */
internal fun caliumSubtitleViewportScale(widthDp: Float, heightDp: Float): Float {
    if (widthDp <= 0f || heightDp <= 0f) return 1f
    val areaRatio = (widthDp * heightDp) / CALIUM_SUBTITLE_REFERENCE_AREA_DP
    return sqrt(areaRatio.coerceIn(0f, 1f))
}

/**
 * Applies the reference-size conversion to the Calium default size only. A size the user chose is
 * returned untouched and renders literally, so a non-size change (colour, weight, background,
 * outline) can never resize the subtitle and a chosen size stays predictable.
 *
 * The original replaced `TextScaler` with the viewport factor, so the system font scale does not
 * enlarge the reference default; [fontScale] removes it again after the `sp` measurement. An
 * explicit size keeps the platform font scale, which is the accessible path for larger text.
 */
internal fun SubtitleStyleState.withCaliumViewportScale(
    enabled: Boolean,
    viewportScale: Float,
    fontScale: Float = 1f,
): SubtitleStyleState {
    if (!enabled) return this
    val scale = viewportScale
        .takeIf { it.isFinite() && it > 0f }
        ?.coerceAtMost(1f)
        ?: 1f
    if (scale >= 1f && fontScale <= 1.001f) return this
    val renderedSizeDp = fontSizeSp * scale
    val safeFontScale = fontScale.takeIf { it.isFinite() && it > 0f } ?: 1f
    val scaledSize = (renderedSizeDp / safeFontScale).roundToInt()
        .coerceIn(subtitleFontSizeRangeSp.first, subtitleFontSizeRangeSp.last)
    return if (scaledSize == fontSizeSp) this else copy(fontSizeSp = scaledSize)
}
