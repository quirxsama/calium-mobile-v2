package com.nuvio.app.features.search

import co.touchlab.kermit.Logger
import com.nuvio.app.core.i18n.localizedMediaTypeLabel
import com.nuvio.app.features.addons.AddonCatalog
import com.nuvio.app.features.addons.AddonExtraProperty
import com.nuvio.app.features.addons.ManagedAddon
import com.nuvio.app.features.addons.enabledAddons
import com.nuvio.app.features.addons.firstEnabledManifestError
import com.nuvio.app.features.addons.hasPendingEnabledManifests
import com.nuvio.app.features.servers.ServerCatalog
import com.nuvio.app.features.servers.ServerMediaKind
import com.nuvio.app.features.servers.serverMessage
import com.nuvio.app.features.servers.ServerRepository
import com.nuvio.app.features.catalog.CATALOG_PAGE_SIZE
import com.nuvio.app.features.catalog.CatalogPage
import com.nuvio.app.features.catalog.CatalogTarget
import com.nuvio.app.features.catalog.buildCatalogUrl
import com.nuvio.app.features.catalog.fetchCatalogPage
import com.nuvio.app.features.catalog.mergeCatalogItems
import com.nuvio.app.features.catalog.nextCatalogPaginationState
import com.nuvio.app.features.catalog.supportsPagination
import com.nuvio.app.features.caliumcontent.CaliumCatalogPage
import com.nuvio.app.features.caliumcontent.CaliumContentIds
import com.nuvio.app.features.caliumcontent.CaliumContentKind
import com.nuvio.app.features.caliumcontent.CaliumContentProvider
import com.nuvio.app.features.caliumcontent.CaliumGenres
import com.nuvio.app.features.caliumcontent.toMetaPreview
import com.nuvio.app.features.home.HomeCatalogSettingsRepository
import com.nuvio.app.features.home.HomeCatalogSection
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.filterReleasedItems
import com.nuvio.app.core.poster.withCustomPosterUrls
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString

internal fun <T> canReuseRequestState(
    forceRefresh: Boolean,
    requestKey: T,
    cachedRequestKey: T?,
): Boolean = !forceRefresh && requestKey == cachedRequestKey

internal fun resolveDiscoverCatalog(
    sources: List<DiscoverCatalogOption>,
    preferredCatalogKey: String?,
    currentCatalogKey: String?,
): DiscoverCatalogOption? =
    sources.firstOrNull { it.key == preferredCatalogKey }
        ?: sources.firstOrNull { it.key == currentCatalogKey }
        ?: sources.firstOrNull()

private data class DiscoverRequestKey(
    val sources: List<DiscoverCatalogOption>,
    val hideUnreleasedContent: Boolean,
    val hasPendingAddonManifests: Boolean,
)

object SearchRepository {
    private val log = Logger.withTag("SearchRepository")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _uiState = MutableStateFlow(SearchUiState())
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()
    private val _discoverUiState = MutableStateFlow(DiscoverUiState())
    val discoverUiState: StateFlow<DiscoverUiState> = _discoverUiState.asStateFlow()

    private var activeJob: Job? = null
    private var activeDiscoverJob: Job? = null
    private var lastRequestKey: String? = null
    private var activeSearchQuery: String? = null
    private var discoverSources: List<DiscoverCatalogOption> = emptyList()
    private var lastDiscoverRequestKey: DiscoverRequestKey? = null
    /** Last Calium format catalog, restored when the user clears the genre filter. */
    private var lastCaliumFormatKey: String? = null

