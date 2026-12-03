package com.github.mytv.android.cast

import android.content.Context
import android.util.Base64
import com.github.mytv.core.data.utils.Logger
import com.github.mytv.core.data.utils.SP
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

/**
 * 小米米联（MiLink）接收端：mDNS 通告 `_milink._tcp` + TCP XML 控制通道。
 *
 * 协议（2013 版公开文档）：手机作为 TCP client 连本端随机端口，发
 * `<iq type="set" id=...><query xmlns="http://www.xiaomi.com/milink/miracast"
 * action="start|stop"><param>Base64(&lt;root&gt;&lt;ip&gt;..&lt;/ip&gt;&lt;port&gt;..&lt;/port&gt;&lt;/root&gt;)</param>`
 * 请求；本端回 result，并用 event 发布 loading/playing/stopped。start 的 ip:port 是
 * 手机的 WFD source 端点，交给 [WfdSinkClient] 主动连接（LAN，不依赖 Wi-Fi Direct）。
 *
 * 仅当本端能承载 WFD 客户端时才通告 features=0x0001；端口绑定失败则整体不出现，
 * 不影响 DLNA/AirPlay/CastV2/Miracast。
 */
object MilinkRenderer {

    private val log = Logger.create("MilinkRenderer")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val connectionLock = Any()
    private val sessionToken = AtomicInteger(0)
    private val eventId = AtomicInteger(1)

    @Volatile private var running = false
    @Volatile private var port = 0
    @Volatile private var wfdClient: WfdSinkClient? = null

    private var serverSocket: ServerSocket? = null
    private var responder: Mdns.MdnsResponder? = null
    private var acceptJob: Job? = null
    private var connection: Connection? = null
    @Volatile private var onMirrorStart: (() -> Unit)? = null

    fun start(context: Context, onMirrorStart: () -> Unit) {
        this.onMirrorStart = onMirrorStart
        if (running) return

        val server = bindServerSocket()
        if (server == null) {
            log.w("MiLink TCP 端口绑定失败")
            return
        }
        serverSocket = server
        port = server.localPort
        running = true

        responder = runCatching {
            Mdns.MdnsResponder(
                instance = Mdns.deviceInstanceName(),
                serviceType = Mdns.MILINK_SERVICE,
                port = port,
                // 当前小米「投屏」(com.milink.service 17.x) 自己的 _milink._tcp 记录用
                // mac / tcp / feature 字段通告（tcp 即其 UDT 控制端口，默认 6093）；
                // 保留 version/deviceid/features 兼容 2013 版协议文档的实现
                txt = mapOf(
                    "version" to "1.0",
                    "deviceid" to ensureDeviceId(),
                    "features" to "1",
                    "feature" to "1",
                    "mac" to localMacAddress(),
                    "tcp" to port.toString(),
                ),
                ipProvider = { DlnaRenderer.localIpAddress() },
            ).also { it.start(context) }
        }.getOrElse {
            log.w("MiLink mDNS 通告启动失败: ${it.message}")
            runCatching { server.close() }
            serverSocket = null
            running = false
            port = 0
            return
        }

        CastStatus.milinkRunning = true
        CastStatus.milinkPort = port
        acceptJob = scope.launch {
            while (isActive && running) {
                val socket = try {
                    server.accept()
                } catch (_: Exception) {
                    break
                }
                runCatching { installConnection(socket) }.onFailure {
                    log.w("MiLink 连接初始化失败: ${it.message}")
                    runCatching { socket.close() }
                }
            }
            // accept 循环意外退出（非 stop 主动关闭）：完整清理，下次服务启动重建
            if (running) {
                log.w("MiLink accept 循环意外退出，停止接收端")
                stop()
            }
        }
        log.i("MiLink 接收端已启动: :$port")
    }

    fun stop() {
        if (!running) return
        running = false
        sessionToken.incrementAndGet()
        CastStatus.milinkRunning = false
        CastStatus.milinkPort = 0
        CastStatus.milinkSessionActive = false
        runCatching { acceptJob?.cancel() }
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        responder?.stop()
        responder = null
        val conn = synchronized(connectionLock) { connection.also { connection = null } }
        conn?.close()
        endWfd()
        port = 0
        onMirrorStart = null
        log.i("MiLink 接收端已停止")
    }

