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
            val groupName: String,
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

        /**
         * 展平全部分组后的频道列表，按「分组 + 频道」去重。
         *
         * 分组是去重键的一部分：不同分组里的同名频道视为不同频道，各自保留一条
         * （同一分组内完全相同的频道仍只保留首次出现的那条）。
         */
        val ChannelGroupList.channelListUnique: ChannelList
            get() = ChannelList(
                this.asSequence()
                    .flatMap { group -> group.channelList.asSequence().map { group.name to it } }
                    .distinctBy { (groupName, channel) ->
                        UniqueChannelKey(
                            groupName = groupName,
                            name = channel.name,
                            standardName = channel.standardName,
                            epgName = channel.epgName,
                            epgID = channel.epgID,
                            lineList = channel.lineList,
                            logo = channel.logo,
                        )
                    }
                    .map { it.second }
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