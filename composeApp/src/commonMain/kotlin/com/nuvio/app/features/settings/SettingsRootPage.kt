package com.nuvio.app.features.settings

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.compose_settings_root_about_description
import nuvio.composeapp.generated.resources.compose_settings_root_account_description
import nuvio.composeapp.generated.resources.compose_settings_root_notifications_description
import nuvio.composeapp.generated.resources.settings_appearance_description
import nuvio.composeapp.generated.resources.settings_playback_subtitle
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private class CaliumSettingsRootEntry(
    val category: SettingsCategory,
    val page: SettingsPage,
    val description: StringResource,
)

// Calium root: account, appearance, playback, notifications and about only. Other upstream rows
// (content & discovery, integrations, tracking, advanced) stay in the tree behind
// CaliumSettingsPolicy.
private val caliumSettingsRootEntries = listOf(
    CaliumSettingsRootEntry(
        category = SettingsCategory.You,
        page = SettingsPage.Account,
        description = Res.string.compose_settings_root_account_description,
    ),
    CaliumSettingsRootEntry(
        category = SettingsCategory.Look,
        page = SettingsPage.Appearance,
        description = Res.string.settings_appearance_description,
    ),
    CaliumSettingsRootEntry(
        category = SettingsCategory.Watch,
        page = SettingsPage.Playback,
        description = Res.string.settings_playback_subtitle,
    ),
    CaliumSettingsRootEntry(
        category = SettingsCategory.System,
        page = SettingsPage.Notifications,
        description = Res.string.compose_settings_root_notifications_description,
    ),
    CaliumSettingsRootEntry(
        category = SettingsCategory.System,
        page = SettingsPage.About,
        description = Res.string.compose_settings_root_about_description,
    ),
)

internal val caliumSettingsRootCategories: List<SettingsCategory> =
    caliumSettingsRootEntries.map { it.category }.distinct()

@Suppress("UNUSED_PARAMETER")
internal fun LazyListScope.settingsRootContent(
    isTablet: Boolean,
    onPageClick: (SettingsPage) -> Unit,
    onSwitchProfileClick: (() -> Unit)? = null,
    onWatchPartyClick: (() -> Unit)? = null,
    category: SettingsCategory? = null,
) {
    caliumSettingsRootEntries
        .filter { category == null || it.category == category }
        .forEach { entry ->
            item(key = entry.page.name) {
                SettingsGroup(isTablet = isTablet) {
                    SettingsPageRow(
                        page = entry.page,
                        description = entry.description,
                        isTablet = isTablet,
                        onPageClick = onPageClick,
                    )
                }
            }
        }
    settingsFooterContent(isTablet = isTablet)
}

@Composable
private fun SettingsPageRow(
    page: SettingsPage,
    description: StringResource,
    isTablet: Boolean,
    onPageClick: (SettingsPage) -> Unit,
) {
    SettingsNavigationRow(
        title = stringResource(page.titleRes),
        description = stringResource(description),
        icon = page.icon,
        isTablet = isTablet,
        onClick = { onPageClick(page) },
    )
}
