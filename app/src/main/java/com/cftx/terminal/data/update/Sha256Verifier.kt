package com.cftx.terminal.data.update

import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

/**
 * Cryptographic SHA-256 verifier for downloaded APK packages.
 */
object Sha256Verifier {

    private val sha256HexRegex = Regex("^[a-fA-F0-9]{64}$")

    fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        FileInputStream(file).use { input ->
            var read = input.read(buffer)
            while (read != -1) {
                digest.update(buffer, 0, read)
                read = input.read(buffer)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun isValidSha256Format(hash: String): Boolean {
        return sha256HexRegex.matches(hash.trim())
    }

    fun verify(file: File, expectedSha256: String): VerificationResult {
        val normalizedExpected = expectedSha256.trim().lowercase()
        if (!isValidSha256Format(normalizedExpected)) {
            return VerificationResult(
                matches = false,
                actualSha256 = "",
                reason = "Release manifest is missing a valid 64-char SHA-256 checksum."
            )
        }
        if (!file.exists() || file.length() == 0L) {
            return VerificationResult(
                matches = false,
                actualSha256 = "",
                reason = "Downloaded APK file is missing or empty."
            )
        }
        val actual = computeSha256(file).lowercase()
        return if (actual == normalizedExpected) {
            VerificationResult(matches = true, actualSha256 = actual)
        } else {
            VerificationResult(
                matches = false,
                actualSha256 = actual,
                reason = "SHA-256 mismatch! Expected ${normalizedExpected.take(12)}…, got ${actual.take(12)}…."
            )
        }
    }

    data class VerificationResult(
        val matches: Boolean,
        val actualSha256: String,
        val reason: String? = null
    )
}
