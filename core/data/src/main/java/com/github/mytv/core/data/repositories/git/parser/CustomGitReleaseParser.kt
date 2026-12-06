package com.github.mytv.core.data.repositories.git.parser

import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import com.github.mytv.core.data.entities.git.GitRelease
import com.github.mytv.core.data.network.GithubMirror
import com.github.mytv.core.data.utils.Globals

/**
 * 自定义发行版解析
 */
class CustomGitReleaseParser : GitReleaseParser {
    override fun isSupport(url: String): Boolean {
        return url.contains("raw.githubusercontent.com")
    }

    override suspend fun parse(data: String, assetTag: String): GitRelease {
        val json = Globals.json.parseToJsonElement(data).jsonObject

        val asset = json.getValue("assets").jsonArray[0].jsonObject
        val assetName = asset["name"]?.jsonPrimitive?.content.orEmpty()
        val body = json.getValue("body").jsonPrimitive.content
        val checksum = ReleaseAssetMetadata.checksum(body, assetName, asset)
        return GitRelease(
            version = json.getValue("tag_name").jsonPrimitive.content.substring(1),
            downloadUrl = GithubMirror.staticUrl(
                asset["browser_download_url"]!!.jsonPrimitive.content,
            ),
            description = ReleaseAssetMetadata.description(body),
            apkSize = checksum.size,
            sha256 = checksum.sha256,
        )
    }
}