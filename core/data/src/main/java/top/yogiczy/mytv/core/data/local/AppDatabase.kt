package top.yogiczy.mytv.core.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import top.yogiczy.mytv.core.data.local.dao.EpgDao
import top.yogiczy.mytv.core.data.local.dao.LibraryDao
import top.yogiczy.mytv.core.data.local.dao.RefreshRecordDao
import top.yogiczy.mytv.core.data.local.entities.ChannelEpgMatchEntity
import top.yogiczy.mytv.core.data.local.entities.ChannelEntity
import top.yogiczy.mytv.core.data.local.entities.ChannelGroupEntity
import top.yogiczy.mytv.core.data.local.entities.ChannelLineEntity
import top.yogiczy.mytv.core.data.local.entities.EpgChannelEntity
import top.yogiczy.mytv.core.data.local.entities.EpgProgrammeEntity
import top.yogiczy.mytv.core.data.local.entities.EpgSourceEntity
import top.yogiczy.mytv.core.data.local.entities.IptvSourceEntity
import top.yogiczy.mytv.core.data.local.entities.RefreshRecordEntity

@Database(
    entities = [
        IptvSourceEntity::class,
        EpgSourceEntity::class,
        ChannelGroupEntity::class,
        ChannelEntity::class,
        ChannelLineEntity::class,
        EpgChannelEntity::class,
        EpgProgrammeEntity::class,
        ChannelEpgMatchEntity::class,
        RefreshRecordEntity::class,
    ],
    version = 2,
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun libraryDao(): LibraryDao
    abstract fun epgDao(): EpgDao
    abstract fun refreshRecordDao(): RefreshRecordDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE channels ADD COLUMN channelNumber INTEGER")
            }
        }
    }
}
