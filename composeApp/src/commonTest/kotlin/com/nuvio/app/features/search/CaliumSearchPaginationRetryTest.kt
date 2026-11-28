package com.nuvio.app.features.search

import com.nuvio.app.features.caliumcontent.CaliumAnimeDetail
import com.nuvio.app.features.caliumcontent.CaliumAnimeSummary
import com.nuvio.app.features.caliumcontent.CaliumCatalogPage
import com.nuvio.app.features.caliumcontent.CaliumContentKind
import com.nuvio.app.features.caliumcontent.CaliumContentProvider
import com.nuvio.app.features.caliumcontent.CaliumContentSource
import com.nuvio.app.features.caliumcontent.CaliumEpisodeSources
import com.nuvio.app.features.caliumcontent.CaliumHomeFeed
import com.nuvio.app.features.caliumcontent.CaliumIntroSong
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Exercises the Calium load-more failure path through the real repository: a
 * failed page must stay retryable without being auto-retried by the near-end
 * observer. Uses a fake source only; no HTTP, fixture, emulator or UI.
 */
class CaliumSearchPaginationRetryTest {
    @AfterTest
    fun tearDown() {
        SearchRepository.reset()
        CaliumContentProvider.clear()
    }

    @Test
    fun `failed page keeps results and waits for explicit retry`() = runBlocking {
        var pageTwoAttempts = 0
        val source = FakeCaliumSource { _, page ->
            when (page) {
                1 -> catalogPage(
                    number = 1,
                    hasNext = true,
                    summaries = listOf(summary("keep-1", "Keep A"), summary("keep-2", "Keep B")),
                )

                2 -> {
                    pageTwoAttempts += 1
                    if (pageTwoAttempts < 3) error("page 2 boom $pageTwoAttempts")
                    catalogPage(
                        number = 2,
                        hasNext = false,
                        summaries = listOf(summary("more-1", "More A"), summary("more-2", "More B")),
                    )
                }

                else -> error("repository requested unexpected page $page")
            }
        }
        install(source)

        SearchRepository.search(query = "boom", addons = emptyList())
        awaitState { it.nextPage == 2 }

        SearchRepository.loadMoreSearch()
        val failed = awaitState { !it.isLoading && it.loadMoreError != null }

        // Results and the failed page survive; there is no empty-state error.
        assertEquals(2, failed.sections.single().items.size)
        assertTrue(failed.sections.single().hasMore)
        assertEquals(2, failed.nextPage)
        assertTrue(failed.canLoadMore)
        assertNull(failed.emptyStateReason)
        assertNull(failed.errorMessage)
        assertEquals("page 2 boom 1", failed.loadMoreError)
        assertEquals(listOf("boom#1", "boom#2"), source.calls)

        // The near-end observer would call this again; it must not refetch.
        SearchRepository.loadMoreSearch()
        delay(100)
        assertEquals(listOf("boom#1", "boom#2"), source.calls)
        assertEquals("page 2 boom 1", SearchRepository.uiState.value.loadMoreError)

        // Retry reuses the failed page, and a second failure keeps it retryable.
        SearchRepository.retryLoadMoreSearch()
        val failedAgain = awaitState { it.loadMoreError == "page 2 boom 2" }
        assertEquals(2, failedAgain.nextPage)
        assertEquals(2, failedAgain.sections.single().items.size)
        assertEquals(listOf("boom#1", "boom#2", "boom#2"), source.calls)

        SearchRepository.loadMoreSearch()
        delay(100)
        assertEquals(listOf("boom#1", "boom#2", "boom#2"), source.calls)

        SearchRepository.retryLoadMoreSearch()
        val recovered = awaitState { it.loadMoreError == null && !it.isLoading }

        assertEquals(
            listOf("calium:keep-1", "calium:keep-2", "calium:more-1", "calium:more-2"),
            recovered.sections.single().items.map { it.id },
        )
        assertNull(recovered.nextPage)
        assertFalse(recovered.canLoadMore)
        assertEquals(listOf("boom#1", "boom#2", "boom#2", "boom#2"), source.calls)
    }

    @Test
    fun `new query clears a previous load-more failure`() = runBlocking {
        val source = FakeCaliumSource { query, page ->
            when {
                query == "broken" && page == 1 -> catalogPage(
                    number = 1,
                    hasNext = true,
                    summaries = listOf(summary("broken-1", "Broken A")),
                )

                query == "broken" -> error("broken page 2")

                page == 1 -> catalogPage(
                    number = 1,
                    hasNext = false,
                    summaries = listOf(summary("fresh-1", "Fresh A")),
                )

                else -> error("unexpected page $page for $query")
            }
        }
        install(source)

        SearchRepository.search(query = "broken", addons = emptyList())
        awaitState { it.nextPage == 2 }

        SearchRepository.loadMoreSearch()
        val failed = awaitState { !it.isLoading && it.loadMoreError != null }
        assertEquals("broken page 2", failed.loadMoreError)

        SearchRepository.search(query = "fresh", addons = emptyList())
        val fresh = awaitState { it.sections.singleOrNull()?.title == "fresh" }

        assertNull(fresh.loadMoreError)
        assertNull(fresh.nextPage)
        assertNull(fresh.errorMessage)
        assertEquals(listOf("calium:fresh-1"), fresh.sections.single().items.map { it.id })
    }

    private suspend fun awaitState(
        predicate: (SearchUiState) -> Boolean,
    ): SearchUiState = withTimeout(5_000) {
        SearchRepository.uiState.first(predicate)
    }

    private fun install(source: CaliumContentSource) {
        SearchRepository.reset()
        CaliumContentProvider.install(source)
    }

    private fun catalogPage(
        number: Int,
        hasNext: Boolean,
        summaries: List<CaliumAnimeSummary>,
    ): CaliumCatalogPage = CaliumCatalogPage(
        items = summaries,
        page = number,
        hasNext = hasNext,
    )

    private fun summary(id: String, name: String): CaliumAnimeSummary = CaliumAnimeSummary(
        id = id,
        name = name,
        type = "series",
        poster = "https://example.invalid/$id.jpg",
    )

    private class FakeCaliumSource(
        private val responder: suspend (query: String, page: Int) -> CaliumCatalogPage,
    ) : CaliumContentSource {
        private val requests = MutableStateFlow<List<String>>(emptyList())

        val calls: List<String>
            get() = requests.value

        override suspend fun search(query: String, page: Int): CaliumCatalogPage {
            requests.value = requests.value + "$query#$page"
            return responder(query, page)
        }

        override suspend fun home(): CaliumHomeFeed =
            error("home is not part of search pagination")

        override suspend fun discover(
            kind: CaliumContentKind,
            genreId: String?,
            page: Int,
        ): CaliumCatalogPage = error("discover is not part of search pagination")

        override suspend fun details(contentId: String): CaliumAnimeDetail =
            error("details are not part of search pagination")

        override suspend fun episodeSources(
            contentId: String,
            season: Int,
            episode: Int,
        ): CaliumEpisodeSources = error("episode sources are not part of search pagination")

        override suspend fun introSong(
            contentId: String,
            season: Int,
            episode: Int,
            episodeId: String?,
        ): CaliumIntroSong? = error("intro song is not part of search pagination")

        override suspend fun similar(contentId: String): List<CaliumAnimeSummary> =
            error("similar is not part of search pagination")
    }
}
