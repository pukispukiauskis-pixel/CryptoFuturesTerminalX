package com.cftx.terminal.data.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class Sha256VerifierTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun verify_matchingChecksum_returnsTrue() {
        val file = tempFolder.newFile("cftx.apk")
        file.writeText("CFTX_APK_PAYLOAD")
        val computed = Sha256Verifier.computeSha256(file)

        val result = Sha256Verifier.verify(file, computed.uppercase())
        assertTrue(result.matches)
        assertEquals(computed, result.actualSha256)
    }

    @Test
    fun verify_mismatchedChecksum_returnsFalse() {
        val file = tempFolder.newFile("cftx_tampered.apk")
        file.writeText("TAMPERED_PAYLOAD")
        val wrongHash = "0".repeat(64)

        val result = Sha256Verifier.verify(file, wrongHash)
        assertFalse(result.matches)
    }

    @Test
    fun verify_invalidFormatChecksum_rejected() {
        val file = tempFolder.newFile("cftx_missing_hash.apk")
        file.writeText("PAYLOAD")

        val result = Sha256Verifier.verify(file, "not-a-sha256")
        assertFalse(result.matches)
    }
}
