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
        if (!::settings.isInitialized) {
            settings = DataStoreSettingsStore(appContext)
        }
        if (!::library.isInitialized) {
            val database = Room.databaseBuilder(
                appContext,
                AppDatabase::class.java,
                "mytv-data.db",
            ).build()
            library = RoomLibraryStore(database)
        }
        if (!::dataChangeNotifier.isInitialized) {
            dataChangeNotifier = ContentProviderDataChangeNotifier()
        }
        initialized = true
    }
}
