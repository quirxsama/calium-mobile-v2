package com.nuvio.app.features.player

import com.nuvio.app.features.streams.StreamItem

/**
 * Variants and per-item timing returned by a source provider that is not a Stremio add-on.
 * [timing] describes the exact episode these streams belong to; null means the provider has no
 * segment metadata for it.
 */
data class PlayerProvidedSources(
    val streams: List<StreamItem> = emptyList(),
    val timing: PlayerSourceTiming? = null,
)

/**
 * Optional bridge for content providers whose sources are not Stremio add-ons (Calium).
 *
 * The player never fetches provider content itself. The shell/provider installs a lambda that
 * returns the already-mapped stream variants for one item; the player uses them for the
 * audio-language and quality lists, the manual next-episode source list and auto-next, so position
 * retention and source switching stay in the existing player code.
 *
 * Two installer shapes are kept so a streams-only integration keeps working:
 * - [install] returns `List<StreamItem>` (legacy, no timing).
 * - [installWithTiming] returns [PlayerProvidedSources] and is preferred when installed.
 *
 * Nothing is installed in a default Nuvio build, which keeps add-on-only playback unchanged.
 */
object PlayerSourceStreamsProvider {
    private var streamsProvider: (suspend (PlayerSourceStreamsRequest) -> List<StreamItem>)? = null
    private var timingAwareProvider: (suspend (PlayerSourceStreamsRequest) -> PlayerProvidedSources)? = null

    val isInstalled: Boolean
        get() = timingAwareProvider != null || streamsProvider != null

    /** Legacy installer: streams only. A later [installWithTiming] replaces it. */
    fun install(provider: suspend (PlayerSourceStreamsRequest) -> List<StreamItem>) {
        streamsProvider = provider
        timingAwareProvider = null
    }

    /** Preferred installer: streams plus the timing of the same episode. */
    fun installWithTiming(provider: suspend (PlayerSourceStreamsRequest) -> PlayerProvidedSources) {
        timingAwareProvider = provider
        streamsProvider = null
    }

    internal suspend fun request(request: PlayerSourceStreamsRequest): PlayerProvidedSources {
        timingAwareProvider?.let { provider -> return provider(request) }
        streamsProvider?.let { provider -> return PlayerProvidedSources(streams = provider(request)) }
        return PlayerProvidedSources()
    }

    fun clear() {
        streamsProvider = null
        timingAwareProvider = null
    }
}

/** What the player asks the provider for when it needs an item's variants and timing. */
data class PlayerSourceStreamsRequest(
    val videoId: String?,
    val parentMetaId: String,
    val parentMetaType: String,
    val contentType: String?,
    val season: Int?,
    val episode: Int?,
)
