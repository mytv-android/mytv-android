package com.github.mytv.core.data.repositories.iptv

import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelGroup
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.entities.channel.ChannelLineList
import com.github.mytv.core.data.entities.channel.ChannelList

/**
 * 聚合配置的频道合并
 *
 * 把多个订阅源的频道列表按标准频道名（standardName）归并为同一频道的多线路：
 * - 归并只发生在同一分组内：不同分组的同名频道视为不同频道，各自保留
 * - 分组按首次出现顺序保留，同名分组归并为一组
 * - 线路按源顺序拼接（越早的源优先级越高），并按 URL 去重
 * - 频道元数据（台标/节目单名/节目单ID）取首个非空值
 */
object AggregatedChannelMerger {
    fun merge(channelGroupLists: List<ChannelGroupList>): ChannelGroupList {
        val validLists = channelGroupLists.filter { it.isNotEmpty() }
        if (validLists.size <= 1) return validLists.firstOrNull() ?: ChannelGroupList()

        val groups = mutableListOf<MutableGroup>()
        val groupIdxByName = LinkedHashMap<String, Int>()
        // 分组下标 + 标准频道名 -> 已归并频道所在分组内的下标（只在同一分组内归并）
        val channelIdxByKey = HashMap<Pair<Int, String>, Int>()

        validLists.forEach { groupList ->
            groupList.forEach { group ->
                val groupIdx = groupIdxByName.getOrPut(group.name) {
                    groups.add(MutableGroup(group.name))
                    groups.lastIndex
                }
                val channelList = groups[groupIdx].channels

                group.channelList.forEach { channel ->
                    val key = channel.standardName.ifBlank { channel.name }
                    val prevChannelIdx = key.takeIf { it.isNotBlank() }
                        ?.let { channelIdxByKey[groupIdx to it] }

                    if (prevChannelIdx == null) {
                        key.takeIf { it.isNotBlank() }?.let {
                            channelIdxByKey[groupIdx to it] = channelList.size
                        }
                        channelList.add(channel)
                    } else {
                        channelList[prevChannelIdx] = channelList[prevChannelIdx].mergedWith(channel)
                    }
                }
            }
        }

        return ChannelGroupList(
            groups.map { group ->
                ChannelGroup(
                    name = group.name,
                    channelList = ChannelList(group.channels),
                )
            }
        )
    }

    /**
     * 追加另一来源同名频道的线路，并补齐本频道缺失的元数据
     */
    private fun Channel.mergedWith(other: Channel): Channel {
        val existingUrls = lineList.mapTo(HashSet()) { it.url }
        val appendedLines = other.lineList.filter { it.url !in existingUrls }

        return copy(
            lineList = ChannelLineList(lineList + appendedLines),
            logo = logo?.takeIf { it.isNotBlank() } ?: other.logo,
            epgName = epgName.takeIf { it.isNotBlank() } ?: other.epgName,
            epgID = epgID.takeIf { it.isNotBlank() } ?: other.epgID,
        )
    }

    private class MutableGroup(val name: String) {
        val channels = mutableListOf<Channel>()
    }
}
