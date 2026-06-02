package top.yogiczy.mytv.core.data.local.entities

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "epg_sources")
data class EpgSourceEntity(
    @PrimaryKey val id: String,
    val name: String,
    val url: String,
    val sourceType: Int,
    val enabled: Boolean,
    val sortIndex: Int,
    val contentHash: String,
    val updatedAt: Long,
)
