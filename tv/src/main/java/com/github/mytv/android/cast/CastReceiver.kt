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
import android.util.Log
import androidx.core.app.NotificationCompat
import com.github.mytv.android.PlayerActivity
import com.github.mytv.android.R
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelLine
import com.github.mytv.core.data.entities.channel.ChannelLineList
import com.github.mytv.android.ui.utils.Configs
import java.util.UUID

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
 *
 * 原生 AirPlay 核心可用时（libcastairplay.so 加载成功且 SDK>=24，libcrypto 为 API24 档）：
 * 额外启动 [AirPlayNative]（init+start），用其 TXT 记录起 _airplay._tcp / _raop._tcp 两个
 * [Mdns.MdnsResponder]（libplay 单一 httpd 端口，两服务同端口，见 uxplay.cpp register_dnssd），
 * 并以 airplayEnabled=false 关闭 [DlnaRenderer] 的经典 AirPlay 路由（DLNA 部分原样）；
 * 镜像渲染回调转 [CastMirrorBus]/[CastMirrorActivity]，视频推送走 handlePlayRequest。
 *
 * Miracast(WFD) 接收（[MiracastSink]）：设备支持才启用——运行期探测（Api 28+、
 * FEATURE_WIFI_DIRECT、权限、反射/直连 setWfdInfo 成功、P2P 自主组建组成功），
 * 任一失败即跳过并打日志，不影响 DLNA/AirPlay。
 *
 * Google Cast（CASTV2）接收（[CastV2Server]）：纯软件无需探测，监听 8009 起空闲端口，
 * mDNS 由 [Mdns.MdnsResponder] 通告 _googlecast._tcp；收到 LOAD 走 handlePlayRequest。
 * 同一开关统一各协议。
 */
class CastReceiverService : Service() {

    private val mainHandler = Handler(Looper.getMainLooper())

    private var nativeStarted = false
    private var miracastSink: MiracastSink? = null
    private var airplayResponder: Mdns.MdnsResponder? = null
    private var raopResponder: Mdns.MdnsResponder? = null
    private var castV2Server: CastV2Server? = null
    private var castV2Responder: Mdns.MdnsResponder? = null

