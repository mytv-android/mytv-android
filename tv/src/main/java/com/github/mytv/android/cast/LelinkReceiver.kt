package com.github.mytv.android.cast

import android.content.Context
import com.github.mytv.core.data.utils.Logger
import com.github.mytv.core.data.utils.SP
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketAddress
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * 乐播（Lelink v1 / HappyCast）镜像接收端。
 *
 * 小米「投屏」（com.milink.service）内置乐播 hpplay 发送 SDK，投屏列表里的非小米电视/盒子
 * 由它发现：mDNS 浏览 `_leboremote._tcp`，同时向 255.255.255.255:25353 广播 `PTBL` 搜索包、
 * 在 25353 等 `LBTP` 回包。努比亚「智慧投屏」用的是同一套 SDK。
 *
 * 协议按 nubia-link-linux（真机验证的 Lelink v1 接收端）移植：
 * - 控制口（TXT 的 lelinkport/airplay/raop 都指向它）：同一连接上先 HTTP `GET /stream.xml`
 *   取镜像数据口，再走 RTSP ANNOUNCE/SETUP/RECORD/GET_PARAMETER/SET_PARAMETER；
 *   任一请求头带 `Stream-Time` 即以它派生视频解密 IV。
 * - 镜像口：`POST /stream` 之后是「128 字节头 + 载荷」帧流；类型 1 为 avcC，类型 0 为 AVCC
 *   视频；头末字节为 1 时载荷自偏移 5 起 (len-5)/32 个块按 AES-128-CBC 加密，链跨帧延续。
 * - 音频：AAC-ELD 44.1kHz 双声道（480 采样/帧）裸 RTP（PT 96）over UDP，与 AirPlay ct=8 同解码。
 *
 * 发现条目不带 vv（vv=2 会让发送端走 Lelink v2，本端只实现 v1）。
 */
object LelinkReceiver {

    private val log = Logger.create("LelinkReceiver")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private const val SERVICE_TYPE = "_leboremote._tcp.local."

    /** 乐播接收端惯用控制口（小米电视/酒店电视实测 52266）；被占用退回随机端口 */
    private const val PREFERRED_CONTROL_PORT = 52266

    /** 乐播自有局域网搜索端口（发送端在此端口收 LBTP 回包） */
    private const val BROWSE_PORT = 25353

    private const val MAX_HEAD = 16 * 1024
    private const val MAX_BODY = 64 * 1024
    private const val MAX_PAYLOAD = 2 * 1024 * 1024
    private const val MAX_CONNECTIONS = 8
    private const val FRAME_HEADER = 128
    private const val MAX_AUDIO_PACKET = 4108

    /** 会话内任何收发（请求/视频帧/音频包）停顿超过该时长即判断开 */
    private const val SESSION_IDLE_MS = 15_000L

    /** 阻塞读的轮询粒度：超时后检查会话是否整体空闲 */
    private const val READ_POLL_MS = 1_000

    /** stream.xml 声明的接收端画面尺寸（发送端据此缩放编码分辨率） */
    private const val MIRROR_WIDTH = 1920
    private const val MIRROR_HEIGHT = 1080

    private const val UID_SP_KEY = "CAST_LELINK_UID"

    private val START_CODE = byteArrayOf(0, 0, 0, 1)

    @Volatile private var running = false
    @Volatile private var onMirrorStart: (() -> Unit)? = null
    @Volatile private var lastActivity = 0L

    private var controlServer: ServerSocket? = null
    private var mirrorServer: ServerSocket? = null
    private var audioSocket: DatagramSocket? = null
    private var browseSocket: DatagramSocket? = null
    private var responder: Mdns.MdnsResponder? = null
    private val jobs = ArrayList<Job>()
    private var deviceUid = ""
    private var mirrorPort = 0
    private var audioPort = 0

    // ---- 会话状态（sessionLock 内读写；同一时间只服务一部手机） ----
    private val sessionLock = Any()
    private var peer: String? = null
    private val connections = HashSet<Socket>()
    private var decryptor: FrameDecryptor? = null
    private var videoStarted = false
    private var audioStarted = false
    private var lastSps: ByteArray? = null
    private var lastPps: ByteArray? = null
    private var audioPeerPort = 0
    private var audioSeq = 0
    private var audioSeqValid = false

