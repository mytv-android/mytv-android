package com.github.mytv.android.cast

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import com.github.mytv.android.PlayerActivity
import com.github.mytv.android.R
import com.github.mytv.android.cast.miplay.MiplayReceiver
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelLine
import com.github.mytv.core.data.entities.channel.ChannelLineList
import com.github.mytv.android.ui.utils.ChannelChangeSource
import com.github.mytv.android.ui.utils.Configs
import java.util.UUID

/**
 * 投屏接收端门面：按需拉起/停止 [CastReceiverService] 前台服务。
 * 生命周期与 HttpServerService 一致（MainActivity onResume 启动、onDestroy 停止）。
 */
object CastReceiver {

    @Volatile private var running = false

    fun start(context: Context) {
        // 用户回到主界面（退出播放页）时结束 AirPlay 视频推送会话，iPhone 端正确收尾；
        // 无会话时空操作。放在 start 的既有调用点（MainActivity.onResume）即离开播放页的信号。
        CastAirPlayVideoSession.endIfActive()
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
 * 镜像渲染回调转 [CastMirrorBus]/[CastMirrorActivity]，视频推送走 handlePlayRequest，
 * iPhone 侧 scrub/rate 经同一条 Activity Intent 通道转发进 PlayerActivity（sendAirPlayCommand），
 * 用户退出播放页时以 notifyEos 结束推送会话（endAirPlayVideoSessionIfActive）。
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

    /** 本次通告所用的设备名（onStartCommand 对比发现改名即重建各组件） */
    private var advertisedName: String? = null

    /** AirPlay 原生回调（libplay 网络线程）：全部非阻塞转发，UI 操作一律切主线程 */
    private val airPlayListener = object : AirPlayNative.Listener {
        override fun onVideoStart(width: Int, height: Int, sps: ByteArray, pps: ByteArray, isH265: Boolean) {
            CastMirrorBus.onVideoStart(width, height, sps, pps, isH265)
            mainHandler.post { CastMirrorActivity.launchIfNeeded(this@CastReceiverService) }
        }

        override fun onVideoData(data: ByteArray, ptsUs: Long) = CastMirrorBus.onVideoData(data, ptsUs)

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

        override fun onPlay(url: String, title: String, startPositionSec: Float) {
            // 原生线程回调；handlePlayRequest 内部只 post 主线程，线程安全
            handlePlayRequest(url, title, fromAirPlay = true, startPositionSec = startPositionSec)
        }

        override fun onVideoScrub(positionSec: Float) {
            mainHandler.post { sendAirPlayCommand("scrub:$positionSec") }
        }

        override fun onVideoRate(rate: Float) {
            // uxplay 同款语义：1（或更高）恢复/播放，0 暂停，其余忽略
            val command = when {
                rate == 0.0f -> "rate:0"
                rate == 1.0f -> "rate:1"
                else -> {
                    Log.i(TAG, "AirPlay onVideoRate 忽略非常规速率: $rate")
                    return
                }
            }
            mainHandler.post { sendAirPlayCommand(command) }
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
        CastStatus.serviceAlive = true
        // 设备改名后重建各接收组件：mDNS 实例名 / DLNA friendlyName 在启动时定格，
        // 拆重建才会以新名重新通告（面板改名后 start 触发，服务在跑时走这条路径）
        val wantName = Mdns.deviceDisplayName()
        if (advertisedName != null && advertisedName != wantName) {
            Log.i(TAG, "投屏设备名变更（\"$advertisedName\" -> \"$wantName\"），重建接收组件")
            teardownComponents()
        }
        advertisedName = wantName
        DlnaRenderer.onPlayRequest = { url, title ->
            handlePlayRequest(url, title)
        }
        if (!nativeStarted) {
            nativeStarted = startNativeAirPlay()
            CastStatus.airplayMode =
                if (nativeStarted) CastStatus.AirPlayMode.NATIVE else CastStatus.AirPlayMode.CLASSIC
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
                // 跳过原因已由 MiracastSink 登记 CastStatus 并按原因去重打日志，这里不再刷
                Log.d(TAG, "Miracast(WFD) 不可用，已跳过（DLNA/AirPlay 不受影响）")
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
                    // 发送端列表展示名（fn）跟随设置的设备名；id 为设备标识（PoC 每次启动随机）
                    txt = mapOf(
                        "fn" to Mdns.deviceDisplayName(),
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
        // 小米米联接收端：mDNS _milink._tcp + TCP XML 控制，start 后走 WFD sink client
        runCatching {
            MilinkRenderer.start(applicationContext) {
                mainHandler.post { CastMirrorActivity.launchIfNeeded(this@CastReceiverService) }
            }
        }.onFailure {
            Log.w(TAG, "MiLink 接收端启动失败，已跳过（其它投屏协议不受影响）: ${it.message}")
        }
        // 小米 MiPlay（妙播/米连）接收端：mDNS _mi-connect._udp + 8899 控制 + 反向 WFD，
        // 不依赖 Wi-Fi Direct，是小米「投屏」在无 P2P 设备上的局域网通道
        runCatching {
            MiplayReceiver.start(applicationContext) {
                mainHandler.post { CastMirrorActivity.launchIfNeeded(this@CastReceiverService) }
            }
        }.onFailure {
            Log.w(TAG, "MiPlay 接收端启动失败，已跳过（其它投屏协议不受影响）: ${it.message}")
        }
        // 乐播(Lelink v1)接收端：小米「投屏」内置乐播 SDK，非小米电视/盒子靠
        // mDNS _leboremote._tcp 与 UDP 25353 搜索被发现，镜像走 AES 加密的 H.264 帧流
        runCatching {
            LelinkReceiver.start(applicationContext) {
                mainHandler.post { CastMirrorActivity.launchIfNeeded(this@CastReceiverService) }
            }
        }.onFailure {
            Log.w(TAG, "乐播接收端启动失败，已跳过（其它投屏协议不受影响）: ${it.message}")
        }
        // 原生核心接管 AirPlay 时关闭 DlnaRenderer 的经典 AirPlay 路由与 mDNS。
        // DlnaRenderer.start 幂等（running 即返回），运行中从经典切到原生（组件刚装好）
        // 必须先停旧实例：否则经典 _airplay._tcp（同实例名、features=0x1、端口无配对握手）
        // 与原生通告周期互刷缓存，iPhone 时而看到设备却连不上。
        if (nativeStarted && DlnaRenderer.isClassicAirplayAdvertised()) {
            Log.i(TAG, "原生 AirPlay 接管：重建 DLNA，撤掉经典 _airplay._tcp 通告")
            DlnaRenderer.stop()
        }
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
        // 组件版本必须与 App 期望一致（Listener 方法签名随版本演进，旧 so + 新 App = JNI
        // NoSuchMethodError 崩溃循环）：未下载/版本不匹配一律走经典回退，等用户重下当前版
        if (CastAirPlayRuntimeManager.checkStatus() != CastAirPlayRuntimeManager.State.Ready) {
            Log.i(TAG, "投屏组件缺失或版本不匹配，原生 AirPlay 跳过（组件页可更新）")
            CastStatus.airplayNativeMissing = true
            return false
        }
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
        val airplayTxt = AirPlayNative.getAirPlayTxt().let(::withoutHevcFeatureIfUnsupported)
        val raopTxt = AirPlayNative.getRaopTxt().let(::withoutHevcFeatureIfUnsupported)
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
        CastStatus.airplayNativeMissing = false
        return true
    }

    /** 本机是否有 HEVC 解码器（决定 AirPlay TXT 是否通告 h265 镜像） */
    private val hevcDecoderAvailable: Boolean by lazy {
        runCatching {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
                !info.isEncoder && info.supportedTypes.any {
                    it.equals(MediaFormat.MIMETYPE_VIDEO_HEVC, ignoreCase = true)
                }
            }
        }.getOrDefault(false)
    }

    /**
     * 无 HEVC 解码器时撤掉 TXT 里的 h265 镜像位：原生核心默认置 features bit42
     * （0x400 SupportsScreenMultiCodec，uxplay -h265 同款），iPhone 据此发 HEVC 镜像流，
     * 本机解不了就是整场黑屏；清位后 iPhone 继续用 H.264。
     * TXT 由 Kotlin 侧通告，改 Map 即可（_airplay 的 features 与 _raop 的 ft）。
     */
    private fun withoutHevcFeatureIfUnsupported(txt: MutableMap<String, String>): Map<String, String> {
        if (hevcDecoderAvailable) return txt
        var result: Map<String, String> = txt
        for (key in arrayOf("features", "ft")) {
            val features = result[key] ?: continue
            val parts = features.split(',')
            if (parts.size != 2) continue
            val high = parts[1].removePrefix("0x").removePrefix("0X").toLongOrNull(16) ?: continue
            if (high and HEVC_FEATURE_BIT == 0L) continue
            Log.i(TAG, "无 HEVC 解码器：TXT $key 撤掉 h265 镜像位，AirPlay 继续用 H.264")
            result = result +
                (key to "${parts[0]},0x${(high and HEVC_FEATURE_BIT.inv()).toString(16).uppercase()}")
        }
        return result
    }

    /**
     * 投屏播放请求：构造临时频道写入 lastPlay，主线程拉起播放器
     * （与 MainActivity.handleDeepLink 的 Play 分支一致）。
     * AirPlay 视频推送（fromAirPlay）额外登记会话，scrub/rate 命令据此找到目标播放会话。
     */
    private fun handlePlayRequest(
        url: String,
        title: String,
        fromAirPlay: Boolean = false,
        startPositionSec: Float = 0f,
    ) {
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
            Configs.setChannelChangeScope(ChannelChangeSource.Auto)
            if (fromAirPlay) {
                CastAirPlayVideoSession.url = url
                if (startPositionSec > 0f) {
                    Log.i(TAG, "AirPlay 推送起始位置: $startPositionSec 秒（会话登记）")
                }
            } else {
                // 非 AirPlay 推送（DLNA/CastV2）接管播放器：作废 AirPlay 会话，
                // scrub/rate 不再误指当前不是 AirPlay 推送的内容
                CastAirPlayVideoSession.url = null
            }
            // 服务上下文启动 Activity 必须带 NEW_TASK
            startActivity(
                PlayerActivity.intent(this)
                    // 推流地址随 Intent 传给播放页（CastPlayBridge），播放页不必再读 SP 里的
                    // 上次播放——跨进程 SP 缓存重建时可能还是旧频道
                    .putExtra(PlayerActivity.EXTRA_CAST_PLAY_URL, url)
                    .putExtra(PlayerActivity.EXTRA_CAST_PLAY_TITLE, name)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    /**
     * AirPlay 播放控制（scrub/rate）转发：复用播放请求同一条跨进程通道
     * （Activity Intent，SINGLE_TOP 使已在前台的 PlayerActivity 走 onNewIntent 而不重建），
     * PlayerActivity 内经 PlayerCommandBridge 落到 VideoPlayerState 的 pause/play/seekTo。
     * 无活跃推送会话（iPhone 控制非本机推送的视频）记日志忽略。
     */
    private fun sendAirPlayCommand(command: String) {
        if (CastAirPlayVideoSession.url == null) {
            Log.i(TAG, "AirPlay 播放控制忽略（无活跃推送会话）: $command")
            return
        }
        Log.i(TAG, "AirPlay 播放控制: $command")
        startActivity(
            PlayerActivity.intent(this)
                .addFlags(
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP,
                )
                .putExtra(PlayerActivity.EXTRA_AIRPLAY_COMMAND, command),
        )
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

    /** 拆除全部接收组件（改名重建与服务销毁共用；不动前台通知与运行标记） */
    private fun teardownComponents() {
        LelinkReceiver.stop()
        MiplayReceiver.stop()
        MilinkRenderer.stop()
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
        DlnaRenderer.stop()
        if (nativeStarted) {
            nativeStarted = false
            runCatching { AirPlayNative.stop() }
                .onFailure { Log.e(TAG, "AirPlayNative.stop failed: ${it.message}", it) }
        }
    }

    override fun onDestroy() {
        DlnaRenderer.onPlayRequest = null
        teardownComponents()
        CastAirPlayVideoSession.url = null
        CastReceiver.markRunning(false)
        CastStatus.reset()
        super.onDestroy()
    }

    private companion object {
        const val TAG = "CastReceiverService"

        /** features 第二段的 bit42（SupportsScreenMultiCodec，h265 镜像） */
        const val HEVC_FEATURE_BIT = 0x400L
    }
}

/**
 * AirPlay 视频推送会话登记（主进程内存态）：scrub/rate 命令寻的与 EOS 判定。
 * handlePlayRequest 登记、退出播放器（CastReceiver.start）与服务销毁清空。
 */
internal object CastAirPlayVideoSession {
    private const val TAG = "CastReceiverService"

    /** 活跃的 AirPlay 视频推送会话（推送 URL；null = 无） */
    @Volatile
    var url: String? = null

    /**
     * 用户回到主界面（退出播放页/切台）时结束 AirPlay 视频推送会话：
     * 通知 libplay 走 EOS 流程（raop_handle_eos），iPhone 端随之正确收尾。
     * CastReceiver.start 的既有调用点（MainActivity.onResume）即「离开了播放页」信号。
     */
    fun endIfActive() {
        if (url == null) return
        url = null
        if (AirPlayNative.isLoaded()) {
            runCatching { AirPlayNative.notifyEos() }
                .onFailure { Log.e(TAG, "AirPlayNative.notifyEos failed: ${it.message}", it) }
        }
    }
}
