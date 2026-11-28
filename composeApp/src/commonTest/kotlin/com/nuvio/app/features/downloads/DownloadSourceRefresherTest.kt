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
import com.nuvio.app.features.caliumcontent.CaliumSubtitle
import com.nuvio.app.features.streams.StreamSubtitle
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

class DownloadSourceRefresherTest {
    @AfterTest
    fun tearDown() {
        CaliumContentProvider.clear()
    }

    @Test
    fun `refreshes the signed url of the exact persisted rendition`() = runBlocking {
        val source = FakeCaliumSource(
            groups = listOf(
                group("original", "Japonca (Orijinal)", "480" to "https://cdn.example/original/480p.mp4?sig=o"),
                group("tr", "Türkçe Dublaj", "480" to "https://cdn.example/tr/480p.mp4?sig=fresh"),
            ),
            subtitles = listOf(CaliumSubtitle(group = "tr", name = "Türkçe", link = "https://cdn.example/tr.vtt?sig=fresh")),
        )
        CaliumContentProvider.install(source)
        val stale = item(
            url = "https://cdn.example/tr/480p.mp4?sig=stale",
            sourceSubtitles = listOf(StreamSubtitle("https://cdn.example/tr.vtt?sig=stale", "tr")),
        )

        val refreshed = DownloadSourceRefresher.refresh(stale)

        assertEquals("https://cdn.example/tr/480p.mp4?sig=fresh", refreshed.sourceUrl)
        assertEquals("480p", refreshed.sourceQualityLabel)
        assertEquals("Türkçe Dublaj", refreshed.sourceAudioLabel)
        assertEquals("calium:tr", refreshed.sourceRenditionKey)
        assertEquals(listOf("https://cdn.example/tr.vtt?sig=stale"), refreshed.sourceSubtitles.map { it.url })
        assertEquals(stale.sourceHeaders, refreshed.sourceHeaders)
        assertEquals(1, source.episodeSourceCalls)
    }

    @Test
    fun `never substitutes a different quality for the persisted rendition`() = runBlocking {
        CaliumContentProvider.install(
            FakeCaliumSource(
                groups = listOf(
                    group("tr", "Türkçe Dublaj", "1080" to "https://cdn.example/tr/1080p.mp4?sig=fresh"),
                    group("original", "Japonca (Orijinal)", "480" to "https://cdn.example/original/480p.mp4?sig=fresh"),
                ),
            ),
        )
        val stale = item(url = "https://cdn.example/tr/480p.mp4?sig=stale")

        val refreshed = DownloadSourceRefresher.refresh(stale)

        assertSame(stale, refreshed)
    }

    @Test
    fun `never substitutes a different audio group for the persisted rendition`() = runBlocking {
        CaliumContentProvider.install(
            FakeCaliumSource(
                groups = listOf(
                    group("original", "Japonca (Orijinal)", "480" to "https://cdn.example/original/480p.mp4?sig=fresh"),
                ),
            ),
        )
        val stale = item(url = "https://cdn.example/tr/480p.mp4?sig=stale")

        val refreshed = DownloadSourceRefresher.refresh(stale)

        assertSame(stale, refreshed)
    }

    @Test
    fun `never replaces a progressive download with an hls variant`() = runBlocking {
        CaliumContentProvider.install(
            FakeCaliumSource(
                groups = listOf(
                    group("tr", "Türkçe Dublaj", "480" to "https://cdn.example/tr/480p/master.m3u8?sig=fresh", type = "hls"),
                ),
            ),
        )
        val stale = item(url = "https://cdn.example/tr/480p.mp4?sig=stale", sourceStreamType = "mp4")

        val refreshed = DownloadSourceRefresher.refresh(stale)

        assertSame(stale, refreshed)
    }

    @Test
    fun `does not copy provider request headers or cookies into the download`() = runBlocking {
        val source = FakeCaliumSource(
            groups = listOf(
                group("tr", "Türkçe Dublaj", "480" to "https://cdn.example/tr/480p.mp4?sig=fresh"),
            ),
        )
        CaliumContentProvider.install(source)
        val stale = item(
            url = "https://cdn.example/tr/480p.mp4?sig=stale",
            headers = mapOf(
                "User-Agent" to "nuvio",
                "Authorization" to "Bearer calium-api",
                "Cookie" to "calium_session=secret",
            ),
        )

        val refreshed = DownloadSourceRefresher.refresh(stale)

        assertEquals(mapOf("User-Agent" to "nuvio"), refreshed.sourceHeaders)
    }

