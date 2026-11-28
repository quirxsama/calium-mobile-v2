package com.nuvio.app.features.settings

/**
 * Calium port: which upstream settings destinations the shell exposes.
 *
 * Everything else stays in the tree but is unreachable from Calium settings (root rows, search
 * results and deep links all funnel through [isExposedInCalium]). Extend this set only when the
 * corresponding behaviour is part of Calium and owned by the relevant agent.
 */
internal val CaliumExposedSettingsPages: Set<SettingsPage> = setOf(
    SettingsPage.Root,
    SettingsPage.Account,
    SettingsPage.Appearance,
    SettingsPage.Playback,
    SettingsPage.PlaybackPlayer,
    SettingsPage.PlaybackStreamSelection,
    SettingsPage.PlaybackUpNext,
    SettingsPage.PlaybackSkipSegments,
    SettingsPage.PlaybackInterface,
    SettingsPage.PlaybackAudio,
    SettingsPage.PlaybackSubtitles,
    SettingsPage.PlaybackVideo,
    SettingsPage.PlaybackBuffer,
    SettingsPage.About,
    SettingsPage.LicensesAttributions,
    SettingsPage.Notifications,
)

internal val SettingsPage.isExposedInCalium: Boolean
    get() = this in CaliumExposedSettingsPages

internal fun SettingsSearchTarget.isExposedInCaliumSearchTarget(): Boolean =
    this is SettingsSearchTarget.Page && page.isExposedInCalium
