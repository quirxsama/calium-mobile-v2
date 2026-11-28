package com.nuvio.app.features.caliumcontent

import com.nuvio.app.features.catalog.CaliumCatalogFeed
import com.nuvio.app.features.catalog.CatalogTarget
import com.nuvio.app.features.home.HomeCatalogSection
import com.nuvio.app.features.home.MetaPreview

fun CaliumHomeFeed.toHomeSections(): List<HomeCatalogSection> =
    rows.mapNotNull { row ->
        if (row.items.isEmpty()) return@mapNotNull null
        HomeCatalogSection(
            key = "calium:${row.key.name.lowercase()}",
            title = row.title,
            subtitle = CaliumContentIds.PROVIDER_NAME,
            addonName = CaliumContentIds.PROVIDER_NAME,
            target = row.key.toCatalogTarget(),
            items = row.items.map { summary -> summary.toMetaPreview() },
            availableItemCount = row.items.size,
            hasMore = true,
        )
    }

fun CaliumHomeFeed.heroPreviews(): List<MetaPreview> =
    hero
        .distinctBy(CaliumAnimeSummary::id)
        .map { summary -> summary.toMetaPreview() }

private fun CaliumHomeRowKey.toCatalogTarget(): CatalogTarget.Calium =
    when (this) {
        CaliumHomeRowKey.TOP_RANKED -> CatalogTarget.Calium(
            contentType = "series",
            kind = CaliumContentKind.SERIES,
            feed = CaliumCatalogFeed.TOP,
        )

        CaliumHomeRowKey.LATEST -> CatalogTarget.Calium(
            contentType = "series",
            kind = CaliumContentKind.SERIES,
            feed = CaliumCatalogFeed.LATEST,
        )

        CaliumHomeRowKey.SEASONAL -> CatalogTarget.Calium(
            contentType = "series",
            kind = CaliumContentKind.SERIES,
        )

        CaliumHomeRowKey.TRDUB -> CatalogTarget.Calium(
            contentType = "series",
            kind = CaliumContentKind.TRDUB,
        )

        CaliumHomeRowKey.ACTION -> CatalogTarget.Calium(
            contentType = "series",
            kind = CaliumContentKind.GENRE,
            genreId = CaliumGenres.ACTION_ID,
        )

        CaliumHomeRowKey.ISEKAI -> CatalogTarget.Calium(
            contentType = "series",
            kind = CaliumContentKind.GENRE,
            genreId = CaliumGenres.ISEKAI_ID,
        )

        CaliumHomeRowKey.MOVIES -> CatalogTarget.Calium(
            contentType = "movie",
            kind = CaliumContentKind.MOVIE,
        )

        CaliumHomeRowKey.CONTINUE -> CatalogTarget.Calium(
            contentType = "series",
            kind = CaliumContentKind.SERIES,
            feed = CaliumCatalogFeed.LATEST,
        )
    }