    @Test
    fun `legacy item without rendition key refreshes only on a unique label match`() = runBlocking {
        CaliumContentProvider.install(
            FakeCaliumSource(
                groups = listOf(
                    group("tr", "Türkçe Dublaj", "480" to "https://cdn.example/tr/480p.mp4?sig=fresh"),
                ),
            ),
        )
        val legacy = legacyItem()

        val refreshed = DownloadSourceRefresher.refresh(legacy)

        assertEquals("https://cdn.example/tr/480p.mp4?sig=fresh", refreshed.sourceUrl)
    }

    @Test
    fun `ambiguous legacy labels are left untouched`() = runBlocking {
        CaliumContentProvider.install(
            FakeCaliumSource(
                groups = listOf(
                    group("tr", "Türkçe Dublaj", "480" to "https://cdn.example/a/480p.mp4?sig=fresh"),
                    group("tr2", "Türkçe Dublaj", "480" to "https://cdn.example/b/480p.mp4?sig=fresh"),
                ),
            ),
        )
        val legacy = legacyItem()

        val refreshed = DownloadSourceRefresher.refresh(legacy)

        assertSame(legacy, refreshed)
    }

    @Test
    fun `legacy item without a quality label is not refreshed`() = runBlocking {
        val source = FakeCaliumSource(
            groups = listOf(
                group("tr", "Türkçe Dublaj", "480" to "https://cdn.example/tr/480p.mp4?sig=fresh"),
            ),
        )
        CaliumContentProvider.install(source)
        val legacy = legacyItem().copy(streamTitle = "Stream")

        val refreshed = DownloadSourceRefresher.refresh(legacy)

        assertSame(legacy, refreshed)
        assertEquals(0, source.episodeSourceCalls)
    }

    @Test
    fun `calium session cookies are stripped even when the url is unchanged`() = runBlocking {
        val freshUrl = "https://cdn.example/tr/480p.mp4?sig=fresh"
        CaliumContentProvider.install(
            FakeCaliumSource(
                groups = listOf(group("tr", "Türkçe Dublaj", "480" to freshUrl)),
            ),
        )
        val item = item(
            url = freshUrl,
            headers = mapOf(
                "Cookie" to "calium_session=secret",
                "Authorization" to "Bearer calium-api",
                "User-Agent" to "nuvio",
            ),
        )

        val refreshed = DownloadSourceRefresher.refresh(item)

        assertEquals(freshUrl, refreshed.sourceUrl)
        assertEquals(mapOf("User-Agent" to "nuvio"), refreshed.sourceHeaders)
    }

    @Test
    fun `cross origin refresh drops credentials and origin bound headers`() = runBlocking {
        CaliumContentProvider.install(
            FakeCaliumSource(
                groups = listOf(
                    group("tr", "Türkçe Dublaj", "480" to "https://cdn2.example/tr/480p.mp4?sig=fresh"),
                ),
            ),
        )
        val stale = item(
            url = "https://cdn1.example/tr/480p.mp4?sig=stale",
            headers = mapOf(
                "User-Agent" to "nuvio",
                "Accept" to "*/*",
                "Referer" to "https://calium.fun/",
                "Origin" to "https://calium.fun",
                "Authorization" to "Bearer calium-api",
                "Cookie" to "calium_session=secret",
            ),
        )

        val refreshed = DownloadSourceRefresher.refresh(stale)

        assertEquals("https://cdn2.example/tr/480p.mp4?sig=fresh", refreshed.sourceUrl)
        assertEquals(mapOf("User-Agent" to "nuvio", "Accept" to "*/*"), refreshed.sourceHeaders)
    }

    @Test
    fun `same origin refresh keeps approved media headers but drops credentials`() = runBlocking {
        CaliumContentProvider.install(
            FakeCaliumSource(
                groups = listOf(
                    group("tr", "Türkçe Dublaj", "480" to "https://cdn1.example/tr/480p.mp4?sig=fresh"),
                ),
            ),
        )
        val stale = item(
            url = "https://cdn1.example/tr/480p.mp4?sig=stale",
            headers = mapOf(
                "User-Agent" to "nuvio",
                "Referer" to "https://cdn1.example/",
                "Authorization" to "Bearer calium-api",
                "Cookie" to "calium_session=secret",
            ),
        )

        val refreshed = DownloadSourceRefresher.refresh(stale)

        assertEquals(
            mapOf("User-Agent" to "nuvio", "Referer" to "https://cdn1.example/"),
            refreshed.sourceHeaders,
        )
    }