    fun isRunning(): Boolean = running

    fun listenPort(): Int = port

    // ------------------------------------------------------------------
    // 连接管理（同一时间只保留一个手机连接）
    // ------------------------------------------------------------------

    private fun installConnection(socket: Socket) {
        val newConn = Connection(socket)
        val oldConn = synchronized(connectionLock) {
            val old = connection
            connection = newConn
            old
        }
        // 新连接顶掉旧会话：先作废旧会话的事件回调，再关旧连接/旧 WFD
        sessionToken.incrementAndGet()
        oldConn?.close()
        endWfd()
        scope.launch { handleConnection(newConn) }
        log.i("MiLink 手机已连接: ${socket.inetAddress?.hostAddress}:${socket.port}")
    }

    private fun handleConnection(conn: Connection) {
        val buffer = ByteArrayOutputStream(1024)
        val chunk = ByteArray(4096)
        try {
            conn.socket.soTimeout = CONNECTION_IDLE_TIMEOUT_MS
            while (running && isCurrent(conn)) {
                val n = try {
                    conn.input.read(chunk)
                } catch (_: SocketTimeoutException) {
                    // 会话进行中控制连接可以长时间静默；无会话则超时断开
                    if (wfdClient == null) break else continue
                } catch (_: Exception) {
                    break
                }
                if (n < 0) break
                buffer.write(chunk, 0, n)
                var bytes = buffer.toByteArray()
                var end = indexOf(bytes, IQ_END)
                while (end >= 0) {
                    val frame = String(bytes, 0, end + IQ_END.size, Charsets.UTF_8)
                    val rest = bytes.copyOfRange(end + IQ_END.size, bytes.size)
                    buffer.reset()
                    buffer.write(rest)
                    runCatching { handleFrame(conn, frame) }
                        .onFailure { log.w("MiLink 消息处理失败: ${it.message}") }
                    bytes = buffer.toByteArray()
                    end = indexOf(bytes, IQ_END)
                }
                if (buffer.size() > MAX_FRAME) {
                    log.w("MiLink 消息超过 $MAX_FRAME 字节，断开连接")
                    break
                }
            }
        } finally {
            conn.close()
            val wasCurrent = synchronized(connectionLock) {
                if (connection === conn) {
                    connection = null
                    true
                } else {
                    false
                }
            }
            if (wasCurrent) {
                sessionToken.incrementAndGet()
                endWfd()
                log.i("MiLink 连接结束")
            }
        }
    }

    private fun isCurrent(conn: Connection): Boolean =
        synchronized(connectionLock) { connection === conn }

    // ------------------------------------------------------------------
    // XML IQ 解析
    // ------------------------------------------------------------------

    private fun handleFrame(conn: Connection, frame: String) {
        val trimmed = frame.trim()
        val iqStart = trimmed.indexOf("<iq")
        if (iqStart < 0) {
            log.w("MiLink 非 iq 消息，忽略: ${trimmed.take(120)}")
            return
        }
        val iqFrame = trimmed.substring(iqStart)
        val iqTag = openingTag(iqFrame, "iq") ?: return
        val type = attr(iqTag, "type").orEmpty()
        val id = attr(iqTag, "id").orEmpty()
        val queryTag = openingTag(iqFrame, "query") ?: return
        val xmlns = attr(queryTag, "xmlns").orEmpty()
        val action = attr(queryTag, "action") ?: attr(queryTag, "event")
        log.i("MiLink <- type=$type id=$id xmlns=$xmlns action=$action")

        if (!type.equals("set", ignoreCase = true) || !xmlns.equals(XMLNS_MIRACAST, ignoreCase = true)) {
            sendError(conn, id, action, xmlns)
            return
        }
        when (action?.lowercase()) {
            "start" -> handleStart(conn, id, iqFrame)
            "stop" -> handleStop(conn, id)
            else -> sendError(conn, id, action, xmlns)
        }
    }