    fun start(context: Context, onMirrorStart: () -> Unit) {
        this.onMirrorStart = onMirrorStart
        if (running) return

        val control = bindTcp(PREFERRED_CONTROL_PORT) ?: bindTcp(0)
        val mirror = bindTcp(0)
        val audio = runCatching { DatagramSocket(0) }.getOrNull()
        if (control == null || mirror == null || audio == null) {
            log.w("乐播接收端口绑定失败")
            runCatching { control?.close() }
            runCatching { mirror?.close() }
            runCatching { audio?.close() }
            return
        }
        controlServer = control
        mirrorServer = mirror
        audioSocket = audio
        mirrorPort = mirror.localPort
        audioPort = audio.localPort
        deviceUid = uid()
        running = true

        val port = control.localPort
        responder = runCatching {
            Mdns.MdnsResponder(
                instance = Mdns.deviceInstanceName(),
                serviceType = SERVICE_TYPE,
                port = port,
                txt = linkedMapOf(
                    "u" to deviceUid,
                    "lelinkport" to port.toString(),
                    "airplay" to port.toString(),
                    "raop" to port.toString(),
                    "channel" to "3.0",
                    "name" to Mdns.deviceDisplayName(),
                ),
                ipProvider = { DlnaRenderer.localIpAddress() },
            ).also { it.start(context) }
        }.onFailure {
            log.w("乐播 mDNS 通告启动失败: ${it.message}")
        }.getOrNull()

        // 25353 失败不影响 mDNS 发现（端口可能被本机其它乐播接收端占用）
        browseSocket = runCatching {
            DatagramSocket(null as SocketAddress?).apply {
                reuseAddress = true
                broadcast = true
                bind(InetSocketAddress(BROWSE_PORT))
            }
        }.onFailure {
            log.w("乐播搜索端口 $BROWSE_PORT 绑定失败: ${it.message}")
        }.getOrNull()

        jobs += scope.launch { acceptLoop(control, mirror = false) }
        jobs += scope.launch { acceptLoop(mirror, mirror = true) }
        jobs += scope.launch { audioLoop(audio) }
        browseSocket?.let { socket -> jobs += scope.launch { browseLoop(socket, port) } }
        jobs += scope.launch {
            while (running) {
                delay(READ_POLL_MS.toLong())
                val active = synchronized(sessionLock) { peer != null }
                if (active && idleExpired()) endSession("会话空闲超时")
            }
        }

        CastStatus.lelinkRunning = true
        CastStatus.lelinkPort = port
        log.i("乐播接收端已启动: control=:$port mirror=:$mirrorPort audio=:$audioPort")
    }

    fun stop() {
        if (!running) return
        running = false
        endSession("接收端停止")
        jobs.forEach { it.cancel() }
        jobs.clear()
        runCatching { controlServer?.close() }
        runCatching { mirrorServer?.close() }
        runCatching { audioSocket?.close() }
        runCatching { browseSocket?.close() }
        controlServer = null
        mirrorServer = null
        audioSocket = null
        browseSocket = null
        responder?.stop()
        responder = null
        onMirrorStart = null
        CastStatus.lelinkRunning = false
        CastStatus.lelinkPort = 0
        CastStatus.lelinkSessionActive = false
        log.i("乐播接收端已停止")
    }

    // ------------------------------------------------------------------
    // 发现：乐播 UDP 25353 搜索
    // ------------------------------------------------------------------

