package com.nuvio.app.features.watchprogress

internal expect object WatchProgressStorage {
    fun loadPayload(profileId: Int): String?
    fun savePayload(profileId: Int, payload: String)

    /** Removes one profile's payload; [scopePrefix] lets account deletion target a captured scope. */
    fun clearPayload(profileId: Int, scopePrefix: String? = null)
}
