package com.nuvio.app.features.downloads

import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AndroidDownloadHlsTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test
    fun savesUnencryptedVodPlaylistAsOneLocalFile(): Unit = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(masterPlaylist("index.m3u8")))
            server.enqueue(MockResponse().setBody(mediaPlaylist("seg000.ts", "seg001.ts")))
            server.enqueue(MockResponse().setBody("first-"))
            server.enqueue(MockResponse().setBody("second"))
            val directory = temporary.newFolder()

            val file = transferAndroidHlsDownload(
                item = hlsItem(server.url("/hls/master.m3u8").toString()),
                directory = directory,
                onProgress = { _, _ -> },
            )

            assertEquals("first-second", file.readText())
            assertEquals(
                listOf("/hls/master.m3u8", "/hls/index.m3u8", "/hls/seg000.ts", "/hls/seg001.ts"),
                server.requestPaths(),
            )
        }
    }

    @Test
    fun retryResumesFromTheLastCommittedSegment(): Unit = runBlocking {
        MockWebServer().use { server ->
            val directory = temporary.newFolder()
            server.enqueue(MockResponse().setBody(mediaPlaylist("seg000.ts", "seg001.ts", "seg002.ts")))
            server.enqueue(MockResponse().setBody("aaa"))
            server.enqueue(MockResponse().setResponseCode(503))

            assertFailsWith<DownloadHttpException> {
                transferAndroidHlsDownload(
                    item = hlsItem(server.url("/hls/index.m3u8").toString()),
                    directory = directory,
                    onProgress = { _, _ -> },
                )
            }
            assertEquals("aaa", File(directory, "episode.ts.part").readText())
            val checkpoint = readHlsCheckpoint(File(directory, "episode.ts.part.json"))
            assertEquals(1, checkpoint?.segments)
            assertTrue(shouldRetryAndroidDownload(DownloadHttpException(503), retries = 0))
            assertEquals(
                listOf("/hls/index.m3u8", "/hls/seg000.ts", "/hls/seg001.ts"),
                server.requestPaths(),
            )

            server.enqueue(MockResponse().setBody(mediaPlaylist("seg000.ts", "seg001.ts", "seg002.ts")))
            server.enqueue(MockResponse().setBody("bbb"))
            server.enqueue(MockResponse().setBody("ccc"))

            val file = transferAndroidHlsDownload(
                item = hlsItem(server.url("/hls/index.m3u8").toString()),
                directory = directory,
                onProgress = { _, _ -> },
            )

            assertEquals("aaabbbccc", file.readText())
            assertEquals(
                listOf("/hls/index.m3u8", "/hls/seg001.ts", "/hls/seg002.ts"),
                server.requestPaths(),
            )
        }
    }

    @Test
    fun staleCheckpointRestartsInsteadOfAppendingGarbage(): Unit = runBlocking {
        MockWebServer().use { server ->
            val directory = temporary.newFolder()
            val partial = File(directory, "episode.ts.part").apply { writeText("garbage") }
            val segments = listOf(
                server.url("/hls/seg000.ts").toString(),
                server.url("/hls/seg001.ts").toString(),
            )
            writeHlsCheckpoint(
                File(directory, "episode.ts.part.json"),
                HlsDownloadCheckpoint(
                    identity = hlsPlaylistIdentity(null, segments),
                    segments = 2,
                    bytes = partial.length() + 10L,
                ),
            )
            server.enqueue(MockResponse().setBody(mediaPlaylist("seg000.ts", "seg001.ts")))
            server.enqueue(MockResponse().setBody("aa"))
            server.enqueue(MockResponse().setBody("bb"))

            val file = transferAndroidHlsDownload(
                item = hlsItem(server.url("/hls/index.m3u8").toString()),
                directory = directory,
                onProgress = { _, _ -> },
            )

            assertEquals("aabb", file.readText())
        }
    }

    @Test
    fun rejectsPlaylistsThatCannotBecomeValidOfflineFiles(): Unit = runBlocking {
        val rejected = listOf(
            mediaPlaylist("seg000.ts").replace("#EXT-X-ENDLIST", "#EXT-X-KEY:METHOD=AES-128,URI=\"key.bin\"\n#EXT-X-ENDLIST"),
            mediaPlaylist("seg000.ts").replace("#EXT-X-ENDLIST", ""),
            mediaPlaylist("seg000.ts").replace("#EXTINF:4.000,\nseg000.ts", "#EXT-X-DISCONTINUITY\n#EXTINF:4.000,\nseg000.ts"),
            "#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:4\n#EXT-X-BYTERANGE:1024@0\n#EXTINF:4.000,\nseg000.ts\n#EXT-X-ENDLIST",
            "#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:4\n#EXT-X-I-FRAMES-ONLY\n#EXTINF:4.000,\nseg000.ts\n#EXT-X-ENDLIST",
        )

        rejected.forEach { playlist ->
            MockWebServer().use { server ->
                server.enqueue(MockResponse().setBody(playlist))
                val directory = temporary.newFolder()

                val error = assertFailsWith<HlsDownloadUnsupportedException> {
                    transferAndroidHlsDownload(
                        item = hlsItem(server.url("/hls/index.m3u8").toString()),
                        directory = directory,
                        onProgress = { _, _ -> },
                    )
                }

                assertFalse(shouldRetryAndroidDownload(error, retries = 0))
                assertFalse(File(directory, "episode.ts").exists())
            }
        }
    }

    @Test
    fun missingSegmentFailsWithoutCreatingACompletedFile(): Unit = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(mediaPlaylist("seg000.ts", "missing.ts")))
            server.enqueue(MockResponse().setBody("data"))
            server.enqueue(MockResponse().setResponseCode(404))
            val directory = temporary.newFolder()

            assertFailsWith<DownloadHttpException> {
                transferAndroidHlsDownload(
                    item = hlsItem(server.url("/hls/index.m3u8").toString()),
                    directory = directory,
                    onProgress = { _, _ -> },
                )
            }

            assertFalse(File(directory, "episode.ts").exists())
            assertEquals("data", File(directory, "episode.ts.part").readText())
            assertEquals(1, readHlsCheckpoint(File(directory, "episode.ts.part.json"))?.segments)
            assertFalse(shouldRetryAndroidDownload(DownloadHttpException(404), retries = 0))
        }
    }

    private fun hlsItem(url: String): DownloadItem =
        downloadItem(url, id = "hls-download").copy(fileName = "episode.ts")

    private fun masterPlaylist(variant: String): String = buildString {
        appendLine("#EXTM3U")
        appendLine("#EXT-X-VERSION:3")
        appendLine("#EXT-X-STREAM-INF:BANDWIDTH=2200000,RESOLUTION=1280x720")
        appendLine(variant)
    }

    private fun mediaPlaylist(vararg segments: String): String = buildString {
        appendLine("#EXTM3U")
        appendLine("#EXT-X-VERSION:3")
        appendLine("#EXT-X-TARGETDURATION:4")
        appendLine("#EXT-X-PLAYLIST-TYPE:VOD")
        segments.forEach { segment ->
            appendLine("#EXTINF:4.000,")
            appendLine(segment)
        }
        appendLine("#EXT-X-ENDLIST")
    }

    private fun MockWebServer.requestPaths(): List<String> {
        val paths = mutableListOf<String>()
        while (true) {
            val request = takeRequest(1, TimeUnit.SECONDS) ?: break
            paths += request.path.orEmpty()
        }
        return paths
    }
}
