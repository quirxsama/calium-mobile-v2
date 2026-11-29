package com.nuvio.app

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import com.nuvio.app.core.deeplink.AppDeepLink
import com.nuvio.app.core.deeplink.parseAppDeepLink
import com.nuvio.app.features.settings.AppIconPlatform

/**
 * Trampoline for the two externally claimed app links: `calium://room/<code>` and the exact
 * `calium://social` notification target.
 *
 * `LinkActivity` is exported, so an explicit component call can deliver any data URI without
 * going through the manifest filters. Only a VIEW intent that the shared strict parser accepts
 * as [AppDeepLink.CaliumRoom] or [AppDeepLink.CaliumSocial] is forwarded, with a canonical
 * sanitized URL; everything else finishes without starting the app. Internal notification
 * intents target the launcher component directly and never reach here.
 */
class LinkActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // A legacy icon selection can leave the launcher aliases in a state where the original
        // component is disabled. Pin the original before resolving the forward target.
        AppIconPlatform.pinOriginalLauncher(this)
        val appLink = intent
            ?.takeIf { it.action == Intent.ACTION_VIEW }
            ?.dataString
            ?.let(::parseAppDeepLink)
            ?.let(::canonicalAppLink)
        if (appLink != null) {
            runCatching {
                startActivity(
                    Intent(Intent.ACTION_MAIN).apply {
                        addCategory(Intent.CATEGORY_LAUNCHER)
                        component = AppIconPlatform.currentLauncherComponent(this@LinkActivity)
                        putExtra(EXTRA_LINK, appLink)
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP
                    },
                )
            }
        }
        finish()
    }

    private fun canonicalAppLink(deepLink: AppDeepLink): String? = when (deepLink) {
        is AppDeepLink.CaliumRoom -> "calium://room/${deepLink.code}"
        AppDeepLink.CaliumSocial -> "calium://social"
        else -> null
    }

    companion object {
        const val EXTRA_LINK = "link"
    }
}