    fun search(
        query: String,
        addons: List<ManagedAddon>,
        forceRefresh: Boolean = false,
    ) {
        val normalizedQuery = query.trim()
        if (normalizedQuery.isBlank()) {
            clear()
            return
        }

        if (CaliumContentProvider.isActive) {
            searchCalium(
                query = normalizedQuery,
                forceRefresh = forceRefresh,
            )
            return
        }

        activeSearchQuery = null
        val enabledAddons = addons.enabledAddons()
        val hasPendingAddonManifests = enabledAddons.hasPendingEnabledManifests()
        val addonManifestErrorMessage = enabledAddons.firstEnabledManifestError()
        val activeAddons = enabledAddons.filter { it.manifest != null }
        val serverSearches = ServerCatalog.searchTargets()
        if (activeAddons.isEmpty() && serverSearches.isEmpty()) {
            activeJob?.cancel()
            lastRequestKey = null
            _uiState.value = SearchUiState(
                isLoading = hasPendingAddonManifests,
                emptyStateReason = when {
                    hasPendingAddonManifests -> null
                    addonManifestErrorMessage != null -> SearchEmptyStateReason.RequestFailed
                    else -> SearchEmptyStateReason.NoActiveAddons
                },
                errorMessage = addonManifestErrorMessage,
            )
            return
        }

        val requests = buildSearchRequests(
            addons = activeAddons,
            query = normalizedQuery,
        )
        if (requests.isEmpty() && serverSearches.isEmpty()) {
            activeJob?.cancel()
            lastRequestKey = null
            _uiState.value = SearchUiState(
                isLoading = hasPendingAddonManifests,
                emptyStateReason = if (hasPendingAddonManifests) null else SearchEmptyStateReason.NoSearchCatalogs,
            )
            return
        }

        val requestKey = buildString {
            append(normalizedQuery.lowercase())
            append('|')
            append(HomeCatalogSettingsRepository.snapshot().hideUnreleasedContent)
            append('|')
            append(hasPendingAddonManifests)
            append('|')
            append(
                requests.joinToString(separator = "|") { request ->
                    "${request.addon.manifestUrl}:${request.type}:${request.catalogId}"
                },
            )
            serverSearches.forEach { ref ->
                append("|server:${ref.connection.id}:${ref.kind.contentType}:")
                append(ref.connection.selectedLibraries(ref.kind).joinToString(",") { it.id })
            }
        }
        val loaders: List<suspend () -> HomeCatalogSection> =
            requests.map { request -> suspend { request.toSection(forceRefresh = forceRefresh) } } +
                serverSearches.map { ref ->
                    suspend {
                        ServerCatalog.searchSection(ref, normalizedQuery).also { section ->
                            require(section.items.isNotEmpty()) {
                                getString(Res.string.search_error_no_results_for_catalog, section.title)
                            }
                        }
                    }
                }
        if (canReuseRequestState(forceRefresh, requestKey, lastRequestKey)) return
        lastRequestKey = requestKey

        activeJob?.cancel()
        _uiState.value = SearchUiState(isLoading = true)

        activeJob = scope.launch {
            val resultChannel = Channel<IndexedSearchResult>(Channel.UNLIMITED)
            val jobs = loaders.mapIndexed { index, load ->
                launch {
                    runCatching { load() }
                        .fold(
                            onSuccess = { section ->
                                resultChannel.trySend(
                                    IndexedSearchResult(
                                        index = index,
                                        section = section,
                                    ),
                                )
                            },
                            onFailure = { error ->
                                if (error is CancellationException) throw error
                                resultChannel.trySend(
                                    IndexedSearchResult(
                                        index = index,
                                        error = error,
                                    ),
                                )
                            },
                        )
                }
            }
            val closeChannelJob = launch {
                jobs.joinAll()
                resultChannel.close()
            }
            val results = arrayOfNulls<IndexedSearchResult>(loaders.size)

            try {
                for (result in resultChannel) {
                    results[result.index] = result
                    val sections = results.orderedSections()
                    if (sections.isNotEmpty()) {
                        _uiState.value = SearchUiState(
                            isLoading = true,
                            sections = sections,
                        )
                    }
                }
            } finally {
                closeChannelJob.cancel()
                resultChannel.close()
            }

            val completedResults = results.filterNotNull()
            val sections = results.orderedSections()
            val firstFailure = completedResults.firstNotNullOfOrNull { result -> result.error?.let { it.serverMessage() ?: it.message } }
            val allFailed = completedResults.isNotEmpty() && completedResults.all { it.error != null }

            _uiState.value = SearchUiState(
                isLoading = sections.isEmpty() && hasPendingAddonManifests,
                sections = sections,
                emptyStateReason = when {
                    sections.isNotEmpty() -> null
                    hasPendingAddonManifests -> null
                    allFailed -> SearchEmptyStateReason.RequestFailed
                    else -> SearchEmptyStateReason.NoResults
                },
                errorMessage = if (allFailed) firstFailure else null,
            )
        }
    }

    fun clear() {
        activeJob?.cancel()
        lastRequestKey = null
        activeSearchQuery = null
        _uiState.value = SearchUiState()
    }

    fun reset() {
        activeJob?.cancel()
        activeDiscoverJob?.cancel()
        lastRequestKey = null
        activeSearchQuery = null
        discoverSources = emptyList()
        lastDiscoverRequestKey = null
        lastCaliumFormatKey = null
        _uiState.value = SearchUiState()
        _discoverUiState.value = DiscoverUiState()
    }