    private fun handleStart(conn: Connection, id: String, frame: String) {
        val param = paramText(frame)
        val xml = runCatching {
            String(Base64.decode(param, Base64.DEFAULT), Charsets.UTF_8)
        }.getOrNull()
        val ip = xml?.let { Regex("<ip>\\s*([^<]+?)\\s*</ip>").find(it)?.groupValues?.get(1)?.trim() }
        val sourcePort = xml?.let {
            Regex("<port>\\s*(\\d+)\\s*</port>").find(it)?.groupValues?.get(1)?.toIntOrNull()
        }
        if (ip.isNullOrBlank() || ip.length > 64 || !IP_PATTERN.matches(ip) ||
            sourcePort == null || sourcePort !in 1..65535
        ) {
            log.w("MiLink start 参数非法: $xml")
            sendError(conn, id, "start", XMLNS_MIRACAST)
            return
        }
        // 只接受私网/链路本地目标：本端只该连同一局域网里的手机，不能被当成 SSRF 跳板
        val target = runCatching { InetAddress.getByName(ip) }.getOrNull()
        val privateTarget = target != null && (
            target.isSiteLocalAddress || target.isLinkLocalAddress ||
                target is Inet6Address && ((target.address[0].toInt() and 0xFF) and 0xFE) == 0xFC
            )
        if (!privateTarget) {
            log.w("MiLink start 目标地址非私网: $ip")
            sendError(conn, id, "start", XMLNS_MIRACAST)
            return
        }

        if (!isCurrent(conn)) return
        val token = sessionToken.incrementAndGet()
        endWfd()
        sendResult(conn, id, "start")
        sendEvent(conn, "loading")
        CastStatus.milinkSessionActive = true

        val client = WfdSinkClient(
            onMirrorStart = {
                if (sessionToken.get() == token) {
                    sendEvent(conn, "playing")
                    runCatching { onMirrorStart?.invoke() }
                }
            },
            onSessionEnd = {
                if (sessionToken.get() == token) {
                    wfdClient = null
                    CastStatus.milinkSessionActive = false
                    if (isCurrent(conn)) sendEvent(conn, "stopped")
                }
            },
        )
        wfdClient = client
        // 连接/会话在创建期间被新连接顶掉：不要留下孤儿 WFD 客户端
        if (sessionToken.get() != token || !isCurrent(conn)) {
            if (wfdClient === client) wfdClient = null
            client.stop()
            return
        }
        if (!client.connect(ip, sourcePort)) {
            wfdClient = null
            CastStatus.milinkSessionActive = false
            sendError(conn, id, "start", XMLNS_MIRACAST)
            log.w("MiLink WFD 会话启动失败: $ip:$sourcePort")
        } else {
            log.i("MiLink start -> WFD $ip:$sourcePort")
        }
    }

    private fun handleStop(conn: Connection, id: String) {
        if (!isCurrent(conn)) return
        sessionToken.incrementAndGet()
        endWfd()
        sendResult(conn, id, "stop")
        sendEvent(conn, "stopped")
        log.i("MiLink stop -> WFD 会话结束")
    }

    /** 停止当前 WFD 客户端（不碰控制连接） */
    private fun endWfd() {
        val client = wfdClient
        wfdClient = null
        CastStatus.milinkSessionActive = false
        client?.stop()
    }

    /** 用户退出镜像页时结束当前会话；服务与手机控制连接保留，便于手机重新发起 */
    fun stopActiveSession() {
        if (wfdClient == null) return
        val conn = synchronized(connectionLock) { connection }
        sessionToken.incrementAndGet()
        endWfd()
        if (conn != null) scope.launch { sendEvent(conn, "stopped") }
        log.i("MiLink 镜像会话结束（退出镜像页）")
    }

    // ------------------------------------------------------------------
    // 报文构造
    // ------------------------------------------------------------------

    private fun sendResult(conn: Connection, id: String, action: String) {
        conn.send(
            "<iq type=\"result\" id=\"${CastXml.escape(id)}\">" +
                "<query xmlns=\"$XMLNS_MIRACAST\" action=\"${CastXml.escape(action)}\">" +
                "<param></param></query></iq>"
        )
    }

    private fun sendError(conn: Connection, id: String, action: String?, xmlns: String?) {
        val ns = xmlns?.takeIf { it.isNotBlank() } ?: XMLNS_MIRACAST
        val actionAttr = action?.takeIf { it.isNotBlank() }
            ?.let { " action=\"${CastXml.escape(it)}\"" }
            .orEmpty()
        conn.send(
            "<iq type=\"error\" id=\"${CastXml.escape(id)}\">" +
                "<query xmlns=\"${CastXml.escape(ns)}\"$actionAttr><param></param></query></iq>"
        )
    }

