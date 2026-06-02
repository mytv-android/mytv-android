package top.yogiczy.mytv.core.data.local.entities

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "channel_lines",
    indices = [Index("channelId", "sortIndex")],
)
data class ChannelLineEntity(
    @PrimaryKey val id: String,
    val channelId: String,
    val url: String,
    val name: String?,
    val userAgent: String?,
    val referrer: String?,
    val cookie: String?,
    val origin: String?,
    val manifestType: String?,
    val licenseType: String?,
    val licenseKey: String?,
    val playbackType: String?,
    val playbackFormat: String?,
    val sortIndex: Int,
)
