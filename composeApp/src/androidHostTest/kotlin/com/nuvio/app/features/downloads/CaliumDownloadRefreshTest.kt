package com.nuvio.app.features.downloads

import com.nuvio.app.features.caliumcontent.CaliumAnimeDetail
import com.nuvio.app.features.caliumcontent.CaliumAnimeSummary
import com.nuvio.app.features.caliumcontent.CaliumCatalogPage
import com.nuvio.app.features.caliumcontent.CaliumContentKind
import com.nuvio.app.features.caliumcontent.CaliumContentProvider
import com.nuvio.app.features.caliumcontent.CaliumContentSource
import com.nuvio.app.features.caliumcontent.CaliumEpisodeSources
import com.nuvio.app.features.caliumcontent.CaliumHomeFeed
import com.nuvio.app.features.caliumcontent.CaliumIntroSong
import com.nuvio.app.features.caliumcontent.CaliumSourceGroup
import com.nuvio.app.features.caliumcontent.CaliumSourceItem
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34, 36])
class CaliumDownloadRefreshTest {
    @After
    fun tearDown() {
        DownloadCaliumBootstrap.installTransportOverride = null
        CaliumContentProvider.clear()
    }

    @Test
    fun detachedProcessInstallsTheTransportOnceAndRefreshesTheSameRendition(): Unit = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("first-media"))
            server.enqueue(MockResponse().setBody("second-media"))
            val freshUrl = server.url("/tr/480p.mp4?expires=fresh").toString()
            var installs = 0
            DownloadCaliumBootstrap.installTransportOverride = {
                installs += 1
                CaliumContentProvider.install(source(freshUrl))
            }
            val scheduler = AndroidDownloadScheduler(context)

            val first = caliumItem("first")
            assertFalse(scheduler.execute(scheduler.store.begin(first)) { })
            assertEquals(1, installs)
            val firstCompleted = scheduler.store.get(first.fileName)?.item
            assertEquals(DownloadStatus.Completed, firstCompleted?.status)
            assertEquals(freshUrl, firstCompleted?.sourceUrl)
            assertEquals("first-media", File(scheduler.directory, first.fileName).readText())

            // Provider is now process-owned; a second download must not reinstall it.
            val second = caliumItem("second")
            assertFalse(scheduler.execute(scheduler.store.begin(second)) { })
            assertEquals(1, installs)
            val secondCompleted = scheduler.store.get(second.fileName)?.item
            assertEquals(DownloadStatus.Completed, secondCompleted?.status)
            assertEquals("second-media", File(scheduler.directory, second.fileName).readText())
        }
    }

    @Test
    fun crossOriginRefreshNeverSendsCaliumCredentialsToMedia(): Unit = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("fresh-media"))
            val freshUrl = server.url("/tr/480p.mp4?expires=fresh").toString()
            CaliumContentProvider.install(source(freshUrl))
            val scheduler = AndroidDownloadScheduler(context)
            val item = caliumItem(
                label = "cross-origin",
                staleUrl = "https://api.calium.fun/media/tr/480p.mp4?expires=stale&sig=old",
                headers = mapOf(
                    "Authorization" to "Bearer calium-api-session",
                    "Cookie" to "calium_session=secret",
                    "Referer" to "https://calium.fun/",
                    "Origin" to "https://calium.fun",
                    "User-Agent" to "nuvio-test",
                    "Accept" to "*/*",
                ),
            )

            assertFalse(scheduler.execute(scheduler.store.begin(item)) { })

            val completed = assertNotNull(scheduler.store.get(item.fileName)?.item)
            assertEquals(DownloadStatus.Completed, completed.status)
            assertEquals(freshUrl, completed.sourceUrl)
            assertEquals(setOf("User-Agent", "Accept"), completed.sourceHeaders.keys)

            val request = assertNotNull(server.takeRequest(1, TimeUnit.SECONDS))
            assertNull(request.getHeader("Authorization"))
            assertNull(request.getHeader("Cookie"))
            assertNull(request.getHeader("Referer"))
            assertEquals("nuvio-test", request.getHeader("User-Agent"))
            assertEquals("*/*", request.getHeader("Accept"))
        }
    }

    @Test
    fun sameOriginRefreshKeepsApprovedHeadersButDropsCredentials(): Unit = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("same-origin-media"))
            val staleUrl = server.url("/tr/480p.mp4?expires=stale").toString()
            val freshUrl = server.url("/tr/480p.mp4?expires=fresh").toString()
            CaliumContentProvider.install(source(freshUrl))
            val referer = server.url("/").toString()
            val scheduler = AndroidDownloadScheduler(context)
            val item = caliumItem(
                label = "same-origin",
                staleUrl = staleUrl,
                headers = mapOf(
                    "Referer" to referer,
                    "Authorization" to "Bearer calium-api-session",
                    "Cookie" to "calium_session=secret",
                    "User-Agent" to "nuvio-test",
                ),
            )

            assertFalse(scheduler.execute(scheduler.store.begin(item)) { })

            val completed = assertNotNull(scheduler.store.get(item.fileName)?.item)
            assertEquals(freshUrl, completed.sourceUrl)
            assertEquals(setOf("Referer", "User-Agent"), completed.sourceHeaders.keys)

            val request = assertNotNull(server.takeRequest(1, TimeUnit.SECONDS))
            assertEquals(referer, request.getHeader("Referer"))
            assertNull(request.getHeader("Authorization"))
            assertNull(request.getHeader("Cookie"))
        }
    }

    private fun caliumItem(
        label: String,
        staleUrl: String = "http://127.0.0.1:9/tr/480p.mp4?expires=stale",
        headers: Map<String, String> = mapOf("Authorization" to "Bearer test"),
    ): DownloadItem = downloadItem(staleUrl, "calium-$label").copy(
        fileName = "calium-$label-${UUID.randomUUID()}.mp4",
        contentType = "series",
        parentMetaId = "calium:1001",
        parentMetaType = "series",
        videoId = "calium:1001:1:1",
        seasonNumber = 1,
        episodeNumber = 1,
        providerName = "Calium",
        providerAddonId = "calium",
        sourceRenditionKey = "calium:tr",
        sourceQualityLabel = "480p",
        sourceAudioLabel = "Türkçe Dublaj",
        sourceStreamType = "mp4",
        sourceHeaders = headers,
    )

    private fun source(freshUrl: String): CaliumContentSource =
        object : CaliumContentSource {
            override suspend fun home(): CaliumHomeFeed = error("unused")

            override suspend fun discover(
                kind: CaliumContentKind,
                genreId: String?,
                page: Int,
            ): CaliumCatalogPage = error("unused")

            override suspend fun search(query: String, page: Int): CaliumCatalogPage = error("unused")

            override suspend fun details(contentId: String): CaliumAnimeDetail = error("unused")

            override suspend fun episodeSources(
                contentId: String,
                season: Int,
                episode: Int,
            ): CaliumEpisodeSources = CaliumEpisodeSources(
                groups = listOf(
                    CaliumSourceGroup(
                        group = "original",
                        name = "Japonca (Orijinal)",
                        items = listOf(
                            CaliumSourceItem(
                                quality = "480",
                                link = "http://127.0.0.1:9/original/480p.mp4?expires=stale",
                                type = "mp4",
                            ),
                        ),
                    ),
                    CaliumSourceGroup(
                        group = "tr",
                        name = "Türkçe Dublaj",
                        items = listOf(CaliumSourceItem(quality = "480", link = freshUrl, type = "mp4")),
                    ),
                ),
            )

            override suspend fun introSong(
                contentId: String,
                season: Int,
                episode: Int,
                episodeId: String?,
            ): CaliumIntroSong? = error("unused")

            override suspend fun similar(contentId: String): List<CaliumAnimeSummary> = error("unused")
        }
}
