package com.github.mytv.android

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaStyleNotificationHelper
import com.github.mytv.android.ui.screensold.videoplayer.background.BackgroundPlayBridge
import com.github.mytv.android.ui.screensold.videoplayer.background.BridgePlayer

/**
 * 后台播放前台服务，运行在 `:player` 进程（见 Manifest），与 [PlayerActivity] 同进程，
 * 因此可直接读取进程内的 [BackgroundPlayBridge]。
 *
 * 生命周期由 [PlayerActivity] 延后到窗口失焦后再启动、回到前台立即停止 —— 通知只在后台期间存在。
 * 未使用 `MediaSessionService`：它会自行决定何时 `startForeground` 并在暂停后保留通知 10 分钟，
 * 与「仅后台显示」的诉求冲突。
 */
@OptIn(UnstableApi::class)
class BackgroundPlayService : Service() {

    private var mediaSession: MediaSession? = null
    private var bridgePlayer: BridgePlayer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onCreate() {
        super.onCreate()
        // startForegroundService 要求 5 秒内 startForeground。MediaSession 构建可能抛，
        // 必须先挂上前台通知，再做其余初始化。
        startForegroundCompat()
        val player = BridgePlayer()
        bridgePlayer = player
        mediaSession = try {
            MediaSession.Builder(this, player)
                .setId(SESSION_ID)
                .setSessionActivity(contentIntent())
                .build()
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }

        BackgroundPlayBridge.onInvalidate = {
            bridgePlayer?.onBridgeChanged()
            updateNotification()
        }
        updateNotification()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY_PAUSE -> {
                if (BackgroundPlayBridge.isPlaying) BackgroundPlayBridge.pause()
                else BackgroundPlayBridge.play()
            }

            ACTION_PREV -> BackgroundPlayBridge.prev()
            ACTION_NEXT -> BackgroundPlayBridge.next()
        }

        acquireLocks()
        bridgePlayer?.onBridgeChanged()
        updateNotification()
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        BackgroundPlayBridge.onInvalidate = null
        releaseLocks()
        mediaSession?.let { session ->
            // 只释放会话。BridgePlayer 是纯垫片、不持有任何播放资源，
            // 且未申报 COMMAND_RELEASE（SimpleBasePlayer.release() 会因此直接返回），
            // 对它调 release() 没有意义 —— 真实播放器由 PlayerActivity 侧管理。
            session.release()
        }
        mediaSession = null
        bridgePlayer = null
        super.onDestroy()
    }

    private fun startForegroundCompat() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
                manager.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        getString(R.string.ui_app_background_play_notification_channel),
                        NotificationManager.IMPORTANCE_LOW,
                    )
                )
            }

            val notification = buildNotification()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            markStartedInTime()
        } catch (e: Exception) {
            e.printStackTrace()
            // startForegroundService 已把服务标记为「必须在 5 秒内 startForeground」，
            // 这里失败就必须自行退出，否则系统会抛 ForegroundServiceDidNotStartInTimeException
            stopSelf()
        }
    }

    private fun updateNotification() {
        try {
            val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            manager.notify(NOTIFICATION_ID, buildNotification())
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun buildNotification(): Notification {
        val isPlaying = BackgroundPlayBridge.isPlaying
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(BackgroundPlayBridge.channelName)
            .setContentText(BackgroundPlayBridge.programmeTitle)
            .setContentIntent(contentIntent())
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(
                android.R.drawable.ic_media_previous,
                getString(R.string.ui_app_background_play_prev_channel),
                actionIntent(ACTION_PREV),
            )
            .addAction(
                if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                getString(
                    if (isPlaying) R.string.ui_app_background_play_pause
                    else R.string.ui_app_background_play_play
                ),
                actionIntent(ACTION_PLAY_PAUSE),
            )
            .addAction(
                android.R.drawable.ic_media_next,
                getString(R.string.ui_app_background_play_next_channel),
                actionIntent(ACTION_NEXT),
            )

        mediaSession?.let { session ->
            builder.setStyle(
                MediaStyleNotificationHelper.MediaStyle(session)
                    .setShowActionsInCompactView(0, 1, 2)
            )
        }

        return builder.build()
    }

    /**
     * 点击通知回到播放器。PlayerActivity 是 standard 启动模式，必须带 SINGLE_TOP |
     * REORDER_TO_FRONT，否则会在栈上再叠一个实例而不是回到正在播放的那个。
     */
    private fun contentIntent(): PendingIntent {
        val intent = PlayerActivity.intent(this).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            )
        }
        return PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun actionIntent(action: String): PendingIntent {
        val intent = Intent(this, BackgroundPlayService::class.java).setAction(action)
        return PendingIntent.getService(
            this,
            action.hashCode(),
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    /**
     * 息屏后 CPU 会挂起，音频必断；`FLAG_KEEP_SCREEN_ON` 是窗口标志，窗口不可见即失效。
     * 三个内核中只有 Media3/IJK 自带唤醒能力，故在服务侧统一持锁覆盖全部内核。
     */
    private fun acquireLocks() {
        try {
            if (wakeLock == null) {
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG).apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }
            if (wifiLock == null) {
                val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                wifiLock = wm.createWifiLock(
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF,
                    WIFI_LOCK_TAG,
                ).apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun releaseLocks() {
        try {
            wakeLock?.takeIf { it.isHeld }?.release()
            wifiLock?.takeIf { it.isHeld }?.release()
        } catch (e: Exception) {
            e.printStackTrace()
        }
        wakeLock = null
        wifiLock = null
    }

    companion object {
        private const val SESSION_ID = "mytv-background-play"
        private const val CHANNEL_ID = "com.github.mytv.android.backgroundplay"

        /** 10、11 已被 SharJeckOpenService / HttpServerService 占用 */
        private const val NOTIFICATION_ID = 12

        private const val WAKE_LOCK_TAG = "mytv:backgroundPlay"
        private const val WIFI_LOCK_TAG = "mytv:backgroundPlay"

        private const val ACTION_PLAY_PAUSE = "com.github.mytv.android.backgroundplay.PLAY_PAUSE"
        private const val ACTION_PREV = "com.github.mytv.android.backgroundplay.PREV"
        private const val ACTION_NEXT = "com.github.mytv.android.backgroundplay.NEXT"

        @Volatile
        private var startedInTime = false

        fun start(context: Context) {
            val intent = Intent(context, BackgroundPlayService::class.java)
            try {
                startedInTime = false
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (e: Exception) {
                startedInTime = false
                e.printStackTrace()
            }
        }

        fun stop(context: Context) {
            // startForegroundService 之后、onCreate 的 startForeground 之前 stopService，
            // 系统仍会按「5 秒内未 startForeground」杀进程。
            if (!startedInTime) return
            try {
                context.stopService(Intent(context, BackgroundPlayService::class.java))
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }

        internal fun markStartedInTime() {
            startedInTime = true
        }
    }
}
