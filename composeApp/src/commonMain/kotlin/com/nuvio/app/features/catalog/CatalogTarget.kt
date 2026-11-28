package com.nuvio.app.features.catalog

import com.nuvio.app.features.caliumcontent.CaliumContentKind
import com.nuvio.app.features.library.LibrarySortOption
import kotlinx.serialization.Serializable

enum class CaliumCatalogFeed {
    TOP,
    LATEST,
    CATALOG,
}

sealed interface CatalogTarget {
    val contentType: String
    val supportsPagination: Boolean

    data class Addon(
        val manifestUrl: String,
        override val contentType: String,
        val catalogId: String,
        val genre: String? = null,
        override val supportsPagination: Boolean = false,
    ) : CatalogTarget

    data class Library(
        override val contentType: String,
        val sectionType: String,
        val sortOption: LibrarySortOption = LibrarySortOption.DEFAULT,
    ) : CatalogTarget {
        override val supportsPagination: Boolean = false
    }

    data class Server(
        val connectionId: String,
        val libraryId: String?,
        override val contentType: String,
        val collectionId: String? = null,
    ) : CatalogTarget {
        override val supportsPagination: Boolean = true
    }

    data class CollectionSource(
        val collectionId: String,
        val folderId: String,
        val sourceKey: String,
        override val contentType: String,
        override val supportsPagination: Boolean = false,
    ) : CatalogTarget

    /**
     * Native Calium catalog. [feed] selects a named Calium feed (top/latest)
     * for the home rows that are not a catalog kind; otherwise [kind] and
     * [genreId] address `/api/anizium/catalog`.
     */
    data class Calium(
        override val contentType: String,
        val kind: CaliumContentKind,
        val genreId: String? = null,
        val feed: CaliumCatalogFeed = CaliumCatalogFeed.CATALOG,
    ) : CatalogTarget {
        override val supportsPagination: Boolean = true
    }
}

@Serializable
enum class CatalogTargetKind {
    ADDON,
    LIBRARY,
    COLLECTION_SOURCE,
    CALIUM,
}
