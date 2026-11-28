package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PlayerIntroSongTest {

    @Test
    fun spotifyLinksRequireHttpsAndASpotifyHost() {
        assertEquals(
            "https://open.spotify.com/track/abc",
            validSpotifyUrl("https://open.spotify.com/track/abc"),
        )
        assertEquals(
            "https://spotify.com/track/abc",
            validSpotifyUrl("https://spotify.com/track/abc"),
        )
        assertEquals(
            "https://open.spotify.com/track/abc?si=1",
            validSpotifyUrl("  https://open.spotify.com/track/abc?si=1  "),
        )
    }

    @Test
    fun nonHttpsOrImpostorHostsAreRejected() {
        assertNull(validSpotifyUrl("http://open.spotify.com/track/abc"))
        assertNull(validSpotifyUrl("https://open.spotify.com.evil.example/track/abc"))
        assertNull(validSpotifyUrl("https://user@open.spotify.com/track/abc"))
        assertNull(validSpotifyUrl("https://evil.example/open.spotify.com"))
        assertNull(validSpotifyUrl("javascript:alert(1)"))
        assertNull(validSpotifyUrl(""))
        assertNull(validSpotifyUrl(null))
    }
}
