package com.github.mytv.android.ui.utils

import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelFavorite
import com.github.mytv.core.data.entities.channel.ChannelFavoriteList
import com.github.mytv.core.data.entities.channel.ChannelGroup
import com.github.mytv.core.data.entities.channel.ChannelGroupList

/** 收藏失效原因 */
enum class FavoriteStaleReason {
    /** 来源订阅源已从订阅源列表删除（显示时按当前列表现算，不写入存储） */
    SOURCE_DELETED,

    /** 来源订阅源刷新后找不到这个台（收藏里记的 missing） */
    MISSING_IN_SOURCE,
}

/**
 * 收藏列表的纯函数操作：排序、失效判定、换成当前源的线路、按来源订阅源刷新。
 *
 * - 收藏按台名唯一（收藏/取消收藏都按台名匹配），这里同样以 `channel.name` 作为身份；
 * - 顺序就是列表本身的顺序，不另存排序字段；
 * - 没有变化时一律返回原实例，调用方据此跳过 SP 写入与重组。
 */
object FavoriteListOps {
    fun staleReason(
        favorite: ChannelFavorite,
        iptvSourceNames: Collection<String>,
    ): FavoriteStaleReason? = when {
        favorite.iptvSourceName !in iptvSourceNames -> FavoriteStaleReason.SOURCE_DELETED
        favorite.missing -> FavoriteStaleReason.MISSING_IN_SOURCE
        else -> null
    }

    /** 当前分组可见的收藏：[sourceFilter] 为 null 表示「全部」，否则只看这个订阅源的 */
    fun visible(list: List<ChannelFavorite>, sourceFilter: String?): List<ChannelFavorite> =
        if (sourceFilter == null) list else list.filter { it.iptvSourceName == sourceFilter }

    /**
     * 在当前分组的可见列表里把 [channelName] 挪到第 [toVisibleIndex] 位。
     * 往前挪插到目标前面，往后挪插到目标后面；只和同组收藏换位，其它台相对顺序不变。
     */
    fun move(
        list: ChannelFavoriteList,
        sourceFilter: String?,
        channelName: String,
        toVisibleIndex: Int,
    ): ChannelFavoriteList {
        val visible = visible(list, sourceFilter)
        val from = visible.indexOfFirst { it.channel.name == channelName }
        if (from < 0) return list
        val to = toVisibleIndex.coerceIn(0, visible.lastIndex)
        if (to == from) return list

        val item = visible[from]
        val target = visible[to]
        // 按实例定位：visible 里的元素就是 list 里的同一批对象
        val rest = list.filterNot { it === item }.toMutableList()
        var targetIdx = rest.indexOfFirst { it === target }
        if (to > from) targetIdx += 1
        rest.add(targetIdx, item)
        return ChannelFavoriteList(rest)
    }

    fun moveToTop(
        list: ChannelFavoriteList,
        sourceFilter: String?,
        channelName: String,
    ): ChannelFavoriteList = move(list, sourceFilter, channelName, 0)

    /**
     * 在目录里找同一个台：先在 [preferGroupName] 分组里按台名找，再在整个目录按台名找，
     * 最后按非空的标准名找。
     */
    fun findInCatalog(
        channel: Channel,
        catalog: ChannelGroupList,
        preferGroupName: String? = null,
    ): Pair<ChannelGroup, Channel>? {
        if (preferGroupName != null) {
            findFirst(catalog) { group, candidate ->
                group.name == preferGroupName && candidate.name == channel.name
            }?.let { return it }
        }
        findFirst(catalog) { _, candidate -> candidate.name == channel.name }?.let { return it }
        if (channel.standardName.isNotBlank()) {
            findFirst(catalog) { _, candidate -> candidate.standardName == channel.standardName }
                ?.let { return it }
        }
        return null
    }

    /**
     * 「换成当前源的线路」能换成的目录频道（与所在分组）。以下情况返回 null：
     * - 已经是当前源的线路且没有失效，没什么可换；
     * - 当前源目录里没有这个台；
     * - 找到的台名已被另一条收藏占用（换过去会出现重复收藏）。
     */
    fun replacementFor(
        favorite: ChannelFavorite,
        list: List<ChannelFavorite>,
        currentSourceName: String,
        catalog: ChannelGroupList,
    ): Pair<ChannelGroup, Channel>? {
        if (favorite.iptvSourceName == currentSourceName && !favorite.missing) return null
        val match = findInCatalog(favorite.channel, catalog, preferGroupName = favorite.groupName)
            ?: return null
        if (wouldDuplicate(favorite, match.second, list)) return null
        return match
    }

