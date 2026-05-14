package top.yogiczy.mytv.core.data.utils

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.os.Build

object ProcessUtil {

    @Volatile
    private var cachedProcessName: String? = null

    fun currentProcessName(context: Context): String? {
        cachedProcessName?.let { return it }
        val name = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            Application.getProcessName()
        } else {
            val pid = android.os.Process.myPid()
            val am = context.applicationContext.getSystemService(Context.ACTIVITY_SERVICE)
                    as? ActivityManager
            am?.runningAppProcesses?.firstOrNull { it.pid == pid }?.processName
        }
        cachedProcessName = name
        return name
    }

    fun isMainProcess(context: Context): Boolean {
        val name = currentProcessName(context) ?: return true
        return name == context.applicationContext.packageName
    }

    fun isPlayerProcess(context: Context): Boolean {
        val name = currentProcessName(context) ?: return false
        return name == "${context.applicationContext.packageName}:player"
    }
}
