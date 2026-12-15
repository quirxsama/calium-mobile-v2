package com.nuvio.app.features.caliumcontent

import androidx.compose.ui.text.intl.Locale
import com.nuvio.app.features.settings.AppLanguage
import com.nuvio.app.features.settings.ThemeSettingsRepository

/** Resolve the UI language once per request, independently of audio/subtitle preferences. */
internal fun caliumDetailLanguage(
    selected: AppLanguage = ThemeSettingsRepository.selectedAppLanguage.value,
    deviceTag: () -> String = { Locale.current.toLanguageTag() },
): String {
    if (selected != AppLanguage.DEVICE) return selected.code
    val parts = deviceTag().lowercase().replace('_', '-').split('-')
    val code = when (val base = parts.first()) {
        "zh" -> if ("hant" in parts || ("hans" !in parts && parts.any { it in listOf("tw", "hk", "mo") })) "zh-Hant" else "zh"
        "pt" -> if ("br" in parts) "pt-BR" else "pt"
        "iw" -> "he"
        "in" -> "id"
        "no" -> "nb"
        else -> base
    }
    return AppLanguage.fromCode(code).takeUnless { it == AppLanguage.DEVICE }?.code ?: AppLanguage.ENGLISH.code
}
