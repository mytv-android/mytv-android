package top.yogiczy.mytv.core.data.local.entities

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "refresh_records")
data class RefreshRecordEntity(
    @PrimaryKey val key: String,
    val type: String,
    val status: String,
    val startedAt: Long,
    val finishedAt: Long,
    val errorMessage: String?,
    val dataVersion: Long,
)
