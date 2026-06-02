package top.yogiczy.mytv.core.data.local.entities

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "epg_programmes",
    indices = [Index("epgChannelId", "startAt", "endAt")],
)
data class EpgProgrammeEntity(
    @PrimaryKey val id: String,
    val epgChannelId: String,
    val startAt: Long,
    val endAt: Long,
    val title: String,
    val desc: String?,
)
