package top.yogiczy.mytv.core.data.local.entities

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "channels",
    indices = [
        Index("sourceId", "groupId", "sortIndex"),
        Index("sourceId", "standardName"),
    ],
)
data class ChannelEntity(
    @PrimaryKey val id: String,
    val sourceId: String,
    val groupId: String,
    val name: String,
    val standardName: String,
    val epgId: String,
    val epgName: String,
    val logo: String?,
    val channelNumber: Int?,
    val sortIndex: Int,
    val searchableText: String,
    val hidden: Boolean,
)
