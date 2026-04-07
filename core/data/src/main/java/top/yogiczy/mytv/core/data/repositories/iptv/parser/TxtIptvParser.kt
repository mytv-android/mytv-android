package top.yogiczy.mytv.core.data.repositories.iptv.parser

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
            lines.forEach { line ->
                if (line.isBlank() || line.startsWith("#") || line.startsWith("//")) return@forEach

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
                } else {
                    val res = line.split(",", "，")
                    if (res.size < 2) return@forEach
                    val combinedHosts = globalHosts + allHosts
                    channelList.addAll(res[1].split("#").map { url ->
                        if (url.startsWith("webview://")) {
                            IptvParser.ChannelItem(
                                name = res[0].trim(),
                                groupName = groupName ?: "其他",
                                url = url.trim().removePrefix("webview://"), 
                                hybridType = IptvParser.ChannelItem.HybridType.WebView,
                                hosts = combinedHosts,
                            ) 
                        } else if (url.startsWith("video://")) {
                            IptvParser.ChannelItem(
                                name = res[0].trim(),
                                groupName = groupName ?: "其他",
                                url = url.trim().removePrefix("video://"),
                                hybridType = IptvParser.ChannelItem.HybridType.WebViewVideo,
                                hosts = combinedHosts,
                            )
                        }else if (url.startsWith("javascript://")) {
                            IptvParser.ChannelItem(
                                name = res[0].trim(),
                                groupName = groupName ?: "其他",
                                url = url.trim().removePrefix("javascript://"),
                                hybridType = IptvParser.ChannelItem.HybridType.JavaScript,
                                hosts = combinedHosts,
                            )
                        }else{
                            IptvParser.ChannelItem(
                                name = res[0].trim(),
                                groupName = groupName ?: "其他",
                                url = url.trim(),
                                hosts = combinedHosts,
                            )
                        }
                    })
                }
            }

            channelList
        }
}