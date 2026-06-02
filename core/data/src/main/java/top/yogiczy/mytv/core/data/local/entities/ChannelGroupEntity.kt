package top.yogiczy.mytv.core.data.local.entities

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "channel_groups",
    indices = [Index("sourceId")],
)
data class ChannelGroupEntity(
    @PrimaryKey val id: String,
    val sourceId: String,
    val name: String,
    val sortIndex: Int,
    val hidden: Boolean,
)
