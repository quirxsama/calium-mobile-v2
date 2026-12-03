package com.nuvio.app.features.downloads

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal object DownloadParallelism {
    val range = 1..6
    private val current = MutableStateFlow(3)
    val limit = current.asStateFlow()

    fun initialize() {
        current.value = DownloadsStorage.loadParallelLimit().coerceIn(range)
    }

    fun set(limit: Int) {
        val next = limit.coerceIn(range)
        DownloadsStorage.saveParallelLimit(next)
        current.value = next
    }
}