    /**
     * 发送端广播 `magic-number:PTBL\r\nxor-key:0000\r\n{"type":"search",...}`；
     * 它只认含 `LBTP` 且第 3 行为设备 JSON（键同 mDNS TXT，另加 devicename/deviceip）的回包。
     */
    private fun browseLoop(socket: DatagramSocket, port: Int) {
        val buf = ByteArray(2048)
        val packet = DatagramPacket(buf, buf.size)
        while (running) {
            try {
                packet.length = buf.size
                socket.receive(packet)
            } catch (_: Exception) {
                break
            }
            val text = String(buf, 0, packet.length, Charsets.ISO_8859_1)
            if (!text.contains("PTBL") || !text.contains("\"search\"")) continue
            val sender = packet.address ?: continue
            if (!isLanAddress(sender)) continue
            val json = JSONObject()
                .put("devicename", Mdns.deviceDisplayName())
                .put("deviceip", DlnaRenderer.localIpAddress())
                .put("u", deviceUid)
                .put("lelinkport", port.toString())
                .put("airplay", port.toString())
                .put("raop", port.toString())
                .put("channel", "3.0")
            val reply = "magic-number:LBTP\r\nxor-key:0000\r\n$json".toByteArray(Charsets.UTF_8)
            // 发送端在 25353 收回包；若它从别的端口发搜索包，来源端口也回一份
            for (target in setOf(BROWSE_PORT, packet.port)) {
                runCatching { socket.send(DatagramPacket(reply, reply.size, sender, target)) }
                    .onFailure { log.w("乐播搜索回包失败: ${it.message}") }
            }
        }
    }

    // ------------------------------------------------------------------
    // 控制 / 镜像连接
    // ------------------------------------------------------------------

    private fun acceptLoop(server: ServerSocket, mirror: Boolean) {
        while (running) {
            val socket = try {
                server.accept()
            } catch (_: Exception) {
                break
            }
            scope.launch { handleConnection(socket, mirror) }
        }
    }

    private class Request(
        val method: String,
        val url: String,
        val protocol: String,
        val headers: Map<String, String>,
        val body: ByteArray,
    )

    private fun handleConnection(socket: Socket, mirror: Boolean) {
        val host = hostKey(socket.inetAddress)
        val lan = isLanAddress(socket.inetAddress)
        val admitted = synchronized(sessionLock) {
            val ok = lan && connections.size < MAX_CONNECTIONS && (peer == null || peer == host)
            if (ok) connections.add(socket)
            ok
        }
        if (!admitted) {
            runCatching { socket.close() }
            return
        }
        touch()
        var streamed = false
        try {
            socket.tcpNoDelay = true
            socket.soTimeout = READ_POLL_MS
            val input = BufferedInputStream(socket.getInputStream())
            val output = socket.getOutputStream()
            while (running) {
                val request = readRequest(input) ?: break
                touch()
                log.d("乐播请求 ${request.method} ${request.url}")
                if (!handleRequest(request, host, mirror, output)) break
                if (mirror && request.method == "POST" && request.url == "/stream") {
                    streamed = true
                    readFrames(input)
                    break
                }
            }
        } catch (e: Exception) {
            if (running) log.d("乐播连接结束: ${e.javaClass.simpleName}: ${e.message}")
        } finally {
            synchronized(sessionLock) { connections.remove(socket) }
            runCatching { socket.close() }
            if (streamed) endSession("镜像连接断开")
        }
    }

