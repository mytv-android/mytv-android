package com.github.mytv.core.data.repositories.iptv.parser

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.github.mytv.core.data.utils.Logger

/**
 * m3u订阅源解析
 */
class M3uIptvParser : IptvParser {

    private val logger = Logger.create("M3uIptvParser")

    override fun isSupport(url: String, data: String): Boolean {
        return data.contains("#EXTINF:")
    }

    override suspend fun parse(data: String) =
        withContext(Dispatchers.Default) {
            val lines = data.split("\r\n", "\n")
            val channelList = mutableListOf<IptvParser.ChannelItem>()
            var globalPlaybackType: Int? = null
            var globalPlaybackFormat: String? = null
            var globalHosts = mutableMapOf<String, String>()
            var groupNameList = listOf<String>()
            var addedChannel = IptvParser.ChannelItem(
                name = "",
                epgName = "",
                epgID = "",
                groupName = "",
                url = "",
                logo = null,
                httpUserAgent = null,
                httpReferrer = null,
                httpOrigin = null,
                httpCookie = null,
                playbackType = null,
                playbackFormat = null,
                hosts = emptyMap(),
            )
            // 分组级参数：按分组累计，key 先到先得；声明可放在组内任一频道的地址之后，
            // 也可放在 #EXTINF 与地址之间（此时取最近一条 #EXTINF 的 group-title 作为目标分组）。
            // 解析完成后统一回填到该分组的所有频道上。
            val groupConfigs = mutableMapOf<String, MutableMap<String, String>>()
            var acceptNewConfig = true
            // tvbus provider 配置，`#core#` 指令行的 JSON 原文，对其后所有频道生效
            var tvbusCore: String? = null
            lines.forEach { line ->
                if (line.isBlank()) return@forEach
                if (line.startsWith("#EXTKU9OPT")) {
                    val parsed = IptvParser.parseGroupConfig(
                        line.substringAfter("#EXTKU9OPT:")
                    )
                    val targetGroups = groupNameList.ifEmpty { listOf("其他") }
                    targetGroups.forEach { groupName ->
                        val config = groupConfigs.getOrPut(groupName) { mutableMapOf() }
                        parsed.forEach { (key, value) ->
                            if (!config.containsKey(key)) config[key] = value
                        }
                    }
                    return@forEach
                }
                if(!acceptNewConfig && (
                    line.startsWith("#EXTINF")
                    || line.startsWith("#EXTM3U")
                    || line.startsWith("#EXTVLCOPT")
                    || line.startsWith("#KODIPROP"))){
                    addedChannel = IptvParser.ChannelItem(
                        name = "",
                        epgName = "",
                        epgID = "",
                        groupName = "",
                        url = "",
                        logo = null,
                        httpUserAgent = null,
                        httpReferrer = null,
                        httpOrigin = null,
                        httpCookie = null,
                        playbackType = null,
                        playbackFormat = null,
                        // 重置只清频道自身属性，tvbus 配置要跨频道带着走
                        tvbusCore = tvbusCore,
                    )
                    acceptNewConfig = true
                }
                if (line.startsWith("#EXTM3U")) {
                    // 解析扩展信息
                    val playbackTypeString =
                        REGEX_CATCHUP.find(line)?.groupValues?.get(1)?.trim()
                            ?.ifBlank { null } ?: null
                    if (playbackTypeString != null) {
                        logger.d("检测到全局回放类型: $globalPlaybackType")
                        globalPlaybackType = when (playbackTypeString.lowercase()) {
                            "disabled" -> null
                            "default" -> 0
                            "append" -> 1
                            "timeshift" -> 2
                            "shift" -> 2
                            "flussonic" -> 3
                            "xtream codes" -> 4
                            else -> null
                        }
                        if (globalPlaybackType != null) {
                            globalPlaybackFormat = REGEX_CATCHUP_SOURCE.find(line)?.groupValues?.get(1)?.trim()
                            ?.ifBlank { null } ?: null
                        }
                    }
                    val hosts = REGEX_HOST.find(line)?.groupValues?.get(1)?.trim()
                    hosts?.split(";")?.forEach { rule ->
                        val parts = rule.split("=")
                        if (parts.size == 2) {
                            globalHosts[parts[0].trim().lowercase()] = parts[1].trim()
                        }
                    }
                } else if (line.startsWith("#EXTINF")) {
                    val name = line.substringAfterLast(',').trim()
                    val epgID = REGEX_TVG_ID.find(line)?.groupValues?.get(1)?.trim() ?: ""
                    val epgName =
                        REGEX_TVG_NAME.find(line)?.groupValues?.get(1)?.trim()
                            ?: ""
                    val groupNames =
                        REGEX_GROUP_TITLE.find(line)?.groupValues?.get(1)?.split(";")
                            ?.map { it.trim() }
                            ?: listOf("其他")
                    val logo = REGEX_TVG_LOGO.find(line)?.groupValues?.get(1)?.trim()
                    val httpUserAgent =
                        REGEX_HTTP_USER_AGENT.find(line)?.groupValues?.get(1)?.trim()
                    val httpReferrer =
                        REGEX_HTTP_REFERRER.find(line)?.groupValues?.get(1)?.trim()
                    val httpOrigin =
                        REGEX_HTTP_ORIGIN.find(line)?.groupValues?.get(1)?.trim()
                    val httpCookie =
                        REGEX_HTTP_COOKIE.find(line)?.groupValues?.get(1)?.trim()
                    val channelNumber =
                        REGEX_TVG_CHNO.find(line)?.groupValues?.get(1)?.trim()?.toIntOrNull()
                    var playbackType: Int? = globalPlaybackType
                    var playbackFormat: String? = globalPlaybackFormat
                    val playbackTypeString =
                        REGEX_CATCHUP.find(line)?.groupValues?.get(1)?.trim()
                            ?.ifBlank { null } ?: null
                    val hostValue = REGEX_HOST.find(line)?.groupValues?.get(1)?.trim()
                    val host = hostValue?.split(";")?.mapNotNull {
                        val parts = it.split("=")
                        if (parts.size == 2) {
                            parts[0].trim().lowercase() to parts[1].trim()
                        } else null
                    }?.toMap() ?: emptyMap()
                    if (playbackTypeString != null) {
                        logger.d("检测到回放类型: $playbackType")
                        playbackType = when (playbackTypeString.lowercase()) {
                            "disabled" -> null
                            "default" -> 0
                            "append" -> 1
                            "timeshift" -> 2
                            "shift" -> 2
                            "flussonic" -> 3
                            "xtream codes" -> 4
                            else -> null
                        }
                        if (playbackType != null) {
                            playbackFormat = REGEX_CATCHUP_SOURCE.find(line)?.groupValues?.get(1)?.trim()
                            ?.ifBlank { null } ?: null
                        }
                    }

                    groupNameList = groupNames
                    addedChannel = addedChannel.copy(
                        name = name,
                        epgName = epgName,
                        epgID = epgID,
                        groupName = "其他",
                        logo = logo,
                        channelNumber = channelNumber,
                        httpUserAgent = httpUserAgent ?: addedChannel.httpUserAgent,
                        httpReferrer = httpReferrer ?: addedChannel.httpReferrer,
                        httpOrigin = httpOrigin ?: addedChannel.httpOrigin,
                        httpCookie = httpCookie ?: addedChannel.httpCookie,
                        playbackType = playbackType,
                        playbackFormat = playbackFormat,
                        hosts = host + globalHosts,
                    )
                } else {
                    if (line.startsWith("#KODIPROP:inputstream.adaptive.manifest_type")) {
                        addedChannel = addedChannel.copy( manifestType = line.split("#KODIPROP:inputstream.adaptive.manifest_type=").last())
                    } else if (line.startsWith("#KODIPROP:inputstream.adaptive.license_type")) {
                        addedChannel =
                            addedChannel.copy(licenseType = line.split("#KODIPROP:inputstream.adaptive.license_type=").last())
                    } else if (line.startsWith("#KODIPROP:inputstream.adaptive.license_key")) {
                        addedChannel =
                            addedChannel.copy(licenseKey = line.split("#KODIPROP:inputstream.adaptive.license_key=").last())
                    } else if(line.startsWith("#KODIPROP:inputstream.adaptive.drm_legacy")){
                        val value = line.split("#KODIPROP:inputstream.adaptive.drm_legacy=").last()
                        val parts = value.split("|")
                        if (parts.size == 2) {
                            val type = parts[0].trim()
                            val key = parts[1].trim()
                            if (addedChannel.licenseType == null) {
                                addedChannel = addedChannel.copy(licenseType = type)
                            }
                            if (addedChannel.licenseKey == null) {
                                addedChannel = addedChannel.copy(licenseKey = key)
                            }
                        }
                    } else if(line.startsWith("#KODIPROP:inputstream.adaptive.stream_headers=Cookie=")){
                        addedChannel =
                            addedChannel.copy(httpCookie = line.split("#KODIPROP:inputstream.adaptive.stream_headers=Cookie=").last())
                    }else if(line.startsWith("#KODIPROP:inputstream.adaptive.stream_headers=Cookie%3d")){
                        addedChannel =
                            addedChannel.copy(httpCookie = line.split("#KODIPROP:inputstream.adaptive.stream_headers=Cookie%3d").last())
                    }else if(line.startsWith("#KODIPROP:inputstream.adaptive.stream_headers=User-Agent=")){
                        addedChannel =
                            addedChannel.copy(httpUserAgent = line.split("#KODIPROP:inputstream.adaptive.stream_headers=User-Agent=").last())
                    }else if(line.startsWith("#KODIPROP:inputstream.adaptive.stream_headers=Referer=")){
                        addedChannel =
                            addedChannel.copy(httpReferrer = line.split("#KODIPROP:inputstream.adaptive.stream_headers=Referer=").last())
                    }else if (line.startsWith("#EXTVLCOPT:http-origin")) {
                        addedChannel =
                            addedChannel.copy(httpOrigin = line.split("#EXTVLCOPT:http-origin=").last())
                    } else if (line.startsWith("#EXTVLCOPT:http-referrer")) {
                        addedChannel =
                            addedChannel.copy(httpReferrer = line.split("#EXTVLCOPT:http-referrer=").last())
                    } else if (line.startsWith("#EXTVLCOPT:http-user-agent")) {
                        addedChannel =
                            addedChannel.copy(httpUserAgent = line.split("#EXTVLCOPT:http-user-agent=").last())
                    } else if (line.startsWith("#EXTVLCOPT:http-cookie")) {
                        addedChannel =
                            addedChannel.copy(httpCookie = line.split("#EXTVLCOPT:http-cookie=").last())
                    } else if (line.startsWith("#EXTVLCOPT:host")) {
                        val hostValue = line.split("#EXTVLCOPT:host=").last().trim()
                        val host = hostValue.split(";").mapNotNull {
                            val parts = it.split("=")
                            if (parts.size == 2) {
                                parts[0].trim().lowercase() to parts[1].trim()
                            } else null
                        }.toMap()
                        addedChannel = addedChannel.copy(hosts = host + globalHosts)
                    }
                    // tvbus provider 配置（JSON 里可能带逗号和 #，整行收下，不按频道行拆）
                    else if (line.startsWith("#core#")) {
                        tvbusCore = line.substringAfter("#core#").trim().ifEmpty { null }
                        addedChannel = addedChannel.copy(tvbusCore = tvbusCore)
                    }
                    else if (line.startsWith("#") || line.startsWith("//")) {
                        return@forEach
                    } else{
                        val trimmedUrl = line.trim()

                        // 检查是否是webview链接
                        if (trimmedUrl.startsWith("webview://")) {
                            logger.d("检测到WebView链接: $trimmedUrl")
                            channelList.addAll(groupNameList.map { groupName ->
                                addedChannel.copy(
                                    groupName = groupName,
                                    groupConfig = emptyMap(),
                                    url = trimmedUrl.removePrefix("webview://"),
                                    hybridType = IptvParser.ChannelItem.HybridType.WebView
                                )
                            })
                        } else if (trimmedUrl.startsWith("video://")) {
                            logger.d("检测到WebViewVideo链接: $trimmedUrl")
                            channelList.addAll(groupNameList.map { groupName ->
                                addedChannel.copy(
                                    groupName = groupName,
                                    groupConfig = emptyMap(),
                                    url = trimmedUrl.removePrefix("video://"),
                                    hybridType = IptvParser.ChannelItem.HybridType.WebViewVideo
                                )
                            })
                        } else if (trimmedUrl.startsWith("javascript://")) {
                            logger.d("检测到javascript链接: $trimmedUrl")
                            channelList.addAll(groupNameList.map { groupName ->
                                addedChannel.copy(
                                    groupName = groupName,
                                    groupConfig = emptyMap(),
                                    url = trimmedUrl.removePrefix("javascript://"),
                                    hybridType = IptvParser.ChannelItem.HybridType.JavaScript
                                )
                            })
                        } else {
                            channelList.addAll(groupNameList.map { groupName ->
                                addedChannel.copy(
                                    groupName = groupName,
                                    groupConfig = emptyMap(),
                                    url = trimmedUrl,
                                    hybridType = IptvParser.ChannelItem.HybridType.None
                                )
                            })
                        }
                        acceptNewConfig = false
                    }
                }
            }

            // 分组级参数按分组回填到该组全部频道（声明可出现在组内任意频道的地址之前或之后）
            if (groupConfigs.isEmpty()) {
                channelList
            } else {
                channelList.map { item ->
                    val config = groupConfigs[item.groupName]
                    if (config.isNullOrEmpty()) item else item.copy(groupConfig = config.toMap())
                }
            }
        }

