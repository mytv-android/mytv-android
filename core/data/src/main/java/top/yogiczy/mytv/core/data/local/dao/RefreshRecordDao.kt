package top.yogiczy.mytv.core.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import top.yogiczy.mytv.core.data.local.entities.RefreshRecordEntity

@Dao
interface RefreshRecordDao {

    @Query("SELECT * FROM refresh_records WHERE `key` = :key")
    suspend fun get(key: String): RefreshRecordEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(record: RefreshRecordEntity)

    @Query("DELETE FROM refresh_records WHERE `key` = :key")
    suspend fun delete(key: String)
}