    /** 处理一条请求并回包；返回 false 表示该连接应关闭 */
    private fun handleRequest(request: Request, host: String, mirror: Boolean, output: OutputStream): Boolean {
        val method = request.method
        val url = request.url
        var code = 200
        var body = ByteArray(0)
        var extra = ""
        var ending = false

        synchronized(sessionLock) {
            if (peer != null && peer != host) return false
            // 旧版发送端在 GET /stream.xml 上协商 IV，较新的在镜像口请求上带；以最后一次为准
            request.headers["stream-time"]?.let { streamTime ->
                peer = host
                decryptor = FrameDecryptor(deriveKey(streamTime))
            }
        }

        when {
            method == "GET" && url == "/server-info" -> body = serverInfo()
            method == "GET" && (url == "/stream.xml" || url == "/stream") -> body = streamInfo()
            mirror && method == "POST" && url == "/stream" -> {
                synchronized(sessionLock) { peer = host }
                body = streamInfo()
            }
            method == "ANNOUNCE" -> {
                val sdp = String(request.body, Charsets.ISO_8859_1)
                val eld = sdp.contains("mpeg4-generic/44100/2", ignoreCase = true) &&
                    sdp.contains("mode=AAC-eld", ignoreCase = true)
                synchronized(sessionLock) {
                    peer = host
                    audioPeerPort = 0
                    audioSeqValid = false
                    audioStarted = eld
                }
                if (eld) {
                    CastMirrorBus.onAudioStart("ct=8")
                } else {
                    code = 415
                    log.w("乐播音频格式不受支持（仅 44.1kHz 双声道 AAC-ELD）")
                }
            }
            method == "SETUP" -> {
                val transport = request.headers["transport"].orEmpty()
                extra = "Session: 1\r\nTransport: $transport;server_port=$audioPort;" +
                    "control_port=$audioPort;timing_port=$audioPort\r\n"
            }
            method == "GET_PARAMETER" -> body = "volume: 0.000000\r\n".toByteArray(Charsets.ISO_8859_1)
            method == "OPTIONS" -> extra = "Public: ANNOUNCE, SETUP, RECORD, GET_PARAMETER, " +
                "SET_PARAMETER, OPTIONS, TEARDOWN\r\n"
            method == "TEARDOWN" || (method == "POST" && url == "/stop") -> ending = true
            method == "RECORD" || method == "SET_PARAMETER" ||
                (method == "POST" && (url == "/feedback" || url == "/heartbat")) -> Unit
            else -> code = 404
        }

        val protocol = if (request.protocol.startsWith("RTSP/")) "RTSP/1.0" else "HTTP/1.1"
        val head = StringBuilder()
            .append(protocol).append(' ').append(code).append(if (code == 200) " OK\r\n" else " Unsupported\r\n")
        request.headers["cseq"]?.let { head.append("CSeq: ").append(it).append("\r\n") }
        head.append(extra)
            .append("Content-Length: ").append(body.size).append("\r\n")
            .append("Content-Type: text/x-apple-plist+xml\r\n\r\n")
        output.write(head.toString().toByteArray(Charsets.ISO_8859_1))
        output.write(body)
        output.flush()

        if (ending) {
            endSession("手机结束投屏")
            return false
        }
        return true
    }

    private fun readRequest(input: InputStream): Request? {
        val head = ByteArrayOutputStream()
        var matched = 0 // 已匹配的 "\r\n\r\n" 字节数
        while (matched < 4) {
            val b = readByteOrIdle(input)
            if (b < 0) return null
            head.write(b)
            if (head.size() > MAX_HEAD) throw IOException("请求头过长")
            matched = when {
                b == '\r'.code && (matched == 0 || matched == 2) -> matched + 1
                b == '\n'.code && (matched == 1 || matched == 3) -> matched + 1
                b == '\r'.code -> 1
                else -> 0
            }
        }
        val lines = String(head.toByteArray(), Charsets.ISO_8859_1).trimEnd().split('\n')
        val requestLine = lines.first().trim().split(' ')
        if (requestLine.size != 3) throw IOException("请求行非法")
        val headers = HashMap<String, String>()
        for (line in lines.drop(1)) {
            val colon = line.indexOf(':')
            if (colon > 0) {
                headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
            }
        }
        val length = headers["content-length"]?.toIntOrNull() ?: 0
        if (length < 0 || length > MAX_BODY) throw IOException("请求体过长")
        val body = ByteArray(length)
        if (!readFullyOrIdle(input, body)) return null
        return Request(requestLine[0], requestLine[1], requestLine[2], headers, body)
    }

    // ------------------------------------------------------------------
    // 镜像帧流
    // ------------------------------------------------------------------

    private fun readFrames(input: InputStream) {
        val header = ByteArray(FRAME_HEADER)
        while (running) {
            if (!readFullyOrIdle(input, header)) return
            val length = le32(header, 0)
            if (length < 0 || length > MAX_PAYLOAD) {
                log.w("乐播媒体包超出支持大小: $length")
                return
            }
            val data = ByteArray(length)
            if (!readFullyOrIdle(input, data)) return
            touch()
            val type = (header[4].toInt() and 0xFF) or ((header[5].toInt() and 0xFF) shl 8)
            val ok = when (type) {
                0 -> onVideoFrame(data, encrypted = header[FRAME_HEADER - 1].toInt() == 1)
                1 -> onCodecConfig(data)
                else -> true // 计时/元数据包
            }
            if (!ok) {
                log.w("乐播媒体格式不兼容: type=$type len=$length")
                return
            }
        }
    }

