package com.github.mytv.android.ui.utils

import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelList

/**
 * 待播频道按「当前订阅源优先、收藏兜底」落地：跨订阅收藏不必切换订阅源。
 *
 * - 当前源目录里已有这个台（台名/标准名相同）→ 播目录里的版本，线路最新、分组参数齐全；
 * - 目录里没有 → 这条若是收藏，播收藏记录里存的线路（收藏自带所属订阅源，
 *   为它换源反而会替掉当前源的整个目录）；
 * - 两者都没有 → 返回 null，由调用方决定后续（一般是当前源第一个频道）。
 *
 * 融合频道原样返回：它和画面那一路同名同标准名，按台名落地会被换成目录里的普通频道。
 */
object FavoritePlaybackResolver {
    fun resolve(
        channel: Channel,
        channelGroupList: ChannelGroupList,
        favoriteChannels: List<Channel>,
    ): Channel? {
        if (FusionListOps.fusionIdOf(channel) != null) return channel
        val catalog = channelGroupList.channelList
        // 同名频道可能分属多个分组（未开相似合并时），目录里取出来的原样播，不按台名换成另一条
        if (catalog.any { it == channel }) return channel

        catalog.firstOrNull {
            it.name == channel.name || it.standardName == channel.standardName
        }?.let { return it }

        return favoriteChannels.firstOrNull { it.name == channel.name }
    }
}
