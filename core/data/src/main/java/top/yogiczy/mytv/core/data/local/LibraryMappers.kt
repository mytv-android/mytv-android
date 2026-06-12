package top.yogiczy.mytv.core.data.local

import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList
import top.yogiczy.mytv.core.data.entities.channel.ChannelLine
import top.yogiczy.mytv.core.data.entities.epg.EpgList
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
 * Map [EpgList] to a pair of (epgChannels, programmes) Room entities.
 *
 * @param epgSource the EPG source these entries belong to
 */
fun EpgList.toEpgEntities(
    epgSource: EpgSource,
): Pair<List<EpgChannelEntity>, List<EpgProgrammeEntity>> {
    val epgSourceId = epgSource.toEpgSourceId()
    val epgChannels = mutableListOf<EpgChannelEntity>()
    val programmes = mutableListOf<EpgProgrammeEntity>()

    forEach { epg ->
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
 * against [EpgList].
 *
 * Match key uses channel id (not standardName only) so that the Room-indexed
 * match table can be queried by channelId directly.
 *
 * Matching priority:
 * 1. epgID exact match (case-insensitive)
 * 2. epgName in epg.channelList (case-insensitive)
 * 3. standardName in epg.channelList (case-insensitive)
 * 4. channel display name in epg.channelList (case-insensitive)
 */
fun ChannelGroupList.toMatchEntities(
    source: IptvSource,
    epgList: EpgList,
    epgSource: EpgSource,
): List<ChannelEpgMatchEntity> {
    val sourceId = source.toSourceId()
    val epgSourceId = epgSource.toEpgSourceId()
    val now = System.currentTimeMillis()
    val matches = mutableListOf<ChannelEpgMatchEntity>()

    forEachIndexed { groupIdx, group ->
        group.channelList.forEachIndexed { channelIdx, channel ->
            val channelId = "${sourceId}:ch:${groupIdx}:${channelIdx}"

            // Try matching by epgID first, then by name variants
            val matchedEpg = epgList.firstOrNull { epg ->
                if (channel.epgID.isNotBlank() && epg.id.equals(channel.epgID, ignoreCase = true)) {
                    return@firstOrNull true
                }
                epg.channelList.any { epgName ->
                    epgName.equals(channel.epgName, ignoreCase = true) ||
                        epgName.equals(channel.standardName, ignoreCase = true) ||
                        epgName.equals(channel.name, ignoreCase = true)
                }
            }

            if (matchedEpg != null) {
                val epgChannelId = "${epgSourceId}:ec:${matchedEpg.id}"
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
