package com.nuvio.app.features.caliumaccount

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class CaliumAvatarRulesTest {

    private val png = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
        0x00, 0x00, 0x00, 0x0D,
    )
    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
    private val gif = "GIF89a\u0001\u0000".encodeToByteArray()
    private val webp = "RIFF\u0024\u0000\u0000\u0000WEBPVP8 ".encodeToByteArray()

    @Test
    fun `detects the format from image signatures`() {
        assertEquals("image/png", CaliumAvatarRules.mimeTypeOf(png))
        assertEquals("image/jpeg", CaliumAvatarRules.mimeTypeOf(jpeg))
        assertEquals("image/gif", CaliumAvatarRules.mimeTypeOf(gif))
        assertEquals("image/webp", CaliumAvatarRules.mimeTypeOf(webp))
        assertNull(CaliumAvatarRules.mimeTypeOf("not an image".encodeToByteArray()))
        assertNull(CaliumAvatarRules.mimeTypeOf(ByteArray(0)))
    }

    @Test
    fun `builds the server data url shape`() {
        val dataUrl = assertNotNull(CaliumAvatarRules.dataUrl(png))
        assertEquals(true, dataUrl.startsWith("data:image/png;base64,"))
        assertNull(CaliumAvatarRules.validate(dataUrl))
    }

    @Test
    fun `enforces the 5 MB decoded cap`() {
        val exact = png + ByteArray(CaliumAvatarMaxBytes - png.size)
        val tooLarge = png + ByteArray(CaliumAvatarMaxBytes - png.size + 1)

        assertNotNull(CaliumAvatarRules.dataUrl(exact))
        assertNull(CaliumAvatarRules.dataUrl(tooLarge))

        val exactUrl = assertNotNull(CaliumAvatarRules.dataUrl(exact))
        assertNull(CaliumAvatarRules.validate(exactUrl))
        assertEquals(
            CaliumAvatarRejection.TooLarge,
            CaliumAvatarRules.validate("data:image/png;base64," + "A".repeat(7_000_000)),
        )
    }

    @Test
    fun `rejects non-image data urls, relative values and malformed urls`() {
        assertEquals(
            CaliumAvatarRejection.UnsupportedFormat,
            CaliumAvatarRules.validate("data:text/plain;base64,aGk="),
        )
        assertEquals(
            CaliumAvatarRejection.UnsupportedFormat,
            CaliumAvatarRules.validate("data:image/svg+xml;base64,PHN2Zz48L3N2Zz4="),
        )
        assertEquals(
            CaliumAvatarRejection.UnsupportedFormat,
            CaliumAvatarRules.validate("data:image/png,notbase64"),
        )
        assertEquals(
            CaliumAvatarRejection.InvalidUrl,
            CaliumAvatarRules.validate("/api/anizium/asset?url=https%3A%2F%2Fx.anizium.co%2Fa.gif"),
        )
        assertEquals(CaliumAvatarRejection.InvalidUrl, CaliumAvatarRules.validate("avatar.png"))
        assertEquals(CaliumAvatarRejection.InvalidUrl, CaliumAvatarRules.validate("javascript:alert(1)"))
        assertNull(CaliumAvatarRules.validate(""))
        assertNull(CaliumAvatarRules.validate("   "))
        assertNull(CaliumAvatarRules.validate("https://example.invalid/avatar.png"))
    }
}