    @Test
    fun `refreshes only exact subtitle track identities`() = runBlocking {
        CaliumContentProvider.install(
            FakeCaliumSource(
                groups = listOf(
                    group("tr", "Türkçe Dublaj", "480" to "https://cdn.example/tr/480p.mp4?sig=fresh"),
                ),
                subtitles = listOf(
                    CaliumSubtitle(group = "tr", name = "Türkçe", link = "https://cdn.example/tr.vtt?sig=fresh"),
                    CaliumSubtitle(group = "en", name = "English", link = "https://cdn.example/en.vtt?sig=fresh"),
                    CaliumSubtitle(group = "fr", name = "Français", link = "https://cdn.example/fr.vtt?sig=fresh"),
                ),
            ),
        )
        val existing = listOf(
            StreamSubtitle("https://cdn.example/tr.vtt?sig=stale", "tr", "Türkçe"),
            StreamSubtitle("https://cdn.example/en.vtt?sig=stale", "en", "English"),
        )
        val stale = item(
            url = "https://cdn.example/tr/480p.mp4?sig=stale",
            sourceSubtitles = existing,
        )

        val refreshed = DownloadSourceRefresher.refresh(stale)

        assertEquals(
            listOf("https://cdn.example/tr.vtt?sig=fresh", "https://cdn.example/en.vtt?sig=fresh"),
            refreshed.sourceSubtitles.map { it.url },
        )
        assertEquals(existing.map { it.language to it.name }, refreshed.sourceSubtitles.map { it.language to it.name })
    }

    @Test
    fun `ambiguous refreshed subtitle identity is left untouched`() = runBlocking {
        CaliumContentProvider.install(
            FakeCaliumSource(
                groups = listOf(
                    group("tr", "Türkçe Dublaj", "480" to "https://cdn.example/tr/480p.mp4?sig=fresh"),
                ),
                subtitles = listOf(
                    CaliumSubtitle(group = "tr", name = "Türkçe", link = "https://cdn.example/a.vtt"),
                    CaliumSubtitle(group = "tr", name = "Türkçe", link = "https://cdn.example/b.vtt"),
                ),
            ),
        )
        val existing = listOf(StreamSubtitle("https://cdn.example/tr.vtt?sig=stale", "tr", "Türkçe"))
        val stale = item(
            url = "https://cdn.example/tr/480p.mp4?sig=stale",
            sourceSubtitles = existing,
        )

        val refreshed = DownloadSourceRefresher.refresh(stale)

        assertEquals(existing.map { it.url }, refreshed.sourceSubtitles.map { it.url })
    }

    @Test
    fun `series without persisted season and episode is not refreshed`() = runBlocking {
        val source = FakeCaliumSource(
            groups = listOf(
                group("tr", "Türkçe Dublaj", "480" to "https://cdn.example/tr/480p.mp4?sig=fresh"),
            ),
        )
        CaliumContentProvider.install(source)
        val incomplete = item(url = "https://cdn.example/tr/480p.mp4?sig=stale").copy(
            seasonNumber = null,
            episodeNumber = null,
        )

        val refreshed = DownloadSourceRefresher.refresh(incomplete)

        assertSame(incomplete, refreshed)
        assertEquals(0, source.episodeSourceCalls)
    }

    @Test
    fun `movie downloads refresh through the single feature episode`() = runBlocking {
        CaliumContentProvider.install(
            FakeCaliumSource(
                groups = listOf(
                    group("tr", "Türkçe Dublaj", "480" to "https://cdn.example/tr/480p.mp4?sig=fresh"),
                ),
            ),
        )
        val movie = item(
            url = "https://cdn.example/tr/480p.mp4?sig=stale",
            parentMetaId = "calium:2001",
            videoId = "calium:2001",
        ).copy(
            contentType = "movie",
            parentMetaType = "movie",
            seasonNumber = null,
            episodeNumber = null,
        )

        val refreshed = DownloadSourceRefresher.refresh(movie)

        assertEquals("https://cdn.example/tr/480p.mp4?sig=fresh", refreshed.sourceUrl)
    }

