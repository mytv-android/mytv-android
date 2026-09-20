package top.yogiczy.mytv.core.data.stores

import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList
import top.yogiczy.mytv.core.data.entities.epg.MergedEpgList
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSource
import top.yogiczy.mytv.core.data.local.AppDatabase
import top.yogiczy.mytv.core.data.local.dao.EpgDao
import top.yogiczy.mytv.core.data.local.dao.LibraryDao
import top.yogiczy.mytv.core.data.local.entities.ChannelEntity
import top.yogiczy.mytv.core.data.local.entities.ChannelGroupEntity
import top.yogiczy.mytv.core.data.local.toChannelEntities
import top.yogiczy.mytv.core.data.local.toEpgEntities
import top.yogiczy.mytv.core.data.local.toEpgSourceId
import top.yogiczy.mytv.core.data.local.toMatchEntities
import top.yogiczy.mytv.core.data.local.toSourceId

class RoomLibraryStore(
    private val database: AppDatabase,
    private val dataChangeNotifier: DataChangeNotifier? = null,
) : LibraryStore {

    private val libraryDao: LibraryDao = database.libraryDao()
    private val epgDao: EpgDao = database.epgDao()

    private val _libraryState = MutableStateFlow(LibraryState())
    override val libraryState: StateFlow<LibraryState> = _libraryState.asStateFlow()

    override fun observeGroups(sourceId: String): Flow<List<ChannelGroupSnapshot>> {
        return libraryDao.observeGroups(sourceId)
            .flatMapLatest { groups ->
                val channelFlows = groups.map { group ->
                    libraryDao.observeChannelsInGroup(sourceId, group.id)
                        .map { channels -> group to channels }
                }
                combine(channelFlows) { entries ->
                    entries.map { (group, channels) ->
                        group.toSnapshot(channels.map { it.toSnapshot() })
                    }
                }
            }
    }

    override fun observeFavoriteChannels(): Flow<List<ChannelSnapshot>> {
        // Favorites are not yet implemented; return empty-compatible result.
        return kotlinx.coroutines.flow.emptyFlow()
    }

    override fun observeRecentProgramme(channelId: String): Flow<RecentProgrammeSnapshot?> {
        return epgDao.observeRecentProgramme(channelId, System.currentTimeMillis())
    }

    override fun observeRecentProgrammes(channelIds: List<String>): Flow<Map<String, RecentProgrammeSnapshot>> {
        if (channelIds.isEmpty()) return kotlinx.coroutines.flow.flowOf(emptyMap())
        return epgDao.observeRecentProgrammes(channelIds, System.currentTimeMillis())
            .map { list -> list.associateBy { it.channelId } }
    }

    // --- Persist functions (not in LibraryStore interface) ---

    /**
     * Persist channel data (groups, channels, lines) to Room after a successful refresh.
     * Replaces all existing data for the given source.
     */
    suspend fun persistChannels(source: IptvSource, channelGroupList: ChannelGroupList) {
        withContext(Dispatchers.IO) {
            val sourceId = source.toSourceId()
            val (groups, channels, lines) = channelGroupList.toChannelEntities(source)

            database.withTransaction {
                libraryDao.deleteLinesForSource(sourceId)
                libraryDao.deleteChannelsForSource(sourceId)
                libraryDao.deleteGroupsForSource(sourceId)
                libraryDao.insertGroups(groups)
                libraryDao.insertChannels(channels)
                libraryDao.insertLines(lines)
            }

            val newVersion = _libraryState.value.channelDataVersion + 1
            _libraryState.value = _libraryState.value.copy(
                channels = DataLoadState.Ready,
                lastSourceRefreshAt = System.currentTimeMillis(),
                channelDataVersion = newVersion,
            )

            dataChangeNotifier?.notifyChanged(
                DataChangeEvent(
                    domain = DataChangeDomain.CHANNELS,
                    version = newVersion,
                    changedIds = setOf(sourceId),
                )
            )
        }
    }

    /**
     * Persist EPG data (channels, programmes, matches) to Room after a successful EPG refresh.
     * Replaces all existing data for every EPG source present in [mergedEpgList].
     */
    suspend fun persistEpg(
        mergedEpgList: MergedEpgList,
        channelGroupList: ChannelGroupList,
        iptvSource: IptvSource,
    ) {
        withContext(Dispatchers.IO) {
            val (epgChannels, programmes) = mergedEpgList.toEpgEntities()
            val matches = channelGroupList.toMatchEntities(iptvSource, mergedEpgList)
            // 合并多个源时列表里混着各个源的数据，清理必须逐个源来，
            // 只删其中一个源会把其他源本次写入的数据删掉。
            val epgSourceIds = mergedEpgList.sourceList
                .mapTo(mutableSetOf<String>()) { it.toEpgSourceId() }

            database.withTransaction {
                // matches 是「IPTV 频道 -> 胜出的 epgChannelId」的全量映射，不属于任何单个源
                epgDao.deleteAllMatches()
                epgSourceIds.forEach { epgDao.deleteProgrammesForSource(it) }
                epgSourceIds.forEach { epgDao.deleteEpgChannelsForSource(it) }
                epgDao.insertEpgChannels(epgChannels)
                epgDao.insertProgrammes(programmes)
                epgDao.insertMatches(matches)
            }

            val newVersion = _libraryState.value.epgDataVersion + 1
            _libraryState.value = _libraryState.value.copy(
                epg = DataLoadState.Ready,
                lastEpgRefreshAt = System.currentTimeMillis(),
                epgDataVersion = newVersion,
            )

            dataChangeNotifier?.notifyChanged(
                DataChangeEvent(
                    domain = DataChangeDomain.EPG,
                    version = newVersion,
                    changedIds = epgSourceIds,
                )
            )
        }
    }
}

private fun ChannelGroupEntity.toSnapshot(channels: List<ChannelSnapshot>): ChannelGroupSnapshot {
    return ChannelGroupSnapshot(
        id = id,
        sourceId = sourceId,
        name = name,
        channels = channels,
    )
}

private fun ChannelEntity.toSnapshot(): ChannelSnapshot {
    return ChannelSnapshot(
        id = id,
        sourceId = sourceId,
        groupId = groupId,
        name = name,
        standardName = standardName,
        epgId = epgId,
        epgName = epgName,
        logo = logo,
        channelNumber = channelNumber,
    )
}