    private fun onCodecConfig(avcc: ByteArray): Boolean {
        val (spsList, ppsList) = parseAvcConfig(avcc) ?: return false
        val sps = annexB(spsList)
        val pps = annexB(ppsList)
        val first = synchronized(sessionLock) {
            // 发送端可能在每个关键帧前重发相同参数集：不变就不重配解码器
            if (lastSps?.contentEquals(sps) == true && lastPps?.contentEquals(pps) == true) return true
            lastSps = sps
            lastPps = pps
            val wasStarted = videoStarted
            videoStarted = true
            !wasStarted
        }
        val dims = parseH264SpsSize(START_CODE + spsList.first())
        CastStatus.lelinkSessionActive = true
        // 发送端把手机屏幕等比缩放进 stream.xml 声明的画布再编码，黑边在码流里：交渲染端学习裁掉
        CastMirrorBus.onVideoStart(
            dims?.first ?: MIRROR_WIDTH,
            dims?.second ?: MIRROR_HEIGHT,
            sps,
            pps,
            isH265 = false,
            trimPadding = true,
        )
        if (first) {
            log.i("乐播镜像开始: ${dims?.first}x${dims?.second}")
            runCatching { onMirrorStart?.invoke() }
        }
        return true
    }

    private fun onVideoFrame(data: ByteArray, encrypted: Boolean): Boolean {
        if (encrypted) {
            val cipher = synchronized(sessionLock) { decryptor } ?: return false
            if (data.size < 5) return false
            cipher.decrypt(data)
        }
        val annexB = avccToAnnexB(data) ?: return false
        CastMirrorBus.onVideoData(annexB, 0L)
        return true
    }

    // ------------------------------------------------------------------
    // 音频
    // ------------------------------------------------------------------

    private fun audioLoop(socket: DatagramSocket) {
        val buf = ByteArray(MAX_AUDIO_PACKET)
        val packet = DatagramPacket(buf, buf.size)
        while (running) {
            try {
                packet.length = buf.size
                socket.receive(packet)
            } catch (_: Exception) {
                break
            }
            val length = packet.length
            if (length <= 12 || (buf[0].toInt() and 0xFF) != 0x80 || (buf[1].toInt() and 0xFF) != 96) continue
            val seq = ((buf[2].toInt() and 0xFF) shl 8) or (buf[3].toInt() and 0xFF)
            val sender = hostKey(packet.address)
            val accepted = synchronized(sessionLock) {
                val fromPeer = audioStarted && peer == sender &&
                    (audioPeerPort == 0 || audioPeerPort == packet.port)
                val delta = (seq - audioSeq) and 0xFFFF
                if (!fromPeer || (audioSeqValid && (delta == 0 || delta >= 0x8000))) {
                    false
                } else {
                    audioPeerPort = packet.port
                    audioSeq = seq
                    audioSeqValid = true
                    true
                }
            }
            if (!accepted) continue
            touch()
            CastMirrorBus.onAudioData(buf.copyOfRange(12, length), seq)
        }
    }

    // ------------------------------------------------------------------
    // 会话
    // ------------------------------------------------------------------

    private fun endSession(reason: String) {
        val (toClose, hadVideo, hadAudio) = synchronized(sessionLock) {
            val before = Triple(connections.toList(), videoStarted, audioStarted)
            connections.clear()
            peer = null
            decryptor = null
            videoStarted = false
            audioStarted = false
            lastSps = null
            lastPps = null
            audioPeerPort = 0
            audioSeqValid = false
            before
        }
        CastStatus.lelinkSessionActive = false
        toClose.forEach { runCatching { it.close() } }
        if (hadVideo) CastMirrorBus.onVideoStop()
        if (hadAudio) CastMirrorBus.onAudioStop()
        if (hadVideo || hadAudio) log.i("乐播投屏结束: $reason")
    }

