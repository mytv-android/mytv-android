package top.yogiczy.mytv.core.data

import android.content.Context
import android.os.Build
import android.provider.Settings
import top.yogiczy.mytv.core.data.stores.AppStores
import top.yogiczy.mytv.core.data.utils.Globals
import top.yogiczy.mytv.core.data.utils.SP
import java.io.File

object AppData {
    fun init(context: Context) {
        Globals.context = context
        Globals.cacheDir = context.cacheDir
        Globals.fileDir = context.filesDir
        Globals.nativeLibraryDir = File(context.applicationInfo.nativeLibraryDir)
        Globals.resources = context.resources
        Globals.deviceName = runCatching {
            if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.S) {
                Settings.Secure.getString(context.contentResolver, "bluetooth_name")!!
            } else {
                Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)!!
            }
        }
            .recover {
                val manufacturer = Build.MANUFACTURER!!
                val model = Build.MODEL!!
                "$manufacturer ${model.removePrefix(manufacturer)}"
            }
            .getOrDefault("未知设备")

        SP.init(context)

        // 缓存写入外部存储（网页面板「常规」页 cachePathExternal），重启应用后生效
        if (SP.getBoolean("CACHE_PATH_EXTERNAL", false)) {
            val externalCacheDir = context.getExternalFilesDir(null)?.let { File(it, "cache") }
            if (externalCacheDir != null) {
                externalCacheDir.mkdirs()
                Globals.cacheDir = externalCacheDir
            }
        }

        AppStores.init(context)
    }
}