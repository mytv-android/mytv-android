package com.github.mytv.core.data.repositories.git.parser

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

class ReleaseAssetMetadataTest {

    @Test
    fun readsChecksumAndSizeFromReleaseBody() {
        val sha = "a".repeat(64)
        val asset = JsonObject(
            mapOf(
                "name" to JsonPrimitive("mytv-arm64.apk"),
                "digest" to JsonPrimitive("sha256:${"b".repeat(64)}"),
                "size" to JsonPrimitive(1L),
            ),
        )

        val checksum = ReleaseAssetMetadata.checksum(
            body = "## APK SHA-256\n- `mytv-arm64.apk` | `$sha` | `12345`\n",
            assetName = "mytv-arm64.apk",
            asset = asset,
        )

        assertEquals(sha, checksum.sha256)
        assertEquals(12345L, checksum.size)
    }

    @Test
    fun fallsBackToAssetDigestAndSize() {
        val sha = "c".repeat(64)
        val asset = JsonObject(
            mapOf(
                "digest" to JsonPrimitive("sha256:$sha"),
                "size" to JsonPrimitive(67890L),
            ),
        )

        val checksum = ReleaseAssetMetadata.checksum(
            body = "",
            assetName = "mytv-arm64.apk",
            asset = asset,
        )

        assertEquals(sha, checksum.sha256)
        assertEquals(67890L, checksum.size)
    }

    @Test
    fun stripsChecksumSectionFromDescription() {
        assertEquals(
            "## Changelog\n- fix: something",
            ReleaseAssetMetadata.description(
                "## Changelog\n- fix: something\n\n## APK SHA-256\n- `app.apk` | `${"a".repeat(64)}` | `1`",
            ),
        )
    }

    @Test
    fun ignoresChecksumForAnotherAsset() {
        val asset = JsonObject(emptyMap())

        val checksum = ReleaseAssetMetadata.checksum(
            body = "- `other.apk` | `${"d".repeat(64)}` | `1`",
            assetName = "mytv-arm64.apk",
            asset = asset,
        )

        assertEquals("", checksum.sha256)
        assertEquals(0L, checksum.size)
    }
}