    /**
     * Calium discover resolves its localized catalog names off the main thread, so
     * callers must be in a coroutine. The non-Calium path stays synchronous.
     */
    suspend fun refreshDiscover(
        addons: List<ManagedAddon>,
        forceRefresh: Boolean = false,
    ) {
        if (CaliumContentProvider.isActive) {
            refreshCaliumDiscover(forceRefresh = forceRefresh)
            return
        }

        val enabledAddons = addons.enabledAddons()
        val hasPendingAddonManifests = enabledAddons.hasPendingEnabledManifests()
        val addonManifestErrorMessage = enabledAddons.firstEnabledManifestError()
        val activeAddons = enabledAddons.filter { it.manifest != null }
        val serverLibraries = ServerCatalog.titleLibraries()
        if (activeAddons.isEmpty() && serverLibraries.isEmpty()) {
            activeDiscoverJob?.cancel()
            discoverSources = emptyList()
            lastDiscoverRequestKey = null
            log.d { "Discover refresh aborted: no active addons" }
            _discoverUiState.value = DiscoverUiState(
                isLoading = hasPendingAddonManifests,
                emptyStateReason = when {
                    hasPendingAddonManifests -> null
                    addonManifestErrorMessage != null -> DiscoverEmptyStateReason.RequestFailed
                    else -> DiscoverEmptyStateReason.NoActiveAddons
                },
                errorMessage = addonManifestErrorMessage,
            )
            return
        }

        val sources = buildDiscoverSources(activeAddons) + serverLibraries.filter { it.library.kind != ServerMediaKind.MIXED }.map { ref ->
            DiscoverCatalogOption(
                key = ref.target.let { "server:${it.connectionId}:${it.libraryId}" },
                addonName = ServerRepository.sourceLabel(ref.connection),
                manifestUrl = "",
                type = ref.library.kind.contentType,
                catalogId = ref.library.id,
                catalogName = ref.title,
                supportsPagination = true,
                server = ref.target,
            )
        }
        val current = _discoverUiState.value
        val hideUnreleasedContent = HomeCatalogSettingsRepository.snapshot().hideUnreleasedContent
        val requestKey = DiscoverRequestKey(
            sources = sources,
            hideUnreleasedContent = hideUnreleasedContent,
            hasPendingAddonManifests = hasPendingAddonManifests,
        )
        if (canReuseRequestState(forceRefresh, requestKey, lastDiscoverRequestKey)) {
            log.d {
                "Reusing discover state type=${current.selectedType} catalog=${current.selectedCatalogKey} " +
                    "genre=${current.selectedGenre ?: "<all>"} items=${current.items.size} nextSkip=${current.nextSkip}"
            }
            return
        }

        discoverSources = sources
        lastDiscoverRequestKey = requestKey
        if (sources.isEmpty()) {
            activeDiscoverJob?.cancel()
            log.d { "Discover refresh found no compatible discover catalogs" }
            _discoverUiState.value = DiscoverUiState(
                isLoading = hasPendingAddonManifests,
                emptyStateReason = if (hasPendingAddonManifests) null else DiscoverEmptyStateReason.NoDiscoverCatalogs,
            )
            return
        }

        val preferredCatalogKey = DiscoverSelectionStorage.loadCatalogKey()
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        val selectedCatalog = requireNotNull(
            resolveDiscoverCatalog(
                sources = sources,
                preferredCatalogKey = preferredCatalogKey,
                currentCatalogKey = current.selectedCatalogKey,
            ),
        )
        val typeOptions = sources.map { it.type }.distinct()
        val selectedType = selectedCatalog.type
        val catalogOptions = sources.filter { it.type == selectedType }
        val selectedGenre = selectedCatalog.resolveGenreSelection(current.selectedGenre)

        _discoverUiState.value = DiscoverUiState(
            typeOptions = typeOptions,
            selectedType = selectedType,
            catalogOptions = catalogOptions,
            selectedCatalogKey = selectedCatalog.key,
            selectedGenre = selectedGenre,
            items = emptyList(),
            isLoading = false,
            nextSkip = null,
            emptyStateReason = null,
            errorMessage = null,
        )

        log.d {
            "Discover refresh prepared type=$selectedType catalog=${selectedCatalog.key} " +
                "genre=${selectedGenre ?: "<all>"} sources=${sources.size}"
        }

        loadDiscoverFeed(
            reset = true,
            forceRefresh = forceRefresh,
        )
    }

    fun selectDiscoverType(type: String) {
        val current = _discoverUiState.value
        if (current.selectedType == type) return

        val catalogOptions = discoverSources.filter { it.type == type }
        val selectedCatalog = catalogOptions.firstOrNull() ?: run {
            _discoverUiState.value = current.copy(
                selectedType = type,
                catalogOptions = emptyList(),
                selectedCatalogKey = null,
                selectedGenre = null,
                items = emptyList(),
                isLoading = false,
                nextSkip = null,
                emptyStateReason = DiscoverEmptyStateReason.NoDiscoverCatalogs,
                errorMessage = null,
            )
            return
        }

        if (selectedCatalog.caliumKind != null && selectedCatalog.caliumKind != CaliumContentKind.GENRE) {
            lastCaliumFormatKey = selectedCatalog.key
        }
        _discoverUiState.value = current.copy(
            selectedType = type,
            catalogOptions = catalogOptions,
            selectedCatalogKey = selectedCatalog.key,
            selectedGenre = selectedCatalog.resolveGenreSelection(null),
            items = emptyList(),
            isLoading = false,
            nextSkip = null,
            emptyStateReason = null,
            errorMessage = null,
        )
        DiscoverSelectionStorage.saveCatalogKey(selectedCatalog.key)
        loadDiscoverFeed(
            reset = true,
            forceRefresh = false,
        )
    }

