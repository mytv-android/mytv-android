package com.github.mytv.core.data.repositories.git.parser

import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import com.github.mytv.core.data.entities.git.GitRelease
import com.github.mytv.core.data.network.GithubMirror
import com.github.mytv.core.data.utils.Globals

/**
 * github发行版解析
 */
class GithubGitReleaseParser : GitReleaseParser {
    override fun isSupport(url: String): Boolean {
        return url.contains("github.com")
    }

    override suspend fun parse(data: String, assetTag: String): GitRelease {
        val jsonElement = Globals.json.parseToJsonElement(data)
        // 判断 JSON 是数组还是对象
        val json = if (jsonElement is kotlinx.serialization.json.JsonArray) {
            jsonElement[0].jsonObject
        } else {
            // 如果是对象，直接使用
            jsonElement.jsonObject
        }
        val asset = json.getValue("assets").jsonArray[1].jsonObject
        val assetName = asset["name"]?.jsonPrimitive?.content.orEmpty()
        val downloadUrl = GithubMirror.staticUrl(
            asset["browser_download_url"]!!.jsonPrimitive.content,
        )
        val body = json.getValue("body").jsonPrimitive.content
        val checksum = ReleaseAssetMetadata.checksum(body, assetName, asset)
        return GitRelease(
            version = json.getValue("tag_name").jsonPrimitive.content.substring(1),
            downloadUrl = downloadUrl,
            description = "伪装版本请到Github项目主页手动更新\n" +
                ReleaseAssetMetadata.description(body),
            apkSize = checksum.size,
            sha256 = checksum.sha256,
        )
    }
}