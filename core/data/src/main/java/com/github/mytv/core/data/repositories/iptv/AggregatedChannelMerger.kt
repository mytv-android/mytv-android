package com.github.mytv.core.data.repositories.iptv

import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelGroup
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.entities.channel.ChannelLine
import com.github.mytv.core.data.entities.channel.ChannelLineList
import com.github.mytv.core.data.entities.channel.ChannelList

/**
 * 聚合配置的频道合并
 *
 * 把多个订阅源的频道列表按标准频道名（standardName）归并为同一频道的多线路：
 * - 分组按首次出现顺序保留，同名频道归入首次出现的分组
 * - 线路按源顺序拼接（越早的源优先级越高），并按 URL 去重
 * - 频道元数据（台标/节目单名/节目单ID）取首个非空值
 * - 每条线路记下来源子源名（[ChannelLine.subSourceName]），线路面板据此显示「来自 xxx」
 */
object AggregatedChannelMerger {
    /**
     * @param subSourceNames 与 [channelGroupLists] 按下标对齐的子源名；缺省时不记线路来源
     */
    fun merge(
        channelGroupLists: List<ChannelGroupList>,
        subSourceNames: List<String> = emptyList(),
    ): ChannelGroupList {
        val validLists = channelGroupLists.withIndex().filter { it.value.isNotEmpty() }
        if (validLists.size <= 1) {
            val single = validLists.firstOrNull() ?: return ChannelGroupList()
            return single.value.withSubSourceName(subSourceNames.getOrNull(single.index))
        }

        val groups = mutableListOf<MutableGroup>()
        val groupIdxByName = LinkedHashMap<String, Int>()
        // 标准频道名 -> 已归并频道所在位置（分组下标 to 分组内频道下标）
        val channelPositionByKey = HashMap<String, Pair<Int, Int>>()

        validLists.forEach { (sourceIdx, groupList) ->
            val subSourceName = subSourceNames.getOrNull(sourceIdx)
            groupList.forEach { group ->
                val groupIdx = groupIdxByName.getOrPut(group.name) {
                    groups.add(MutableGroup(group.name))
                    groups.lastIndex
                }
                val channelList = groups[groupIdx].channels

                group.channelList.forEach { channel ->
                    val key = channel.standardName.ifBlank { channel.name }
                    val position = key.takeIf { it.isNotBlank() }
                        ?.let { channelPositionByKey[it] }

                    if (position == null) {
                        key.takeIf { it.isNotBlank() }?.let {
                            channelPositionByKey[it] = groupIdx to channelList.size
                        }
                        channelList.add(channel.withSubSourceName(subSourceName))
                    } else {
                        val (prevGroupIdx, prevChannelIdx) = position
                        val prevChannel = groups[prevGroupIdx].channels[prevChannelIdx]
                        groups[prevGroupIdx].channels[prevChannelIdx] = prevChannel.mergedWith(channel, subSourceName)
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
    private fun Channel.mergedWith(other: Channel, otherSubSourceName: String?): Channel {
        val existingUrls = lineList.mapTo(HashSet()) { it.url }
        val appendedLines = other.lineList.filter { it.url !in existingUrls }
            .map { it.withSubSourceName(otherSubSourceName) }

        return copy(
            lineList = ChannelLineList(lineList + appendedLines),
            logo = logo?.takeIf { it.isNotBlank() } ?: other.logo,
            epgName = epgName.takeIf { it.isNotBlank() } ?: other.epgName,
            epgID = epgID.takeIf { it.isNotBlank() } ?: other.epgID,
        )
    }

    private fun ChannelGroupList.withSubSourceName(name: String?): ChannelGroupList {
        if (name == null) return this
        return ChannelGroupList(map { group ->
            group.copy(channelList = ChannelList(group.channelList.map { it.withSubSourceName(name) }))
        })
    }

    /** 只换线路、不重算频道 hash（copy 沿用原值），频道身份与合并前一致 */
    private fun Channel.withSubSourceName(name: String?): Channel {
        if (name == null) return this
        return copy(lineList = ChannelLineList(lineList.map { it.withSubSourceName(name) }))
    }

    private fun ChannelLine.withSubSourceName(name: String?): ChannelLine =
        if (name == null) this else copy(subSourceName = name)

    private class MutableGroup(val name: String) {
        val channels = mutableListOf<Channel>()
    }
}
