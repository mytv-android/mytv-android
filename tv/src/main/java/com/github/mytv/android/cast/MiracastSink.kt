package com.github.mytv.android.cast

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.wifi.WifiManager
import android.net.wifi.p2p.WifiP2pManager
import android.net.wifi.p2p.WifiP2pWfdInfo
import android.os.Build
import android.os.Looper
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import com.github.mytv.core.data.utils.Logger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicInteger

/**
 * Miracast（Wi-Fi Display，WFD）接收端。
 *
 * 能力探测链（[start] 同步快查 + IO 协程慢查，任一失败即 [stop] 自清理并留日志，
 * 功能整体不出现、不影响 DLNA/AirPlay）：
 * API>=28（[WifiP2pWfdInfo] 公开类）→ FEATURE_WIFI_DIRECT → 附近设备/定位权限已授
 * → Wi-Fi 已开；IO 协程内：设置 WFD IE（primary sink、session available、control port
 * [RTSP_PORT]、max throughput 50Mbps，以 ActionListener onSuccess 为准）→ createGroup
 * 自主 GO（GO 广播 WFD IE 供源发现）→ RTSP 服务端 accept 循环。
 *
 * WFD IE 的 hidden API 现实（2026-10 本机 SDK javap 实证）：
 * - API 28-32：framework 只有 hidden updateWfdInfo(Channel, WfdInfo, ActionListener)，
 *   反射调用（ROM 若列入 blocklist 则失败 → 降级不出现）；
 * - API 33+：改名 setWfdInfo（33/34 隐藏；35 起公开——android-35/36/36.1/37 stub 均
 *   javap 可见 public void setWfdInfo(...)），走编译期直连（直连不受 hiddenapi 反射
 *   限制；ROM 缺方法时 NoSuchMethodError 被 runCatching 吞掉降级）。
 *
 * RTSP（WFD M1-M7 最小集，原生 ServerSocket + 协程，严格 CRLF）：
 * M1 OPTIONS→源；M4 回源 OPTIONS（Public）；M6 回源 GET_PARAMETER（wfd_audio_codecs /
 * wfd_video_formats / wfd_client_rtp_ports / wfd_content_protection:none）；
 * M7 源 SET_PARAMETER（记 wfd_trigger_method）；随后标准 SETUP（RTP/AVP/UDP;unicast;
 * client_port=19000-19001，回 Session，此时起 RTP 收流）/ PLAY / TEARDOWN。
 * 协议交互每条一行日志（tag MiracastSink），便于真机排障。
 *
 * 收流：RTP(UDP) → MPEG-TS（PAT→PMT→H.264(0x1B)/AAC(0x0F)→PES→ES）。视频 Annex-B
 * 直出，等带内 SPS/PPS + IDR 到齐才 onVideoStart（WFD 源按规范在 IDR 前带内发参数集，
 * 故无需等码流外 csd）；音频按 ADTS 头推导 AudioSpecificConfig 后逐帧剥离 ADTS 头。
 * ES 喂 [CastMirrorBus] 渲染。
 *
 * 已知限制（能力通告与之自洽，源按通告协商）：
 * - 仅 RTP/AVP/UDP（源请求 TCP interleaved 时回 461 拒绝，会话失败而非半挂）；
 * - HDCP 不支持（wfd_content_protection: none，强制内容保护的源不会建立会话）；
 * - LPCM 音频未实现（wfd_audio_codecs 只通告 AAC；强制 LPCM 的源不选本 sink）；
 * - H.265(0x24) 未实现；RTP 乱序不重排；AAC >2 声道静音（通告仅立体声，无降混路径）。
 */
/** TS 解包结果出口（MiracastSink 实现，直投 CastMirrorBus） */
private interface EsSink {
    fun onVideoConfig(width: Int, height: Int, sps: ByteArray, pps: ByteArray)
    fun onVideoEs(data: ByteArray)
    fun onAudioAacConfig(sampleRate: Int, channels: Int, asc: ByteArray)
    fun onAudioAacFrame(data: ByteArray)
}

