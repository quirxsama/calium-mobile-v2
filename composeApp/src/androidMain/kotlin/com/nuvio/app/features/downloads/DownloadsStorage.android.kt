package com.nuvio.app.features.downloads

import android.content.Context
import android.content.SharedPreferences
import com.nuvio.app.core.storage.ProfileScopedKey

internal actual object DownloadsStorage {
    private const val preferencesName = "nuvio_downloads"
    private const val payloadKey = "downloads_payload"

    private var preferences: SharedPreferences? = null

    fun initialize(context: Context) {
        preferences = context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
        DownloadParallelism.initialize()
    }

    actual fun loadPayload(): String? =
        preferences?.getString(ProfileScopedKey.of(payloadKey), null)

    actual fun savePayload(payload: String) {
        preferences
            ?.edit()
            ?.putString(ProfileScopedKey.of(payloadKey), payload)
            ?.apply()
    }

    actual fun loadSmartSettings(key: String): String? = preferences?.getString(key, null)

    actual fun saveSmartSettings(key: String, payload: String) {
        preferences?.edit()?.putString(key, payload)?.apply()
    }

    actual fun loadParallelLimit(): Int = preferences?.getInt("parallel_limit", 3) ?: 3
    actual fun saveParallelLimit(limit: Int) {
        preferences?.edit()?.putInt("parallel_limit", limit)?.apply()
    }
}
