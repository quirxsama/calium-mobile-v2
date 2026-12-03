package com.nuvio.app.features.downloads

internal expect object DownloadsStorage {
    fun loadPayload(): String?
    fun savePayload(payload: String)

    fun loadSmartSettings(key: String): String?
    fun saveSmartSettings(key: String, payload: String)

    fun loadParallelLimit(): Int
    fun saveParallelLimit(limit: Int)
}
