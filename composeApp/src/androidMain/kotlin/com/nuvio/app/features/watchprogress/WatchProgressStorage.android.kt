package com.nuvio.app.features.watchprogress

import android.content.Context
import android.content.SharedPreferences
import com.nuvio.app.features.caliumaccount.CaliumLocalDataScope

actual object WatchProgressStorage {
    private const val preferencesName = "nuvio_watch_progress"
    private const val payloadKey = "watch_progress_payload"

    private fun key(profileId: Int, prefix: String? = null): String =
        CaliumLocalDataScope.scopedKey("${payloadKey}_$profileId", prefix)

    private var preferences: SharedPreferences? = null

    fun initialize(context: Context) {
        preferences = context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
    }

    actual fun loadPayload(profileId: Int): String? =
        preferences?.getString(key(profileId), null)

    actual fun savePayload(profileId: Int, payload: String) {
        preferences
            ?.edit()
            ?.putString(key(profileId), payload)
            ?.apply()
    }

    actual fun clearPayload(profileId: Int, scopePrefix: String?) {
        preferences
            ?.edit()
            ?.remove(key(profileId, scopePrefix))
            ?.apply()
    }
}
