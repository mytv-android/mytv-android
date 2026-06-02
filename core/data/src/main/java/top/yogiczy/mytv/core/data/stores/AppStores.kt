package top.yogiczy.mytv.core.data.stores

import android.content.Context

object AppStores {
    lateinit var settings: SettingsStore
        private set

    var initialized: Boolean = false
        private set

    fun init(context: Context) {
        if (!::settings.isInitialized) {
            settings = DataStoreSettingsStore(context.applicationContext)
        }
        initialized = true
    }
}
