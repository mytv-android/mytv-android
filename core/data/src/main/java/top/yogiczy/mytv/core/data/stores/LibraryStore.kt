package top.yogiczy.mytv.core.data.stores

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

interface LibraryStore {
    val libraryState: StateFlow<LibraryState>

    fun observeGroups(sourceId: String): Flow<List<ChannelGroupSnapshot>>

    fun observeFavoriteChannels(): Flow<List<ChannelSnapshot>>

    fun observeRecentProgramme(channelId: String): Flow<RecentProgrammeSnapshot?>

    fun observeRecentProgrammes(channelIds: List<String>): Flow<Map<String, RecentProgrammeSnapshot>>
}