    /** 把这条收藏原地（位置不变）换成当前源的版本；换不了时返回原列表 */
    fun replaceWithCurrent(
        list: ChannelFavoriteList,
        favorite: ChannelFavorite,
        currentSourceName: String,
        catalog: ChannelGroupList,
        logoOf: (Channel) -> String?,
    ): ChannelFavoriteList {
        val index = list.indexOfFirst { it.channel.name == favorite.channel.name }
        if (index < 0) return list
        val (group, channel) = replacementFor(list[index], list, currentSourceName, catalog)
            ?: return list
        return ChannelFavoriteList(
            list.toMutableList().apply {
                set(index, currentSourceFavorite(group, channel, currentSourceName, logoOf))
            }
        )
    }

    /**
     * 把所有失效且当前源里有同名台的收藏换成当前源的线路，返回新列表与替换条数。
     * 逐条对照已替换的结果判重，两条失效收藏指向同一个台时只换第一条。
     */
    fun replaceAllStale(
        list: ChannelFavoriteList,
        iptvSourceNames: Collection<String>,
        currentSourceName: String,
        catalog: ChannelGroupList,
        logoOf: (Channel) -> String?,
    ): Pair<ChannelFavoriteList, Int> {
        val result = list.toMutableList()
        var count = 0
        result.indices.forEach { index ->
            val favorite = result[index]
            if (staleReason(favorite, iptvSourceNames) == null) return@forEach
            val (group, channel) = replacementFor(favorite, result, currentSourceName, catalog)
                ?: return@forEach
            result[index] = currentSourceFavorite(group, channel, currentSourceName, logoOf)
            count++
        }
        return if (count == 0) list to 0 else ChannelFavoriteList(result) to count
    }

    /** 取消收藏失效且当前源里也换不了的，返回新列表与移除条数 */
    fun removeUnfixableStale(
        list: ChannelFavoriteList,
        iptvSourceNames: Collection<String>,
        currentSourceName: String,
        catalog: ChannelGroupList,
    ): Pair<ChannelFavoriteList, Int> {
        val kept = list.filter { favorite ->
            staleReason(favorite, iptvSourceNames) == null ||
                replacementFor(favorite, list, currentSourceName, catalog) != null
        }
        val removed = list.size - kept.size
        return if (removed == 0) list to 0 else ChannelFavoriteList(kept) to removed
    }

    /**
     * 用订阅源 [sourceName] 刚加载的目录刷新属于它的收藏：
     * 找到就整条换成目录里的频道并更新分组、清除失效标记；找不到就标记失效。
     * 目录里一个频道都没有（订阅源这次返回了空列表）时不动，免得把收藏全部误判成失效。
     */
    fun refreshFromSource(
        list: ChannelFavoriteList,
        sourceName: String,
        groupList: ChannelGroupList,
    ): ChannelFavoriteList {
        if (groupList.all { it.channelList.isEmpty() }) return list

        val result = list.toMutableList()
        var changed = false
        result.indices.forEach { index ->
            val favorite = result[index]
            if (favorite.iptvSourceName != sourceName) return@forEach

            val match = findInCatalog(favorite.channel, groupList, preferGroupName = favorite.groupName)
                // 按标准名找到的台若已被另一条收藏占用，不合并成重复收藏，按找不到处理
                ?.takeUnless { (_, channel) -> wouldDuplicate(favorite, channel, result) }
            val refreshed = if (match != null) {
                favorite.copy(channel = match.second, groupName = match.first.name, missing = false)
            } else {
                favorite.copy(missing = true)
            }
            if (refreshed != favorite) {
                result[index] = refreshed
                changed = true
            }
        }
        return if (changed) ChannelFavoriteList(result) else list
    }

    /** 收藏时存下的台标：开了台标覆盖或源里没给台标时按标准名取，否则用源里的（过滤掉不可加载的地址） */
    fun favoriteLogo(channel: Channel): String? =
        if (Configs.iptvChannelLogoOverride || channel.logo.isNullOrBlank()) {
            Configs.resolveChannelLogoUrl(channel.standardName)
        } else Configs.loadableChannelLogo(channel.logo)

    /** 换成 [channel] 后台名变了，且新台名已被另一条收藏占用 */
    private fun wouldDuplicate(
        favorite: ChannelFavorite,
        channel: Channel,
        list: List<ChannelFavorite>,
    ): Boolean = channel.name != favorite.channel.name && list.any { it.channel.name == channel.name }

    private fun currentSourceFavorite(
        group: ChannelGroup,
        channel: Channel,
        currentSourceName: String,
        logoOf: (Channel) -> String?,
    ) = ChannelFavorite(
        channel = channel.copy(logo = logoOf(channel)),
        iptvSourceName = currentSourceName,
        groupName = group.name,
        missing = false,
    )

    /** 按目录顺序找第一个满足条件的台（融合频道的 [FusionListOps] 也用） */
    internal inline fun findFirst(
        catalog: ChannelGroupList,
        predicate: (ChannelGroup, Channel) -> Boolean,
    ): Pair<ChannelGroup, Channel>? {
        for (group in catalog) {
            for (channel in group.channelList) {
                if (predicate(group, channel)) return group to channel
            }
        }
        return null
    }
}
