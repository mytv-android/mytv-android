package top.yogiczy.mytv.core.data.stores

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import top.yogiczy.mytv.core.data.local.AppDatabase
import top.yogiczy.mytv.core.data.local.dao.EpgDao
import top.yogiczy.mytv.core.data.local.dao.LibraryDao
import top.yogiczy.mytv.core.data.local.entities.ChannelEntity
import top.yogiczy.mytv.core.data.local.entities.ChannelGroupEntity

class RoomLibraryStore(
    private val database: AppDatabase,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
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
    )
}
