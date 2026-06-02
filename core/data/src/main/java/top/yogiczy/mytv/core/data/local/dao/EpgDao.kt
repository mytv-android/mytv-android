package top.yogiczy.mytv.core.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
import top.yogiczy.mytv.core.data.local.entities.ChannelEpgMatchEntity
import top.yogiczy.mytv.core.data.local.entities.EpgChannelEntity
import top.yogiczy.mytv.core.data.local.entities.EpgProgrammeEntity
import top.yogiczy.mytv.core.data.stores.RecentProgrammeSnapshot

@Dao
interface EpgDao {

    // --- EPG channel queries ---

    @Query("SELECT * FROM epg_channels WHERE epgSourceId = :epgSourceId ORDER BY standardName")
    fun observeEpgChannels(epgSourceId: String): Flow<List<EpgChannelEntity>>

    // --- Programme queries ---

    /**
     * Observe the current/live programme for a single channel by joining
     * channel_epg_matches with epg_programmes filtered to the current time.
     */
    @Query(
        """
        SELECT p.title, m.channelId AS channelId, p.startAt, p.endAt
        FROM epg_programmes p
        INNER JOIN channel_epg_matches m ON m.epgChannelId = p.epgChannelId
        WHERE m.channelId = :channelId
          AND p.startAt <= :currentTime AND p.endAt > :currentTime
        ORDER BY p.startAt DESC
        LIMIT 1
        """
    )
    fun observeRecentProgramme(channelId: String, currentTime: Long): Flow<RecentProgrammeSnapshot?>

    /**
     * Observe current programmes for multiple channels.
     * Returns one programme per channel that is on-air at [currentTime].
     */
    @Query(
        """
        SELECT p.title, m.channelId AS channelId, p.startAt, p.endAt
        FROM epg_programmes p
        INNER JOIN channel_epg_matches m ON m.epgChannelId = p.epgChannelId
        WHERE m.channelId IN (:channelIds)
          AND p.startAt <= :currentTime AND p.endAt > :currentTime
        ORDER BY m.channelId, p.startAt DESC
        """
    )
    fun observeRecentProgrammes(channelIds: List<String>, currentTime: Long): Flow<List<RecentProgrammeSnapshot>>

    // --- Match queries ---

    @Query("SELECT * FROM channel_epg_matches WHERE channelId = :channelId")
    fun observeMatch(channelId: String): Flow<ChannelEpgMatchEntity?>

    // --- Write operations ---

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEpgChannels(channels: List<EpgChannelEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProgrammes(programmes: List<EpgProgrammeEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMatches(matches: List<ChannelEpgMatchEntity>)

    @Query("DELETE FROM epg_programmes WHERE epgChannelId IN (SELECT id FROM epg_channels WHERE epgSourceId = :epgSourceId)")
    suspend fun deleteProgrammesForSource(epgSourceId: String)

    @Query("DELETE FROM epg_channels WHERE epgSourceId = :epgSourceId")
    suspend fun deleteEpgChannelsForSource(epgSourceId: String)

    @Query("DELETE FROM channel_epg_matches WHERE epgChannelId IN (SELECT id FROM epg_channels WHERE epgSourceId = :epgSourceId)")
    suspend fun deleteMatchesForSource(epgSourceId: String)
}
