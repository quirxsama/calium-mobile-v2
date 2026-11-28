package com.nuvio.app.features.caliumtracking

import com.nuvio.app.features.plugins.cryptointerop.CC_SHA256
import com.nuvio.app.features.plugins.cryptointerop.CC_SHA256_DIGEST_LENGTH
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.refTo
import platform.Security.SecRandomCopyBytes
import platform.Security.errSecSuccess
import platform.Security.kSecRandomDefault

internal actual object CaliumPkceCrypto {
    @OptIn(ExperimentalForeignApi::class)
    actual fun secureRandomBytes(size: Int): ByteArray {
        require(size > 0) { "Secure random size must be positive" }
        val bytes = ByteArray(size)
        val status = SecRandomCopyBytes(kSecRandomDefault, size.toULong(), bytes.refTo(0))
        check(status == errSecSuccess) { "Secure random generation failed" }
        return bytes
    }

    @OptIn(ExperimentalForeignApi::class)
    actual fun sha256(value: ByteArray): ByteArray {
        require(value.isNotEmpty()) { "SHA-256 input must not be empty" }
        val output = UByteArray(CC_SHA256_DIGEST_LENGTH.toInt())
        CC_SHA256(value.refTo(0), value.size.toUInt(), output.refTo(0))
        return ByteArray(output.size) { index -> output[index].toByte() }
    }
}
