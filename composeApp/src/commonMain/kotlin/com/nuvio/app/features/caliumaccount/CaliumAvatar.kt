package com.nuvio.app.features.caliumaccount

import io.ktor.http.Url
import kotlin.io.encoding.Base64

/**
 * Avatar rules mirrored from the original Calium clients and `src/app/api/account/route.ts`.
 *
 * The server accepts an absolute `avatarUrl` or a base64 `data:image/<subtype>;base64,…` URL
 * whose decoded payload is at most 5 MB. The web client accepts any image MIME type up to 5 MB;
 * the Flutter client re-encodes gallery picks as JPEG/PNG data URLs. This client keeps the
 * server's byte cap and a display-safe subset of the server's MIME types.
 */
internal const val CaliumAvatarMaxBytes: Int = 5 * 1024 * 1024

internal val CaliumAvatarMimeTypes: Set<String> = setOf(
    "image/png",
    "image/jpeg",
    "image/webp",
    "image/gif",
)

internal enum class CaliumAvatarRejection {
    TooLarge,
    UnsupportedFormat,
    InvalidUrl,
}

internal object CaliumAvatarRules {
    /** Detects the format from the image signature, not from a filename or picker MIME type. */
    fun mimeTypeOf(bytes: ByteArray): String? = when {
        bytes.matches(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)) ->
            "image/png"
        bytes.matches(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())) ->
            "image/jpeg"
        bytes.matches(ASCII_GIF_87A) || bytes.matches(ASCII_GIF_89A) ->
            "image/gif"
        bytes.matches(ASCII_RIFF) && bytes.size >= 12 &&
            bytes.copyOfRange(8, 12).matches(ASCII_WEBP) ->
            "image/webp"
        else -> null
    }

    /** Builds the exact data URL shape the server stores, or null for an unusable image. */
    fun dataUrl(bytes: ByteArray): String? {
        if (bytes.isEmpty() || bytes.size > CaliumAvatarMaxBytes) return null
        val mimeType = mimeTypeOf(bytes) ?: return null
        return "data:$mimeType;base64,${Base64.encode(bytes)}"
    }

    /**
     * Validates a draft before it is sent. A blank value is the server's clear signal (`null`).
     * Data URL checks mirror the route's regex and decoded byte cap; absolute URLs must be
     * well-formed http(s) URLs because the server's zod schema rejects relative paths.
     */
    fun validate(value: String): CaliumAvatarRejection? {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) return null

        if (trimmed.startsWith("data:", ignoreCase = true)) {
            if (!trimmed.startsWith("data:image/", ignoreCase = true)) {
                return CaliumAvatarRejection.UnsupportedFormat
            }
            val comma = trimmed.indexOf(',')
            if (comma <= 0) return CaliumAvatarRejection.UnsupportedFormat
            val header = trimmed.substring(0, comma)
            if (!header.endsWith(";base64", ignoreCase = true)) {
                return CaliumAvatarRejection.UnsupportedFormat
            }
            val mimeType = header.substring("data:".length).substringBefore(';').lowercase()
            if (mimeType !in CaliumAvatarMimeTypes) {
                return CaliumAvatarRejection.UnsupportedFormat
            }
            val payload = trimmed.substring(comma + 1)
            if (payload.length > MAX_ENCODED_LENGTH) {
                return CaliumAvatarRejection.TooLarge
            }
            val decodedSize = runCatching { Base64.decode(payload).size }.getOrNull()
                ?: return CaliumAvatarRejection.UnsupportedFormat
            return if (decodedSize > CaliumAvatarMaxBytes) {
                CaliumAvatarRejection.TooLarge
            } else {
                null
            }
        }

        if (trimmed.any { it.isWhitespace() || it < ' ' || it == '\u007F' }) {
            return CaliumAvatarRejection.InvalidUrl
        }
        val lower = trimmed.lowercase()
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            return CaliumAvatarRejection.InvalidUrl
        }
        val url = runCatching { Url(trimmed) }.getOrNull()
            ?: return CaliumAvatarRejection.InvalidUrl
        val scheme = url.protocol.name.lowercase()
        if (scheme != "http" && scheme != "https") {
            return CaliumAvatarRejection.InvalidUrl
        }
        if (url.host.isBlank() || !url.user.isNullOrEmpty() || !url.password.isNullOrEmpty()) {
            return CaliumAvatarRejection.InvalidUrl
        }
        return null
    }

    private val MAX_ENCODED_LENGTH = (CaliumAvatarMaxBytes.toLong() * 4 / 3) + 8

    private val ASCII_GIF_87A = "GIF87a".encodeToByteArray()
    private val ASCII_GIF_89A = "GIF89a".encodeToByteArray()
    private val ASCII_RIFF = "RIFF".encodeToByteArray()
    private val ASCII_WEBP = "WEBP".encodeToByteArray()
}

private fun ByteArray.matches(prefix: ByteArray): Boolean {
    if (size < prefix.size) return false
    return prefix.indices.all { this[it] == prefix[it] }
}
