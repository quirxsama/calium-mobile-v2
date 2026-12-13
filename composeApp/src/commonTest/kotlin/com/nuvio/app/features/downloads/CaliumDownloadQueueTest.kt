package com.nuvio.app.features.downloads

import com.nuvio.app.features.caliumcontent.toStreamItems
import com.nuvio.app.features.caliumcontent.CaliumAnimeDetail
import com.nuvio.app.features.caliumcontent.CaliumAnimeSummary
import com.nuvio.app.features.caliumcontent.CaliumCatalogPage
import com.nuvio.app.features.caliumcontent.CaliumContentKind
import com.nuvio.app.features.caliumcontent.CaliumContentSource
import com.nuvio.app.features.caliumcontent.CaliumEpisodeSources
import com.nuvio.app.features.caliumcontent.CaliumHomeFeed
import com.nuvio.app.features.caliumcontent.CaliumIntroSong
import com.nuvio.app.features.caliumcontent.CaliumSourceGroup
import com.nuvio.app.features.caliumcontent.CaliumSourceItem
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.streams.StreamItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class CaliumDownloadQueueTest {
    @Test
    fun smartDownloadsPreferTheExactKeyAndRequireTheRequestedQuality() {
        val streams = episode(
            group("a", "Türkçe", "1080" to "https://cdn.example/a.mp4"),
            group("b", "Türkçe", "720" to "https://cdn.example/b.mp4"),
        ).toStreamItems()
        val selection = CaliumDownloadSelection("calium:b", "Türkçe", "720p")
        val catalog = buildCaliumDownloadCatalog(streams, true)
        assertEquals("calium:b", catalog.smartStreamFor(selection)?.behaviorHints?.bingeGroup)
        assertEquals(null, catalog.smartStreamFor(selection.copy(qualityLabel = "1080p")))
        assertEquals(null, catalog.smartStreamFor(selection.copy(audioKey = null, audioLabel = "English")))
        val renamed = selection.copy(audioKey = "calium:old", qualityLabel = "1080p")
        assertEquals("calium:a", catalog.smartStreamFor(renamed)?.behaviorHints?.bingeGroup)
    }

    @Test
    fun catalogRanks4kAbove1080p() {
        val streams = episode(
            group("tr", "Türkçe", "1080" to "https://cdn.example/a.mp4", "4K" to "https://cdn.example/b.mp4"),
        ).toStreamItems()
        assertEquals("4K", buildCaliumDownloadCatalog(streams, true).defaultSelection()?.qualityLabel)
    }

    @Test
    fun `queues one exact native episode id and the chosen rendition`() = runTest {
        val source = FakeCaliumSource { _, _ ->
            episode(
                group(
                    key = "original",
                    name = "Japonca (Orijinal)",
                    "1080" to "https://cdn.example/original/1080p.mp4",
                ),
                group(
                    key = "tr",
                    name = "Türkçe Dublaj",
                    "1080" to "https://cdn.example/tr/1080p.mp4",
                    "720" to "https://cdn.example/tr/720p.mp4",
                ),
            )
        }
        val sink = RecordingSink()

        val summary = queueCaliumDownloads(
            source = source,
            meta = meta(),
            targets = listOf(target(episode = 3)),
            selection = CaliumDownloadSelection(
                audioKey = "calium:tr",
                audioLabel = "Türkçe Dublaj",
                qualityLabel = "720p",
            ),
            hlsSupported = true,
            sink = sink,
        )

        assertEquals(1, summary.requested)
        assertEquals(1, summary.queued)
        assertEquals(0, summary.failed)
        assertEquals(listOf("calium:1001:1:3"), sink.enqueued.map { it.target.videoId })
        assertEquals("calium:1001", sink.enqueued.single().meta.contentId)
        assertEquals("https://cdn.example/tr/720p.mp4", sink.enqueued.single().stream.playableDirectUrl)
        assertEquals(listOf(3), source.requestedEpisodes)
    }

    @Test
    fun `duplicate targets are collapsed and saved episodes never reach the provider`() = runTest {
        val source = FakeCaliumSource { _, _ ->
            episode(group(key = "tr", name = "Türkçe Dublaj", "1080" to "https://cdn.example/tr/1080p.mp4"))
        }
        val sink = RecordingSink(
            existing = CaliumDownloadExisting(
                logicalKeys = setOf(
                    downloadLogicalContentKey(
                        parentMetaId = "calium:1001",
                        seasonNumber = 1,
                        episodeNumber = 1,
                        isCalium = true,
                        qualityLabel = "1080p",
                        audioLabel = "Türkçe Dublaj",
                    ),
                ),
            ),
        )

        val summary = queueCaliumDownloads(
            source = source,
            meta = meta(),
            targets = listOf(target(1), target(2), target(1)),
            selection = selection(),
            hlsSupported = true,
            sink = sink,
        )

        assertEquals(2, summary.requested)
        assertEquals(1, summary.skippedExisting)
        assertEquals(1, summary.queued)
        assertEquals(listOf(2), source.requestedEpisodes)
        assertEquals(listOf("calium:1001:1:2"), sink.enqueued.map { it.target.videoId })
    }

    @Test
    fun `selected subset queues only explicit episodes and never expands to the season`() = runTest {
        val source = FakeCaliumSource { _, _ ->
            episode(group(key = "tr", name = "Türkçe Dublaj", "1080" to "https://cdn.example/tr/1080p.mp4"))
        }
        val sink = RecordingSink()

        val summary = queueCaliumDownloads(
            source = source,
            meta = meta(),
            targets = listOf(target(2), target(4), target(2)),
            selection = selection(),
            hlsSupported = true,
            sink = sink,
        )

        assertEquals(2, summary.requested)
        assertEquals(2, summary.queued)
        assertEquals(listOf(2, 4), source.requestedEpisodes)
        assertEquals(
            listOf("calium:1001:1:2", "calium:1001:1:4"),
            sink.enqueued.map { it.target.videoId },
        )
    }

    @Test
    fun `different rendition of the same episode is queued beside the existing one`() = runTest {
        val source = FakeCaliumSource { _, _ ->
            episode(
                group(key = "tr", name = "Türkçe Dublaj", "1080" to "https://cdn.example/tr/1080p.mp4"),
                group(key = "original", name = "Japonca (Orijinal)", "1080" to "https://cdn.example/original/1080p.mp4"),
            )
        }
        val sink = RecordingSink(
            existing = CaliumDownloadExisting(
                logicalKeys = setOf(
                    downloadLogicalContentKey(
                        parentMetaId = "calium:1001",
                        seasonNumber = 1,
                        episodeNumber = 2,
                        isCalium = true,
                        qualityLabel = "720p",
                        audioLabel = "Türkçe Dublaj",
                    ),
                ),
            ),
        )

        val summary = queueCaliumDownloads(
            source = source,
            meta = meta(),
            targets = listOf(target(2)),
            selection = selection(quality = "1080p"),
            hlsSupported = true,
            sink = sink,
        )

        assertEquals(1, summary.queued)
        assertEquals(0, summary.skippedExisting)
        assertEquals(listOf(2), source.requestedEpisodes)
        assertEquals(listOf("calium:1001:1:2"), sink.enqueued.map { it.target.videoId })
    }

    @Test
    fun `same episode with a different audio group is queued`() = runTest {
        val source = FakeCaliumSource { _, _ ->
            episode(
                group(key = "tr", name = "Türkçe Dublaj", "1080" to "https://cdn.example/tr/1080p.mp4"),
                group(key = "original", name = "Japonca (Orijinal)", "1080" to "https://cdn.example/original/1080p.mp4"),
            )
        }
        val sink = RecordingSink(
            existing = CaliumDownloadExisting(
                logicalKeys = setOf(
                    downloadLogicalContentKey(
                        parentMetaId = "calium:1001",
                        seasonNumber = 1,
                        episodeNumber = 2,
                        isCalium = true,
                        qualityLabel = "1080p",
                        audioLabel = "Türkçe Dublaj",
                    ),
                ),
            ),
        )

        val summary = queueCaliumDownloads(
            source = source,
            meta = meta(),
            targets = listOf(target(2)),
            selection = CaliumDownloadSelection(
                audioKey = "calium:original",
                audioLabel = "Japonca (Orijinal)",
                qualityLabel = "1080p",
            ),
            hlsSupported = true,
            sink = sink,
        )

        assertEquals(1, summary.queued)
        assertEquals(0, summary.skippedExisting)
        assertEquals("https://cdn.example/original/1080p.mp4", sink.enqueued.single().stream.playableDirectUrl)
    }

    @Test
    fun `selected meta videos become exact deduped native targets`() {
        val meta = MetaDetails(id = "calium:1001", type = "series", name = "Test Anime")
        val videos = listOf(
            MetaVideo(id = "calium:1001:1:3", title = "Episode 3", season = 1, episode = 3),
            MetaVideo(id = "calium:1001:1:3", title = "Episode 3 duplicate", season = 1, episode = 3),
            MetaVideo(id = "calium:1001:2:1", title = "Episode 1", season = 2, episode = 1),
        )

        val targets = buildCaliumTargets(meta = meta, videos = videos, isMovie = false)

        assertEquals(
            listOf("calium:1001:1:3", "calium:1001:2:1"),
            targets.map { it.videoId },
        )
        assertEquals(
            listOf("calium:1001|1|3", "calium:1001|2|1"),
            targets.map { it.logicalKey },
        )
    }

    @Test
    fun `movie renditions use the movie key and co-exist by audio or quality`() = runTest {
        val source = FakeCaliumSource { _, _ ->
            episode(
                group(key = "tr", name = "Türkçe Dublaj", "1080" to "https://cdn.example/tr/1080p.mp4"),
                group(key = "original", name = "Japonca (Orijinal)", "1080" to "https://cdn.example/original/1080p.mp4"),
            )
        }
        val sink = RecordingSink(
            existing = CaliumDownloadExisting(
                logicalKeys = setOf(
                    downloadLogicalContentKey(
                        parentMetaId = "calium:movie-1",
                        seasonNumber = null,
                        episodeNumber = null,
                        isCalium = true,
                        qualityLabel = "720p",
                        audioLabel = "Türkçe Dublaj",
                    ),
                ),
            ),
        )
        val movie = CaliumDownloadTarget(
            parentMetaId = "calium:movie-1",
            videoId = "calium:movie-1:1:1",
            season = 1,
            episode = 1,
            episodeTitle = null,
            episodeThumbnail = null,
            isMovie = true,
        )

        val summary = queueCaliumDownloads(
            source = source,
            meta = meta().copy(contentId = "calium:movie-1", contentType = "movie"),
            targets = listOf(movie),
            selection = selection(quality = "1080p"),
            hlsSupported = true,
            sink = sink,
        )

        assertEquals(1, summary.queued)
        assertEquals(0, summary.skippedExisting)
        assertEquals(listOf("calium:movie-1:1:1"), sink.enqueued.map { it.target.videoId })
    }

    @Test
    fun `a failed episode does not abort the rest of the season`() = runTest {
        val source = FakeCaliumSource { _, episodeNumber ->
            when (episodeNumber) {
                1 -> error("provider failed")
                2 -> episode(
                    group(key = "original", name = "Japonca (Orijinal)", "1080" to "https://cdn.example/original/1080p.mp4"),
                )
                else -> episode(
                    group(key = "tr", name = "Türkçe Dublaj", "1080" to "https://cdn.example/tr/1080p.mp4"),
                )
            }
        }
        val sink = RecordingSink()

        val summary = queueCaliumDownloads(
            source = source,
            meta = meta(),
            targets = listOf(target(1), target(2), target(3)),
            selection = selection(),
            hlsSupported = true,
            sink = sink,
        )

        assertEquals(3, summary.requested)
        assertEquals(1, summary.failed)
        assertEquals(1, summary.unavailable)
        assertEquals(1, summary.queued)
        assertEquals(listOf("calium:1001:1:3"), sink.enqueued.map { it.target.videoId })
    }

    @Test
    fun `quality falls back inside the selected audio group only`() = runTest {
        val source = FakeCaliumSource { _, _ ->
            episode(
                group(key = "original", name = "Japonca (Orijinal)", "2160" to "https://cdn.example/original/2160p.mp4"),
                group(
                    key = "tr",
                    name = "Türkçe Dublaj",
                    "1080" to "https://cdn.example/tr/1080p.mp4",
                    "720" to "https://cdn.example/tr/720p.mp4",
                ),
            )
        }
        val sink = RecordingSink()

        val summary = queueCaliumDownloads(
            source = source,
            meta = meta(),
            targets = listOf(target(1)),
            selection = selection(quality = "2160p"),
            hlsSupported = true,
            sink = sink,
        )

        assertEquals(1, summary.queued)
        assertEquals("https://cdn.example/tr/1080p.mp4", sink.enqueued.single().stream.playableDirectUrl)
    }

    @Test
    fun `missing selected audio group is unavailable instead of silently switching`() = runTest {
        val source = FakeCaliumSource { _, _ ->
            episode(
                group(key = "original", name = "Japonca (Orijinal)", "1080" to "https://cdn.example/original/1080p.mp4"),
            )
        }
        val sink = RecordingSink()

        val summary = queueCaliumDownloads(
            source = source,
            meta = meta(),
            targets = listOf(target(1)),
            selection = selection(),
            hlsSupported = true,
            sink = sink,
        )

        assertEquals(0, summary.queued)
        assertEquals(1, summary.unavailable)
        assertTrue(sink.enqueued.isEmpty())
    }

    @Test
    fun `hls is unavailable when the platform downloader cannot assemble it`() = runTest {
        val source = FakeCaliumSource { _, _ ->
            episode(
                group(
                    key = "tr",
                    name = "Türkçe Dublaj",
                    "1080" to "https://cdn.example/tr/index.m3u8",
                    type = "hls",
                ),
            )
        }
        val sink = RecordingSink()

        val summary = queueCaliumDownloads(
            source = source,
            meta = meta(),
            targets = listOf(target(1)),
            selection = selection(),
            hlsSupported = false,
            sink = sink,
        )

        assertEquals(0, summary.queued)
        assertEquals(1, summary.unavailable)
        assertTrue(sink.enqueued.isEmpty())
    }

    @Test
    fun `unlabelled quality is unavailable instead of creating an ambiguous row`() = runTest {
        val source = FakeCaliumSource { _, _ ->
            CaliumEpisodeSources(
                groups = listOf(
                    CaliumSourceGroup(
                        group = "tr",
                        name = "Türkçe Dublaj",
                        items = listOf(
                            CaliumSourceItem(
                                quality = null,
                                link = "https://cdn.example/tr/unknown.mp4",
                                type = "mp4",
                            ),
                        ),
                    ),
                ),
            )
        }
        val sink = RecordingSink()

        val summary = queueCaliumDownloads(
            source = source,
            meta = meta(),
            targets = listOf(target(1)),
            selection = selection(),
            hlsSupported = true,
            sink = sink,
        )

        assertEquals(0, summary.queued)
        assertEquals(1, summary.unavailable)
        assertTrue(sink.enqueued.isEmpty())
    }

    @Test
    fun `cancellation is rethrown and stops the remaining episodes`() = runTest {
        val source = FakeCaliumSource { _, episodeNumber ->
            if (episodeNumber == 2) throw CancellationException("cancelled")
            episode(group(key = "tr", name = "Türkçe Dublaj", "1080" to "https://cdn.example/tr/1080p.mp4"))
        }
        val sink = RecordingSink()

        assertFailsWith<CancellationException> {
            queueCaliumDownloads(
                source = source,
                meta = meta(),
                targets = listOf(target(1), target(2), target(3)),
                selection = selection(),
                hlsSupported = true,
                sink = sink,
            )
        }

        assertEquals(listOf("calium:1001:1:1"), sink.enqueued.map { it.target.videoId })
        assertEquals(listOf(1, 2), source.requestedEpisodes)
    }

    @Test
    fun `catalog exposes provider order and skips unsupported hls`() {
        val catalog = buildCaliumDownloadCatalog(
            streams = listOf(
                stream("calium:tr", "Türkçe Dublaj", "1080p", "https://cdn.example/tr/1080p.m3u8", "hls"),
                stream("calium:tr", "Türkçe Dublaj", "720p", "https://cdn.example/tr/720p.mp4", "mp4"),
                stream("calium:original", "Japonca (Orijinal)", "2160p", "https://cdn.example/original/2160p.mp4", "mp4"),
            ),
            hlsSupported = false,
        )

        assertEquals(listOf("Türkçe Dublaj", "Japonca (Orijinal)"), catalog.audios.map { it.label })
        assertEquals(listOf("720p"), catalog.audios.first().qualities.map { it.label })
        assertEquals(
            CaliumDownloadSelection("calium:tr", "Türkçe Dublaj", "720p"),
            catalog.defaultSelection(),
        )
        assertEquals(
            "720p",
            catalog.qualityFor(
                CaliumDownloadSelection("calium:tr", "Türkçe Dublaj", "1080p"),
            )?.label,
        )
    }

    private fun meta(): CaliumDownloadMeta = CaliumDownloadMeta(
        contentId = "calium:1001",
        contentType = "series",
        title = "Test Anime",
        poster = "https://cdn.example/poster.jpg",
        background = null,
        logo = null,
    )

    private fun target(episode: Int): CaliumDownloadTarget = CaliumDownloadTarget(
        parentMetaId = "calium:1001",
        videoId = "calium:1001:1:$episode",
        season = 1,
        episode = episode,
        episodeTitle = "Episode $episode",
        episodeThumbnail = "https://cdn.example/ep$episode.jpg",
        isMovie = false,
    )

    private fun selection(quality: String = "1080p") = CaliumDownloadSelection(
        audioKey = "calium:tr",
        audioLabel = "Türkçe Dublaj",
        qualityLabel = quality,
    )

    private fun group(
        key: String,
        name: String,
        vararg items: Pair<String, String>,
        type: String = "mp4",
    ): CaliumSourceGroup = CaliumSourceGroup(
        group = key,
        name = name,
        items = items.map { (quality, link) ->
            CaliumSourceItem(quality = quality, link = link, type = type)
        },
    )

    private fun episode(vararg groups: CaliumSourceGroup): CaliumEpisodeSources =
        CaliumEpisodeSources(groups = groups.toList())

    private fun stream(
        key: String,
        audio: String,
        quality: String,
        url: String,
        type: String,
    ): StreamItem = StreamItem(
        name = quality,
        description = audio,
        url = url,
        sourceName = audio,
        addonName = "Calium",
        addonId = "calium",
        streamType = type,
        behaviorHints = com.nuvio.app.features.streams.StreamBehaviorHints(bingeGroup = key),
    )

    private class RecordingSink(
        private val existing: CaliumDownloadExisting = CaliumDownloadExisting(),
        private val results: Map<String, DownloadEnqueueResult> = emptyMap(),
    ) : CaliumDownloadQueueSink {
        val enqueued = mutableListOf<Enqueued>()

        override fun existing(): CaliumDownloadExisting = existing

        override fun enqueue(
            meta: CaliumDownloadMeta,
            target: CaliumDownloadTarget,
            stream: StreamItem,
        ): DownloadEnqueueResult {
            enqueued += Enqueued(meta, target, stream)
            return results[target.videoId] ?: DownloadEnqueueResult.Started
        }
    }

    private data class Enqueued(
        val meta: CaliumDownloadMeta,
        val target: CaliumDownloadTarget,
        val stream: StreamItem,
    )

    private class FakeCaliumSource(
        private val sources: (season: Int, episode: Int) -> CaliumEpisodeSources,
    ) : CaliumContentSource {
        val requestedEpisodes = mutableListOf<Int>()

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
            requestedEpisodes += episode
            return sources(season, episode)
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
