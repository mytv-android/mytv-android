package com.github.mytv.core.data.repositories.iptv.parser

import kotlinx.serialization.Serializable
import java.util.Locale
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelGroup
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.entities.channel.ChannelLine
import com.github.mytv.core.data.entities.channel.ChannelLineList
import com.github.mytv.core.data.entities.channel.ChannelList
import com.github.mytv.core.data.utils.ChannelAlias

/**
 * 订阅源数据解析接口
 */
interface IptvParser {
    /**
     * 是否支持该订阅源格式
     */
    fun isSupport(url: String, data: String): Boolean

    /**
     * 解析订阅源数据
     */
    suspend fun parse(data: String): List<ChannelItem>

    suspend fun getEpgUrls(data: String): List<String> {
        return emptyList()
    }

    companion object {
        val instances = listOf(
            M3uIptvParser(),
            StalkerPortalJsonParser(),
            TxtIptvParser(),
            DefaultIptvParser(),
        )

        /**
         * 解析分组级参数字符串，如 `DE=1#SC=3#HEADERS={"User-Agent":"x"}`
         *
         * - 多个 `KEY=VALUE` 之间以 `#` 分隔，key 统一按大写归一
         * - 历史写法 `SP` / `JS` / `PY` 归一化为 `SCRIPT`
         * - 同一分组内同 key 的第一次非空声明生效（先到先得），后续同 key 声明被忽略
         */
        fun parseGroupConfig(text: String): Map<String, String> {
            val config = LinkedHashMap<String, String>()
            text.split("#").forEach { segment ->
                val content = segment.trim()
                if (content.isBlank()) return@forEach
                val match = REGEX_GROUP_CONFIG.find(content) ?: return@forEach
                val key = normalizeGroupConfigKey(match.groupValues[1])
                if (config.containsKey(key)) return@forEach
                val value = match.groupValues[2].trim()
                if (value.isEmpty()) return@forEach
                config[key] = value
            }
            return config
        }

        private fun normalizeGroupConfigKey(key: String): String {
            return when (key.uppercase(Locale.ROOT)) {
                "JS", "PY", "SP" -> "SCRIPT"
                else -> key.uppercase(Locale.ROOT)
            }
        }

        private val REGEX_GROUP_CONFIG = Regex("^([A-Za-z]+)=(.*)$")
    }

    @Serializable
    data class ChannelItem(
        val groupName: String,

        /**
         * 分组级参数，见 [parseGroupConfig]
         */
        val groupConfig: Map<String, String> = emptyMap(),
        val name: String,
        val epgName: String = name,
        val epgID: String = "",
        val url: String,
        val logo: String? = null,
        val channelNumber: Int? = null,
        val httpUserAgent: String? = null,
        val httpReferrer: String? = null,
        val httpOrigin: String? = null,
        val httpCookie: String? = null,
        val hybridType: HybridType = HybridType.None,
        val manifestType: String? = null,
        val licenseType: String? = null,
        val licenseKey: String? = null,
        val playbackType: Int? = null,
        val playbackFormat: String? = null,
        val hosts: Map<String, String> = emptyMap(),

        /**
         * Stalker Portal：是否需要 create_link 换取临时播放地址。
         * null 表示门户未给出 use_http_tmp_link/use_load_balancing，按需要处理。
         */
        val stalkerNeedsCreateLink: Boolean? = null,

        /**
         * Stalker Portal：频道/命令 id，create_link 生成 play_token 直链时使用。
         * 与 DRM 的 [licenseKey] 分开，避免门户频道被误判为受 DRM 保护。
         */
        val stalkerStreamId: String? = null,

        /**
         * tvbus 源的 provider 配置（订阅里 `#core#` 指令行的 JSON 原文），普通源为 null。
         * 见 [com.github.mytv.core.data.entities.channel.ChannelLine.tvbusCore]。
         */
        val tvbusCore: String? = null,
    ) {
        companion object {
            private fun List<ChannelItem>.toChannelList(groupNum: Int = 0): ChannelList {
                return ChannelList(groupBy { it.name }
                    .map { (channelName, channelList) ->
                        val first = channelList.first()

                        Channel(
                            name = channelName,
                            standardName = ChannelAlias.standardChannelName(channelName),
                            epgName = first.epgName,
                            epgID = first.epgID,
                            lineList = ChannelLineList(
                                channelList.distinctBy { it.url }
                                    .map {
                                        ChannelLine(
                                            url = it.url,
                                            httpUserAgent = it.httpUserAgent,
                                            httpReferrer = it.httpReferrer,
                                            httpOrigin = it.httpOrigin,
                                            httpCookie = it.httpCookie,
                                            hosts = it.hosts,
                                            hybridType = when (it.hybridType) {
                                                HybridType.WebView -> ChannelLine.HybridType.WebView
                                                HybridType.WebViewVideo -> ChannelLine.HybridType.WebViewVideo
                                                HybridType.None -> ChannelLine.HybridType.None
                                                HybridType.JavaScript -> ChannelLine.HybridType.JavaScript
                                                HybridType.StalkerPortal -> ChannelLine.HybridType.StalkerPortal
                                            },
                                            manifestType = it.manifestType,
                                            licenseType = it.licenseType,
                                            licenseKey = it.licenseKey,
                                            playbackType = it.playbackType,
                                            playbackFormat = it.playbackFormat,
                                            stalkerNeedsCreateLink = it.stalkerNeedsCreateLink,
                                            stalkerStreamId = it.stalkerStreamId,
                                            tvbusCore = it.tvbusCore,
                                            proceedUrl = null,
                                        )
                                    }
                            ),
                            logo = first.logo,
                            index = groupNum,
                            channelNumber = first.channelNumber,
                        )
                    })
            }

            fun List<ChannelItem>.toChannelGroupList(): ChannelGroupList {
                var groupNum = 1
                // 分组级参数按分组收集：同一分组内同 key 先到先得，跨声明的不同 key 合并
                val groupConfigMap = mutableMapOf<String, MutableMap<String, String>>()
                forEach { item ->
                    if (item.groupConfig.isNotEmpty()) {
                        val config = groupConfigMap.getOrPut(item.groupName) { mutableMapOf() }
                        item.groupConfig.forEach { (key, value) ->
                            if (!config.containsKey(key)) config[key] = value
                        }
                    }
                }
                return ChannelGroupList(groupBy { it.groupName }
                    .map { (groupName, channelList) ->
                        ChannelGroup(
                            name = groupName,
                            channelList = channelList.toChannelList(groupNum++),
                            config = groupConfigMap[groupName] ?: emptyMap(),
                        )
                    })
            }
        }
        
        enum class HybridType {
            None,
            WebView,
            WebViewVideo,
            JavaScript,
            StalkerPortal,
        }
    }
}