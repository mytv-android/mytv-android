package com.github.mytv.android.ui.screen.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UpdateApkVerifierTest {
    @get:Rule
    val directory = TemporaryFolder()

    @Test
    fun acceptsOnly64HexSha256WithOptionalPrefix() {
        val sha = "a".repeat(64)
        assertTrue(UpdateApkVerifier.isValidSha256(sha))
        assertTrue(UpdateApkVerifier.isValidSha256("sha256:$sha"))
        assertTrue(UpdateApkVerifier.isValidSha256("  ${sha.uppercase()}  "))
        assertFalse(UpdateApkVerifier.isValidSha256(""))
        assertFalse(UpdateApkVerifier.isValidSha256("a".repeat(63)))
        assertFalse(UpdateApkVerifier.isValidSha256("g".repeat(64)))
    }

    @Test
    fun computesSha256ForDownloadedBytes() {
        val file = directory.newFile("update.apk").apply { writeText("abc") }
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            UpdateApkVerifier.sha256(file),
        )
    }
}
