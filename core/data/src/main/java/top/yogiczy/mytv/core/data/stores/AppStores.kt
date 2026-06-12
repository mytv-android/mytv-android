package top.yogiczy.mytv.core.data.stores

import android.content.Context
import androidx.room.Room
import top.yogiczy.mytv.core.data.local.AppDatabase

object AppStores {
    lateinit var settings: SettingsStore
        private set

    lateinit var library: LibraryStore
        private set

    lateinit var dataChangeNotifier: DataChangeNotifier
        private set

    /**
     * Exposes the concrete [RoomLibraryStore] type for persist operations
     * that are not part of the [LibraryStore] interface.
     */
    val roomLibraryStore: RoomLibraryStore
        get() = library as RoomLibraryStore

    var initialized: Boolean = false
        private set

    fun init(context: Context) {
        val appContext = context.applicationContext
        // DataChangeNotifier must be initialized first so that DataStoreSettingsStore
        // and RoomLibraryStore can emit events during their write operations.
        if (!::dataChangeNotifier.isInitialized) {
            dataChangeNotifier = ContentProviderDataChangeNotifier()
        }
        if (!::settings.isInitialized) {
            settings = DataStoreSettingsStore(appContext, dataChangeNotifier = dataChangeNotifier)
        }
        if (!::library.isInitialized) {
            val database = Room.databaseBuilder(
                appContext,
                AppDatabase::class.java,
                "mytv-data.db",
            ).addMigrations(AppDatabase.MIGRATION_1_2).build()
            library = RoomLibraryStore(database, dataChangeNotifier = dataChangeNotifier)
        }
        initialized = true
    }
}
