package com.github.mytv.core.data.repositories.git.parser

import android.os.Build
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import com.github.mytv.core.data.entities.git.GitRelease
import com.github.mytv.core.data.utils.Globals

/**
 * gitee发行版解析
 */
class GiteeGitReleaseParser : GitReleaseParser {
    override fun isSupport(url: String): Boolean {
        return url.contains("gitee.com")
    }

    override suspend fun parse(data: String): GitRelease {
        val json = Globals.json.parseToJsonElement(data).jsonObject
        val arch = Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown"
        val buildNumber = Build.VERSION.SDK_INT.toString()
        val assets = json.getValue("assets").jsonArray
        val asset = assets.firstOrNull {
            val name = runCatching { it.jsonObject["name"]?.jsonPrimitive?.content }.getOrNull().orEmpty()
            name.contains(arch, ignoreCase = true) && name.contains("original", ignoreCase = true)
        }?.jsonObject ?: assets.firstOrNull {
            val name = runCatching { it.jsonObject["name"]?.jsonPrimitive?.content }.getOrNull().orEmpty()
            name.contains("original", ignoreCase = true) && name.contains("-all-", ignoreCase = true)
        }?.jsonObject ?: assets.firstOrNull {
            val name = runCatching { it.jsonObject["name"]?.jsonPrimitive?.content }.getOrNull().orEmpty()
            name.contains(arch, ignoreCase = true)
        }?.jsonObject ?: throw Exception("No suitable download URL found for architecture: $arch")
        val assetName = runCatching { asset["name"]?.jsonPrimitive?.content }.getOrNull().orEmpty()
        val downloadUrl = runCatching { asset["browser_download_url"]?.jsonPrimitive?.content }.getOrNull()
            ?: throw Exception("No suitable download URL found for architecture: $arch")
        val urlBuildNumberRegex = Regex("_sdk(\\d+)_")
        val urlBuildNumber = urlBuildNumberRegex.find(downloadUrl)?.groups?.get(1)?.value ?: "0"
        if (urlBuildNumber.toInt() > buildNumber.toInt()) {
            return GitRelease(
                version = "V1.0.0.0",
                downloadUrl = downloadUrl,
                description = "The Android system is no longer supported. ",
            )
        }
        val body = runCatching { json["body"]?.jsonPrimitive?.content }.getOrNull().orEmpty()
        val checksum = ReleaseAssetMetadata.checksum(body, assetName, asset)
        return GitRelease(
            version = json.getValue("tag_name").jsonPrimitive.content.substring(1),
            downloadUrl = downloadUrl,
            description = ReleaseAssetMetadata.description(body),
            apkSize = checksum.size,
            sha256 = checksum.sha256,
        )
    }
}