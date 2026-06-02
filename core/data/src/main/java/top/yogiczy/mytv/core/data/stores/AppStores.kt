package top.yogiczy.mytv.core.data.stores

import android.content.Context

object AppStores {
    var initialized: Boolean = false
        private set

    fun init(context: Context) {
        context.applicationContext
        initialized = true
    }
}
