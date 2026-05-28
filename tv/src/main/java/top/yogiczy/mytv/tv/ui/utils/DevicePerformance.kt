package top.yogiczy.mytv.tv.ui.utils

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import top.yogiczy.mytv.core.data.utils.Globals

object DevicePerformance {
    val isLowPerformance: Boolean by lazy { detect() }

    private fun detect(): Boolean {
        val context: Context = Globals.applicationContext
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager

        if (am.isLowRamDevice) return true

        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)
        if (memInfo.totalMem < 2L * 1024 * 1024 * 1024) return true

        if (Runtime.getRuntime().availableProcessors() <= 2) return true

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true

        return false
    }
}
