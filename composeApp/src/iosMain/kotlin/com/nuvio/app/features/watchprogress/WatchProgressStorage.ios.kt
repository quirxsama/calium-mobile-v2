package com.nuvio.app.features.watchprogress

import com.nuvio.app.features.caliumaccount.CaliumLocalDataScope
import platform.Foundation.NSUserDefaults

actual object WatchProgressStorage {
    private const val payloadKey = "watch_progress_payload"

    private fun key(profileId: Int, prefix: String? = null): String =
        CaliumLocalDataScope.scopedKey("${payloadKey}_$profileId", prefix)

    actual fun loadPayload(profileId: Int): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(key(profileId))

    actual fun savePayload(profileId: Int, payload: String) {
        NSUserDefaults.standardUserDefaults.setObject(payload, forKey = key(profileId))
    }

    actual fun clearPayload(profileId: Int, scopePrefix: String?) {
        NSUserDefaults.standardUserDefaults.removeObjectForKey(key(profileId, scopePrefix))
    }
}
