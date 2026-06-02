package top.yogiczy.mytv.core.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
import top.yogiczy.mytv.core.data.local.entities.ChannelEntity
import top.yogiczy.mytv.core.data.local.entities.ChannelGroupEntity
import top.yogiczy.mytv.core.data.local.entities.ChannelLineEntity
import top.yogiczy.mytv.core.data.local.entities.IptvSourceEntity

@Dao
interface LibraryDao {

    // --- Source queries ---

    @Query("SELECT * FROM iptv_sources WHERE enabled = 1 ORDER BY sortIndex")
    fun observeEnabledSources(): Flow<List<IptvSourceEntity>>

    @Query("SELECT * FROM iptv_sources WHERE id = :id")
    fun observeSource(id: String): Flow<IptvSourceEntity?>

    // --- Group queries ---

    @Query("SELECT * FROM channel_groups WHERE sourceId = :sourceId ORDER BY sortIndex")
    fun observeGroups(sourceId: String): Flow<List<ChannelGroupEntity>>

    // --- Channel queries ---

    @Query("SELECT * FROM channels WHERE sourceId = :sourceId AND groupId = :groupId AND hidden = 0 ORDER BY sortIndex")
    fun observeChannelsInGroup(sourceId: String, groupId: String): Flow<List<ChannelEntity>>

    @Query("SELECT * FROM channels WHERE sourceId = :sourceId AND hidden = 0 ORDER BY sortIndex")
    fun observeChannels(sourceId: String): Flow<List<ChannelEntity>>

    @Query("SELECT * FROM channels WHERE id IN (:channelIds) AND hidden = 0 ORDER BY sortIndex")
    fun observeChannelsByIds(channelIds: List<String>): Flow<List<ChannelEntity>>

    /**
     * Favorites query: returns empty list placeholder until a favorites table is added.
     * The RoomLibraryStore can filter this against favorite IDs from settings.
     */
    @Query("SELECT * FROM channels WHERE id IN (:favoriteIds) AND hidden = 0 ORDER BY sortIndex")
    fun observeFavoriteChannels(favoriteIds: List<String>): Flow<List<ChannelEntity>>

    // --- Line queries ---

    @Query("SELECT * FROM channel_lines WHERE channelId = :channelId ORDER BY sortIndex")
    fun observeLinesForChannel(channelId: String): Flow<List<ChannelLineEntity>>

    // --- Write operations ---

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSources(sources: List<IptvSourceEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertGroups(groups: List<ChannelGroupEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChannels(channels: List<ChannelEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLines(lines: List<ChannelLineEntity>)

    @Query("DELETE FROM channel_lines WHERE channelId IN (SELECT id FROM channels WHERE sourceId = :sourceId)")
    suspend fun deleteLinesForSource(sourceId: String)

    @Query("DELETE FROM channels WHERE sourceId = :sourceId")
    suspend fun deleteChannelsForSource(sourceId: String)

    @Query("DELETE FROM channel_groups WHERE sourceId = :sourceId")
    suspend fun deleteGroupsForSource(sourceId: String)

    @Query("DELETE FROM iptv_sources WHERE id = :id")
    suspend fun deleteSource(id: String)
}