    @Test
    fun `transient provider failure keeps the persisted url for normal retries`() = runBlocking {
        val source = FakeCaliumSource(
            groups = listOf(
                group("tr", "Türkçe Dublaj", "480" to "https://cdn.example/tr/480p.mp4?sig=fresh"),
            ),
        ).apply { failure = IllegalStateException("network down") }
        CaliumContentProvider.install(source)
        val stale = item(url = "https://cdn.example/tr/480p.mp4?sig=stale")

        val refreshed = DownloadSourceRefresher.refresh(stale)

        assertSame(stale, refreshed)
    }

    @Test
    fun `non calium downloads never ask the provider`() = runBlocking {
        val source = FakeCaliumSource(
            groups = listOf(
                group("tr", "Türkçe Dublaj", "480" to "https://cdn.example/tr/480p.mp4?sig=fresh"),
            ),
        )
        CaliumContentProvider.install(source)
        val foreign = item(
            url = "https://cdn.example/tr/480p.mp4?sig=stale",
            providerAddonId = "other-addon",
            parentMetaId = "tt1234567",
            videoId = "tt1234567",
        )

        val refreshed = DownloadSourceRefresher.refresh(foreign)

        assertSame(foreign, refreshed)
        assertEquals(0, source.episodeSourceCalls)
    }

    @Test
    fun `rendition labels use stored calium quality and audio only`() {
        assertEquals("480p • Türkçe Dublaj", item(url = "https://cdn.example/x.mp4").renditionLabel())
        assertNull(
            item(url = "https://cdn.example/x.mp4", providerAddonId = "other-addon").renditionLabel(),
        )
        assertEquals("480p • Türkçe Dublaj", legacyItem().renditionLabel())
        assertNull(legacyItem().copy(streamTitle = "Stream").renditionLabel())
        assertEquals("480p", legacyItem().copy(streamSubtitle = null).renditionLabel())
    }

    private fun item(
        url: String,
        providerAddonId: String? = "calium",
        parentMetaId: String = "calium:1001",
        videoId: String = "calium:1001:1:1",
        sourceStreamType: String? = "mp4",
        sourceSubtitles: List<StreamSubtitle> = emptyList(),
        headers: Map<String, String> = emptyMap(),
    ) = DownloadItem(
        id = "download-1",
        contentType = "series",
        parentMetaId = parentMetaId,
        parentMetaType = "series",
        videoId = videoId,
        title = "QA Loopback Anime",
        seasonNumber = 1,
        episodeNumber = 1,
        episodeTitle = "Bölüm 1",
        streamTitle = "480p",
        streamSubtitle = "Türkçe Dublaj",
        providerName = "Calium",
        providerAddonId = providerAddonId,
        sourceUrl = url,
        sourceStreamType = sourceStreamType,
        sourceRenditionKey = if (providerAddonId == "calium") "calium:tr" else null,
        sourceQualityLabel = if (providerAddonId == "calium") "480p" else null,
        sourceAudioLabel = if (providerAddonId == "calium") "Türkçe Dublaj" else null,
        sourceHeaders = headers,
        sourceSubtitles = sourceSubtitles,
        fileName = "episode.mp4",
        status = DownloadStatus.Paused,
        createdAtEpochMs = 1L,
        updatedAtEpochMs = 1L,
    )

    private fun legacyItem() = item(url = "https://cdn.example/tr/480p.mp4?sig=stale").copy(
        sourceRenditionKey = null,
        sourceQualityLabel = null,
        sourceAudioLabel = null,
    )

    private fun group(
        key: String,
        label: String,
        vararg variants: Pair<String, String>,
        type: String = "mp4",
    ) = CaliumSourceGroup(
        group = key,
        name = label,
        items = variants.map { (quality, link) -> CaliumSourceItem(quality = quality, link = link, type = type) },
    )

    private class FakeCaliumSource(
        private val groups: List<CaliumSourceGroup>,
        private val subtitles: List<CaliumSubtitle> = emptyList(),
    ) : CaliumContentSource {
        var episodeSourceCalls = 0
        var failure: Throwable? = null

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
        ): CaliumEpisodeSources {
            episodeSourceCalls += 1
            failure?.let { throw it }
            return CaliumEpisodeSources(subtitles = subtitles, groups = groups)
        }

        override suspend fun introSong(
            contentId: String,
            season: Int,
            episode: Int,
            episodeId: String?,
        ): CaliumIntroSong? = error("unused")

        override suspend fun similar(contentId: String): List<CaliumAnimeSummary> = error("unused")
    }
}
