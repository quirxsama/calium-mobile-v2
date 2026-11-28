package com.nuvio.app.core.calium

import com.nuvio.app.features.caliumaccount.CaliumPlatformAccountStorage
import kotlinx.coroutines.CoroutineScope
import kotlin.native.Platform
import platform.Foundation.NSDate

/**
 * iOS app entry point for the Calium transport graph.
 *
 * The shell owns `MainViewController` wiring; it calls exactly one install entry. Release must
 * pass its explicit production origin; debug fixtures never install the live provider.
 */
internal object CaliumIosBootstrap {
    fun installRelease(
        scope: CoroutineScope,
        apiOrigin: String = CaliumProductionEndpoint.API_ORIGIN,
    ): CaliumRuntime = CaliumAppSetup.installRelease(
        apiOrigin = apiOrigin,
        storage = CaliumPlatformAccountStorage,
        scope = scope,
        nowEpochMs = { (NSDate().timeIntervalSince1970 * 1_000.0).toLong() },
    )

    fun installDebugFixture(scope: CoroutineScope): CaliumRuntime {
        requireDebugBinary()
        return CaliumAppSetup.installDebugFixture(
            storage = CaliumPlatformAccountStorage,
            scope = scope,
            nowEpochMs = { (NSDate().timeIntervalSince1970 * 1_000.0).toLong() },
        )
    }

    private fun requireDebugBinary() {
        require(Platform.isDebugBinary) { "Calium fixture transport is debug-only" }
    }
}
