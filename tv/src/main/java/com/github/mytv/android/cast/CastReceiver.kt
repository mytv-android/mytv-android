package com.github.mytv.android.cast

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import com.github.mytv.android.PlayerActivity
import com.github.mytv.android.R
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelLine
import com.github.mytv.core.data.entities.channel.ChannelLineList
import com.github.mytv.android.ui.utils.Configs

/**
 * 投屏接收端门面：按需拉起/停止 [CastReceiverService] 前台服务。
 * 生命周期与 HttpServerService 一致（MainActivity onResume 启动、onDestroy 停止）。
 */
object CastReceiver {

    @Volatile private var running = false

    fun start(context: Context) {
        runCatching {
            context.startService(Intent(context, CastReceiverService::class.java))
        }.onFailure { it.printStackTrace() }
    }

    fun stop(context: Context) {
        runCatching {
            context.stopService(Intent(context, CastReceiverService::class.java))
        }.onFailure { it.printStackTrace() }
    }

    fun isRunning(): Boolean = running

    /** 仅供 [CastReceiverService] 回写运行标记 */
    internal fun markRunning(value: Boolean) {
        running = value
    }
}

/**
 * DLNA 投屏接收端前台服务：承载 [DlnaRenderer]（HTTP + SSDP，MulticastLock 在 SSDP 层内管理）。
 * 写法对照 HttpServerService（独立通知渠道、specialUse、onTimeout 兜底、START_STICKY）。
 */
class CastReceiverService : Service() {

    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!startForce()) return START_NOT_STICKY
        CastReceiver.markRunning(true)
        DlnaRenderer.onPlayRequest = { url, title ->
            handlePlayRequest(url, title)
        }
        DlnaRenderer.start(applicationContext)
        return START_STICKY
    }

    /**
     * 投屏播放请求：构造临时频道写入 lastPlay，主线程拉起播放器
     * （与 MainActivity.handleDeepLink 的 Play 分支一致）
     */
    private fun handlePlayRequest(url: String, title: String) {
        mainHandler.post {
            val name = title.takeIf { it.isNotBlank() }
                ?: runCatching { Uri.parse(url).host?.takeIf { it.isNotBlank() } }.getOrNull()
                ?: url
            Configs.iptvChannelLastPlay = Channel(
                name = name,
                standardName = name,
                lineList = ChannelLineList(listOf(ChannelLine(url = url))),
                index = -1,
            )
            Configs.iptvChannelLastPlayLineIdx = 0
            // 服务上下文启动 Activity 必须带 NEW_TASK
            startActivity(
                PlayerActivity.intent(this)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    /** 进入前台，失败时返回 false（此时已 stopSelf），写法对照 HttpServerService.startForce */
    private fun startForce(): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val CHANNEL_ID = "com.github.mytv.android.castreceiver"
                val CHANNEL_NAME = "MYTV Cast Receiver"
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
                    .setContentTitle("投屏接收服务")
                    .setContentText("DLNA 投屏接收端正在后台运行...")
                    .setPriority(NotificationCompat.PRIORITY_LOW)
                    .setCategory(Notification.CATEGORY_SERVICE)
                    .build()

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    startForeground(13, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
                } else {
                    // API 34 以下不支持 specialUse，用两参重载让类型取 Manifest 声明
                    startForeground(13, notification)
                }
            }
            true
        } catch (e: Exception) {
            e.printStackTrace()
            stopSelf()
            false
        }
    }

    /**
     * Android 15+ 限时前台服务额度耗尽时回调，须在数秒内 stopSelf()。
     * 本服务用 specialUse 不受限时，这里仅作兜底（对照 HttpServerService）。
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        super.onTimeout(startId, fgsType)
        stopSelf()
    }

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }

    override fun onDestroy() {
        DlnaRenderer.onPlayRequest = null
        DlnaRenderer.stop()
        CastReceiver.markRunning(false)
        super.onDestroy()
    }
}
