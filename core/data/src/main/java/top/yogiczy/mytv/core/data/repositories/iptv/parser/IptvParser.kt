package top.yogiczy.mytv.core.data.repositories.iptv.parser

import kotlinx.serialization.Serializable
import top.yogiczy.mytv.core.data.entities.channel.Channel
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroup
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList
import top.yogiczy.mytv.core.data.entities.channel.ChannelLine
import top.yogiczy.mytv.core.data.entities.channel.ChannelLineList
import top.yogiczy.mytv.core.data.entities.channel.ChannelList
import top.yogiczy.mytv.core.data.utils.ChannelAlias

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
    }

    @Serializable
    data class ChannelItem(
        val groupName: String,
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
                return ChannelGroupList(groupBy { it.groupName }
                    .map { (groupName, channelList) ->
                        ChannelGroup(
                            name = groupName,
                            channelList = channelList.toChannelList(groupNum++),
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