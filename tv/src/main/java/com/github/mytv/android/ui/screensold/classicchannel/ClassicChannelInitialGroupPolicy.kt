package com.github.mytv.android.ui.screensold.classicchannel

import com.github.mytv.core.data.entities.channel.ChannelGroup

/**
 * 打开选台面板时光标落在哪个分组。
 *
 * 同一个频道可能同时出现在多个分组，只按频道名找分组永远落到第一个含它的分组：
 * 在 B 组选台、再开面板光标却回到 A 组。因此先用上次选台记下的分组名还原，
 * 该分组已不含当前频道（换台/换源/列表变更）时才退回 [fallbackGroup]。
 *
 * @param groups 当前展示的分组（含「全部频道」/收藏/最近观看）
 * @param fallbackGroup 未记过分组名、或记下的分组已不含当前频道时使用的分组
 */
internal fun initialChannelGroup(
    groups: List<ChannelGroup>,
    lastSelectedGroupName: String?,
    currentChannelName: String,
    fallbackGroup: ChannelGroup?,
): ChannelGroup? {
    if (lastSelectedGroupName.isNullOrBlank()) return fallbackGroup

    return groups.firstOrNull { group ->
        group.name == lastSelectedGroupName && group.channelList.any { it.name == currentChannelName }
    } ?: fallbackGroup
}
