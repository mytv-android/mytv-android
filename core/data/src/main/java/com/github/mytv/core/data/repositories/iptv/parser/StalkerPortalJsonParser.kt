package com.github.mytv.core.data.repositories.iptv.parser

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import com.github.mytv.core.data.utils.Globals

/**
 * Stalker / Ministra 门户 JSON 解析。
 *
 * 数据由 IptvRepository 合并为 `{"groupName":<get_genres>,"channel":<频道列表>}`：
 * 频道列表可能是 `get_all_channels` 的 `cmds` 数组，也可能是分页
 * `get_ordered_list` 的单个 `cmd` 字符串。
 */
class StalkerPortalJsonParser : IptvParser {

    override fun isSupport(url: String, data: String): Boolean {
        return false
    }

    override suspend fun parse(data: String) =
        withContext(Dispatchers.Default) {
            val root = runCatching { Globals.json.parseToJsonElement(data).jsonObject }
                .getOrNull() ?: return@withContext emptyList()

            val groupMapping = parseGroupMapping(root)
            val channelList = mutableListOf<IptvParser.ChannelItem>()
            val seen = mutableSetOf<String>()

            root["channel"]?.let { channelRoot ->
                jsonItems(channelRoot).forEach itemLoop@ { item ->
                    val rawName = item.str("name")
                        ?: item.str("title")
                        ?: item.str("o_name")
                        ?: return@itemLoop
                    if (rawName.isBlank()) return@itemLoop

                    val xmltvId = item.str("xmltv_id") ?: ""
                    val channelId = item.str("id") ?: item.str("stream_id") ?: ""
                    val genreId = item.str("tv_genre_id") ?: ""
                    val groupName = genreId.split(',')
                        .map { it.trim() }
                        .firstNotNullOfOrNull { groupMapping[it] }
                        ?: item.str("tv_genre")
                        ?: rawName
                    val channelNumber = item.str("number")?.trim()?.toIntOrNull()
                    val needsCreateLink = parseNeedsCreateLink(item)

                    parseCommands(item).forEach cmdLoop@ { (url, cmdId) ->
                        val dedupeKey = "$rawName|$url"
                        if (!seen.add(dedupeKey)) return@cmdLoop

                        channelList.add(
                            IptvParser.ChannelItem(
                                name = rawName,
                                epgName = xmltvId.ifBlank { rawName },
                                // 无 xmltv_id 时用门户频道 id 匹配门户内置 EPG
                                epgID = xmltvId.ifBlank { channelId },
                                groupName = groupName,
                                url = url,
                                logo = item.str("logo"),
                                channelNumber = channelNumber,
                                httpUserAgent = null,
                                httpReferrer = null,
                                httpOrigin = null,
                                httpCookie = null,
                                playbackType = null,
                                playbackFormat = null,
                                hybridType = IptvParser.ChannelItem.HybridType.StalkerPortal,
                                stalkerNeedsCreateLink = needsCreateLink,
                                stalkerStreamId = cmdId,
                            )
                        )
                    }
                }
            }
            channelList
        }

    private fun parseGroupMapping(root: JsonObject): Map<String, String> {
        val mapping = mutableMapOf<String, String>()
        root["groupName"]?.let { groupRoot ->
            jsonItems(groupRoot).forEach { item ->
                val id = item.str("id") ?: ""
                val name = item.str("title") ?: ""
                if (id.isNotEmpty() && name.isNotEmpty()) mapping[id] = name
            }
        }
        return mapping
    }

    /**
     * 频道行 → (原始播放命令, 命令 id)；兼容 cmds 数组与单个 cmd。
     * 保留原始 `<solution> <url>` 前缀：create_link 需要按门户原样回传，
     * 静态播放时才在播放端剥离方案前缀。
     */
    private fun parseCommands(item: JsonObject): List<Pair<String, String?>> {
        val commands = mutableListOf<Pair<String, String?>>()
        val cmds = item["cmds"] as? JsonArray
        if (cmds != null) {
            cmds.forEach { element ->
                val cmdItem = element as? JsonObject ?: return@forEach
                val rawUrl = cmdItem.str("url")?.trim() ?: return@forEach
                if (rawUrl.isBlank()) return@forEach
                commands.add(rawUrl to cmdItem.str("id"))
            }
        }
        if (commands.isEmpty()) {
            val rawCmd = item.str("cmd")?.trim() ?: return emptyList()
            if (rawCmd.isNotBlank()) {
                val id = item.str("id") ?: item.str("stream_id")
                commands.add(rawCmd to id)
            }
        }
        return commands
    }

    /**
     * 仅当门户明确给出 use_http_tmp_link / use_load_balancing 且都为关闭时，
     * 才可播放静态 cmd；字段缺失表示没有证据，仍需 create_link。
     */
    private fun parseNeedsCreateLink(item: JsonObject): Boolean? {
        val hasEvidence = item["use_http_tmp_link"] != null || item["use_load_balancing"] != null
        if (!hasEvidence) return null
        return flagEnabled(item["use_http_tmp_link"]) || flagEnabled(item["use_load_balancing"])
    }

    private fun flagEnabled(value: JsonElement?): Boolean {
        val primitive = value as? JsonPrimitive ?: return false
        primitive.booleanOrNull?.let { return it }
        val text = primitive.contentOrNull?.trim()?.lowercase() ?: return false
        return text.isNotEmpty() && text != "0" && text != "false"
    }

    /** 取 js 数组，或 js.data 数组（get_genres / get_all_channels / get_ordered_list 两种形态） */
    private fun jsonItems(envelope: JsonElement): List<JsonObject> {
        val root = envelope as? JsonObject ?: return emptyList()
        val js = root["js"] ?: return emptyList()
        val array = when (js) {
            is JsonArray -> js
            is JsonObject -> js["data"] as? JsonArray
            else -> null
        } ?: return emptyList()
        return array.mapNotNull { it as? JsonObject }
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull
}
