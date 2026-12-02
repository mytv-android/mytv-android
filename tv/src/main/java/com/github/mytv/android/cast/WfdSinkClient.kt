package com.github.mytv.android.cast

import com.github.mytv.core.data.utils.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

/**
 * WFD（Miracast）sink 客户端：接收端主动连手机（source）的 RTSP 端口，
 * 按 AOSP WifiDisplaySink 的 M1-M7 流程协商后收 RTP/MPEG-TS。
 *
 * 与 [MiracastSink] 的 P2P/RTSP 服务端模式互补：本类用于 MiLink `start(ip,port)`
 * 给出的局域网 WFD 源，不依赖 Wi-Fi Direct；媒体解包复用 [WfdTsDemux]，
 * ES 直投 [CastMirrorBus]。
 *
 * 仅支持 H.264/AAC、RTP/AVP/UDP（能力通告与 [MiracastSink] 一致）。
 */
internal class WfdSinkClient(
    private val onMirrorStart: () -> Unit,
    private val onSessionEnd: () -> Unit = {},
) : WfdEsSink {

    private val log = Logger.create(TAG)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val finished = AtomicBoolean(false)
    private val cseq = AtomicInteger(1)
    private val writeLock = Any()

    @Volatile private var active = false
    @Volatile private var socket: Socket? = null
    @Volatile private var rtpSocket: DatagramSocket? = null
    @Volatile private var rtcpSocket: DatagramSocket? = null
    @Volatile private var tsDemux: WfdTsDemux? = null
    @Volatile private var lastRtpAt = 0L
    @Volatile private var rtpPort = 0
    @Volatile private var rtcpPort = 0
    @Volatile private var playbackSession = "1"
    @Volatile private var setupCseq = -1
    @Volatile private var playCseq = -1
    private var sessionJob: Job? = null

    /** 连接 [sourceIp]:[sourcePort] 并异步跑完整个 WFD 会话；单实例单次使用 */
    fun connect(sourceIp: String, sourcePort: Int): Boolean {
        if (active) return false
        if (sourceIp.isBlank() || sourcePort !in 1..65535) {
            log.w("WFD 源地址非法: $sourceIp:$sourcePort")
            return false
        }
        active = true
        finished.set(false)
        sessionJob = scope.launch {
            try {
                runSession(sourceIp, sourcePort)
            } catch (t: Throwable) {
                log.w("WFD 会话异常结束: ${t.javaClass.simpleName}: ${t.message}")
            } finally {
                finish()
            }
        }
        return true
    }

    /** 幂等停止（关闭连接/RTP 口并通知渲染层收尾） */
    fun stop() {
        finish()
        sessionJob?.cancel()
        sessionJob = null
        scope.cancel()
    }

    private fun finish() {
        if (!finished.compareAndSet(false, true)) return
        active = false
        runCatching { socket?.close() }
        socket = null
        runCatching { rtpSocket?.close() }
        rtpSocket = null
        runCatching { rtcpSocket?.close() }
        rtcpSocket = null
        tsDemux = null
        CastMirrorBus.onVideoStop()
        CastMirrorBus.onAudioStop()
        runCatching { onSessionEnd() }
        log.i("WFD 会话结束")
    }

    // ------------------------------------------------------------------
    // RTSP：客户端方向（sink 连 source）
    // ------------------------------------------------------------------

    private fun runSession(sourceIp: String, sourcePort: Int) {
        val s = Socket()
        socket = s
        s.connect(InetSocketAddress(sourceIp, sourcePort), CONNECT_TIMEOUT_MS)
        s.soTimeout = RTSP_READ_TIMEOUT_MS
        s.tcpNoDelay = true
        lastRtpAt = System.currentTimeMillis()
        log.i("WFD 源已连接: $sourceIp:$sourcePort")
        val input = BufferedInputStream(s.getInputStream())
        val output = BufferedOutputStream(s.getOutputStream())
        sendRequest(output, "OPTIONS * RTSP/1.0", "Require: org.wfa.wfd1.0")
        log.i("M1 -> OPTIONS")
        while (active) {
            val msg = try {
                readMessage(input)
            } catch (_: SocketTimeoutException) {
                if (System.currentTimeMillis() - lastRtpAt < RTSP_IDLE_TIMEOUT_MS) continue else break
            } catch (_: Exception) {
                break
            } ?: break
            if (msg.isResponse) {
                if (!handleResponse(msg, output)) break
            } else {
                if (!handleRequest(msg, output)) break
            }
        }
    }

    /** 返回 false = 会话应结束 */
    private fun handleResponse(msg: RtspMessage, output: BufferedOutputStream): Boolean {
        val c = msg.cseq?.toIntOrNull() ?: -1
        if (msg.statusCode != 200) {
            log.w("RTSP 应答 ${msg.statusCode} cseq=$c")
            return c != setupCseq && c != playCseq
        }
        when (c) {
            setupCseq -> {
                val session = msg.headers["SESSION"]
                if (!session.isNullOrBlank()) playbackSession = session.substringBefore(';').trim()
                log.i("SETUP 应答: Session=$playbackSession Transport=${msg.headers["TRANSPORT"].orEmpty()}")
                sendPlay(output)
            }
            playCseq -> log.i("PLAY 应答: 开始接收 RTP")
            else -> log.d("RTSP 应答 200 cseq=$c")
        }
        return true
    }

    /** 处理 source 发来的请求（M3/M5/M7 及容错分支）；返回 false 表示会话结束 */
    private fun handleRequest(msg: RtspMessage, output: BufferedOutputStream): Boolean {
        val c = msg.cseq ?: "-"
        when (msg.method) {
            "OPTIONS" -> { // M3 -> M4
                log.i("M3 <- OPTIONS cseq=$c")
                sendResponse(output, c, headers = arrayOf("Public: ${WfdCaps.PUBLIC_METHODS}"))
            }
            "GET_PARAMETER" -> { // M5 -> M6
                log.i("M5 <- GET_PARAMETER [ ${oneline(msg.body)} ]")
                if (!ensureRtpSockets()) {
                    log.w("M6 失败：RTP 接收口不可用")
                    sendResponse(output, c, status = "RTSP/1.0 500 Internal Server Error")
                    return true
                }
                val body = m6Body(msg.body)
                sendResponse(output, c, body = body)
                log.i("M6 -> 200 OK ${body.count { it == ':' }} params")
            }
            "SET_PARAMETER" -> { // M7
                log.i("M7 <- SET_PARAMETER [ ${oneline(msg.body)} ]")
                val trigger = parseTrigger(msg.body)
                if (trigger.equals("SETUP", ignoreCase = true) && !sendSetup(output)) return false
                sendResponse(output, c)
                if (trigger.equals("TEARDOWN", ignoreCase = true)) {
                    log.i("M7 trigger=TEARDOWN -> 会话结束")
                    return false
                }
            }
            "SETUP" -> {
                // 标准 WFD 由 sink 发 SETUP；这里只做容错应答
                ensureRtpSockets()
                log.i("<- SETUP（source 主动，回本端端口）")
                sendResponse(
                    output,
                    c,
                    headers = arrayOf(
                        "Session: $playbackSession;timeout=60",
                        "Transport: RTP/AVP/UDP;unicast;client_port=$rtpPort-$rtcpPort;server_port=$rtpPort-$rtcpPort",
                    ),
                )
            }
            "PLAY" -> {
                log.i("<- PLAY")
                sendResponse(output, c, headers = arrayOf("Session: $playbackSession"))
            }
            "TEARDOWN" -> {
                log.i("<- TEARDOWN")
                sendResponse(output, c, headers = arrayOf("Session: $playbackSession"))
                return false
            }
            else -> {
                log.i("<- ${msg.method}（未特判，回 200）")
                sendResponse(output, c)
            }
        }
        return true
    }

    /** 发 SETUP（AOSP 同款占位 URI），随后启动 RTP 收流 */
    private fun sendSetup(output: BufferedOutputStream): Boolean {
        if (!ensureRtpSockets()) {
            log.w("SETUP 失败：RTP 接收口不可用")
            return false
        }
        setupCseq = sendRequest(
            output,
            "SETUP $PRESENTATION_URI RTSP/1.0",
            "Transport: RTP/AVP/UDP;unicast;client_port=$rtpPort-$rtcpPort",
        )
        log.i("-> SETUP client_port=$rtpPort-$rtcpPort cseq=$setupCseq")
        startRtpReceiver()
        return true
    }

    private fun sendPlay(output: BufferedOutputStream) {
        playCseq = sendRequest(output, "PLAY $PRESENTATION_URI RTSP/1.0", "Session: $playbackSession")
        log.i("-> PLAY session=$playbackSession cseq=$playCseq")
    }

    private fun sendRequest(output: BufferedOutputStream, requestLine: String, vararg headers: String): Int {
        val id = cseq.getAndIncrement()
        val sb = StringBuilder(256)
        sb.append(requestLine).append("\r\n")
        sb.append("CSeq: ").append(id).append("\r\n")
        for (h in headers) sb.append(h).append("\r\n")
        sb.append("User-Agent: mytv-android\r\n\r\n")
        writeLocked(output, sb.toString().toByteArray(Charsets.UTF_8))
        return id
    }

    private fun sendResponse(
        output: BufferedOutputStream,
        cseq: String,
        status: String = "RTSP/1.0 200 OK",
        headers: Array<String> = emptyArray(),
        body: String? = null,
    ) {
        val sb = StringBuilder(256)
        sb.append(status).append("\r\n")
        sb.append("CSeq: ").append(cseq).append("\r\n")
        val bodyBytes = body?.toByteArray(Charsets.UTF_8)
        if (bodyBytes != null) {
            sb.append("Content-Type: text/parameters\r\n")
            sb.append("Content-Length: ").append(bodyBytes.size).append("\r\n")
        }
        for (h in headers) sb.append(h).append("\r\n")
        sb.append("\r\n")
        writeLocked(output, sb.toString().toByteArray(Charsets.UTF_8), bodyBytes)
    }

    private fun writeLocked(output: BufferedOutputStream, head: ByteArray, body: ByteArray? = null) {
        synchronized(writeLock) {
            output.write(head)
            if (body != null) output.write(body)
            output.flush()
        }
    }

    /** M6 应答 body：AOSP 同款总是给全核心能力（源按此协商），UIBC 仅在被问到时给 none */
    private fun m6Body(requested: String): String {
        val lines = ArrayList<String>(6)
        lines.add("wfd_audio_codecs: ${WfdCaps.AUDIO_CODECS}")
        lines.add("wfd_video_formats: ${WfdCaps.VIDEO_FORMATS}")
        lines.add("wfd_client_rtp_ports: RTP/AVP/UDP;unicast $rtpPort 0 mode=play")
        lines.add("wfd_content_protection: none")
        if (requested.contains("wfd_uibc_capability", ignoreCase = true)) {
            lines.add("wfd_uibc_capability: none")
        }
        return lines.joinToString("\r\n") + "\r\n"
    }

    private fun parseTrigger(body: String): String? {
        for (raw in body.split("\r\n", "\n")) {
            val idx = raw.indexOf(':')
            if (idx <= 0) continue
            if (raw.substring(0, idx).trim().equals("wfd_trigger_method", ignoreCase = true)) {
                return raw.substring(idx + 1).trim()
            }
        }
        return null
    }

    private fun oneline(text: String): String =
        text.replace(Regex("[\r\n]+"), " ").trim().take(160)

    // ------------------------------------------------------------------
    // RTSP 报文读取（请求/应答共用）
    // ------------------------------------------------------------------

    private class RtspMessage(
        val isResponse: Boolean,
        val statusCode: Int,
        val method: String,
        val headers: Map<String, String>,
        val body: String,
    ) {
        val cseq: String? get() = headers["CSEQ"]
    }

    private fun readMessage(input: BufferedInputStream): RtspMessage? {
        val firstLine = readLine(input) ?: return null
        if (firstLine.isBlank()) return null
        val headers = HashMap<String, String>(12)
        var headerBytes = firstLine.length
        while (true) {
            val line = readLine(input) ?: return null
            if (line.isEmpty()) break
            headerBytes += line.length
            if (headerBytes > MAX_HEADER) return null
            val idx = line.indexOf(':')
            if (idx <= 0) continue
            headers[line.substring(0, idx).trim().uppercase()] = line.substring(idx + 1).trim()
        }
        val contentLength = headers["CONTENT-LENGTH"]?.toIntOrNull() ?: 0
        if (contentLength < 0 || contentLength > MAX_BODY) return null
        val bodyBytes = ByteArray(contentLength)
        var read = 0
        while (read < contentLength) {
            val n = input.read(bodyBytes, read, contentLength - read)
            if (n < 0) return null
            read += n
        }
        val body = if (contentLength > 0) String(bodyBytes, Charsets.UTF_8) else ""
        val first = firstLine.split(" ")
        val isResponse = first.getOrNull(0).orEmpty().startsWith("RTSP/")
        return RtspMessage(
            isResponse = isResponse,
            statusCode = if (isResponse) (first.getOrNull(1)?.toIntOrNull() ?: 0) else 0,
            method = if (isResponse) "" else first.getOrNull(0).orEmpty().uppercase(),
            headers = headers,
            body = body,
        )
    }

    /** 逐字节读一行（BufferedInputStream 已缓冲），避免一次 read 吞掉后续 RTSP 消息 */
    private fun readLine(input: BufferedInputStream): String? {
        val sb = StringBuilder(64)
        while (true) {
            val b = input.read()
            if (b < 0) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) return sb.toString()
            if (b != '\r'.code) sb.append(b.toChar())
            if (sb.length > MAX_HEADER) return null
        }
    }

    // ------------------------------------------------------------------
    // RTP 收流（复用 WfdTsDemux）
    // ------------------------------------------------------------------

    private fun ensureRtpSockets(): Boolean {
        if (rtpSocket != null) return true
        repeat(32) {
            val base = 20000 + (Random.nextInt(0, 20000) and 0xFFFE)
            val rtp = bindUdp(base) ?: return@repeat
            val rtcp = bindUdp(base + 1)
            if (rtcp == null) {
                rtp.close()
                return@repeat
            }
            rtpSocket = rtp
            rtcpSocket = rtcp
            rtpPort = base
            rtcpPort = base + 1
            log.i("RTP 接收口 :$rtpPort-$rtcpPort")
            return true
        }
        val rtp = bindUdp(0) ?: return false
        val rtcp = bindUdp(0)
        rtpSocket = rtp
        rtcpSocket = rtcp
        rtpPort = rtp.localPort
        rtcpPort = rtcp?.localPort ?: (rtpPort + 1)
        log.w("RTP 端口对分配失败，使用随机端口 :$rtpPort-$rtcpPort")
        return true
    }

    private fun bindUdp(port: Int): DatagramSocket? = runCatching {
        DatagramSocket(null).apply {
            reuseAddress = true
            bind(InetSocketAddress(port))
        }
    }.getOrNull()

    private fun startRtpReceiver() {
        if (tsDemux != null) return
        val rtp = rtpSocket ?: return
        tsDemux = WfdTsDemux(this, log)
        lastRtpAt = System.currentTimeMillis()
        scope.launch {
            val buf = ByteArray(65_507)
            val packet = DatagramPacket(buf, buf.size)
            while (isActive && active) {
                try {
                    packet.length = buf.size
                    rtp.receive(packet)
                } catch (_: Exception) {
                    break
                }
                lastRtpAt = System.currentTimeMillis()
                val range = WfdRtp.payloadRange(buf, packet.length) ?: continue
                tsDemux?.feed(buf, range.first, range.second)
            }
        }
        rtcpSocket?.let { rtcp ->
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
    }

    // ---- WfdEsSink 实现：直投 CastMirrorBus（渲染页按需拉起） ----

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

    private companion object {
        const val TAG = "WfdSinkClient"

        /** AOSP WifiDisplaySink 同款占位 URI；source 按 WFD 会话信息取自己的 presentation URL */
        const val PRESENTATION_URI = "rtsp://x.x.x.x:x/wfd1.0/streamid=0"

        const val CONNECT_TIMEOUT_MS = 8_000
        const val RTSP_READ_TIMEOUT_MS = 5_000
        const val RTSP_IDLE_TIMEOUT_MS = 30_000
        const val MAX_HEADER = 64 * 1024
        const val MAX_BODY = 256 * 1024
    }
}
