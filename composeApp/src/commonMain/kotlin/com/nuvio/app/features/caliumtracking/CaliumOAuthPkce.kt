package com.nuvio.app.features.caliumtracking

/**
 * PKCE S256 material for Calium's mobile OAuth start.
 *
 * The Calium backend accepts `platform=mobile` + an S256 challenge on
 * `POST /api/auth/oauth/{provider}/start`; the verifier is only sent to
 * `POST /api/auth/oauth/exchange` after the browser completes the provider callback. The
 * verifier is never persisted, logged or put in a URL.
 */
internal data class CaliumPkceMaterial(
    val verifier: String,
    val challenge: String,
) {
    override fun toString(): String =
        "CaliumPkceMaterial(verifier=<redacted>, challenge=$challenge)"
}

internal expect object CaliumPkceCrypto {
    fun secureRandomBytes(size: Int): ByteArray
    fun sha256(value: ByteArray): ByteArray
}

internal fun generateCaliumPkceMaterial(): CaliumPkceMaterial =
    createCaliumPkceMaterial(
        verifierEntropy = CaliumPkceCrypto.secureRandomBytes(32),
        sha256 = CaliumPkceCrypto::sha256,
    )

internal fun createCaliumPkceMaterial(
    verifierEntropy: ByteArray,
    sha256: (ByteArray) -> ByteArray,
): CaliumPkceMaterial {
    require(verifierEntropy.size >= 32) { "PKCE verifier entropy must be at least 32 bytes" }
    val verifier = verifierEntropy.base64UrlWithoutPadding()
    require(verifier.length in 43..128) { "PKCE verifier must be 43-128 characters" }
    return CaliumPkceMaterial(
        verifier = verifier,
        challenge = createCaliumPkceChallenge(verifier, sha256),
    )
}

internal fun createCaliumPkceChallenge(
    verifier: String,
    sha256: (ByteArray) -> ByteArray,
): String {
    require(isValidCaliumPkceVerifier(verifier)) {
        "PKCE verifier must be 43-128 unreserved characters"
    }
    val digest = sha256(verifier.encodeToByteArray())
    require(digest.isNotEmpty()) { "PKCE SHA-256 digest must not be empty" }
    return digest.base64UrlWithoutPadding()
}

internal fun isValidCaliumPkceVerifier(value: String): Boolean =
    value.length in 43..128 && value.all { it in PKCE_UNRESERVED }

private fun ByteArray.base64UrlWithoutPadding(): String {
    if (isEmpty()) return ""
    val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
    return buildString((size * 4 + 2) / 3) {
        var index = 0
        while (index < size) {
            val first = this@base64UrlWithoutPadding[index].toInt() and 0xff
            val second = this@base64UrlWithoutPadding.getOrNull(index + 1)?.toInt()?.and(0xff)
            val third = this@base64UrlWithoutPadding.getOrNull(index + 2)?.toInt()?.and(0xff)

            append(alphabet[first ushr 2])
            append(alphabet[((first and 0x03) shl 4) or ((second ?: 0) ushr 4)])
            if (second != null) {
                append(alphabet[((second and 0x0f) shl 2) or ((third ?: 0) ushr 6)])
            }
            if (third != null) {
                append(alphabet[third and 0x3f])
            }
            index += 3
        }
    }
}

private val PKCE_UNRESERVED: Set<Char> =
    (('A'..'Z') + ('a'..'z') + ('0'..'9')).toSet() + setOf('-', '.', '_', '~')
