package com.nuvio.app.core.calium

import com.nuvio.app.features.caliumcontent.CaliumEpisodeSources
import com.nuvio.app.features.caliumcontent.CaliumOpening
import com.nuvio.app.features.caliumcontent.CaliumSourceContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CaliumPlayerBridgeHostTest {
    @Test
    fun `opening clock strings become player intro timing`() {
        val provided = CaliumEpisodeSources(
            content = CaliumSourceContent(
                opening = CaliumOpening(start = "00:01:10", end = "00:02:40"),
                nextEpisode = "00:23:40",
            ),
        ).toPlayerProvidedSources { it }

        assertEquals(70_000L, provided.timing?.introStartMs)
        assertEquals(160_000L, provided.timing?.introEndMs)
        assertEquals(1_420_000L, provided.timing?.nextEpisodePromptAtMs)
        assertEquals("calium", provided.timing?.provider)
        assertTrue(provided.streams.isEmpty())
    }

    @Test
    fun `missing opening produces no timing`() {
        val provided = CaliumEpisodeSources(
            content = CaliumSourceContent(),
        ).toPlayerProvidedSources { it }

        assertNull(provided.timing)
        assertTrue(provided.streams.isEmpty())
    }
}
