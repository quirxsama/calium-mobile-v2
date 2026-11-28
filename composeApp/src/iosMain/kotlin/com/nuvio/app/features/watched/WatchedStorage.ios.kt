package com.nuvio.app.features.watched

import com.nuvio.app.features.caliumaccount.CaliumLocalDataScope
import platform.Foundation.NSUserDefaults

actual object WatchedStorage {
    private fun payloadKey(profileId: Int, prefix: String? = null): String =
        CaliumLocalDataScope.scopedKey("watched_payload_$profileId", prefix)

    actual fun loadPayload(profileId: Int): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(payloadKey(profileId))

    actual fun savePayload(profileId: Int, payload: String) {
        NSUserDefaults.standardUserDefaults.setObject(payload, forKey = payloadKey(profileId))
    }

    actual fun clearPayload(profileId: Int, scopePrefix: String?) {
        NSUserDefaults.standardUserDefaults.removeObjectForKey(payloadKey(profileId, scopePrefix))
    }
}
