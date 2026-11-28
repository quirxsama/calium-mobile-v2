package com.nuvio.app.core.calium

import android.content.Context
import android.content.pm.ApplicationInfo
import com.nuvio.app.features.caliumaccount.CaliumPlatformAccountStorage
import kotlinx.coroutines.CoroutineScope

/**
 * Android app entry point for the Calium transport graph.
 *
 * The shell owns Application/manifest wiring; it calls [initialize] once and then exactly one
 * of [installRelease] / [installDebugFixture]. Release must pass its explicit production origin;
 * no live provider is installed automatically in debug.
 */
internal object CaliumAndroidBootstrap {
    private var debuggable: Boolean = false

    fun initialize(context: Context) {
        debuggable = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        CaliumPlatformAccountStorage.initialize(context)
    }

    fun installRelease(
        scope: CoroutineScope,
        apiOrigin: String = CaliumProductionEndpoint.API_ORIGIN,
    ): CaliumRuntime = CaliumAppSetup.installRelease(
        apiOrigin = apiOrigin,
        storage = CaliumPlatformAccountStorage,
        scope = scope,
        nowEpochMs = { System.currentTimeMillis() },
    )

    fun installDebugFixture(scope: CoroutineScope): CaliumRuntime {
        require(debuggable) { "Calium fixture transport is debug-only" }
        return CaliumAppSetup.installDebugFixture(
            storage = CaliumPlatformAccountStorage,
            scope = scope,
            nowEpochMs = { System.currentTimeMillis() },
        )
    }
}
