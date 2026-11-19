package com.github.mytv.android.mcp

import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelGroup
import com.github.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelList
import com.github.mytv.core.data.entities.channel.ChannelList
import com.github.mytv.core.data.entities.epg.EpgList
import com.github.mytv.core.data.entities.epg.EpgList.Companion.match
import com.github.mytv.core.data.entities.epg.EpgList.Companion.recentProgramme
import com.github.mytv.core.data.entities.epg.EpgProgramme
import com.github.mytv.core.data.entities.epg.EpgProgrammeReserveList

/**
 * 只读查询的纯函数（不碰 Compose 状态、不碰 IO）。
 *
 * 两个进程共用同一套结果模型：`:player` 传电视正在用的频道表与节目单，
 * 主进程在播放器没起来时传自己那份（首页 / 设置页活着时才有）。
 * 这样两边不会出现「同样的查询两种格式」。
 */
object McpReadModel {

    fun catalog(
        query: CatalogQuery,
        groupList: ChannelGroupList,
        favorites: List<Channel>,
        history: List<Channel>,
        epgList: EpgList,
        epgSourceFollowIptv: Boolean,
    ): CatalogResult {
        if (query.mode == "groups") {
            val groups = groupList.map { GroupSummary(name = it.name, count = it.channelList.size) }
            return CatalogResult(total = groups.size, groups = groups)
        }

        val favoriteNames = favorites.map { it.name }.toSet()
        val scoped: List<Pair<Channel, String?>> = when (query.scope) {
            "favorites" -> favorites.map { it to null }
            "history" -> history.map { it to null }
            else -> groupList.flatMap { group -> group.channelList.map { it to group.name } }
        }

        val keyword = query.query?.trim()?.takeIf { it.isNotEmpty() }
        val groupFilter = query.group?.trim()?.takeIf { it.isNotEmpty() }
        val filtered = scoped.filter { (channel, groupName) ->
            (groupFilter == null || groupName == groupFilter) &&
                (keyword == null || channel.matchesQuery(keyword))
        }

        val page = filtered.drop(query.offset.coerceAtLeast(0)).take(query.limit.coerceIn(1, 100))
        return CatalogResult(
            total = filtered.size,
            channels = page.map { (channel, groupName) ->
                val recent = epgList.recentProgramme(channel, epgSourceFollowIptv)
                ChannelSummary(
                    name = channel.name,
                    number = ChannelResolver.numberOf(channel),
                    group = groupName,
                    favorite = channel.name in favoriteNames,
                    catchup = channel.lineList.any { it.supportPlayback },
                    now = recent?.now?.toSummary(),
                    next = recent?.next?.toSummary(),
                )
            },
        )
    }

    fun epg(
        query: EpgQuery,
        epgList: EpgList,
        defaultChannel: Channel,
        reserveList: EpgProgrammeReserveList,
        epgSourceFollowIptv: Boolean,
        resolveChannel: (String) -> Channel?,
        now: Long = System.currentTimeMillis(),
    ): EpgResult {
        val channel = query.channel?.trim()?.takeIf { it.isNotEmpty() }
            ?.let(resolveChannel)
            ?: defaultChannel

        if (channel == Channel.EMPTY || channel.name.isBlank()) {
            return EpgResult(now = McpTime.format(now))
        }

        val all = epgList.match(channel, epgSourceFollowIptv)?.programmeList.orEmpty()
        val (fromMs, toMs) = when {
            query.from != null || query.to != null ->
                (McpTime.parse(query.from, now) ?: 0L) to (McpTime.parse(query.to, now) ?: Long.MAX_VALUE)

            query.date != null -> {
                val dayStart = parseDayStart(query.date, now)
                dayStart to dayStart + 24 * 3600_000L
            }

            else -> {
                // 默认从正在播的节目开始，模型不传日期时也能看到「现在放什么、接下来放什么」
                val anchor = epgList.recentProgramme(channel, epgSourceFollowIptv)?.now?.startAt ?: now
                anchor to Long.MAX_VALUE
            }
        }

        val filtered = all.filter { it.endAt > fromMs && it.startAt < toMs }
        val page = filtered.drop(query.offset.coerceAtLeast(0)).take(query.limit.coerceIn(1, 100))
        val catchupSupported = channel.lineList.any { it.supportPlayback }
        val reserved = reserveList.filter { it.channel == channel.name }.map { it.programme }.toSet()

        return EpgResult(
            now = McpTime.format(now),
            channel = summaryOf(channel, epgList, configGroupName = null, favorite = null, epgSourceFollowIptv),
            total = filtered.size,
            programmes = page.map { programme ->
                val status = when {
                    programme.endAt <= now -> "past"
                    programme.startAt > now -> "future"
                    else -> "live"
                }
                ProgrammeItem(
                    title = programme.title,
                    start = McpTime.format(programme.startAt),
                    end = McpTime.format(programme.endAt),
                    status = status,
                    catchup = catchupSupported && status != "future",
                    reserved = programme.title in reserved,
                    description = programme.description?.take(200),
                )
            },
        )
    }

    fun summaryOf(
        channel: Channel,
        epgList: EpgList,
        configGroupName: String?,
        favorite: Boolean?,
        epgSourceFollowIptv: Boolean,
    ): ChannelSummary {
        val recent = epgList.recentProgramme(channel, epgSourceFollowIptv)
        return ChannelSummary(
            name = channel.name,
            number = ChannelResolver.numberOf(channel),
            group = configGroupName,
            favorite = favorite ?: false,
            catchup = channel.lineList.any { it.supportPlayback },
            now = recent?.now?.toSummary(),
            next = recent?.next?.toSummary(),
        )
    }

    /** 带上分组与收藏状态，供 :player 的候选列表 / 状态结果使用 */
    fun summaryOf(
        channel: Channel,
        groupList: ChannelGroupList,
        favorites: ChannelList,
        epgList: EpgList,
        epgSourceFollowIptv: Boolean,
    ): ChannelSummary = summaryOf(
        channel = channel,
        epgList = epgList,
        configGroupName = groupList.channelGroup(channel).name,
        favorite = favorites.any { it.name == channel.name },
        epgSourceFollowIptv = epgSourceFollowIptv,
    )

    private fun Channel.matchesQuery(query: String): Boolean =
        name.contains(query, ignoreCase = true) ||
            standardName.contains(query, ignoreCase = true) ||
            channelNumber?.toString() == query

    private fun parseDayStart(date: String, fallback: Long): Long =
        runCatching {
            java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
                .apply { isLenient = false }
                .parse(date)
                ?.time
        }.getOrNull() ?: fallback

    fun EpgProgramme.toTime() = ProgrammeTime(
        title = title,
        start = McpTime.format(startAt),
        end = McpTime.format(endAt),
    )

    fun EpgProgramme.toSummary() = ProgrammeSummary(
        title = title,
        start = McpTime.format(startAt),
        end = McpTime.format(endAt),
    )
}
