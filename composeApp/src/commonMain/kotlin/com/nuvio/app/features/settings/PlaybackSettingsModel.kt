package com.nuvio.app.features.settings

import com.nuvio.app.CaliumShellPolicy
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource

internal enum class PlaybackSection(
    val page: SettingsPage,
    val descriptionRes: StringResource,
) {
    Player(SettingsPage.PlaybackPlayer, Res.string.settings_playback_page_player_description),
    StreamSelection(SettingsPage.PlaybackStreamSelection, Res.string.settings_playback_page_stream_selection_description),
    UpNext(SettingsPage.PlaybackUpNext, Res.string.settings_playback_page_up_next_description),
    SkipSegments(SettingsPage.PlaybackSkipSegments, Res.string.settings_playback_page_skip_description),
    Interface(SettingsPage.PlaybackInterface, Res.string.settings_playback_page_interface_description),
    Audio(SettingsPage.PlaybackAudio, Res.string.settings_playback_page_audio_description),
    Subtitles(SettingsPage.PlaybackSubtitles, Res.string.settings_playback_page_subtitles_description),
    Video(SettingsPage.PlaybackVideo, Res.string.settings_playback_page_video_description),
    Buffer(SettingsPage.PlaybackBuffer, Res.string.settings_playback_page_buffer_description),
    P2p(SettingsPage.PlaybackP2p, Res.string.settings_playback_page_p2p_description),
}

/**
 * Playback destinations offered by the active shell. Calium resolves its own sources, so the
 * add-on stream-selection and P2P pages have no reachable controls there; every other section is
 * shared.
 */
internal fun visiblePlaybackSections(
    ios: Boolean,
    p2pVisible: Boolean,
    calium: Boolean = CaliumShellPolicy.caliumSessionEnabled,
): List<PlaybackSection> = PlaybackSection.entries.filter { section ->
    when (section) {
        PlaybackSection.Buffer -> !ios
        PlaybackSection.P2p -> p2pVisible && !calium
        PlaybackSection.StreamSelection -> !calium
        else -> true
    }
}
