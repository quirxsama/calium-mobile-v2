package com.nuvio.app.features.caliumtracking

import java.security.MessageDigest
import java.security.SecureRandom

internal actual object CaliumPkceCrypto {
    private val random = SecureRandom()

    actual fun secureRandomBytes(size: Int): ByteArray {
        require(size > 0) { "Secure random size must be positive" }
        return ByteArray(size).also { random.nextBytes(it) }
    }

    actual fun sha256(value: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(value)
}
