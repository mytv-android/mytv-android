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
                    // 分组名里同样可以带逗号（含全角「，」），按分隔符前的部分整体取
                    groupName = line.substringBefore("#genre#").trimEnd(',', '，').trim()
                    // 分组级参数写在 #genre# 行之后，如 分组,#genre#,DE=1#SC=3；
                    // 二级分组自身的声明优先于一级分组（#group#）的声明
                    groupConfig = categoryConfig + IptvParser.parseGroupConfig(
                        line.substringAfter("#genre#").removePrefix(",").removePrefix("，")
                    )
                } else {
                    // 频道行「名称,地址#地址」，名称与地址的分隔点见 findChannelLineSeparator
                    val separator = findChannelLineSeparator(line)
                    if (separator < 0) return@forEach
                    val name = line.substring(0, separator).trim()
                    val urlText = line.substring(separator + 1).trim()
                    val combinedHosts = globalHosts + allHosts
                    channelList.addAll(urlText.split("#").map { url ->
                        if (url.startsWith("webview://")) {
                            IptvParser.ChannelItem(
                                name = name,
                                groupName = groupName ?: "其他",
                                groupConfig = groupConfig,
                                url = url.trim().removePrefix("webview://"),
                                hybridType = IptvParser.ChannelItem.HybridType.WebView,
                                hosts = combinedHosts,
                                tvbusCore = tvbusCore,
                            )
                        } else if (url.startsWith("video://")) {
                            IptvParser.ChannelItem(
                                name = name,
                                groupName = groupName ?: "其他",
                                groupConfig = groupConfig,
                                url = url.trim().removePrefix("video://"),
                                hybridType = IptvParser.ChannelItem.HybridType.WebViewVideo,
                                hosts = combinedHosts,
                                tvbusCore = tvbusCore,
                            )
                        }else if (url.startsWith("javascript://")) {
                            IptvParser.ChannelItem(
                                name = name,
                                groupName = groupName ?: "其他",
                                groupConfig = groupConfig,
                                url = url.trim().removePrefix("javascript://"),
                                hybridType = IptvParser.ChannelItem.HybridType.JavaScript,
                                hosts = combinedHosts,
                                tvbusCore = tvbusCore,
                            )
                        }else{
                            IptvParser.ChannelItem(
                                name = name,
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

    /**
     * 找频道行「名称,地址#地址」里名称与地址之间的分隔符下标，找不到返回 -1。
     *
     * 名称里可以带逗号（含全角「，」），按第一个逗号拆会把
     * 「你好，星期天,http://xxx」拆成名称「你好」+ 地址「星期天」，地址整个丢掉。
     * 因此优先取第一个「后半段是地址」（`xxx://` 开头）的逗号——地址里带逗号
     * （如 query 参数）时也不会误拆；地址没有协议头时（如 rtp2httpd 的
     * `192.168.1.1:5140/rtp/...`）退到最后一个逗号。
     */
    private fun findChannelLineSeparator(line: String): Int {
        for (i in line.indices) {
            if (line[i] != ',' && line[i] != '，') continue
            if (REGEX_URL_SCHEME.containsMatchIn(line.substring(i + 1).trimStart())) {
                return i
            }
        }
        return maxOf(line.lastIndexOf(','), line.lastIndexOf('，'))
    }

    companion object {
        // 每行都会跑，预编译避免重复构造 Pattern
        private val REGEX_URL_SCHEME = Regex("""^[a-zA-Z][a-zA-Z0-9+.-]*://""")
    }
}