internal class MiracastSink(
    private val context: Context,
    private val onMirrorStart: () -> Unit,
) : EsSink {

    private val log = Logger.create(TAG)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // manager/channel/groupCreated 由 IO 协程写、stop()（主线程/服务线程）读，须可见
    @Volatile private var manager: WifiP2pManager? = null
    @Volatile private var channel: WifiP2pManager.Channel? = null
    @Volatile private var groupCreated = false

    @Volatile private var active = false
    @Volatile private var rtspServer: ServerSocket? = null
    @Volatile private var rtpSocket: DatagramSocket? = null
    @Volatile private var rtcpSocket: DatagramSocket? = null
    @Volatile private var lastRtpAt = 0L
    private var sessionJob: Job? = null
    // RTSP 会话线程 stopRtp 置空、RTP 收流线程读，须可见
    @Volatile private var tsDemux: TsDemux? = null

    private val rtspCSeq = AtomicInteger(1)

    // ------------------------------------------------------------------
    // 启停
    // ------------------------------------------------------------------

    /**
     * 记一次不可用：登记 [CastStatus]（投屏面板展示）并打日志。
     * 同一原因消息整个进程只记一次（服务随主界面启停反复调 start，全量记会刷屏），
     * 原因变化或成功起播后重新放开。
     */
    private fun unavailable(reason: CastStatus.MiracastReason, message: String) {
        CastStatus.miracastRunning = false
        CastStatus.miracastReason = reason
        if (lastSkipLog == message) return
        lastSkipLog = message
        log.i(message)
    }

    /** 同步快查（不阻塞）；通过后异步完成 WFD IE/建组/RTSP，慢查失败会自行 stop() */
    fun start(): Boolean {
        if (active) return true
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            unavailable(CastStatus.MiracastReason.NEED_API_28, "Miracast 需要 Android 9(API 28)+，当前 API ${Build.VERSION.SDK_INT}")
            return false
        }
        val m = context.applicationContext.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager
        if (m == null || !context.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI_DIRECT)) {
            unavailable(CastStatus.MiracastReason.NO_WIFI_DIRECT, "无 Wi-Fi Direct 能力（WIFI_P2P_SERVICE/FEATURE_WIFI_DIRECT 缺失）")
            return false
        }
        if (!nearbyPermissionGranted()) {
            unavailable(CastStatus.MiracastReason.NO_PERMISSION, "附近设备(定位)权限未授予，Miracast 跳过（设置→权限 可申请）")
            return false
        }
        if (!wifiRadioEnabled()) {
            unavailable(CastStatus.MiracastReason.WIFI_OFF, "Wi-Fi 未开启，Miracast 跳过")
            return false
        }
        active = true
        manager = m
        scope.launch { startInternal(m) }
        return true
    }

    /** 幂等停止：清 WFD IE、拆组、关 RTSP/RTP，通知渲染层收尾 */
    fun stop() {
        if (!active) return
        active = false
        val m = manager
        val c = channel
        // 先关 socket 让阻塞 IO 尽快退出，再清 WFD IE + 拆组（异步回调，结果仅记日志）
        runCatching { rtspServer?.close() }
        rtspServer = null
        runCatching { rtpSocket?.close() }
        rtpSocket = null
        runCatching { rtcpSocket?.close() }
        rtcpSocket = null
        if (m != null && c != null) {
            // 清 WFD IE：异步发车不等待（stop 可能在主线程被调，避免 runBlocking 卡 UI）
            runCatching {
                val info = WifiP2pWfdInfo()
                setWfdEnabledCompat(info, false)
                applyWfdInfoAsync(m, c, info)
            }
            if (groupCreated) {
                groupCreated = false
                runCatching { m.removeGroup(c, NoopActionListener(log)) }
                    .onFailure { log.w("removeGroup 调用失败: ${it.message}") }
            }
        }
        endStreams()
        scope.cancel()
        manager = null
        channel = null
        CastStatus.miracastRunning = false
        CastStatus.miracastReason = CastStatus.MiracastReason.NONE
        log.i("Miracast sink 已停止")
    }

    /** 慢查链：初始化 Channel → WFD IE → 自主建组 → RTSP 服务端 */
    private fun startInternal(m: WifiP2pManager) {
        val c = runCatching {
            m.initialize(context.applicationContext, Looper.getMainLooper()) {
                // ChannelListener.onChannelDisconnected（WFD 服务死亡/Wi-Fi 关）
                log.w("WifiP2p channel 断开")
                if (active) stop()
            }
        }.getOrElse {
            stop()
            unavailable(CastStatus.MiracastReason.INIT_FAILED, "WifiP2pManager.initialize 失败: ${it.message}")
            return
        }
        channel = c

        // 兜住 Throwable（NoSuchMethodError 这类 Error 也算）：探测失败必须降级为不可用，
        // 不能让异常逃出协程把整个进程带崩
        val info = runCatching { buildSinkWfdInfo() }.getOrElse {
            stop()
            unavailable(
                CastStatus.MiracastReason.WFD_IE_FAILED,
                "WFD IE 构造失败（${it.javaClass.simpleName}: ${it.message}），Miracast 不可用",
            )
            return
        }
        if (!applyWfdInfoBlocking(m, c, info)) {
            stop()
            unavailable(CastStatus.MiracastReason.WFD_IE_FAILED, "WFD IE 设置失败（hidden API 不可用或 HAL 拒绝），Miracast 不可用")
            return
        }
        log.i("WFD IE 已生效: deviceInfo=0x${Integer.toHexString(info.deviceInfo)} port=${info.controlPort}")

        if (!awaitAction("createGroup", 15_000) { l -> m.createGroup(c, l) }) {
            stop()
            unavailable(CastStatus.MiracastReason.GROUP_FAILED, "P2P 自主建组失败（可能被系统/其他 P2P 会话占用），Miracast 不可用")
            return
        }
        groupCreated = true
        runCatching { m.requestGroupInfo(c) { g -> logGroupInfo(g) } }

        val server = runCatching { ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(RTSP_PORT)) } }
            .getOrElse {
                stop()
                unavailable(CastStatus.MiracastReason.RTSP_PORT_BUSY, "RTSP 端口 ${RTSP_PORT} 绑定失败: ${it.message}")
                return
            }
        rtspServer = server
        CastStatus.miracastRunning = true
        CastStatus.miracastReason = CastStatus.MiracastReason.NONE
        lastSkipLog = null
        log.i("Miracast sink 就绪: RTSP=:${RTSP_PORT} RTP=:${RTP_PORT}-${RTCP_PORT}（等待源发现并连接）")
        scope.launch {
            while (isActive && active) {
                val socket = try { server.accept() } catch (_: Exception) { break }
                if (sessionJob?.isActive == true) {
                    log.w("RTSP 新连接被拒（已有活动会话）: ${socket.inetAddress?.hostAddress}")
                    runCatching { socket.close() }
                    continue
                }
                sessionJob = launch { runRtspSession(socket) }
            }
        }
    }

    // ------------------------------------------------------------------
    // 探测与 WifiP2p 操作
    // ------------------------------------------------------------------

    /** API 33+ 查 NEARBY_WIFI_DEVICES，以下查 ACCESS_FINE_LOCATION（P2P 操作的运行期权限） */
    private fun nearbyPermissionGranted(): Boolean {
        val ctx = context.applicationContext
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.NEARBY_WIFI_DEVICES) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
        }
    }

    @Suppress("DEPRECATION") // isWifiEnabled 33 起弃用，仍反映射频状态（P2P 依赖它）
    private fun wifiRadioEnabled(): Boolean = runCatching {
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        wifi?.isWifiEnabled == true
    }.getOrDefault(false)

    private fun buildSinkWfdInfo(): WifiP2pWfdInfo {
        val info = WifiP2pWfdInfo()
        setWfdEnabledCompat(info, true)
        info.setDeviceType(WifiP2pWfdInfo.DEVICE_TYPE_PRIMARY_SINK)
        info.setSessionAvailable(true)
        info.setControlPort(RTSP_PORT)
        info.setMaxThroughput(MAX_THROUGHPUT)
        return info
    }

    /**
     * WFD enabled 位：setEnabled 是 API 29 新增，API 28 只有 setWfdEnabled。
     * 直接调 setEnabled 在 Android 9 上抛 NoSuchMethodError（Error 不是 Exception），
     * 曾把 Miracast 探测的协程整个带崩；而 setWfdEnabled 又已被移出新版 SDK 的公开
     * API（android-36 的 jar 里只剩 setEnabled），所以 API 28 分支只能反射调用。
     */
    private fun setWfdEnabledCompat(info: WifiP2pWfdInfo, enabled: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            info.setEnabled(enabled)
        } else {
            runCatching {
                WifiP2pWfdInfo::class.java
                    .getMethod("setWfdEnabled", java.lang.Boolean.TYPE)
                    .invoke(info, enabled)
            }.onFailure { log.w("setWfdEnabled 调用失败: ${it.message}") }
        }
    }

    /**
     * 设置 WFD IE：API 33+ 编译期直连 setWfdInfo（33/34 隐藏、35+ 公开，直连不受
     * hiddenapi 反射限制）；API 28-32 反射 hidden updateWfdInfo。以 onSuccess 为准。
     */
    private fun applyWfdInfoBlocking(m: WifiP2pManager, c: WifiP2pManager.Channel, info: WifiP2pWfdInfo): Boolean {
        return awaitAction("setWfdInfo", 6_000) { l ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                setWfdInfoDirect(m, c, info, l)
            } else {
                val method = WifiP2pManager::class.java.getMethod(
                    "updateWfdInfo",
                    WifiP2pManager.Channel::class.java,
                    WifiP2pWfdInfo::class.java,
                    WifiP2pManager.ActionListener::class.java,
                )
                method.invoke(m, c, info, l)
            }
        }
    }

    /** 同 [applyWfdInfoBlocking] 但不等回调（stop 路径专用，避免主线程阻塞） */
    private fun applyWfdInfoAsync(m: WifiP2pManager, c: WifiP2pManager.Channel, info: WifiP2pWfdInfo) {
        runCatching {
            val listener = object : WifiP2pManager.ActionListener {
                override fun onSuccess() { log.d("WFD IE 已清除") }
                override fun onFailure(reason: Int) { log.w("WFD IE 清除失败 reason=" + reason) }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                setWfdInfoDirect(m, c, info, listener)
            } else {
                val method = WifiP2pManager::class.java.getMethod(
                    "updateWfdInfo",
                    WifiP2pManager.Channel::class.java,
                    WifiP2pWfdInfo::class.java,
                    WifiP2pManager.ActionListener::class.java,
                )
                method.invoke(m, c, info, listener)
            }
        }.onFailure { log.w("WFD IE 清理调用失败: " + it.message) }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun setWfdInfoDirect(
        m: WifiP2pManager,
        c: WifiP2pManager.Channel,
        info: WifiP2pWfdInfo,
        l: WifiP2pManager.ActionListener,
    ) {
        m.setWfdInfo(c, info, l)
    }

    /** 把同步调用包成 ActionListener 等待（调用失败/超时/onFailure 都返回 false） */
    private fun awaitAction(what: String, timeoutMs: Long, call: (WifiP2pManager.ActionListener) -> Unit): Boolean {
        val done = CompletableDeferred<Boolean>()
        val listener = object : WifiP2pManager.ActionListener {
            override fun onSuccess() { done.complete(true) }
            override fun onFailure(reason: Int) {
                log.w("${what} onFailure reason=${reason}(${reasonText(reason)})")
                done.complete(false)
            }
        }
        runCatching { call(listener) }
            .onFailure {
                log.w("${what} 调用失败: ${it.javaClass.simpleName}: ${it.message}")
                done.complete(false)
            }
        return runBlocking { withTimeoutOrNull(timeoutMs) { done.await() } } == true
    }

    private fun reasonText(reason: Int): String = when (reason) {
        WifiP2pManager.ERROR -> "INTERNAL_ERROR"
        WifiP2pManager.P2P_UNSUPPORTED -> "P2P_UNSUPPORTED"
        WifiP2pManager.BUSY -> "BUSY"
        WifiP2pManager.NO_SERVICE_REQUESTS -> "NO_SERVICE_REQUESTS"
        else -> "?"
    }

    /** ActionListener 空实现（removeGroup/stop 阶段不关心结果）；android.jar 中为接口，实现不带括号 */
    private class NoopActionListener(private val log: Logger) : WifiP2pManager.ActionListener {
        override fun onSuccess() { log.d("ok") }
        override fun onFailure(reason: Int) { log.w("onFailure reason=${reason}") }
    }

    private fun logGroupInfo(group: android.net.wifi.p2p.WifiP2pGroup?) {
        if (group == null) {
            log.i("P2P 组信息：无")
            return
        }
        val owner = group.owner
        // interface 是 Kotlin 关键字，作成员名须反引号转义
        val ip = groupInterfaceIp(group.`interface`)
        log.i("P2P GO 组就绪: iface=${group.`interface`} ip=${ip ?: "?"} clients=${group.clientList?.size ?: 0} owner=${owner?.deviceAddress}")
    }

    /** GO 组接口的 IPv4（p2p-wlan0-0 之类；仅用于日志，RTSP/RTP 都绑通配地址） */
    private fun groupInterfaceIp(ifaceName: String): String? = runCatching {
        NetworkInterface.getNetworkInterfaces()?.asSequence()
            ?.firstOrNull { it.name == ifaceName }
            ?.interfaceAddresses
            ?.firstOrNull { it.address is java.net.Inet4Address }
            ?.address?.hostAddress
    }.getOrNull()

    // ------------------------------------------------------------------
    // RTSP 会话（WFD M1-M7，原生 socket + 协程）
    // ------------------------------------------------------------------

    private class RtspRequest(
        val method: String,
        val uri: String,
        val headers: Map<String, String>,
        val body: String,
    )

    private fun runRtspSession(socket: Socket) {
        try {
            socket.soTimeout = RTSP_IDLE_TIMEOUT_MS
            val input = BufferedInputStream(socket.getInputStream())
            val output = BufferedOutputStream(socket.getOutputStream())
            log.i("RTSP 源已连接: ${socket.inetAddress?.hostAddress}")
            // M1：WFD 会话由 sink 发起（对照 AOSP WifiDisplaySink.sendM1）
            respond(output, "OPTIONS * RTSP/1.0", "CSeq: ${rtspCSeq.getAndIncrement()}", "Require: org.wfa.wfd1.0")
            log.i("M1 -> OPTIONS")
            while (active) {
                val request = try {
                    readRequest(input)
                } catch (_: SocketTimeoutException) {
                    // 无 RTSP 消息但 RTP 仍在流 → 视为活跃（部分源流期间只发 OPTIONS 心跳）
                    if (System.currentTimeMillis() - lastRtpAt < RTSP_IDLE_TIMEOUT_MS) continue else break
                } catch (_: Exception) {
                    break
                }
                if (!handleRequest(request, output)) break
            }
        } finally {
            runCatching { socket.close() }
            stopRtp()
            endStreams()
            log.i("RTSP 会话结束，资源已清理")
        }
    }

    /** 处理一条请求并应答；返回 false 表示会话应结束 */
    private fun handleRequest(req: RtspRequest, output: BufferedOutputStream): Boolean {
        val cseq = req.headers["CSEQ"] ?: "-"
        when (req.method) {
            "OPTIONS" -> { // M3 -> M4
                log.i("M3 <- OPTIONS cseq=${cseq}")
                respond(output, "RTSP/1.0 200 OK", "CSeq: ${cseq}", "Public: ${PUBLIC_METHODS}")
                log.i("M4 -> 200 OK (Public)")
            }
            "GET_PARAMETER" -> { // M5 -> M6
                log.i("M5 <- GET_PARAMETER [ ${oneline(req.body)} ]")
                val body = m6Body(req.body)
                respond(output, "RTSP/1.0 200 OK", "CSeq: ${cseq}", body = body)
                log.i("M6 -> 200 OK ${body.count { it == ':' }} params")
            }
            "SET_PARAMETER" -> { // M7
                log.i("M7 <- SET_PARAMETER [ ${oneline(req.body)} ]")
                val trigger = handleSetParameter(req.body)
                respond(output, "RTSP/1.0 200 OK", "CSeq: ${cseq}")
                if (trigger.equals("TEARDOWN", ignoreCase = true)) {
                    log.i("M7 trigger=TEARDOWN -> 会话结束")
                    return false
                }
            }
            "SETUP" -> {
                val transport = req.headers["TRANSPORT"].orEmpty()
                log.i("<- SETUP Transport=${transport}")
                if (transport.contains("interleaved", ignoreCase = true)) {
                    respond(output, "RTSP/1.0 461 Unsupported Transport", "CSeq: ${cseq}")
                    log.w("SETUP 拒绝：源要求 TCP interleaved（本实现仅 RTP/UDP）")
                    return false
                }
                if (!startRtpReceiver()) {
                    respond(output, "RTSP/1.0 500 Internal Server Error", "CSeq: ${cseq}")
                    log.w("SETUP 失败：RTP 接收口不可用")
                    return false
                }
                respond(
                    output,
                    "RTSP/1.0 200 OK", "CSeq: ${cseq}", "Session: ${SESSION_ID};timeout=60",
                    "Transport: RTP/AVP/UDP;unicast;client_port=${RTP_PORT}-${RTCP_PORT};server_port=${RTP_PORT}-${RTCP_PORT}",
                )
                log.i("-> 200 OK Transport=UDP client_port=${RTP_PORT}-${RTCP_PORT}")
            }
            "PLAY" -> {
                log.i("<- PLAY")
                respond(output, "RTSP/1.0 200 OK", "CSeq: ${cseq}", "Session: ${SESSION_ID}")
                log.i("-> 200 OK")
            }
            "PAUSE" -> respond(output, "RTSP/1.0 200 OK", "CSeq: ${cseq}", "Session: ${SESSION_ID}")
            "TEARDOWN" -> {
                log.i("<- TEARDOWN")
                respond(output, "RTSP/1.0 200 OK", "CSeq: ${cseq}", "Session: ${SESSION_ID}")
                return false
            }
            else -> {
                log.i("<- ${req.method}（未特判，回 200）")
                respond(output, "RTSP/1.0 200 OK", "CSeq: ${cseq}")
            }
        }
        return true
    }

    private fun oneline(text: String): String =
        text.replace(Regex("[\r\n]+"), " ").trim().take(160)

    /** 解析 M7 SET_PARAMETER body，返回 wfd_trigger_method 值（无则 null） */
    private fun handleSetParameter(body: String): String? {
        var trigger: String? = null
        for (raw in body.split("\r\n", "\n")) {
            val idx = raw.indexOf(':')
            if (idx <= 0) continue
            val name = raw.substring(0, idx).trim().lowercase()
            val value = raw.substring(idx + 1).trim()
            when (name) {
                "wfd_trigger_method" -> trigger = value
                "wfd_client_rtp_ports" -> log.i("M7 参数 wfd_client_rtp_ports=${value}")
                "wfd_presentation_url" -> log.i("M7 参数 wfd_presentation_url=${value}")
                else -> Unit
            }
        }
        return trigger
    }

    /** M6 应答 body：按 M5 请求的参数名逐条给值（未指明则给全部主项） */
    private fun m6Body(requested: String): String {
        val want = requested.split("\r\n", "\n")
            .map { it.trim().lowercase() }
            .filterTo(HashSet()) { it.isNotEmpty() }
        val lines = ArrayList<String>(6)
        fun add(name: String, value: String) {
            if (want.isEmpty() || name in want) lines.add("${name}: ${value}")
        }
        add("wfd_audio_codecs", AUDIO_CODECS)
        add("wfd_video_formats", VIDEO_FORMATS)
        add("wfd_client_rtp_ports", "RTP/AVP/UDP;unicast ${RTP_PORT} 0 mode=play")
        add("wfd_content_protection", "none")
        if ("wfd_uibc_capability" in want) lines.add("wfd_uibc_capability: none")
        return lines.joinToString("\r\n") + "\r\n"
    }

    /** 写一条 RTSP 应答（严格 CRLF；有 body 时带 Content-Type/Content-Length） */
    private fun respond(output: BufferedOutputStream, vararg headLines: String, body: String? = null) {
        val sb = StringBuilder(256)
        for (line in headLines) sb.append(line).append("\r\n")
        val bodyBytes = body?.toByteArray(Charsets.UTF_8)
        if (bodyBytes != null) {
            sb.append("Content-Type: text/parameters\r\n")
            sb.append("Content-Length: ").append(bodyBytes.size).append("\r\n")
        }
        sb.append("\r\n")
        output.write(sb.toString().toByteArray(Charsets.UTF_8))
        if (bodyBytes != null) output.write(bodyBytes)
        output.flush()
    }

    /** 阻塞读一条完整 RTSP 请求（头到 CRLFCRLF，再按 Content-Length 收 body） */
    private fun readRequest(input: BufferedInputStream): RtspRequest {
        val buf = ByteArrayOutputStream(1024)
        val chunk = ByteArray(2048)
        var headerEnd = -1
        while (headerEnd < 0) {
            val n = input.read(chunk)
            if (n < 0) throw java.io.IOException("RTSP EOF")
            buf.write(chunk, 0, n)
            val bytes = buf.toByteArray()
            headerEnd = indexOf(bytes, CRLFCRLF)
            if (headerEnd < 0 && buf.size() > 16 * 1024) throw java.io.IOException("RTSP header too large")
        }
        var bytes = buf.toByteArray()
        val headerText = String(bytes, 0, headerEnd, Charsets.UTF_8)
        val lines = headerText.split("\r\n")
        val first = lines.firstOrNull().orEmpty().split(" ")
        val headers = HashMap<String, String>(12)
        for (line in lines.drop(1)) {
            val idx = line.indexOf(':')
            if (idx <= 0) continue
            headers[line.substring(0, idx).trim().uppercase()] = line.substring(idx + 1).trim()
        }
        val contentLength = headers["CONTENT-LENGTH"]?.toIntOrNull() ?: 0
        if (contentLength < 0 || contentLength > 256 * 1024) throw java.io.IOException("RTSP body too large")
        val total = headerEnd + 4 + contentLength
        while (bytes.size < total) {
            val n = input.read(chunk)
            if (n < 0) throw java.io.IOException("RTSP EOF in body")
            buf.write(chunk, 0, n)
            bytes = buf.toByteArray()
        }
        val body = if (contentLength > 0) String(bytes, headerEnd + 4, contentLength, Charsets.UTF_8) else ""
        return RtspRequest(
            method = first.getOrNull(0).orEmpty().uppercase(),
            uri = first.getOrNull(1).orEmpty(),
            headers = headers,
            body = body,
        )
    }

    private fun indexOf(data: ByteArray, pattern: ByteArray): Int {
        outer@ for (i in 0..data.size - pattern.size) {
            for (j in pattern.indices) {
                if (data[i + j] != pattern[j]) continue@outer
            }
            return i
        }
        return -1
    }

    // ------------------------------------------------------------------
    // RTP 收流（RTP/AVP/UDP；RTCP 仅绑定排空，避免对端 ICMP 干扰）
    // ------------------------------------------------------------------

    /** 返回 false = RTP 接收口不可用（SETUP 应回 500 而非谎报 200） */
    private fun startRtpReceiver(): Boolean {
        if (rtpSocket != null) return true
        val video = runCatching {
            DatagramSocket(null).apply { reuseAddress = true; bind(InetSocketAddress(RTP_PORT)) }
        }.getOrElse {
            log.w("RTP 端口 ${RTP_PORT} 绑定失败: ${it.message}")
            return false
        }
        val rtcp = runCatching {
            DatagramSocket(null).apply { reuseAddress = true; bind(InetSocketAddress(RTCP_PORT)) }
        }.getOrNull()
        rtpSocket = video
        rtcpSocket = rtcp
        tsDemux = TsDemux()
        log.i("RTP 收流启动 :${RTP_PORT}-${RTCP_PORT}")
        scope.launch {
            val buf = ByteArray(65_507)
            val packet = DatagramPacket(buf, buf.size)
            while (isActive && active) {
                try {
                    packet.length = buf.size
                    video.receive(packet)
                } catch (_: Exception) {
                    break
                }
                lastRtpAt = System.currentTimeMillis()
                val range = rtpPayloadRange(buf, packet.length) ?: continue
                tsDemux?.feed(buf, range.first, range.second)
            }
        }
        if (rtcp != null) {
            scope.launch {
                val buf = ByteArray(2048)
                val packet = DatagramPacket(buf, buf.size)
                while (isActive && active) {
                    try {
                        packet.length = buf.size
                        rtcp.receive(packet)
                    } catch (_: Exception) {
                        break
                    }
                }
            }
        }
        return true
    }

    private fun stopRtp() {
        runCatching { rtpSocket?.close() }
        rtpSocket = null
        runCatching { rtcpSocket?.close() }
        rtcpSocket = null
        tsDemux = null
    }

    /** 会话级收尾：通知渲染层两条流都停（幂等） */
    private fun endStreams() {
        CastMirrorBus.onVideoStop()
        CastMirrorBus.onAudioStop()
    }

    /**
     * RTP 头剥离：返回 TS 数据 [offset, length)。动态 PT 的强校验靠 TS 同步字节 0x47；
     * 对端不发 RTP 头（裸 UDP TS）时按 188 对齐识别。
     */
    private fun rtpPayloadRange(b: ByteArray, len: Int): Pair<Int, Int>? {
        if (len >= 12 && (b[0].toInt() and 0xC0) == 0x80) { // RTP v2
            var off = 12 + 4 * (b[0].toInt() and 0x0F) // CSRC
            if ((b[0].toInt() and 0x10) != 0) { // extension
                if (off + 4 > len) return null
                val extLen = ((b[off + 2].toInt() and 0xFF) shl 8) or (b[off + 3].toInt() and 0xFF)
                off += 4 + 4 * extLen
            }
            var length = len
            if ((b[1].toInt() and 0x20) != 0) length -= b[length - 1].toInt() and 0xFF // padding
            if (off + TS_PACKET > length) return null
            if (b[off] != TS_SYNC.toByte()) return null
            return off to length - off
        }
        if (len >= TS_PACKET && b[0] == TS_SYNC.toByte() && len % TS_PACKET == 0) return 0 to len
        return null
    }

    // ---- EsSink 实现：直投 CastMirrorBus（渲染页按需拉起） ----

    override fun onVideoConfig(width: Int, height: Int, sps: ByteArray, pps: ByteArray) {
        log.i("视频参数集就绪 ${width}x${height}，起播")
        CastMirrorBus.onVideoStart(width, height, sps, pps, /* isH265 = */ false)
        runCatching { onMirrorStart() }.onFailure { log.w("onMirrorStart 回调失败: ${it.message}") }
    }

    override fun onVideoEs(data: ByteArray) {
        CastMirrorBus.onVideoData(data, /* ptsUs = */ 0L)
    }

    override fun onAudioAacConfig(sampleRate: Int, channels: Int, asc: ByteArray) {
        log.i("AAC 音频 ${sampleRate}Hz ${channels}ch asc=0x${hex(asc)}")
        CastMirrorBus.onAudioAacStart(sampleRate, channels, asc)
    }

    override fun onAudioAacFrame(data: ByteArray) {
        CastMirrorBus.onAudioData(data, 0)
    }

    private fun hex(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            sb.append("0123456789abcdef"[v shr 4]).append("0123456789abcdef"[v and 0xF])
        }
        return sb.toString()
    }

    // ------------------------------------------------------------------
    // MPEG-TS 解包（PAT → PMT → H.264/AAC PES → ES）
    // ------------------------------------------------------------------

    /** PES 重组缓冲：一个 access unit 的字节流（Video ES 即 Annex-B，帧起=PES 起） */
    private class PesBuffer {
        private var buf: ByteArrayOutputStream? = null
        val isNotEmpty: Boolean get() = buf != null
        fun reset() { buf = ByteArrayOutputStream(8192) }
        fun append(p: ByteArray, from: Int, to: Int) { buf?.write(p, from, to - from) }
        fun take(): ByteArray? {
            val b = buf ?: return null
            buf = null
            return if (b.size() > 0) b.toByteArray() else null
        }
    }

    /**
     * TS → ES 状态机：视频等带内 SPS/PPS + IDR 齐才放行（WFD 源按规范在 IDR 前带内
     * 发参数集，无需码流外 csd；MediaCodec csd-0/csd-1 用提取到的参数集）；
     * 音频按首个 ADTS 头推导 ASC 后逐帧剥头。无 PTS 重排（镜像流近实时）。
     */
    private inner class TsDemux {
        private var pmtPid = -1
        private var videoPid = -1
        private var audioPid = -1
        private var pmtLogged = false
        private var hevcLogged = false
        private var adtsWarned = false
        private var videoStarted = false
        private var audioStarted = false
        private var sps: ByteArray? = null
        private var pps: ByteArray? = null
        private val videoPes = PesBuffer()
        private val audioPes = PesBuffer()

        fun feed(data: ByteArray, off: Int, len: Int) {
            var pos = off
            val end = off + len
            while (pos + TS_PACKET <= end) {
                if (data[pos] != TS_SYNC.toByte()) {
                    pos = resync(data, pos + 1, end - TS_PACKET)
                    if (pos < 0) return
                    continue
                }
                handlePacket(data, pos)
                pos += TS_PACKET
            }
        }

        private fun resync(data: ByteArray, from: Int, limit: Int): Int {
            var i = from
            while (i <= limit) {
                if (data[i] == TS_SYNC.toByte()) return i
                i++
            }
            return -1
        }

        private fun handlePacket(p: ByteArray, start: Int) {
            val b1 = p[start + 1].toInt() and 0xFF
            val pid = ((b1 and 0x1F) shl 8) or (p[start + 2].toInt() and 0xFF)
            val pusi = (b1 and 0x40) != 0
            val afc = (p[start + 3].toInt() shr 4) and 0x3
            var payload = start + 4
            if (afc and 0x2 != 0) { // adaptation field
                val afLen = p[start + 4].toInt() and 0xFF
                payload = start + 5 + afLen
                if (payload >= start + TS_PACKET) return // 全 stuffing
            }
            if (afc and 0x1 == 0) return // 无 payload
            when (pid) {
                PAT_PID -> if (pusi) parsePat(p, payload)
                pmtPid -> if (pusi) parsePmt(p, payload)
                videoPid -> pesPacket(p, payload, start + TS_PACKET, pusi, videoPes, true)
                audioPid -> pesPacket(p, payload, start + TS_PACKET, pusi, audioPes, false)
            }
        }

        private fun parsePat(p: ByteArray, payloadStart: Int) {
            runCatching {
                var i = payloadStart + 1 + (p[payloadStart].toInt() and 0xFF) // 跳 pointer_field
                if (p[i].toInt() != 0x00) return // table_id != PAT
                val sectionLen = ((p[i + 1].toInt() and 0x0F) shl 8) or (p[i + 2].toInt() and 0xFF)
                val end = i + 3 + sectionLen - 4 // 去 CRC32
                var j = i + 8 // 表头(3)+TSID(2)+version(1)+sec(1)+last(1)
                while (j + 4 <= end) {
                    val program = ((p[j].toInt() and 0xFF) shl 8) or (p[j + 1].toInt() and 0xFF)
                    val pid = ((p[j + 2].toInt() and 0x1F) shl 8) or (p[j + 3].toInt() and 0xFF)
                    if (program != 0 && pmtPid < 0) {
                        pmtPid = pid
                        log.d("PAT: program ${program} -> PMT pid 0x${Integer.toHexString(pid)}")
                    }
                    j += 4
                }
            }
        }

        private fun parsePmt(p: ByteArray, payloadStart: Int) {
            runCatching {
                var i = payloadStart + 1 + (p[payloadStart].toInt() and 0xFF)
                if (p[i].toInt() != 0x02) return // table_id != PMT
                val sectionLen = ((p[i + 1].toInt() and 0x0F) shl 8) or (p[i + 2].toInt() and 0xFF)
                val end = i + 3 + sectionLen - 4
                val programInfoLen = ((p[i + 10].toInt() and 0x0F) shl 8) or (p[i + 11].toInt() and 0xFF)
                var j = i + 12 + programInfoLen
                while (j + 5 <= end) {
                    val streamType = p[j].toInt() and 0xFF
                    val esPid = ((p[j + 1].toInt() and 0x1F) shl 8) or (p[j + 2].toInt() and 0xFF)
                    val esInfoLen = ((p[j + 3].toInt() and 0x03) shl 8) or (p[j + 4].toInt() and 0xFF)
                    when (streamType) {
                        STREAM_H264 -> if (videoPid < 0) videoPid = esPid
                        STREAM_AAC -> if (audioPid < 0) audioPid = esPid
                        STREAM_HEVC -> if (!hevcLogged) {
                            hevcLogged = true
                            log.w("源为 H.265(HEVC) 视频流，本实现仅支持 H.264，视频不可用")
                        }
                    }
                    j += 5 + esInfoLen
                }
                if (!pmtLogged && videoPid >= 0) {
                    pmtLogged = true
                    log.i("PMT: H.264 pid=0x${Integer.toHexString(videoPid)}" +
                        (if (audioPid >= 0) " AAC pid=0x${Integer.toHexString(audioPid)}" else "（无 AAC 音频）"))
                }
            }
        }

        private fun pesPacket(p: ByteArray, payloadStart: Int, packetEnd: Int, pusi: Boolean, buffer: PesBuffer, isVideo: Boolean) {
            if (pusi) {
                if (buffer.isNotEmpty) flushPes(buffer, isVideo)
                // PES 头：00 00 01 SID len(2) flags(2) hdrLen(1)
                if (packetEnd - payloadStart < 9) return
                if (p[payloadStart].toInt() != 0 || p[payloadStart + 1].toInt() != 0 || p[payloadStart + 2].toInt() != 1) return
                val hdrLen = p[payloadStart + 8].toInt() and 0xFF
                val dataStart = payloadStart + 9 + hdrLen
                if (dataStart > packetEnd) return
                buffer.reset()
                buffer.append(p, dataStart, packetEnd)
            } else {
                buffer.append(p, payloadStart, packetEnd)
            }
        }

        private fun flushPes(buffer: PesBuffer, isVideo: Boolean) {
            val es = buffer.take() ?: return
            if (isVideo) videoEs(es) else audioEs(es)
        }

        private fun videoEs(chunk: ByteArray) {
            if (!videoStarted) {
                scanParameterSets(chunk)
                val s = sps
                val q = pps
                if (s == null || q == null || !hasIdr(chunk)) return // 等参数集 + IDR 齐再起播
                videoStarted = true
                val dims = parseSpsSize(s)
                onVideoConfig(dims?.first ?: 1280, dims?.second ?: 720, s, q)
            }
            onVideoEs(chunk)
        }

        /** 扫描带内参数集（NAL 7=SPS/8=PPS），统一存 4 字节起始码版本（MediaCodec csd 约定） */
        private fun scanParameterSets(chunk: ByteArray) {
            val n = chunk.size
            var i = 0
            while (i + 5 <= n) {
                if (chunk[i] == 0.toByte() && chunk[i + 1] == 0.toByte() && chunk[i + 2] == 1.toByte()) {
                    val nalType = chunk[i + 3].toInt() and 0x1F
                    var next = n
                    var j = i + 3
                    while (j + 3 <= n) {
                        if (chunk[j] == 0.toByte() && chunk[j + 1] == 0.toByte() && chunk[j + 2] == 1.toByte()) {
                            next = j; break
                        }
                        j++
                    }
                    if (nalType == 7 || nalType == 8) {
                        var end = next
                        // 吞掉本 NAL 与下一 4 字节起始码之间的前导 0
                        while (end > i + 4 && chunk[end - 1] == 0.toByte()) end--
                        val bodyLen = end - (i + 3)
                        val nal = ByteArray(4 + bodyLen)
                        nal[0] = 0; nal[1] = 0; nal[2] = 0; nal[3] = 1
                        System.arraycopy(chunk, i + 3, nal, 4, bodyLen)
                        if (nalType == 7) sps = nal else pps = nal
                    }
                    i = next
                } else {
                    i++
                }
            }
        }

        private fun hasIdr(chunk: ByteArray): Boolean {
            val n = chunk.size
            var i = 0
            while (i + 5 <= n) {
                if (chunk[i] == 0.toByte() && chunk[i + 1] == 0.toByte() && chunk[i + 2] == 1.toByte()) {
                    if ((chunk[i + 3].toInt() and 0x1F) == 5) return true
                    i += 3
                } else {
                    i++
                }
            }
            return false
        }

        private fun audioEs(chunk: ByteArray) {
            if (!audioStarted) {
                val adts = findAdts(chunk)
                if (adts == null) {
                    if (!adtsWarned) {
                        adtsWarned = true
                        log.w("音频 PES 非 ADTS AAC（LPCM 等未实现），音频跳过")
                    }
                    return
                }
                val (profile, freqIdx, channels) = adts
                if (freqIdx >= AAC_RATES.size || channels == 0 || channels == 7) {
                    adtsWarned = true
                    log.w("ADTS 频率/声道非法（freqIdx=${freqIdx} ch=${channels}），音频跳过")
                    return
                }
                audioStarted = true
                // ADTS profile 字段 +1 = audioObjectType（1=LC -> 2）；GASpecific 3 bit 全 0
                val ascValue = ((profile + 1) shl 11) or (freqIdx shl 7) or (channels shl 3)
                onAudioAacConfig(AAC_RATES[freqIdx], channels, byteArrayOf((ascValue shr 8).toByte(), ascValue.toByte()))
            }
            feedAdtsFrames(chunk)
        }

        private fun findAdts(chunk: ByteArray): Triple<Int, Int, Int>? {
            val n = chunk.size
            var i = 0
            while (i + 7 <= n) {
                if (chunk[i] == 0xFF.toByte() && (chunk[i + 1].toInt() and 0xF6) == 0xF0) {
                    // profile 在 ADTS 第 3 字节（i+2）高 2 位；i+1 是同步字+ID/layer，恒为 0xFx
                    val profile = (chunk[i + 2].toInt() shr 6) and 0x3
                    val freqIdx = (chunk[i + 2].toInt() shr 2) and 0xF
                    val channels = ((chunk[i + 2].toInt() and 0x1) shl 2) or ((chunk[i + 3].toInt() shr 6) and 0x3)
                    return Triple(profile, freqIdx, channels)
                }
                i++
            }
            return null
        }

        private fun feedAdtsFrames(chunk: ByteArray) {
            val n = chunk.size
            var i = 0
            while (i + 7 <= n) {
                if (chunk[i] != 0xFF.toByte() || (chunk[i + 1].toInt() and 0xF6) != 0xF0) {
                    i++
                    continue
                }
                val frameLen = ((chunk[i + 3].toInt() and 0x3) shl 11) or
                    ((chunk[i + 4].toInt() and 0xFF) shl 3) or
                    ((chunk[i + 5].toInt() and 0xFF) shr 5)
                val hdrLen = if ((chunk[i + 1].toInt() and 0x1) == 1) 7 else 9 // protection_absent
                if (frameLen <= hdrLen || i + frameLen > n) break // 残帧/截断，丢弃
                onAudioAacFrame(chunk.copyOfRange(i + hdrLen, i + frameLen))
                i += frameLen
            }
        }

        /** 从带起始码的 SPS 解析像素尺寸；失败返回 null（调用方用名义尺寸，csd 仍真实） */
        private fun parseSpsSize(spsWithStartCode: ByteArray): Pair<Int, Int>? = runCatching {
            val body = spsWithStartCode.copyOfRange(4, spsWithStartCode.size)
            // 去 emulation prevention（00 00 03 -> 00 00）
            val rbsp = ByteArray(body.size)
            var o = 0
            var i = 0
            while (i < body.size) {
                if (i + 2 < body.size && body[i] == 0.toByte() && body[i + 1] == 0.toByte() && body[i + 2] == 3.toByte()) {
                    rbsp[o++] = 0; rbsp[o++] = 0; i += 3
                } else {
                    rbsp[o++] = body[i]; i++
                }
            }
            val bits = BitReader(rbsp.copyOf(o))
            val profile = bits.u(8)
            bits.u(8) // constraint flags + reserved
            bits.u(8) // level_idc
            bits.ue() // seq_parameter_set_id
            var chromaFormat = 1 // 未指明时默认 4:2:0
            if (profile in HIGH_PROFILES) {
                chromaFormat = bits.ue()
                if (chromaFormat == 3) bits.u(1) // separate_colour_plane
                bits.ue() // bit_depth_luma_minus8
                bits.ue() // bit_depth_chroma_minus8
                bits.u(1) // qpprime_y_zero_transform_bypass
                if (bits.u(1) != 0) return@runCatching null // scaling list 不解析（罕见）
            }
            bits.ue() // log2_max_frame_num_minus4
            when (bits.ue()) { // pic_order_cnt_type
                0 -> bits.ue()
                1 -> { bits.u(1); bits.se(); bits.se() }
            }
            bits.ue() // max_num_ref_frames
            bits.u(1) // gaps_in_frame_num_value_allowed
            val widthMbs = bits.ue() + 1
            val heightMapUnits = bits.ue() + 1
            val frameMbsOnly = bits.u(1)
            if (frameMbsOnly == 0) bits.u(1) // mb_adaptive_frame_field
            bits.u(1) // direct_8x8_inference
            var cropL = 0; var cropR = 0; var cropT = 0; var cropB = 0
            if (bits.u(1) == 1) { cropL = bits.ue(); cropR = bits.ue(); cropT = bits.ue(); cropB = bits.ue() }
            var width = widthMbs * 16
            var height = heightMapUnits * 16 * (2 - frameMbsOnly)
            // crop unit：4:2:0 ->(2,2)；4:2:2 ->(2,1)；4:4:4/mono ->(1,1)
            val cropX = if (chromaFormat == 0 || chromaFormat == 3) 1 else 2
            val cropY = if (chromaFormat == 1) 2 else 1
            width -= (cropL + cropR) * cropX
            height -= (cropT + cropB) * cropY
            if (width <= 0 || height <= 0) null else Pair(width, height)
        }.getOrNull()
    }

    /** H.264 RBSP 位读取（ue/se 带截断保护） */
    private class BitReader(private val data: ByteArray) {
        private var pos = 0
        fun u(n: Int): Int {
            var value = 0
            repeat(n) { value = (value shl 1) or readBit() }
            return value
        }
        private fun readBit(): Int {
            if (pos >= data.size * 8) return 0
            val bit = (data[pos / 8].toInt() shr (7 - pos % 8)) and 1
            pos++
            return bit
        }
        fun ue(): Int {
            var zeros = 0
            while (readBit() == 0 && zeros < 32) zeros++
            return (1 shl zeros) - 1 + u(zeros)
        }
        fun se(): Int {
            val k = ue()
            return if (k % 2 == 0) -(k / 2) else (k + 1) / 2
        }
    }

    private companion object {
        const val TAG = "MiracastSink"

        /** 最近一次已记日志的跳过原因（进程级去重，成功起播后复位） */
        @Volatile private var lastSkipLog: String? = null

        /** WFD 默认 RTSP 控制端口（WfdInfo controlPort 同值） */
        const val RTSP_PORT = 7236
        const val RTP_PORT = 19000
        const val RTCP_PORT = 19001

        /** WfdInfo maxThroughput（Mbps，sink 解码能力名义值） */
        const val MAX_THROUGHPUT = 50

        const val SESSION_ID = "1"

        /** RTSP 读超时：超时且期间无 RTP 流量即判会话结束 */
        private const val RTSP_IDLE_TIMEOUT_MS = 30_000

        private const val PUBLIC_METHODS = "org.wfa.wfd1.0, GET_PARAMETER, SET_PARAMETER"

        /** 能力通告（M6）：AAC-LC 48k/44.1k 常见码率；不含 LPCM（未实现，见头注限制） */
        private const val AUDIO_CODECS = "AAC 00000001 00000001 00000001 0000000000E7BE00"

        /**
         * 能力通告（M6）：CEA 掩码 0x70E1 = 640x480p60 + 720p30/50/60 + 1080p24/25/30
         * （不含 1080p50/60，避免弱盒子被源选满帧率压垮）；H.264 CBP；VESA/HH 不支持。
         */
        private const val VIDEO_FORMATS =
            "000070E1 00000000 00000000 00000001 00000000 00000000 00000000 00000000 00000000 00"

        private const val PAT_PID = 0
        private const val STREAM_H264 = 0x1B
        private const val STREAM_HEVC = 0x24
        private const val STREAM_AAC = 0x0F
        private const val TS_PACKET = 188
        private const val TS_SYNC = 0x47

        private val CRLFCRLF = byteArrayOf(0x0D, 0x0A, 0x0D, 0x0A)

        private val AAC_RATES = intArrayOf(
            96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000, 7350,
        )

        /** 需解析 chroma_format_idc 等扩展字段的 profile_idc（ITU-T H.264 7.3.2.1.1） */
        private val HIGH_PROFILES = intArrayOf(100, 110, 122, 244, 44, 83, 86, 118, 128, 138, 139, 134, 135)
    }
}