    private fun sendEvent(conn: Connection, event: String) {
        conn.send(
            "<iq type=\"event\" id=\"${eventId.getAndIncrement()}\">" +
                "<query xmlns=\"$XMLNS_MIRACAST\" event=\"$event\"><param></param></query></iq>"
        )
    }

    // ------------------------------------------------------------------
    // 解析工具
    // ------------------------------------------------------------------

    private fun paramText(frame: String): String {
        val start = frame.indexOf("<param>")
        if (start < 0) return ""
        val end = frame.indexOf("</param>", start)
        if (end < 0) return ""
        return frame.substring(start + "<param>".length, end).trim()
    }

    private fun openingTag(xml: String, tag: String): String? {
        val start = xml.indexOf("<$tag")
        if (start < 0) return null
        val end = xml.indexOf('>', start)
        if (end < 0) return null
        return xml.substring(start, end + 1)
    }

    private fun attr(tag: String, name: String): String? {
        val match = Regex("\\b${Regex.escape(name)}\\s*=\\s*\"([^\"]*)\"").find(tag) ?: return null
        return match.groupValues[1]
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

    /** 优先用小米 MiLink 约定的 UDT 控制端口 6093，被占用再退回随机端口 */
    private fun bindServerSocket(): ServerSocket? {
        for (candidate in intArrayOf(MILINK_TCP_PORT, 0)) {
            val socket = runCatching {
                ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(candidate))
                }
            }.getOrElse {
                log.w("MiLink TCP 端口 $candidate 绑定失败: ${it.message}")
                null
            }
            if (socket != null) return socket
        }
        return null
    }

    /** 通告用的局域网网卡 MAC；读不到时用持久 deviceid 派生（单播 + 本地管理位） */
    private fun localMacAddress(): String {
        val fromInterface = runCatching {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .filter { it.name.startsWith("wlan") || it.name.startsWith("eth") }
                .mapNotNull { it.hardwareAddress?.joinToString(":") { b -> "%02x".format(b) } }
                .firstOrNull { it != "00:00:00:00:00:00" }
        }.getOrNull()
        return fromInterface ?: derivedMac()
    }

    private fun derivedMac(): String {
        val bytes = MessageDigest.getInstance("SHA-1")
            .digest(ensureDeviceId().toByteArray(Charsets.UTF_8))
        bytes[0] = ((bytes[0].toInt() and 0xFC) or 0x02).toByte()
        return (0 until 6).joinToString(":") { "%02x".format(bytes[it]) }
    }

    private fun ensureDeviceId(): String {
        val saved = SP.getString(MILINK_DEVICE_ID_SP_KEY, "")
        if (saved.isNotBlank()) return saved
        val id = UUID.randomUUID().toString()
        SP.putString(MILINK_DEVICE_ID_SP_KEY, id)
        return id
    }

    /** 单个手机连接：带写锁的 socket 包装 */
    private class Connection(val socket: Socket) {
        val input = BufferedInputStream(socket.getInputStream())
        val output = BufferedOutputStream(socket.getOutputStream())
        private val writeLock = Any()

        fun send(text: String): Boolean = synchronized(writeLock) {
            runCatching {
                output.write(text.toByteArray(Charsets.UTF_8))
                output.flush()
                true
            }.getOrDefault(false)
        }

        fun close() {
            runCatching { socket.close() }
        }
    }

    private const val XMLNS_MIRACAST = "http://www.xiaomi.com/milink/miracast"

    /** 小米 MiLink（UDT）控制端口约定值 */
    private const val MILINK_TCP_PORT = 6093
    private const val MILINK_DEVICE_ID_SP_KEY = "CAST_MILINK_DEVICEID"
    private const val CONNECTION_IDLE_TIMEOUT_MS = 120_000
    private const val MAX_FRAME = 64 * 1024
    private val IQ_END = "</iq>".toByteArray(Charsets.UTF_8)
    private val IP_PATTERN = Regex("[A-Za-z0-9.:_-]+")
}
