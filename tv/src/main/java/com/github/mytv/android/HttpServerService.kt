package com.github.mytv.android

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.github.mytv.android.R
import com.github.mytv.android.python.PythonServiceList
import com.github.mytv.android.services.ServiceRegistry
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.utlis.HttpServer

class HttpServerService : Service() {
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!startForce()) return START_NOT_STICKY
        HttpServer.start(applicationContext)
        // Python/PHP 服务跟随面板服务生命周期（同样在主进程运行）
        ServiceRegistry.startEnabled(Configs.pythonServiceList)
        // 后台按各自更新频率检查远程脚本更新（本地文件按内容变化同步）
        ServiceRegistry.startAutoRefreshLoops(
            servicesProvider = { Configs.pythonServiceList },
            onServiceUpdated = { updated ->
                Configs.pythonServiceList = PythonServiceList(
                    Configs.pythonServiceList.map { if (it.id == updated.id) updated else it }
                )
            },
        )
        return START_STICKY
    }

    /**
     * 进入前台，失败时返回 false（此时已 stopSelf）。
     * 失败常见于系统限制前台服务启动（ForegroundServiceStartNotAllowedException）：
     * 不能继续以普通后台服务身份运行，否则会被系统随时清理且无法感知。
     */
    private fun startForce(): Boolean {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val CHANNEL_ID = "com.github.mytv.android.httpserver"
                val CHANNEL_NAME = "MYTV HTTP Server"
                val notificationChannel = NotificationChannel(
                    CHANNEL_ID,
                    CHANNEL_NAME,
                    NotificationManager.IMPORTANCE_LOW
                )
                val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
                manager.createNotificationChannel(notificationChannel)

                val builder = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
                val notification = builder.setOngoing(true)
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setContentTitle("遥控服务")
                    .setContentText("远程遥控服务正在后台运行...")
                    .setPriority(NotificationCompat.PRIORITY_LOW)
                    .setCategory(Notification.CATEGORY_SERVICE)
                    .build()

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    startForeground(11, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
                } else {
                    // API 34 以下不支持 specialUse，用两参重载让类型取 Manifest 声明
                    startForeground(11, notification)
                }
            }
            return true
        } catch (e: Exception) {
            e.printStackTrace()
            stopSelf()
            return false
        }
    }

    /**
     * Android 15+ 限时前台服务（dataSync/mediaProcessing）额度耗尽时回调，
     * 须在数秒内 stopSelf()，否则系统抛 RemoteServiceException。
     * 本服务已改用 specialUse 不受限时，这里仅作兜底以防声明被改回限时类型。
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        super.onTimeout(startId, fgsType)
        stopSelf()
    }

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }

    /** 用户从最近任务划掉应用：进程随后可能被回收，按正常终止清理运行哨兵 */
    override fun onTaskRemoved(rootIntent: Intent?) {
        ServiceRegistry.markCleanExit()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        super.onDestroy()
        ServiceRegistry.markCleanExit()
        ServiceRegistry.stopAll()
        HttpServer.stop()
    }
}