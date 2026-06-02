package top.yogiczy.mytv.core.data.local.entities

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "channel_epg_matches",
    indices = [Index("epgChannelId")],
)
data class ChannelEpgMatchEntity(
    @PrimaryKey val channelId: String,
    val epgChannelId: String,
    val matchType: String,
    val confidence: Float,
    val updatedAt: Long,
)
