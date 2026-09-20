package top.yogiczy.mytv.core.data.local

import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList
import top.yogiczy.mytv.core.data.entities.channel.ChannelLine
import top.yogiczy.mytv.core.data.entities.epg.EpgList
import top.yogiczy.mytv.core.data.entities.epg.EpgList.Companion.match
import top.yogiczy.mytv.core.data.entities.epg.MergedEpgList
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSource
import top.yogiczy.mytv.core.data.entities.epgsource.EpgSource
import top.yogiczy.mytv.core.data.local.entities.ChannelEpgMatchEntity
import top.yogiczy.mytv.core.data.local.entities.ChannelEntity
import top.yogiczy.mytv.core.data.local.entities.ChannelGroupEntity
import top.yogiczy.mytv.core.data.local.entities.ChannelLineEntity
import top.yogiczy.mytv.core.data.local.entities.EpgChannelEntity
import top.yogiczy.mytv.core.data.local.entities.EpgProgrammeEntity

/**
 * Mappers from domain entities to Room entities.
 *
 * IDs are stable and deterministic: they are derived from the source identity
 * (name + url) and the structural position (group/channel/line order) so that
 * the same logical data always maps to the same row ID across refreshes.
 */

// ---------- Channel mappers ----------

/**
 * Build a stable source ID from [IptvSource] name and url.
 * Format: "iptv:{name}:{urlHash}" where urlHash is unsigned hex of url.hashCode.
 */
fun IptvSource.toSourceId(): String =
    "iptv:${name}:${url.hashCode().toUInt().toString(16)}"

/**
 * Map [ChannelGroupList] to a triple of (groups, channels, lines) Room entities.
 *
 * @param source the IPTV source these groups belong to
 */
fun ChannelGroupList.toChannelEntities(
    source: IptvSource,
): Triple<List<ChannelGroupEntity>, List<ChannelEntity>, List<ChannelLineEntity>> {
    val sourceId = source.toSourceId()
    val groups = mutableListOf<ChannelGroupEntity>()
    val channels = mutableListOf<ChannelEntity>()
    val lines = mutableListOf<ChannelLineEntity>()

    forEachIndexed { groupIdx, group ->
        val groupId = "${sourceId}:group:${groupIdx}"
        groups += ChannelGroupEntity(
            id = groupId,
            sourceId = sourceId,
            name = group.name,
            sortIndex = groupIdx,
            hidden = false,
        )

        group.channelList.forEachIndexed { channelIdx, channel ->
            val channelId = "${sourceId}:ch:${groupIdx}:${channelIdx}"
            channels += ChannelEntity(
                id = channelId,
                sourceId = sourceId,
                groupId = groupId,
                name = channel.name,
                standardName = channel.standardName,
                epgId = channel.epgID,
                epgName = channel.epgName,
                logo = channel.logo,
                channelNumber = channel.channelNumber,
                sortIndex = channelIdx,
                searchableText = listOf(channel.name, channel.standardName, channel.epgName, channel.epgID)
                    .filter { it.isNotBlank() }
                    .joinToString(" ")
                    .lowercase(),
                hidden = false,
            )

            channel.lineList.forEachIndexed { lineIdx, line ->
                lines += line.toLineEntity(channelId, lineIdx)
            }
        }
    }

    return Triple(groups, channels, lines)
}

fun ChannelLine.toLineEntity(
    channelId: String,
    sortIndex: Int,
): ChannelLineEntity = ChannelLineEntity(
    id = "${channelId}:line:${sortIndex}",
    channelId = channelId,
    url = url,
    name = name,
    userAgent = httpUserAgent,
    referrer = httpReferrer,
    cookie = httpCookie,
    origin = httpOrigin,
    manifestType = manifestType,
    licenseType = licenseType,
    licenseKey = licenseKey,
    playbackType = playbackType?.toString(),
    playbackFormat = playbackFormat,
    sortIndex = sortIndex,
)

// ---------- EPG mappers ----------

/**
 * Build a stable EPG source ID from [EpgSource] name and url.
 * Format: "epg:{name}:{urlHash}" where urlHash is unsigned hex of url.hashCode.
 */
fun EpgSource.toEpgSourceId(): String =
    "epg:${name}:${url.hashCode().toUInt().toString(16)}"

/**
 * Map [MergedEpgList] to a pair of (epgChannels, programmes) Room entities.
 *
 * 行 ID 按条目在合并时的归属源生成 —— 合并视图里同一个 id 可能来自不同源，
 * 统一按单个源归户会让它们的行 ID 撞车、节目互相覆盖。
 */
fun MergedEpgList.toEpgEntities(): Pair<List<EpgChannelEntity>, List<EpgProgrammeEntity>> {
    val epgChannels = mutableListOf<EpgChannelEntity>()
    val programmes = mutableListOf<EpgProgrammeEntity>()

    epgList.forEach { epg ->
        val epgSourceId = sourceOf(epg).toEpgSourceId()
        val epgChannelId = "${epgSourceId}:ec:${epg.id}"
        epgChannels += EpgChannelEntity(
            id = epgChannelId,
            epgSourceId = epgSourceId,
            epgId = epg.id,
            displayName = epg.channelList.firstOrNull() ?: epg.id,
            standardName = epg.channelList.firstOrNull() ?: epg.id,
            logo = epg.logo,
        )

        epg.programmeList.forEachIndexed { progIdx, prog ->
            programmes += EpgProgrammeEntity(
                id = "${epgChannelId}:p:${progIdx}",
                epgChannelId = epgChannelId,
                startAt = prog.startAt,
                endAt = prog.endAt,
                title = prog.title,
                desc = prog.description,
            )
        }
    }

    return Pair(epgChannels, programmes)
}

/**
 * Build [ChannelEpgMatchEntity] list by matching channels from [ChannelGroupList]
 * against its merged [EpgList].
 *
 * Match key uses channel id (not standardName only) so that the Room-indexed
 * match table can be queried by channelId directly.
 *
 * 匹配本身复用 [EpgList.match]，与 UI 侧共用同一套逻辑（含同 id 多候选时按频道名裁决），
 * 避免两处规则漂移。
 */
fun ChannelGroupList.toMatchEntities(
    source: IptvSource,
    mergedEpgList: MergedEpgList,
): List<ChannelEpgMatchEntity> {
    val sourceId = source.toSourceId()
    val epgList = mergedEpgList.epgList
    val now = System.currentTimeMillis()
    val matches = mutableListOf<ChannelEpgMatchEntity>()

    forEachIndexed { groupIdx, group ->
        group.channelList.forEachIndexed { channelIdx, channel ->
            val channelId = "${sourceId}:ch:${groupIdx}:${channelIdx}"

            // match() 用空 Epg 兜底「匹配不到」，这里按 id 为空过滤掉
            val matchedEpg = epgList.match(channel)?.takeIf { it.id.isNotEmpty() }

            if (matchedEpg != null) {
                val matchedSourceId = mergedEpgList.sourceOf(matchedEpg).toEpgSourceId()
                val epgChannelId = "${matchedSourceId}:ec:${matchedEpg.id}"
                val matchType = if (channel.epgID.isNotBlank() &&
                    matchedEpg.id.equals(channel.epgID, ignoreCase = true)
                ) {
                    "epgId"
                } else {
                    "name"
                }
                matches += ChannelEpgMatchEntity(
                    channelId = channelId,
                    epgChannelId = epgChannelId,
                    matchType = matchType,
                    confidence = if (matchType == "epgId") 1.0f else 0.8f,
                    updatedAt = now,
                )
            }
        }
    }

    return matches
}
