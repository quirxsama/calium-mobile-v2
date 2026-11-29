package com.nuvio.app.features.settings

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/**
 * Calium ships one fixed launcher icon: the original asset.
 *
 * The colorway launcher activities stay declared in the manifest so an install that selected one
 * with the retired icon picker never loses its launcher entry. Startup pins `AppIconDefault` and
 * the notification/deep-link entry points still resolve a currently enabled alias, which keeps
 * intents valid while the pin is applied.
 */
internal object AppIconPlatform {
    private const val launcherPackage = "com.nuvio.app.launcher"
    private const val defaultLauncherClass = "$launcherPackage.AppIconDefault"
    private val launcherClasses = listOf(
        defaultLauncherClass,
        "$launcherPackage.AppIconArcticBlue",
        "$launcherPackage.AppIconEmerald",
        "$launcherPackage.AppIconRoseGold",
        "$launcherPackage.AppIconCopper",
        "$launcherPackage.AppIconGraphite",
    )

    /**
     * An install that still had the icon picker can leave a colorway alias enabled, and a
     * launcher that lost the original shortcut can leave every alias disabled. Re-enable
     * `AppIconDefault` and disable the colorways before the first frame. Only the component
     * enabled flags are rewritten (`DONT_KILL_APP`): app data, launcher preferences and the
     * remaining package state are untouched.
     */
    fun pinOriginalLauncher(context: Context) {
        val packageManager = context.packageManager
        val needsReset = launcherClasses.any { className ->
            val state = packageManager.getComponentEnabledSetting(component(context, className))
            if (className == defaultLauncherClass) {
                state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            } else {
                state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            }
        }
        if (!needsReset) return

        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.setComponentEnabledSettings(
                    launcherClasses.map { className ->
                        PackageManager.ComponentEnabledSetting(
                            component(context, className),
                            if (className == defaultLauncherClass) {
                                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                            } else {
                                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                            },
                            PackageManager.DONT_KILL_APP,
                        )
                    },
                )
            } else {
                launcherClasses.forEach { className ->
                    packageManager.setComponentEnabledSetting(
                        component(context, className),
                        if (className == defaultLauncherClass) {
                            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                        } else {
                            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                        },
                        PackageManager.DONT_KILL_APP,
                    )
                }
            }
        }
    }

    /** Notification artwork always uses the original Calium launcher icon. */
    fun originalLauncherIconResource(): Int = com.nuvio.app.R.mipmap.ic_launcher

    /**
     * The launcher component an explicit intent should target. A legacy alias can still be the
     * only enabled component until [pinOriginalLauncher] runs, so it is preferred over a
     * disabled default; a launcher that disabled everything falls back to the default class.
     */
    fun currentLauncherComponent(context: Context): ComponentName {
        val packageManager = context.packageManager
        val className = launcherClasses.firstOrNull {
            packageManager.getComponentEnabledSetting(component(context, it)) ==
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        } ?: defaultLauncherClass
        return component(context, className)
    }

    private fun component(context: Context, className: String): ComponentName =
        ComponentName(context.packageName, className)
}
