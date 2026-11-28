package com.nuvio.app.features.caliumaccount

import com.nuvio.app.CaliumShellHooks

/**
 * Shell seam for the account feature. Gate 0 already installs the transport graph through
 * `CaliumAndroidBootstrap` / `CaliumIosBootstrap`; the shell only needs to publish the account
 * gate and render it. Keeping this here avoids editing `AppGate.kt` from this lane.
 */
internal object CaliumAccountShell {
    fun installSessionGate() {
        CaliumShellHooks.sessionGate = { CaliumAccountScreen() }
    }

    fun clearSessionGate() {
        CaliumShellHooks.sessionGate = null
    }
}