    /** AirPlay 原生回调（libplay 网络线程）：全部非阻塞转发，UI 操作一律切主线程 */
    private val airPlayListener = object : AirPlayNative.Listener {
        override fun onVideoStart(width: Int, height: Int, sps: ByteArray, pps: ByteArray) {
            CastMirrorBus.onVideoStart(width, height, sps, pps)
            mainHandler.post { CastMirrorActivity.launchIfNeeded(this@CastReceiverService) }
        }

        override fun onVideoData(data: ByteArray) = CastMirrorBus.onVideoData(data)

        override fun onVideoFlush() = CastMirrorBus.onVideoFlush()

        override fun onVideoStop() = CastMirrorBus.onVideoStop()

        override fun onAudioStart(fmtp: String) {
            CastMirrorBus.onAudioStart(fmtp)
            // 纯音频推送（Apple Music 等）也要有输出页面；镜像会话随后补视频配置
            mainHandler.post { CastMirrorActivity.launchIfNeeded(this@CastReceiverService) }
        }

        override fun onAudioData(data: ByteArray, seq: Int) = CastMirrorBus.onAudioData(data, seq)

        override fun onAudioFlush() = CastMirrorBus.onAudioFlush()

        override fun onAudioSetVolume(volumeDb: Float) = CastMirrorBus.onAudioSetVolume(volumeDb)

        override fun onAudioStop() = CastMirrorBus.onAudioStop()

        override fun onPlay(url: String, title: String) {
            // 原生线程回调；handlePlayRequest 内部只 post 主线程，线程安全
            handlePlayRequest(url, title)
        }

        override fun onLog(level: Int, message: String) = Unit // 已在 C 侧打到 logcat（AirPlayNative tag）
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // START_STICKY 被系统拉起（intent 为 null）时按当前设置决定去留：
        // 否则"关了开关仍常驻"（sticky 重启与 MainActivity.onResume 的 stop 存在竞态）
        if (intent == null && !Configs.castReceiverEnabled) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!startForce()) return START_NOT_STICKY
        CastReceiver.markRunning(true)
        DlnaRenderer.onPlayRequest = { url, title ->
            handlePlayRequest(url, title)
        }
        if (!nativeStarted) {
            nativeStarted = startNativeAirPlay()
        }
        if (miracastSink == null) {
            val sink = MiracastSink(applicationContext) {
                // 首个视频参数集就绪时拉起镜像页（探测/会话线程回调）
                mainHandler.post { CastMirrorActivity.launchIfNeeded(this@CastReceiverService) }
            }
            if (sink.start()) {
                miracastSink = sink
                Log.i(TAG, "Miracast(WFD) 接收端已启动")
            } else {
                Log.i(TAG, "Miracast(WFD) 不可用，已跳过（DLNA/AirPlay 不受影响）")
            }
        }
        // CastV2 接收端：纯软件必成无需探测，开关开启即启动 + mDNS 通告（_googlecast._tcp）
        if (castV2Server == null) {
            val server = CastV2Server()
            server.onPlayRequest = { url, title ->
                handlePlayRequest(url, title)
            }
            server.start()
            if (server.actualPort() > 0) {
                castV2Responder = Mdns.MdnsResponder(
                    instance = Mdns.deviceInstanceName(),
                    serviceType = Mdns.GOOGLE_CAST_SERVICE,
                    port = server.actualPort(),
                    // CastSender 只读 fn（friendlyName），id 为设备标识（PoC 每次启动随机）
                    txt = mapOf(
                        "fn" to Build.MODEL,
                        "id" to UUID.randomUUID().toString(),
                    ),
                    ipProvider = { DlnaRenderer.localIpAddress() },
                ).also { it.start(this) }
                castV2Server = server
                Log.i(TAG, "CastV2 接收端已启动: :${server.actualPort()}")
            } else {
                Log.w(TAG, "CastV2 接收端启动失败，已跳过（DLNA/AirPlay/Miracast 不受影响）")
            }
        }
        // 原生核心接管 AirPlay 时关闭 DlnaRenderer 的经典 AirPlay 路由与 mDNS
        DlnaRenderer.start(applicationContext, airplayEnabled = !nativeStarted)
        return START_STICKY
    }

    /** 原生 AirPlay 核心启动 + 双 mDNS 通告；任一环节失败返回 false（调用方回退经典接收）。
     *  整体兜底：JNI 符号不匹配等 Error 级异常（UnsatisfiedLinkError）也降级为回退，绝不带崩服务。 */
    private fun startNativeAirPlay(): Boolean {
        return try {
            startNativeAirPlayInner()
        } catch (e: Throwable) {
            Log.e(TAG, "AirPlayNative 启动失败，回退经典 AirPlay: ${e.message}", e)
            false
        }
    }

    private fun startNativeAirPlayInner(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return false
        if (!AirPlayNative.ensureLoaded()) return false
        val deviceId = DlnaRenderer.ensureAirPlayDeviceId()
        if (AirPlayNative.init(deviceId, airPlayListener) != 0) return false
        runCatching { AirPlayNative.start() }
            .onFailure { Log.e(TAG, "AirPlayNative.start failed: ${it.message}", it); return false }
        val airplayPort = AirPlayNative.getAirPlayPort()
        val raopPort = AirPlayNative.getRaopPort()
        if (airplayPort <= 0 || raopPort <= 0) {
            Log.e(TAG, "AirPlayNative ports not ready: airplay=$airplayPort raop=$raopPort")
            return false
        }
        val airplayTxt = AirPlayNative.getAirPlayTxt()
        val raopTxt = AirPlayNative.getRaopTxt()
        val instance = Mdns.deviceInstanceName()
        // _raop._tcp 实例名对照 uxplay lib/dnssd.c："<HEXMAC>@<name>"（utils_hwaddr_raop 无分隔符）
        val raopInstance = "${deviceId.replace(":", "")}@$instance"
        airplayResponder = Mdns.MdnsResponder(
            instance = instance,
            serviceType = Mdns.AIRPLAY_SERVICE,
            port = airplayPort,
            txt = airplayTxt,
            ipProvider = { DlnaRenderer.localIpAddress() },
        ).also { it.start(this) }
        raopResponder = Mdns.MdnsResponder(
            instance = raopInstance,
            serviceType = Mdns.RAOP_SERVICE,
            port = raopPort,
            txt = raopTxt,
            ipProvider = { DlnaRenderer.localIpAddress() },
        ).also { it.start(this) }
        Log.i(TAG, "原生 AirPlay 接收端启动: $instance airplay=:$airplayPort raop=:$raopPort")
        return true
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
        miracastSink?.stop()
        miracastSink = null
        airplayResponder?.stop()
        airplayResponder = null
        raopResponder?.stop()
        raopResponder = null
        castV2Responder?.stop()
        castV2Responder = null
        castV2Server?.stop()
        castV2Server = null
        if (nativeStarted) {
            nativeStarted = false
            runCatching { AirPlayNative.stop() }
                .onFailure { Log.e(TAG, "AirPlayNative.stop failed: ${it.message}", it) }
        }
        CastReceiver.markRunning(false)
        super.onDestroy()
    }

    private companion object {
        const val TAG = "CastReceiverService"
    }
}