    fun selectDiscoverCatalog(catalogKey: String) {
        val current = _discoverUiState.value
        if (current.selectedCatalogKey == catalogKey) return

        val selectedCatalog = current.catalogOptions.firstOrNull { it.key == catalogKey } ?: return
        _discoverUiState.value = current.copy(
            selectedCatalogKey = selectedCatalog.key,
            selectedGenre = selectedCatalog.resolveGenreSelection(null),
            items = emptyList(),
            isLoading = false,
            nextSkip = null,
            emptyStateReason = null,
            errorMessage = null,
        )
        DiscoverSelectionStorage.saveCatalogKey(selectedCatalog.key)
        loadDiscoverFeed(
            reset = true,
            forceRefresh = false,
        )
    }

    fun selectDiscoverGenre(genre: String?) {
        val current = _discoverUiState.value
        val selectedCatalog = current.selectedCatalog ?: return
        if (selectedCatalog.caliumKind != null) {
            selectCaliumGenre(genre = genre, current = current)
            return
        }
        val normalizedGenre = selectedCatalog.resolveGenreSelection(genre)
        if (current.selectedGenre == normalizedGenre) return

        _discoverUiState.value = current.copy(
            selectedGenre = normalizedGenre,
            items = emptyList(),
            isLoading = false,
            nextSkip = null,
            emptyStateReason = null,
            errorMessage = null,
        )
        loadDiscoverFeed(
            reset = true,
            forceRefresh = false,
        )
    }

    /**
     * The Calium catalog API addresses genre feeds as `kind=genre&id=<genreId>`;
     * a format kind and a genre cannot be combined. Selecting a genre therefore
     * moves to the genre catalog, and clearing it returns to the last format.
     */
    private fun selectCaliumGenre(
        genre: String?,
        current: DiscoverUiState,
    ) {
        val target = if (genre.isNullOrBlank()) {
            discoverSources.firstOrNull { it.key == lastCaliumFormatKey }
                ?: discoverSources.firstOrNull {
                    it.caliumKind != null && it.caliumKind != CaliumContentKind.GENRE
                }
        } else {
            discoverSources.firstOrNull { it.caliumKind == CaliumContentKind.GENRE }
        } ?: return
        val normalizedGenre = if (target.caliumKind == CaliumContentKind.GENRE) {
            target.resolveGenreSelection(genre)
        } else {
            null
        }
        if (
            current.selectedCatalogKey == target.key &&
            current.selectedGenre == normalizedGenre
        ) {
            return
        }

        if (target.caliumKind != CaliumContentKind.GENRE) {
            lastCaliumFormatKey = target.key
        }
        _discoverUiState.value = current.copy(
            selectedType = target.type,
            catalogOptions = discoverSources.filter { it.type == target.type },
            selectedCatalogKey = target.key,
            selectedGenre = normalizedGenre,
            items = emptyList(),
            isLoading = false,
            nextSkip = null,
            emptyStateReason = null,
            errorMessage = null,
        )
        DiscoverSelectionStorage.saveCatalogKey(target.key)
        loadDiscoverFeed(
            reset = true,
            forceRefresh = false,
        )
    }

    fun loadMoreDiscover() {
        val current = _discoverUiState.value
        if (current.isLoading || current.nextSkip == null) return
        loadDiscoverFeed(
            reset = false,
            forceRefresh = false,
        )
    }

