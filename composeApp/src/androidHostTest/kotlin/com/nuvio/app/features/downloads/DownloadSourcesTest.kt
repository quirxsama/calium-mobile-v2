package com.nuvio.app.features.downloads

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DownloadSourcesTest {
    @Test
    fun hlsSourcesAreAcceptedOnlyWhenThePlatformCanAssembleThem() {
        val url = "https://example.com/hls/master.m3u8"

        assertTrue(DownloadSources.isSupportedDownloadUrl(url, hlsSupported = true))
        assertFalse(DownloadSources.isSupportedDownloadUrl(url, hlsSupported = false))
        assertTrue(DownloadSources.isSupportedDownloadUrl("$url?token=abc", hlsSupported = true))
    }

    @Test
    fun mp4SourcesStaySupportedEverywhere() {
        assertTrue(DownloadSources.isSupportedDownloadUrl("https://example.com/video.mp4", hlsSupported = false))
        assertTrue(DownloadSources.isSupportedDownloadUrl("http://example.com/video.mp4?x=1", hlsSupported = false))
    }

    @Test
    fun unsupportedContainersAndSchemesAreRejected() {
        assertFalse(DownloadSources.isSupportedDownloadUrl("https://example.com/video.mpd", hlsSupported = true))
        assertFalse(DownloadSources.isSupportedDownloadUrl("https://example.com/file.torrent", hlsSupported = true))
        assertFalse(DownloadSources.isSupportedDownloadUrl("magnet:?xt=urn:btih:abc", hlsSupported = true))
        assertFalse(DownloadSources.isSupportedDownloadUrl("ftp://example.com/video.mp4", hlsSupported = true))
    }

    @Test
    fun hlsDownloadsGetATransportStreamExtension() {
        assertEquals("ts", DownloadSources.fileNameExtension("https://example.com/hls/master.m3u8"))
        assertEquals("ts", DownloadSources.fileNameExtension("https://example.com/hls/index.m3u8?token=abc"))
        assertEquals("mp4", DownloadSources.fileNameExtension("https://example.com/video.mp4"))
        assertEquals("mp4", DownloadSources.fileNameExtension("https://example.com/stream"))
    }

    @Test
    fun theSourceStreamTypeCanMarkOpaqueHlsUrls() {
        val opaque = "https://example.com/play?id=42"

        assertTrue(DownloadSources.isHlsSource(opaque, streamType = "hls"))
        assertTrue(DownloadSources.isHlsSource(opaque, streamType = "m3u8"))
        assertTrue(DownloadSources.isSupportedDownloadUrl(opaque, hlsSupported = true, streamType = "hls"))
        assertFalse(DownloadSources.isSupportedDownloadUrl(opaque, hlsSupported = false, streamType = "hls"))
        assertEquals("ts", DownloadSources.fileNameExtension(opaque, streamType = "hls"))
        assertFalse(DownloadSources.isHlsSource("https://example.com/video.mp4", streamType = "mp4"))
    }
}
