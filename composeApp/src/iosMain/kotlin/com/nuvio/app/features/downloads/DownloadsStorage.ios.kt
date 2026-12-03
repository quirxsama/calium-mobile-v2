package com.nuvio.app.features.downloads

import com.nuvio.app.core.storage.ProfileScopedKey
import platform.Foundation.NSUserDefaults

internal actual object DownloadsStorage {
    private const val payloadKey = "downloads_payload"

    actual fun loadPayload(): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(ProfileScopedKey.of(payloadKey))

    actual fun savePayload(payload: String) {
        NSUserDefaults.standardUserDefaults.setObject(payload, forKey = ProfileScopedKey.of(payloadKey))
    }

    actual fun loadSmartSettings(key: String): String? = NSUserDefaults.standardUserDefaults.stringForKey(key)

    actual fun saveSmartSettings(key: String, payload: String) {
        NSUserDefaults.standardUserDefaults.setObject(payload, forKey = key)
    }

    actual fun loadParallelLimit(): Int =
        NSUserDefaults.standardUserDefaults.objectForKey("downloads.parallel_limit")
            ?.let { NSUserDefaults.standardUserDefaults.integerForKey("downloads.parallel_limit").toInt() } ?: 3

    actual fun saveParallelLimit(limit: Int) {
        NSUserDefaults.standardUserDefaults.setInteger(limit.toLong(), forKey = "downloads.parallel_limit")
    }
}