    private fun searchCalium(
        query: String,
        forceRefresh: Boolean,
    ) {
        val requestKey = "calium|search|${query.lowercase()}"
        if (canReuseRequestState(forceRefresh, requestKey, lastRequestKey)) return
        lastRequestKey = requestKey
        activeSearchQuery = query

        activeJob?.cancel()
        _uiState.value = SearchUiState(isLoading = true)

        activeJob = scope.launch {
            try {
                val source = CaliumContentProvider.source
                    ?: error(getString(Res.string.compose_search_empty_failed_message))
                val page = source.search(query = query, page = 1)
                if (activeSearchQuery != query) return@launch
                val pattern = com.nuvio.app.core.poster.CustomPosterUrlRepository.let {
                    it.ensureLoaded()
                    it.patternForScreen(com.nuvio.app.core.poster.CustomPosterScreen.SEARCH)
                }
                val items = page.items
                    .map { summary -> summary.toMetaPreview() }
                    .withCustomPosterUrls(pattern)
                val hasNext = page.hasNext &&
                    page.items.isNotEmpty() &&
                    page.page == 1

                _uiState.value = if (items.isEmpty()) {
                    SearchUiState(
                        emptyStateReason = SearchEmptyStateReason.NoResults,
                    )
                } else {
                    SearchUiState(
                        sections = listOf(
                            HomeCatalogSection(
                                key = "calium:search:${query.lowercase()}",
                                title = query,
                                subtitle = CaliumContentIds.PROVIDER_NAME,
                                addonName = CaliumContentIds.PROVIDER_NAME,
                                target = CatalogTarget.Calium(
                                    contentType = items.first().type,
                                    kind = CaliumContentKind.SERIES,
                                ),
                                items = items,
                                availableItemCount = items.size,
                                hasMore = hasNext,
                            ),
                        ),
                        nextPage = if (hasNext) 2 else null,
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                if (activeSearchQuery != query) return@launch
                _uiState.value = SearchUiState(
                    emptyStateReason = SearchEmptyStateReason.RequestFailed,
                    errorMessage = error.message
                        ?: getString(Res.string.compose_search_empty_failed_message),
                )
            }
        }
    }

    fun loadMoreSearch() {
        requestNextSearchPage(retryFailedPage = false)
    }

    /** Retries the page that failed, keeping the results already on screen. */
    fun retryLoadMoreSearch() {
        requestNextSearchPage(retryFailedPage = true)
    }

    private fun requestNextSearchPage(retryFailedPage: Boolean) {
        val current = _uiState.value
        val query = activeSearchQuery ?: return
        val requestedPage = current.nextPage ?: return
        val section = current.sections.firstOrNull() ?: return
        if (current.isLoading) return
        // A failed page waits for an explicit retry and is never auto-retried.
        if (current.loadMoreError != null && !retryFailedPage) return

        _uiState.value = current.copy(
            isLoading = true,
            errorMessage = null,
            loadMoreError = null,
        )

        activeJob = scope.launch {
            try {
                val source = CaliumContentProvider.source
                    ?: error(getString(Res.string.compose_search_empty_failed_message))
                val page = source.search(query = query, page = requestedPage)
                if (activeSearchQuery != query) return@launch

                val pattern = com.nuvio.app.core.poster.CustomPosterUrlRepository.let {
                    it.ensureLoaded()
                    it.patternForScreen(com.nuvio.app.core.poster.CustomPosterScreen.SEARCH)
                }
                val incoming = page.items.map { summary -> summary.toMetaPreview() }
                val merged = mergeCatalogItems(section.items, incoming)
                    .withCustomPosterUrls(pattern)
                val hasNext = page.hasNext &&
                    page.items.isNotEmpty() &&
                    page.page == requestedPage &&
                    merged.size > section.items.size
                val latest = _uiState.value
                val latestSection = latest.sections.firstOrNull() ?: return@launch

                _uiState.value = latest.copy(
                    isLoading = false,
                    sections = listOf(
                        latestSection.copy(
                            items = merged,
                            availableItemCount = merged.size,
                            hasMore = hasNext,
                        ),
                    ),
                    nextPage = if (hasNext) requestedPage + 1 else null,
                    emptyStateReason = null,
                    errorMessage = null,
                    loadMoreError = null,
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                if (activeSearchQuery != query) return@launch
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    loadMoreError = error.message
                        ?: getString(Res.string.calium_search_load_more_error_message),
                )
            }
        }
    }

    private suspend fun refreshCaliumDiscover(forceRefresh: Boolean) {
        // compose-resources decodes synchronously on the calling thread on Android,
        // so resolve the localized names off the main thread before building options.
        val (seriesLabel, moviesLabel, trdubLabel, genresLabel) = withContext(Dispatchers.Default) {
            listOf(
                getString(Res.string.media_series),
                getString(Res.string.media_movies),
                getString(Res.string.calium_home_trdub),
                getString(Res.string.calium_discover_genres),
            )
        }
        val sources = listOf(
            DiscoverCatalogOption(
                key = "calium:series",
                addonName = CaliumContentIds.PROVIDER_NAME,
                manifestUrl = "",
                type = "series",
                catalogId = "series",
                catalogName = seriesLabel,
                supportsPagination = true,
                caliumKind = CaliumContentKind.SERIES,
            ),
            DiscoverCatalogOption(
                key = "calium:movie",
                addonName = CaliumContentIds.PROVIDER_NAME,
                manifestUrl = "",
                type = "movie",
                catalogId = "movie",
                catalogName = moviesLabel,
                supportsPagination = true,
                caliumKind = CaliumContentKind.MOVIE,
            ),
            DiscoverCatalogOption(
                key = "calium:trdub",
                addonName = CaliumContentIds.PROVIDER_NAME,
                manifestUrl = "",
                type = "trdub",
                catalogId = "trdub",
                catalogName = trdubLabel,
                supportsPagination = true,
                caliumKind = CaliumContentKind.TRDUB,
            ),
            DiscoverCatalogOption(
                key = "calium:genre",
                addonName = CaliumContentIds.PROVIDER_NAME,
                manifestUrl = "",
                type = "genre",
                catalogId = "genre",
                catalogName = genresLabel,
                genreOptions = CaliumGenres.names,
                genreRequired = true,
                supportsPagination = true,
                caliumKind = CaliumContentKind.GENRE,
            ),
        )
        val requestKey = DiscoverRequestKey(
            sources = sources,
            hideUnreleasedContent = false,
            hasPendingAddonManifests = false,
        )
        if (canReuseRequestState(forceRefresh, requestKey, lastDiscoverRequestKey)) return

        discoverSources = sources
        lastDiscoverRequestKey = requestKey
        val current = _discoverUiState.value
        val preferredCatalogKey = DiscoverSelectionStorage.loadCatalogKey()
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        val selectedCatalog = requireNotNull(
            resolveDiscoverCatalog(
                sources = sources,
                preferredCatalogKey = preferredCatalogKey,
                currentCatalogKey = current.selectedCatalogKey,
            ),
        )
        val selectedType = selectedCatalog.type
        val selectedGenre = selectedCatalog.resolveGenreSelection(current.selectedGenre)
        if (selectedCatalog.caliumKind != CaliumContentKind.GENRE) {
            lastCaliumFormatKey = selectedCatalog.key
        }
        _discoverUiState.value = DiscoverUiState(
            typeOptions = CALIUM_FORMAT_TYPES,
            selectedType = selectedType,
            catalogOptions = sources.filter { it.type == selectedType },
            selectedCatalogKey = selectedCatalog.key,
            selectedGenre = selectedGenre,
            items = emptyList(),
            isLoading = false,
            nextSkip = null,
            emptyStateReason = null,
            errorMessage = null,
        )
        DiscoverSelectionStorage.saveCatalogKey(selectedCatalog.key)
        loadDiscoverFeed(
            reset = true,
            forceRefresh = forceRefresh,
        )
    }

    private fun loadCaliumDiscoverFeed(
        selectedCatalog: DiscoverCatalogOption,
        reset: Boolean,
    ) {
        val kind = selectedCatalog.caliumKind ?: return
        activeDiscoverJob?.cancel()
        val current = _discoverUiState.value
        val requestedPage = if (reset) 1 else current.nextSkip ?: return
        val genreId = if (kind == CaliumContentKind.GENRE) {
            CaliumGenres.idForName(current.selectedGenre)
                ?: CaliumGenres.all.firstOrNull()?.id
                ?: return
        } else {
            null
        }

        log.d {
            "Discover request (Calium) reset=$reset kind=$kind genre=${genreId ?: "<all>"} page=$requestedPage"
        }

        _discoverUiState.value = current.copy(
            isLoading = true,
            items = if (reset) emptyList() else current.items,
            nextSkip = if (reset) null else current.nextSkip,
            consecutiveDuplicatePages = 0,
            emptyStateReason = null,
            errorMessage = null,
        )

        activeDiscoverJob = scope.launch {
            try {
                val source = CaliumContentProvider.source
                    ?: error(getString(Res.string.discover_empty_load_failed_message))
                val page: CaliumCatalogPage = source.discover(
                    kind = kind,
                    genreId = genreId,
                    page = requestedPage,
                )
                val latest = _discoverUiState.value
                if (
                    latest.selectedCatalogKey != selectedCatalog.key ||
                    latest.selectedGenre != current.selectedGenre
                ) {
                    return@launch
                }

                val pattern = com.nuvio.app.core.poster.CustomPosterUrlRepository.let {
                    it.ensureLoaded()
                    it.patternForScreen(com.nuvio.app.core.poster.CustomPosterScreen.SEARCH)
                }
                val incoming = page.items.map { summary -> summary.toMetaPreview() }
                val mergedItems = if (reset) {
                    mergeCatalogItems(emptyList(), incoming)
                } else {
                    mergeCatalogItems(latest.items, incoming)
                }.withCustomPosterUrls(pattern)

                _discoverUiState.value = latest.copy(
                    items = mergedItems,
                    isLoading = false,
                    nextSkip = if (
                        page.hasNext &&
                        page.items.isNotEmpty() &&
                        page.page == requestedPage
                    ) {
                        requestedPage + 1
                    } else {
                        null
                    },
                    consecutiveDuplicatePages = 0,
                    emptyStateReason = if (mergedItems.isEmpty()) {
                        DiscoverEmptyStateReason.NoResults
                    } else {
                        null
                    },
                    errorMessage = null,
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                val latest = _discoverUiState.value
                if (
                    latest.selectedCatalogKey != selectedCatalog.key ||
                    latest.selectedGenre != current.selectedGenre
                ) {
                    return@launch
                }
                _discoverUiState.value = latest.copy(
                    items = if (reset) emptyList() else latest.items,
                    isLoading = false,
                    nextSkip = null,
                    emptyStateReason = DiscoverEmptyStateReason.RequestFailed,
                    errorMessage = error.message
                        ?: getString(Res.string.discover_empty_load_failed_message),
                )
            }
        }
    }

    private fun buildSearchRequests(
        addons: List<ManagedAddon>,
        query: String,
    ): List<SearchCatalogRequest> =
        addons.mapNotNull { addon ->
            val manifest = addon.manifest ?: return@mapNotNull null
            addon to manifest
        }.flatMap { (addon, manifest) ->
            manifest.catalogs
                .filter { catalog -> catalog.supportsSearch() }
                .map { catalog ->
                    SearchCatalogRequest(
                        addon = addon,
                        catalogId = catalog.id,
                        catalogName = catalog.name,
                        type = catalog.type,
                        query = query,
                        supportsPagination = catalog.supportsPagination(),
                    )
                }
        }

    private fun buildDiscoverSources(addons: List<ManagedAddon>): List<DiscoverCatalogOption> =
        addons.mapNotNull { addon ->
            val manifest = addon.manifest ?: return@mapNotNull null
            addon to manifest
        }.flatMap { (addon, manifest) ->
            manifest.catalogs
                .filter { catalog -> catalog.supportsDiscover() }
                .map { catalog ->
                    val genreExtra = catalog.genreExtra()
                    DiscoverCatalogOption(
                        key = "${manifest.id}:${catalog.type}:${catalog.id}",
                        addonName = addon.displayTitle,
                        manifestUrl = addon.manifestUrl,
                        type = catalog.type,
                        catalogId = catalog.id,
                        catalogName = catalog.name,
                        genreOptions = genreExtra?.options.orEmpty(),
                        genreRequired = genreExtra?.isRequired == true,
                        supportsPagination = catalog.supportsPagination(),
                    )
                }
        }

    private suspend fun SearchCatalogRequest.toSection(forceRefresh: Boolean): HomeCatalogSection {
        val manifest = requireNotNull(addon.manifest)
        val page = fetchCatalogPage(
            manifestUrl = manifest.transportUrl,
            type = type,
            catalogId = catalogId,
            search = query,
            forceRefresh = forceRefresh,
        ).withUnreleasedFilter()
        val posterPattern = com.nuvio.app.core.poster.CustomPosterUrlRepository.let {
            it.ensureLoaded()
            it.patternForScreen(com.nuvio.app.core.poster.CustomPosterScreen.SEARCH)
        }
        val items = page.items.withCustomPosterUrls(posterPattern)
        require(items.isNotEmpty()) {
            getString(Res.string.search_error_no_results_for_catalog, catalogName)
        }

        return HomeCatalogSection(
            key = "${manifest.id}:search:$type:$catalogId:${query.lowercase()}",
            title = getString(Res.string.discover_catalog_context, catalogName, type.displayLabel()),
            subtitle = addon.displayTitle,
            addonName = addon.displayTitle,
            target = CatalogTarget.Addon(
                manifestUrl = manifest.transportUrl,
                contentType = type,
                catalogId = catalogId,
                supportsPagination = supportsPagination,
            ),
            items = items,
            availableItemCount = page.rawItemCount,
            hasMore = supportsPagination && page.nextSkip != null,
        )
    }

    private fun loadDiscoverFeed(
        reset: Boolean,
        forceRefresh: Boolean,
    ) {
        activeDiscoverJob?.cancel()
        val current = _discoverUiState.value
        val selectedCatalog = current.selectedCatalog ?: return
        if (selectedCatalog.caliumKind != null) {
            loadCaliumDiscoverFeed(
                selectedCatalog = selectedCatalog,
                reset = reset,
            )
            return
        }
        val requestedSkip = if (reset) 0 else current.nextSkip ?: return
        val requestUrl = if (selectedCatalog.server != null) {
            selectedCatalog.key
        } else {
            buildCatalogUrl(
                manifestUrl = selectedCatalog.manifestUrl,
                type = selectedCatalog.type,
                catalogId = selectedCatalog.catalogId,
                genre = current.selectedGenre,
                search = null,
                skip = requestedSkip.takeIf { it > 0 },
            )
        }

        log.d {
            "Discover request reset=$reset addon=${selectedCatalog.addonName} type=${selectedCatalog.type} " +
                "catalogId=${selectedCatalog.catalogId} catalogKey=${selectedCatalog.key} " +
                "genre=${current.selectedGenre ?: "<all>"} skip=$requestedSkip url=$requestUrl"
        }

        _discoverUiState.value = current.copy(
            isLoading = true,
            items = if (reset) emptyList() else current.items,
            nextSkip = if (reset) null else current.nextSkip,
            consecutiveDuplicatePages = if (reset) 0 else current.consecutiveDuplicatePages,
            emptyStateReason = null,
            errorMessage = null,
        )

        activeDiscoverJob = scope.launch {
            runCatching {
                val server = selectedCatalog.server
                if (server != null) {
                    ServerCatalog.page(server, skip = requestedSkip)
                } else {
                    fetchCatalogPage(
                        manifestUrl = selectedCatalog.manifestUrl,
                        type = selectedCatalog.type,
                        catalogId = selectedCatalog.catalogId,
                        genre = current.selectedGenre,
                        skip = requestedSkip.takeIf { it > 0 },
                        forceRefresh = forceRefresh,
                    )
                }.withUnreleasedFilter()
            }.fold(
                onSuccess = { page ->
                    val latest = _discoverUiState.value
                    if (latest.selectedCatalogKey != selectedCatalog.key || latest.selectedGenre != current.selectedGenre) {
                        return@fold
                    }
                    val mergedItems = if (reset) {
                        page.items
                    } else {
                        mergeCatalogItems(latest.items, page.items)
                    }.let { items ->
                        val pattern = com.nuvio.app.core.poster.CustomPosterUrlRepository.let { repo ->
                            repo.ensureLoaded()
                            repo.patternForScreen(com.nuvio.app.core.poster.CustomPosterScreen.SEARCH)
                        }
                        items.withCustomPosterUrls(pattern)
                    }
                    val supportsPagination = selectedCatalog.supportsPagination || page.rawItemCount >= CATALOG_PAGE_SIZE
                    val loadedNewItems = reset || mergedItems.size > latest.items.size
                    val paginationState = nextCatalogPaginationState(
                        supportsPagination = supportsPagination,
                        requestedSkip = requestedSkip,
                        page = page,
                        loadedNewItems = loadedNewItems,
                        consecutiveDuplicatePages = if (reset) 0 else latest.consecutiveDuplicatePages,
                    )
                    log.d {
                        "Discover response catalogKey=${selectedCatalog.key} returned=${page.items.size} " +
                            "merged=${mergedItems.size} rawItemCount=${page.rawItemCount} nextSkip=${page.nextSkip} " +
                            "sample=${page.items.previewNames()}"
                    }
                    _discoverUiState.value = latest.copy(
                        items = mergedItems,
                        isLoading = false,
                        nextSkip = paginationState.nextSkip,
                        consecutiveDuplicatePages = paginationState.consecutiveDuplicatePages,
                        emptyStateReason = if (mergedItems.isEmpty()) DiscoverEmptyStateReason.NoResults else null,
                        errorMessage = null,
                    )
                },
                onFailure = { error ->
                    if (error is CancellationException) {
                        log.d {
                            "Discover request cancelled catalogKey=${selectedCatalog.key} addon=${selectedCatalog.addonName} " +
                                "type=${selectedCatalog.type} catalogId=${selectedCatalog.catalogId} " +
                                "genre=${current.selectedGenre ?: "<all>"} skip=$requestedSkip"
                        }
                        return@fold
                    }

                    val latest = _discoverUiState.value
                    if (latest.selectedCatalogKey != selectedCatalog.key || latest.selectedGenre != current.selectedGenre) {
                        return@fold
                    }
                    log.e(error) {
                        "Discover request failed catalogKey=${selectedCatalog.key} addon=${selectedCatalog.addonName} " +
                            "type=${selectedCatalog.type} catalogId=${selectedCatalog.catalogId} " +
                            "genre=${current.selectedGenre ?: "<all>"} skip=$requestedSkip url=$requestUrl"
                    }
                    _discoverUiState.value = latest.copy(
                        items = if (reset) emptyList() else latest.items,
                        isLoading = false,
                        nextSkip = null,
                        emptyStateReason = DiscoverEmptyStateReason.RequestFailed,
                        errorMessage = error.message ?: getString(Res.string.discover_empty_load_failed_message),
                    )
                },
            )
        }
    }
}

private data class IndexedSearchResult(
    val index: Int,
    val section: HomeCatalogSection? = null,
    val error: Throwable? = null,
)

private fun Array<IndexedSearchResult?>.orderedSections(): List<HomeCatalogSection> =
    mapNotNull { result -> result?.section }

private fun CatalogPage.withUnreleasedFilter(): CatalogPage {
    if (!HomeCatalogSettingsRepository.snapshot().hideUnreleasedContent) return this
    val filteredItems = items.filterReleasedItems(CurrentDateProvider.todayIsoDate())
    return if (filteredItems.size == items.size) this else copy(items = filteredItems)
}

private data class SearchCatalogRequest(
    val addon: ManagedAddon,
    val catalogId: String,
    val catalogName: String,
    val type: String,
    val query: String,
    val supportsPagination: Boolean,
)

private fun AddonCatalog.supportsSearch(): Boolean =
    extra.any { property -> property.name == "search" } &&
        extra.none { property -> property.isRequired && property.name != "search" }

private fun AddonCatalog.supportsDiscover(): Boolean {
    if (extra.any { property -> property.name == "search" && property.isRequired }) {
        return false
    }

    return extra.none { property ->
        when (property.name) {
            "genre" -> property.isRequired && property.options.isEmpty()
            "skip" -> false
            "search" -> false
            else -> property.isRequired
        }
    }
}

private fun AddonCatalog.genreExtra(): AddonExtraProperty? =
    extra.firstOrNull { property -> property.name == "genre" }

/** Calium formats that the catalog API accepts as `kind`; genre is a separate feed. */
private val CALIUM_FORMAT_TYPES = listOf("series", "movie", "trdub")

private fun DiscoverCatalogOption.resolveGenreSelection(requestedGenre: String?): String? =
    when {
        genreOptions.isEmpty() -> null
        requestedGenre != null && genreOptions.contains(requestedGenre) -> requestedGenre
        genreRequired -> genreOptions.firstOrNull()
        else -> null
    }

private fun List<MetaPreview>.previewNames(limit: Int = 5): String {
    if (isEmpty()) return "[]"
    return take(limit).joinToString(prefix = "[", postfix = if (size > limit) ", ...]" else "]") { item ->
        item.name
    }
}

private fun String.displayLabel(): String =
    localizedMediaTypeLabel(this)

private fun String.typeSortKey(): String =
    when (lowercase()) {
        "movie" -> "0_movie"
        "series" -> "1_series"
        "anime" -> "2_anime"
        else -> "9_$this"
    }
