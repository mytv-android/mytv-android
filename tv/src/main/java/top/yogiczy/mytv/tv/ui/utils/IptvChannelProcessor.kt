package top.yogiczy.mytv.tv.ui.utils

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList
import top.yogiczy.mytv.core.data.entities.channel.ChannelLineList
import top.yogiczy.mytv.core.data.entities.channel.ChannelList
import top.yogiczy.mytv.core.data.entities.epg.EpgList
import top.yogiczy.mytv.core.data.entities.epg.EpgList.Companion.match
import top.yogiczy.mytv.core.data.utils.ChannelUtil

object IptvChannelProcessor {
    suspend fun processForDisplay(channelGroupList: ChannelGroupList): ChannelGroupList =
        applyChannelFilters(addHybridWebViewLines(mergeSimilarChannels(channelGroupList)))

    suspend fun mergeSimilarChannels(channelGroupList: ChannelGroupList): ChannelGroupList =
        withContext(Dispatchers.Default) {
            if (!Configs.iptvSimilarChannelMerge) return@withContext channelGroupList

            ChannelGroupList(channelGroupList.map { group ->
                group.copy(
                    channelList = ChannelList(
                        group.channelList
                            .groupBy { channel -> channel.standardName }
                            .map { (standardName, similarChannels) ->
                                if (similarChannels.size == 1) {
                                    similarChannels.first()
                                } else {
                                    val firstChannel = similarChannels.first()
                                    val mergedLineList = similarChannels
                                        .asSequence()
                                        .flatMap { channel ->
                                            channel.lineList.asSequence().map { line ->
                                                line.copy(name = channel.name)
                                            }
                                        }
                                        .distinctBy { it.url }
                                        .toList()

                                    firstChannel.copy(
                                        name = standardName,
                                        lineList = ChannelLineList(mergedLineList),
                                    )
                                }
                            }
                    )
                )
            })
        }

    suspend fun addHybridWebViewLines(channelGroupList: ChannelGroupList): ChannelGroupList =
        withContext(Dispatchers.Default) {
            when (Configs.iptvHybridMode) {
                Configs.IptvHybridMode.DISABLE -> channelGroupList
                Configs.IptvHybridMode.IPTV_FIRST -> {
                    ChannelGroupList(channelGroupList.map { group ->
                        group.copy(channelList = ChannelList(group.channelList.map { channel ->
                            val hybridLines = ChannelUtil.getHybridWebViewLines(channel.standardName)
                            channel.copy(
                                lineList = ChannelLineList(
                                    (channel.lineList + hybridLines).distinctBy { it.url }
                                )
                            )
                        }))
                    })
                }
                Configs.IptvHybridMode.HYBRID_FIRST -> {
                    ChannelGroupList(channelGroupList.map { group ->
                        group.copy(channelList = ChannelList(group.channelList.map { channel ->
                            val hybridLines = ChannelUtil.getHybridWebViewLines(channel.standardName)
                            channel.copy(
                                lineList = ChannelLineList(
                                    (hybridLines + channel.lineList).distinctBy { it.url }
                                )
                            )
                        }))
                    })
                }
            }
        }

    suspend fun applyChannelFilters(groupList: ChannelGroupList): ChannelGroupList =
        withContext(Dispatchers.Default) {
            ChannelGroupList(
                groupList.filter { it.name !in Configs.iptvChannelGroupHiddenList }.map { group ->
                    group.copy(
                        channelList = ChannelList(group.channelList.filter { channel ->
                            Configs.iptvChannelHiddenList.none { regex ->
                                regex.toRegex().matches(channel.name)
                            }
                        })
                    )
                }.filter { it.channelList.isNotEmpty() }
            ).withMetadata()
        }

    suspend fun mergeEpgMetadata(
        channelGroupList: ChannelGroupList,
        epgList: EpgList,
    ): ChannelGroupList = withContext(Dispatchers.Default) {
        if (epgList.all { epg -> epg.logo == null }) return@withContext channelGroupList

        ChannelGroupList(channelGroupList.map { group ->
            group.copy(channelList = ChannelList(group.channelList.map { channel ->
                channel.copy(
                    logo = epgList.match(channel, Configs.epgSourceFollowIptv)?.logo ?: channel.logo,
                )
            }))
        })
    }
}
