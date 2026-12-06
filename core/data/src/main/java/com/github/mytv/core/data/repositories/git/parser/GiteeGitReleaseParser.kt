package com.github.mytv.core.data.repositories.git.parser

import android.os.Build
import kotlinx.serialization.json.JsonElement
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

    override suspend fun parse(data: String, assetTag: String): GitRelease {
        val json = Globals.json.parseToJsonElement(data).jsonObject
        val arch = Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown"
        val buildNumber = Build.VERSION.SDK_INT.toString()
        // 伪装版/离线版与普通版的包名不同，必须下载同变体的 APK，否则安装时包名校验不通过。
        val variant = assetTag.ifBlank { "original" }
        val assets = json.getValue("assets").jsonArray
        fun assetName(asset: JsonElement): String =
            runCatching { asset.jsonObject["name"]?.jsonPrimitive?.content }.getOrNull().orEmpty()
        val asset = assets.firstOrNull {
            val name = assetName(it)
            name.contains(arch, ignoreCase = true) && name.contains(variant, ignoreCase = true)
        }?.jsonObject ?: assets.firstOrNull {
            val name = assetName(it)
            name.contains(variant, ignoreCase = true) && name.contains("-all-", ignoreCase = true)
        }?.jsonObject ?: assets.firstOrNull {
            assetName(it).contains(variant, ignoreCase = true)
        }?.jsonObject ?: throw Exception("No suitable download URL found for $variant/$arch")
        val selectedName = runCatching { asset["name"]?.jsonPrimitive?.content }.getOrNull().orEmpty()
        val downloadUrl = runCatching { asset["browser_download_url"]?.jsonPrimitive?.content }.getOrNull()
            ?: throw Exception("No suitable download URL found for $variant/$arch")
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
        val checksum = ReleaseAssetMetadata.checksum(body, selectedName, asset)
        return GitRelease(
            version = json.getValue("tag_name").jsonPrimitive.content.substring(1),
            downloadUrl = downloadUrl,
            description = ReleaseAssetMetadata.description(body),
            apkSize = checksum.size,
            sha256 = checksum.sha256,
        )
    }
}