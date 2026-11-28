package com.nuvio.app.features.watched

import android.content.Context
import android.content.SharedPreferences
import com.nuvio.app.features.caliumaccount.CaliumLocalDataScope

actual object WatchedStorage {
    private const val preferencesName = "nuvio_watched"

    private fun payloadKey(profileId: Int, prefix: String? = null): String =
        CaliumLocalDataScope.scopedKey("watched_payload_$profileId", prefix)

    private var preferences: SharedPreferences? = null

    fun initialize(context: Context) {
        preferences = context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
    }

    actual fun loadPayload(profileId: Int): String? =
        preferences?.getString(payloadKey(profileId), null)

    actual fun savePayload(profileId: Int, payload: String) {
        preferences
            ?.edit()
            ?.putString(payloadKey(profileId), payload)
            ?.apply()
    }

    actual fun clearPayload(profileId: Int, scopePrefix: String?) {
        preferences
            ?.edit()
            ?.remove(payloadKey(profileId, scopePrefix))
            ?.apply()
    }
}