    private fun touch() {
        lastActivity = System.currentTimeMillis()
    }

    private fun idleExpired(): Boolean = System.currentTimeMillis() - lastActivity > SESSION_IDLE_MS

    /** 读一个字节；读超时只在会话整体空闲超限时才算断开（音频/镜像流仍在走时控制连接可长时间静默） */
    private fun readByteOrIdle(input: InputStream): Int {
        while (true) {
            try {
                return input.read()
            } catch (_: SocketTimeoutException) {
                if (!running || idleExpired()) return -1
            }
        }
    }

    private fun readFullyOrIdle(input: InputStream, buffer: ByteArray): Boolean {
        var offset = 0
        while (offset < buffer.size) {
            val n = try {
                input.read(buffer, offset, buffer.size - offset)
            } catch (_: SocketTimeoutException) {
                if (!running || idleExpired()) return false
                continue
            }
            if (n < 0) return false
            offset += n
        }
        return true
    }

    // ------------------------------------------------------------------
    // 工具
    // ------------------------------------------------------------------

    private fun plist(dict: String): ByteArray =
        ("<?xml version=\"1.0\" encoding=\"UTF-8\"?><!DOCTYPE plist PUBLIC \"-//Apple//DTD PLIST 1.0//EN\" " +
            "\"http://www.apple.com/DTDs/PropertyList-1.0.dtd\"><plist version=\"1.0\"><dict>$dict</dict></plist>")
            .toByteArray(Charsets.UTF_8)

    private fun serverInfo(): ByteArray = plist(
        "<key>deviceid</key><string>$deviceUid</string><key>features</key><integer>39</integer>" +
            "<key>model</key><string>mytv</string><key>protovers</key><string>1.0</string>" +
            "<key>srcvers</key><string>150.33</string>",
    )

    private fun streamInfo(): ByteArray = plist(
        "<key>width</key><integer>$MIRROR_WIDTH</integer><key>height</key><integer>$MIRROR_HEIGHT</integer>" +
            "<key>refreshRate</key><real>60</real><key>overscanned</key><false/>" +
            "<key>streams</key><array><dict><key>type</key><integer>110</integer>" +
            "<key>dataPort</key><integer>$mirrorPort</integer></dict></array>",
    )

    /** 持久设备标识（MAC 形式，发现条目 u 与 server-info deviceid 共用） */
    private fun uid(): String {
        val saved = SP.getString(UID_SP_KEY, "")
        if (saved.isNotBlank()) return saved
        val bytes = ByteArray(6).also { SecureRandom().nextBytes(it) }
        bytes[0] = ((bytes[0].toInt() and 0xFC) or 0x02).toByte() // 单播 + 本地管理位
        val value = bytes.joinToString(":") { "%02X".format(it) }
        SP.putString(UID_SP_KEY, value)
        return value
    }

    private fun bindTcp(port: Int): ServerSocket? = runCatching {
        ServerSocket().apply {
            reuseAddress = true
            bind(InetSocketAddress(port))
        }
    }.onFailure {
        log.w("乐播 TCP 端口 $port 绑定失败: ${it.message}")
    }.getOrNull()

    /** `::ffff:a.b.c.d` → `a.b.c.d`，同一手机的 TCP/UDP 来源统一成一个键 */
    private fun hostKey(address: InetAddress?): String {
        val value = address?.hostAddress.orEmpty()
        return if (value.startsWith("::ffff:", ignoreCase = true)) value.substring(7) else value
    }

    /**
     * 只接受局域网来源（私网/链路本地/回环，或与本机同 /24——校园网等可能用非私网段），
     * 盒子直连公网时不对外暴露
     */
    private fun isLanAddress(address: InetAddress?): Boolean {
        val host = hostKey(address ?: return false)
        val normalized = runCatching { InetAddress.getByName(host) }.getOrNull() ?: return false
        if (normalized.isSiteLocalAddress || normalized.isLinkLocalAddress || normalized.isLoopbackAddress) {
            return true
        }
        val local = DlnaRenderer.localIpAddress()
        return host.count { it == '.' } == 3 && host.substringBeforeLast('.') == local.substringBeforeLast('.')
    }

