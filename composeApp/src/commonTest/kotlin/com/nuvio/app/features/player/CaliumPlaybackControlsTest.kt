package com.nuvio.app.features.player

import com.nuvio.app.features.streams.StreamBehaviorHints
import com.nuvio.app.features.streams.StreamItem
import kotlin.test.Test
import kotlin.test.assertEquals

class CaliumPlaybackControlsTest {
    @Test
    fun holdingStartsAtPresetAndDraggingIsBounded() {
        assertEquals(listOf(3, 5, 10, 15, 20, 30), DoubleTapSeekOptions)
        assertEquals(2f, heldPlaybackSpeed(2f, 0f))
        assertEquals(4f, heldPlaybackSpeed(2f, 0.25f))
        assertEquals(5f, heldPlaybackSpeed(2f, 0.9f))
        assertEquals(1f, heldPlaybackSpeed(2f, -0.9f))
    }

    @Test
    fun qualityOptionsOnlyComeFromTheCurrentDub() {
        fun stream(group: String, quality: String) = StreamItem(
            addonId = CALIUM_PLAYER_PROVIDER_ID,
            addonName = "Calium",
            sourceName = group,
            name = quality,
            url = "https://media.example.test/$group/$quality.mp4",
            behaviorHints = StreamBehaviorHints(bingeGroup = group),
        )

        val english = stream("en", "2160p")
        val japanese = stream("ja", "1080p")
        val japaneseHigher = stream("ja", "1440p")
        val options = listOf(english, japanese, japaneseHigher).qualityOptionsFor(japanese.url.orEmpty(), "en")
        assertEquals(setOf("1080p", "1440p"), options.map { it.qualityLabel }.toSet())
        assertEquals(listOf("2160p"), listOf(english, japanese).qualityOptionsFor("expired", "en").map { it.qualityLabel })
    }
}
