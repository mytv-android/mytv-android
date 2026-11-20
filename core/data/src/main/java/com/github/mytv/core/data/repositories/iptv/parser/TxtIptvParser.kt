package com.github.mytv.core.data.repositories.iptv.parser

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * txt订阅源解析
 */
class TxtIptvParser : IptvParser {

    override fun isSupport(url: String, data: String): Boolean {
        return data.contains("#genre#")
    }

    override suspend fun parse(data: String) =
        withContext(Dispatchers.Default) {
            val lines = data.split("\r\n", "\n")
            val channelList = mutableListOf<IptvParser.ChannelItem>()
            var globalHosts = mutableMapOf<String, String>()
            var allHosts = mutableMapOf<String, String>()

            var groupName: String? = null
            var groupConfig: Map<String, String> = emptyMap()
            var categoryConfig: Map<String, String> = emptyMap()
            // tvbus 源的 provider 配置，写在 `#core#{...}` 行里，对其后所有频道生效
            var tvbusCore: String? = null
            lines.forEach { line ->
                if (line.isBlank()) return@forEach

                // tvbus provider 配置（JSON 里可能带逗号和 #，必须整行收下，不能按频道行拆）
                if (line.trimStart().startsWith("#core#")) {
                    tvbusCore = line.trimStart().substringAfter("#core#").trim().ifEmpty { null }
                    return@forEach
                }

                // 一级分组声明（如 央视,#group#），非频道行；行尾参数作为其下各二级分组的兜底
                if (line.contains("#group#")) {
                    categoryConfig = IptvParser.parseGroupConfig(
                        line.substringAfter("#group#").removePrefix(",").removePrefix("，")
                    )
                    return@forEach
                }

                if (line.startsWith("#") || line.startsWith("//")) return@forEach

                if (line.trim().startsWith("Host=")) {
                    val content = line.trim().substringAfter("Host=")
                    val rules = content.split(";")
                    rules.forEach { rule ->
                        val parts = rule.split("=")
                        if (parts.size == 2) {
                            allHosts[parts[0].trim().lowercase()] = parts[1].trim()
                        }
                    }
                }else if (line.contains("#genre#")) {
                    if (groupName == null) {
                        globalHosts = allHosts
                    }
                    allHosts = mutableMapOf<String, String>()
                    groupName = line.split(",", "，").firstOrNull()?.trim()
                    // 分组级参数写在 #genre# 行之后，如 分组,#genre#,DE=1#SC=3；
                    // 二级分组自身的声明优先于一级分组（#group#）的声明
                    groupConfig = categoryConfig + IptvParser.parseGroupConfig(
                        line.substringAfter("#genre#").removePrefix(",").removePrefix("，")
                    )
                } else {
                    val res = line.split(",", "，")
                    if (res.size < 2) return@forEach
                    val combinedHosts = globalHosts + allHosts
                    channelList.addAll(res[1].split("#").map { url ->
                        if (url.startsWith("webview://")) {
                            IptvParser.ChannelItem(
                                name = res[0].trim(),
                                groupName = groupName ?: "其他",
                                groupConfig = groupConfig,
                                url = url.trim().removePrefix("webview://"),
                                hybridType = IptvParser.ChannelItem.HybridType.WebView,
                                hosts = combinedHosts,
                                tvbusCore = tvbusCore,
                            )
                        } else if (url.startsWith("video://")) {
                            IptvParser.ChannelItem(
                                name = res[0].trim(),
                                groupName = groupName ?: "其他",
                                groupConfig = groupConfig,
                                url = url.trim().removePrefix("video://"),
                                hybridType = IptvParser.ChannelItem.HybridType.WebViewVideo,
                                hosts = combinedHosts,
                                tvbusCore = tvbusCore,
                            )
                        }else if (url.startsWith("javascript://")) {
                            IptvParser.ChannelItem(
                                name = res[0].trim(),
                                groupName = groupName ?: "其他",
                                groupConfig = groupConfig,
                                url = url.trim().removePrefix("javascript://"),
                                hybridType = IptvParser.ChannelItem.HybridType.JavaScript,
                                hosts = combinedHosts,
                                tvbusCore = tvbusCore,
                            )
                        }else{
                            IptvParser.ChannelItem(
                                name = res[0].trim(),
                                groupName = groupName ?: "其他",
                                groupConfig = groupConfig,
                                url = url.trim(),
                                hosts = combinedHosts,
                                tvbusCore = tvbusCore,
                            )
                        }
                    })
                }
            }

            channelList
        }
}