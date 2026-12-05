package com.github.mytv.android.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.utlis.HttpServer
import com.github.mytv.android.widget.HomeWidgetUpdater
import com.github.mytv.core.data.utils.SP

/** 自更新完成后恢复升级前运行的后台能力；WorkManager 任务由系统自行恢复。 */
class PackageReplacedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return

        val pendingResult = goAsync()
        runCatching {
            HomeWidgetUpdater.refreshAsync(context) { pendingResult.finish() }
        }.onFailure { error ->
            Log.e("PackageReplacedReceiver", "刷新小组件失败", error)
            pendingResult.finish()
        }

        val sp = SP.getInstance(context)
        if (sp.getBoolean(Configs.KEY.APP_BOOT_SILENT_SERVICE.name, false)) {
            runCatching { HttpServer.startService(context) }.onFailure { error ->
                Log.e("PackageReplacedReceiver", "恢复后台服务失败", error)
            }
        }
    }
}