    private fun le32(data: ByteArray, offset: Int): Int =
        (data[offset].toInt() and 0xFF) or
            ((data[offset + 1].toInt() and 0xFF) shl 8) or
            ((data[offset + 2].toInt() and 0xFF) shl 16) or
            ((data[offset + 3].toInt() and 0xFF) shl 24)

    private fun annexB(nals: List<ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        for (nal in nals) {
            out.write(START_CODE)
            out.write(nal)
        }
        return out.toByteArray()
    }

    /** avcC → (SPS 列表, PPS 列表)，均为不带起始码的裸 NAL；格式不符返回 null */
    internal fun parseAvcConfig(avcc: ByteArray): Pair<List<ByteArray>, List<ByteArray>>? {
        if (avcc.size < 7 || avcc[0].toInt() != 1) return null
        var offset = 6
        fun readSets(count: Int): List<ByteArray>? {
            val sets = ArrayList<ByteArray>(count)
            repeat(count) {
                if (offset + 2 > avcc.size) return null
                val size = ((avcc[offset].toInt() and 0xFF) shl 8) or (avcc[offset + 1].toInt() and 0xFF)
                offset += 2
                if (size == 0 || size > avcc.size - offset) return null
                sets.add(avcc.copyOfRange(offset, offset + size))
                offset += size
            }
            return sets
        }
        val sps = readSets(avcc[5].toInt() and 0x1F) ?: return null
        if (offset >= avcc.size) return null
        val pps = readSets(avcc[offset++].toInt() and 0xFF) ?: return null
        if (sps.isEmpty() || pps.isEmpty()) return null
        return sps to pps
    }

    /** 4 字节大端长度前缀的 NAL 序列 → Annex-B；长度越界返回 null */
    internal fun avccToAnnexB(data: ByteArray): ByteArray? {
        val out = ByteArrayOutputStream(data.size + 16)
        var offset = 0
        while (offset < data.size) {
            if (offset + 4 > data.size) return null
            val size = ((data[offset].toLong() and 0xFF) shl 24) or
                ((data[offset + 1].toLong() and 0xFF) shl 16) or
                ((data[offset + 2].toLong() and 0xFF) shl 8) or
                (data[offset + 3].toLong() and 0xFF)
            offset += 4
            if (size == 0L || size > data.size - offset) return null
            out.write(START_CODE)
            out.write(data, offset, size.toInt())
            offset += size.toInt()
        }
        return if (out.size() == 0) null else out.toByteArray()
    }

    /** 乐播密钥派生：MD5(文本) 逐字节异或 0x78 */
    internal fun deriveKey(text: String): ByteArray {
        val digest = MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8))
        for (i in digest.indices) digest[i] = (digest[i].toInt() xor 0x78).toByte()
        return digest
    }

    /**
     * 视频帧解密：key = deriveKey("Happycast/1.0")，IV = deriveKey(Stream-Time)；
     * 每帧自偏移 5（4 字节长度 + NAL 头）起解 (len-5)/32 个 AES 块，CBC 链在帧间延续。
     * 手工 CBC（ECB 单块解 + 异或前一密文块），不依赖各家 Provider 对 update 的缓冲行为。
     */
    internal class FrameDecryptor(iv: ByteArray) {
        private val cipher = Cipher.getInstance("AES/ECB/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, SecretKeySpec(deriveKey("Happycast/1.0"), "AES"))
        }
        private val chain = iv.copyOf()

        fun decrypt(data: ByteArray) {
            val blocks = (data.size - 5) / 32
            if (blocks <= 0) return
            val length = blocks * 16
            val cipherText = data.copyOfRange(5, 5 + length)
            val plain = cipher.doFinal(cipherText)
            for (i in 0 until length) {
                val previous = if (i < 16) chain[i] else cipherText[i - 16]
                data[5 + i] = (plain[i].toInt() xor previous.toInt()).toByte()
            }
            System.arraycopy(cipherText, length - 16, chain, 0, 16)
        }
    }
}
