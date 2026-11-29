package com.nuvio.app.core.time

internal expect object EpisodeReleaseDatePlatform {
    fun nowEpochMs(): Long
    fun localIsoDateAtEpochMs(epochMs: Long): String?
    fun localDateTimeToEpochMs(normalizedIsoDateTime: String): Long?

    /**
     * Viewer-independent UTC calendar date of an instant.
     *
     * Calendar day markers are treated as UTC-midnight epoch values; resolving
     * them through the viewer timezone can shift the date one day west of UTC.
     * Returns null when the instant has no representable `yyyy-MM-dd` date.
     */
    fun utcIsoDateAtEpochMs(epochMs: Long): String?
}
