package top.yogiczy.mytv.core.data.local.entities

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "epg_channels",
    indices = [
        Index("epgSourceId", "epgId"),
        Index("epgSourceId", "standardName"),
    ],
)
data class EpgChannelEntity(
    @PrimaryKey val id: String,
    val epgSourceId: String,
    val epgId: String,
    val displayName: String,
    val standardName: String,
    val logo: String?,
)
