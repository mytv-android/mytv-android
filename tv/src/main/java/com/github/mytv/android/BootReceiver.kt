package com.github.mytv.android

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.github.mytv.core.data.utils.SP
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.utlis.HttpServer
import com.github.mytv.android.widget.HomeWidgetUpdater

/**
 * 开机自启动监听
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (Intent.ACTION_BOOT_COMPLETED == intent.action) {
            val pendingResult = goAsync()
            HomeWidgetUpdater.refreshAsync(context) { pendingResult.finish() }
            val sp = SP.getInstance(context)

            // 静默模式只拉起 HTTP 服务（含网页面板与已启用的本地服务），不启动界面；
            // 订阅源与 EPG 仍等应用回前台后由界面加载。
            if (sp.getBoolean(Configs.KEY.APP_BOOT_SILENT_SERVICE.name, false)) {
                HttpServer.startService(context)
                return
            }

            val bootLaunch = sp.getBoolean(Configs.KEY.APP_BOOT_LAUNCH.name, false)

            if (bootLaunch) {
                context.startActivity(Intent(context, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    putExtra(MainActivity.EXTRA_APP_LAUNCH, true)
                })
            }
        }
    }
}
