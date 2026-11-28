package com.nuvio.app.features.caliumcontent

import kotlin.concurrent.Volatile

/**
 * Process-wide seam between the Calium account/shell wiring and the content
 * features. The shell installs the provider once Calium auth and the HTTP
 * transport are ready; every content feature checks [isActive] before taking
 * the Calium path.
 *
 * No Calium source is installed in a default Nuvio build, so nothing here
 * changes addon behavior until the shell opts in.
 *
 * Timing: `core/calium/CaliumAppSetup.install` installs this provider while the
 * Calium transport graph is composed, before the runtime is returned to the
 * entry point. `CaliumRuntime.shutdown` clears it. Player code can therefore
 * read [source] once playback starts, after the same bootstrap.
 *
 * Gate 0 connection point (owned by `core/calium/CaliumAppSetup.kt`):
 * ```
 * CaliumContentProvider.install(
 *     transport = dataClient.asContentTransport(),
 *     resolveMediaUrl = CaliumMediaUrlResolver(environment)::resolve,
 * )
 * ```
 * This is the only wiring needed; this package performs no HTTP itself.
 */
object CaliumContentProvider {
    @Volatile
    private var installed: CaliumContentSource? = null

    val isActive: Boolean
        get() = installed != null

    val source: CaliumContentSource?
        get() = installed

    fun install(source: CaliumContentSource) {
        installed = source
    }

    fun install(
        transport: CaliumContentTransport,
        resolveMediaUrl: (String) -> String = { it },
    ) {
        installed = CaliumContentSourceImpl(
            api = CaliumWireApi(transport),
            resolveMediaUrl = resolveMediaUrl,
        )
    }

    fun clear() {
        installed = null
        CaliumPlaybackMetadataStore.clear()
    }
}