    override suspend fun getEpgUrls(data: String): List<String> {
        val lines = data.split("\r\n", "\n")
        return lines.firstOrNull { it.startsWith("#EXTM3U") }?.let { defLine ->
            (REGEX_X_TVG_URL.find(defLine)?.groupValues?.get(1)
                ?.split(",")
                ?: REGEX_URL_TVG.find(defLine)?.groupValues?.get(1)
                    ?.split(","))
                ?.map { it.trim() }
                ?.filter { it.isNotBlank() }
        } ?: emptyList()
    }

    companion object {
        // Regex 在 #EXTINF 热路径上每行调用 8-10 次，预编译为常量避免每次都重新构造 Pattern。
        private val REGEX_CATCHUP = Regex("catchup=\"(.+?)\"")
        private val REGEX_CATCHUP_SOURCE = Regex("catchup-source=\"(.+?)\"")
        private val REGEX_HOST = Regex("host=\"(.+?)\"")
        private val REGEX_TVG_ID = Regex("tvg-id=\"(.*?)\"")
        private val REGEX_TVG_NAME = Regex("tvg-name=\"(.*?)\"")
        private val REGEX_GROUP_TITLE = Regex("group-title=\"(.+?)\"")
        private val REGEX_TVG_LOGO = Regex("tvg-logo=\"(.+?)\"")
        private val REGEX_TVG_CHNO = Regex("tvg-chno=\"(.*?)\"")
        private val REGEX_HTTP_USER_AGENT = Regex("http-user-agent=\"(.+?)\"")
        private val REGEX_HTTP_REFERRER = Regex("http-referrer=\"(.+?)\"")
        private val REGEX_HTTP_ORIGIN = Regex("http-origin=\"(.+?)\"")
        private val REGEX_HTTP_COOKIE = Regex("http-cookie=\"(.+?)\"")
        private val REGEX_X_TVG_URL = Regex("x-tvg-url=\"(.*?)\"")
        private val REGEX_URL_TVG = Regex("url-tvg=\"(.*?)\"")
    }
}