package com.nuvio.app

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import com.nuvio.app.core.deeplink.AppDeepLink
import com.nuvio.app.core.deeplink.parseAppDeepLink
import com.nuvio.app.features.settings.AppIconPlatform

/**
 * Trampoline for the only externally claimed app scheme: `calium://room/<code>`.
 *
 * `LinkActivity` is exported, so an explicit component call can deliver any data URI without
 * going through the manifest filter. Only a VIEW intent that the shared strict parser accepts as
 * [AppDeepLink.CaliumRoom] is forwarded; everything else finishes without starting the app.
 * Internal notification intents target the launcher component directly and never reach here.
 */
class LinkActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val roomLink = intent
            ?.takeIf { it.action == Intent.ACTION_VIEW }
            ?.dataString
            ?.let(::parseAppDeepLink)
            ?.let { it as? AppDeepLink.CaliumRoom }
            ?.let { room -> "calium://room/${room.code}" }
        if (roomLink != null) {
            runCatching {
                startActivity(
                    Intent(Intent.ACTION_MAIN).apply {
                        addCategory(Intent.CATEGORY_LAUNCHER)
                        component = AppIconPlatform.currentLauncherComponent(this@LinkActivity)
                        putExtra(EXTRA_LINK, roomLink)
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP
                    },
                )
            }
        }
        finish()
    }

    companion object {
        const val EXTRA_LINK = "link"
    }
}
