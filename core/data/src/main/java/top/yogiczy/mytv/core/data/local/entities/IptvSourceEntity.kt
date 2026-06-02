package top.yogiczy.mytv.core.data.local.entities

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "iptv_sources")
data class IptvSourceEntity(
    @PrimaryKey val id: String,
    val name: String,
    val url: String,
    val sourceType: Int,
    val credentialsJson: String,
    val transformJs: String?,
    val userAgent: String?,
    val proxy: String?,
    val sortIndex: Int,
    val enabled: Boolean,
    val contentHash: String,
    val updatedAt: Long,
)
