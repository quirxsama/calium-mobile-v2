package com.nuvio.app.features.caliumcontent

import com.nuvio.app.features.details.metaRequestKey
import com.nuvio.app.features.settings.AppLanguage
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CaliumDetailLanguageTest {
    @Test
    fun selectionOverridesDeviceAndKeepsRegionalVariants() {
        for (language in AppLanguage.entries.filterNot { it == AppLanguage.DEVICE }) {
            assertEquals(language.code, caliumDetailLanguage(language) { error("Unexpected device lookup") })
        }
        for ((tag, expected) in mapOf(
            "pt_BR" to "pt-BR", "pt-PT" to "pt", "zh-Hant-HK" to "zh-Hant", "zh-TW" to "zh-Hant",
            "zh-Hans-CN" to "zh", "tr-TR" to "tr", "iw-IL" to "he", "xx" to "en",
        )) {
            assertEquals(expected, caliumDetailLanguage(AppLanguage.DEVICE) { tag })
        }
    }

    @Test
    fun detailKeysSeparateLanguagesAndLeaveOtherProvidersAlone() {
        val id = "calium:42"
        assertNotEquals(metaRequestKey("series", id, "pt-BR"), metaRequestKey("series", id, "pt"))
        assertEquals("movie:tt1234567", metaRequestKey("movie", "tt1234567", null))
    }

    @Test
    fun localizedDetailsReachEpisodesWithoutChangingIdentity() = runTest {
        val transport = CaliumContentTransport { path, parameters ->
            assertEquals("fr", parameters["language"])
            if (path.endsWith("tmdb-credits")) {
                assertEquals("movie", parameters["type"])
                CaliumTransportResponse(200, """{"success":true,"cast":[]}""")
            } else {
                assertEquals("/api/anizium/anime/42", path)
                assertEquals("1", parameters["externalIds"])
                assertTrue("summary" !in parameters)
                CaliumTransportResponse(200, """{
                    "success":true,"data":{"ID":"42","name":"Le voyage","overview":"Une aventure",
                    "localized_title":true,"logo":"/original-logo.png",
                    "genre":[{"ID":"62263","name":"Aksiyon"}],"localized_genres":["Action"],
                    "seasons":[{"ID":"s","number":"2","name":"Saison 2","episodes":[
                    {"ID":"e","name":"Le départ","number":3,"overview":"En route","filler":true}]}]}}
                """)
            }
        }
        val source = CaliumContentSourceImpl(CaliumWireApi(transport))
        val detail = source.details("calium:42", "fr")
        assertEquals("62263", detail.genres.single().id)
        val meta = detail.toMetaDetails(emptyList())
        assertEquals("Le voyage", meta.name)
        assertNull(meta.logo)
        assertEquals("Une aventure", meta.description)
        assertEquals(listOf("Action"), meta.genres)
        val video = meta.videos.single()
        assertEquals(CaliumContentIds.episodeVideoId("calium:42", 2, 3), video.id)
        assertEquals("Le départ", video.title)
        assertEquals("En route", video.overview)
        assertEquals(true, video.filler)
        source.cast(100, "fr", isMovie = true)
    }
}
