package com.github.mytv.core.data.repositories.git.parser

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive

internal data class ReleaseChecksum(
    val sha256: String = "",
    val size: Long = 0L,
)

internal object ReleaseAssetMetadata {

    private val checksumLine = Regex(
        """(?m)^\s*-\s+`([^`\r\n]+\.apk)`\s*\|\s*`([0-9a-fA-F]{64})`\s*\|\s+`(\d+)`\s*$""",
    )
    private val sha256 = Regex("^[0-9a-fA-F]{64}$")

    fun description(body: String): String = body.substringBefore("## APK SHA-256").trimEnd()

    fun checksum(body: String, assetName: String, asset: JsonObject): ReleaseChecksum {
        val bodyChecksum = checksumLine.findAll(body)
            .firstOrNull { it.groupValues[1] == assetName }
            ?.let { match ->
                ReleaseChecksum(
                    sha256 = match.groupValues[2].lowercase(),
                    size = match.groupValues[3].toLongOrNull() ?: 0L,
                )
            }

        val assetDigest = runCatching { asset["digest"]?.jsonPrimitive?.content }
            .getOrNull()
            ?.let { digest -> digest.substringAfter(':', missingDelimiterValue = digest) }
            ?.takeIf { sha256.matches(it) }
            ?.lowercase()
            .orEmpty()
        val assetSize = runCatching { asset["size"]?.jsonPrimitive?.content?.toLongOrNull() }
            .getOrNull() ?: 0L

        return ReleaseChecksum(
            sha256 = bodyChecksum?.sha256 ?: assetDigest,
            size = bodyChecksum?.size ?: assetSize,
        )
    }
}
