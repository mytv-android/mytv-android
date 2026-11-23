package com.github.mytv.core.data.entities.channel

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

/**
 * 频道分组列表
 */
@Serializable
@Immutable
data class ChannelGroupList(
    val value: List<ChannelGroup> = emptyList(),
) : List<ChannelGroup> by value {
    companion object {
        private data class UniqueChannelKey(
            val name: String,
            val standardName: String,
            val epgName: String,
            val epgID: String,
            val lineList: ChannelLineList,
            val logo: String?,
        )

        val EXAMPLE = ChannelGroupList(List(20) { groupIdx ->
            ChannelGroup(
                name = "频道分组${groupIdx + 1}",
                channelList = ChannelList(
                    List(20) { idx ->
                        Channel.EXAMPLE.copy(
                            name = "频道${groupIdx + 1}-${idx + 1}",
                            epgName = "频道${groupIdx + 1}-${idx + 1}",
                        )
                    },
                )
            )
        })

        fun ChannelGroupList.channelGroupIdx(channel: Channel) =
            this.indexOfFirst { group -> group.channelList.any { it == channel } }

        fun ChannelGroupList.channelGroup(channel: Channel): ChannelGroup {
            val idx = channelGroupIdx(channel)
            return if (idx >= 0) this[idx] else ChannelGroup(
                name = "未知分组",
                channelList = ChannelList(listOf(channel))
            )
        }

        fun ChannelGroupList.channelIdx(channel: Channel) =
            channelList.indexOfFirst { it == channel }

        fun ChannelGroupList.channelFirstOrNull() = this.firstOrNull()?.channelList?.firstOrNull()

        fun ChannelGroupList.channelLastOrNull() = this.lastOrNull()?.channelList?.lastOrNull()

        val ChannelGroupList.channelList: ChannelList
            get() = ChannelList(this.asSequence().flatMap { it.channelList.asSequence() }.toList())

        val ChannelGroupList.channelListUnique: ChannelList
            get() = ChannelList(
                this.asSequence()
                    .flatMap { it.channelList.asSequence() }
                    .distinctBy { channel ->
                        UniqueChannelKey(
                            name = channel.name,
                            standardName = channel.standardName,
                            epgName = channel.epgName,
                            epgID = channel.epgID,
                            lineList = channel.lineList,
                            logo = channel.logo,
                        )
                    }
                    .toList()
            )
    }

    fun withMetadata(): ChannelGroupList {
        val channelIndexMap = HashMap<Channel, Int>()
        var index = 0
        for (group in this) {
            for (channel in group.channelList) {
                // 与原 associate 一致：等值频道使用最后一次出现的位置。
                channelIndexMap[channel] = index++
            }
        }
        return ChannelGroupList(map { group ->
            group.copy(channelList = ChannelList(group.channelList.map { channel ->
                channel.copy(index = channelIndexMap[channel] ?: -1)
            }))
        })
    }
}