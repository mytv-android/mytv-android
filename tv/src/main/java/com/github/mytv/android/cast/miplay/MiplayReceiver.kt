package com.github.mytv.android.cast.miplay

import android.content.Context
import com.github.mytv.android.cast.CastStatus
import com.github.mytv.android.cast.DlnaRenderer
import com.github.mytv.android.cast.Mdns
import com.github.mytv.core.data.utils.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicLong

/**
 * 小米 MiPlay（妙播/米连）接收端：mDNS 通告 `_mi-connect._udp.local.`（SRV 56666，
 * TXT 的 appsData 带 8899 控制端口）+ 8899 二进制控制通道 + 反向 WFD 媒体接收。
 *
 * 手机在「投屏/妙播」列表看到本机后连 8899：本端先发 legacy 挑战，现代 MIUI 再走
 * SafetyData 双向鉴权；收到 `0x0000 OPEN` 的 `wfd://ip:port?mirrorMode=N` 后向手机
 * 拨 3 条 TCP 收 RTP/MPEG-TS。视频/音频解包复用项目现有的 WfdTsDemux → CastMirrorBus。
 */
object MiplayReceiver {

    private val log = Logger.create("MiplayReceiver")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private const val SERVICE_TYPE = "_mi-connect._udp.local."
    private const val LAN_SERVICE_TYPE = "_miplay_lan._tcp.local."
    private const val LAN_SERVICE_PORT = 5355
    private const val SERVICE_PORT = 56666
    private const val PREFERRED_CONTROL_PORT = 8899
    private const val HANDSHAKE_TIMEOUT_MS = 15_000L
    private const val SESSION_IDLE_TIMEOUT_MS = 30_000L

    @Volatile private var running = false
    @Volatile private var port = 0
    @Volatile private var onMirrorStart: (() -> Unit)? = null

    /** 接收端共享音量（手机滑条），与系统音量解耦 */
    @Volatile private var volume = 50

    private var serverSocket: ServerSocket? = null
    private var responder: Mdns.MdnsResponder? = null
    private var lanResponder: Mdns.MdnsResponder? = null
    private var acceptJob: Job? = null
    private val connectionLock = Any()

    /** 当前持有输出槽的控制会话（同一时间只允许一个手机投送） */
    private var activeOwner: MiplayControlSession? = null
    private var currentWfd: MiplayWfd? = null

    fun start(context: Context, onMirrorStart: () -> Unit) {
        this.onMirrorStart = onMirrorStart
        if (running) return

        val server = bindServerSocket()
        if (server == null) {
            log.w("MiPlay TCP 端口绑定失败")
            return
        }
        serverSocket = server
        port = server.localPort
        running = true

        val deviceId = MiplayIdentity.deviceId()
        val displayName = Mdns.deviceDisplayName()
        responder = runCatching {
            Mdns.MdnsResponder(
                instance = MiplayIdentity.instanceLabel(displayName, deviceId),
                serviceType = SERVICE_TYPE,
                port = SERVICE_PORT,
                txt = MiplayIdentity.txtRecords(displayName, deviceId, port),
                ipProvider = { DlnaRenderer.localIpAddress() },
            ).also { it.start(context) }
        }.getOrElse {
            log.w("MiPlay mDNS 通告启动失败: ${it.message}")
            runCatching { server.close() }
            serverSocket = null
            running = false
            port = 0
            return
        }

        // 「投屏」镜像发现走另一条通道：_miplay_lan._tcp @ UDP 5355（SRV 端口=控制口）。
        // 失败不影响 5353 的 _mi-connect 通告。
        lanResponder = runCatching {
            val mac = MiplayIdentity.lanMac(deviceId)
            Mdns.MdnsResponder(
                instance = MiplayIdentity.lanDeviceId(mac),
                serviceType = LAN_SERVICE_TYPE,
                port = port,
                txt = MiplayIdentity.lanTxtRecords(mac, MiplayIdentity.idHash(deviceId)),
                ipProvider = { DlnaRenderer.localIpAddress() },
                listenPort = LAN_SERVICE_PORT,
                hostLabel = MiplayIdentity.lanHostLabel(mac),
            ).also { it.start(context) }
        }.onFailure {
            log.w("MiPlay 5355 通告启动失败: ${it.message}")
        }.getOrNull()

        CastStatus.miplayRunning = true
        CastStatus.miplayPort = port
        acceptJob = scope.launch {
            while (isActive && running) {
                val socket = try {
                    server.accept()
                } catch (_: Exception) {
                    break
                }
                runCatching { socket.tcpNoDelay = true }
                scope.launch { handleControl(socket) }
            }
            if (running) {
                log.w("MiPlay accept 循环意外退出，停止接收端")
                stop()
            }
        }
        log.i("MiPlay 接收端已启动: control=:$port advertise=$SERVICE_PORT")
    }

    fun stop() {
        if (!running) return
        running = false
        CastStatus.miplayRunning = false
        CastStatus.miplayPort = 0
        CastStatus.miplaySessionActive = false
        runCatching { acceptJob?.cancel() }
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        responder?.stop()
        responder = null
        lanResponder?.stop()
        lanResponder = null
        synchronized(connectionLock) {
            activeOwner = null
            currentWfd?.stop()
            currentWfd = null
        }
        port = 0
        onMirrorStart = null
        log.i("MiPlay 接收端已停止")
    }

    fun isRunning(): Boolean = running

    fun listenPort(): Int = port

    // ------------------------------------------------------------------
    // 控制连接
    // ------------------------------------------------------------------

    private fun handleControl(socket: Socket) {
        // SafetyData 的密钥由端点字符串派生，IPv4-mapped IPv6（::ffff:a.b.c.d）会让
        // 本端和手机算出的密钥不同，必须先还原成点分 IPv4。
        val peerHost = normalizeHost(socket.inetAddress?.hostAddress)
        val peerPort = socket.port
        val localHost = normalizeHost(socket.localAddress?.hostAddress)
        val localPort = socket.localPort
        val input = runCatching { BufferedInputStream(socket.getInputStream()) }.getOrNull()
        val output = runCatching { BufferedOutputStream(socket.getOutputStream()) }.getOrNull()
        if (input == null || output == null) {
            runCatching { socket.close() }
            return
        }
        val writeLock = Any()
        val session = MiplayControlSession(
            localHost = localHost,
            localPort = localPort,
            peerHost = peerHost,
            peerPort = peerPort,
            friendlyName = Mdns.deviceDisplayName(),
            deviceId = MiplayIdentity.deviceId(),
            initialVolume = volume,
            volumeProvider = { volume },
            onVolumeChanged = { volume = it },
            write = { frames ->
                synchronized(writeLock) {
                    for (wire in frames) output.write(wire)
                    output.flush()
                }
            },
        )
        val decoder = MiplayProtocol.FrameDecoder()
        val buffer = ByteArray(16 * 1024)
        val handshakeDeadline = System.currentTimeMillis() + HANDSHAKE_TIMEOUT_MS
        val lastActivity = AtomicLong(System.currentTimeMillis())
        var ownsSlot = false
        try {
            session.start()
            log.i("MiPlay 控制连接: $peerHost:$peerPort")
            while (running && scope.isActive) {
                socket.soTimeout = 1000
                val read = try {
                    input.read(buffer)
                } catch (_: SocketTimeoutException) {
                    val now = System.currentTimeMillis()
                    if (session.phase() != MiplayControlSession.Phase.OPENED &&
                        now > handshakeDeadline
                    ) {
                        log.w("MiPlay 握手超时")
                        break
                    }
                    if (now - lastActivity.get() > SESSION_IDLE_TIMEOUT_MS) {
                        log.w("MiPlay 控制会话空闲超时")
                        break
                    }
                    continue
                } catch (_: Exception) {
                    break
                }
                if (read < 0) break
                lastActivity.set(System.currentTimeMillis())
                val frames = try {
                    decoder.feed(buffer, 0, read)
                } catch (e: Exception) {
                    log.w("MiPlay 帧解析失败: ${e.message}")
                    break
                }
                var finish = false
                for (frame in frames) {
                    val result = try {
                        session.step(frame)
                    } catch (e: Exception) {
                        log.w("MiPlay 命令处理失败: ${e.message}")
                        null
                    }
                    if (result == null) {
                        finish = true
                        break
                    }
                    log.i(
                        "MiPlay <- 0x%04x seq=%d len=%d: %s".format(
                            frame.command, frame.sequence, frame.payload.size, result.reason,
                        )
                    )
                    val request = result.openRequest
                    if (request != null) {
                        ownsSlot = claimSlot(session)
                        if (!ownsSlot) {
                            log.w("MiPlay 拒绝并发投送（已有活动会话）")
                            finish = true
                            break
                        }
                        startWfd(request, session, lastActivity)
                    }
                    if (result.closeRequested || !result.accepted) {
                        finish = true
                        break
                    }
                }
                if (finish) break
            }
        } catch (t: Throwable) {
            log.w("MiPlay 控制连接异常: ${t.javaClass.simpleName}: ${t.message}")
        } finally {
            runCatching { socket.close() }
            session.close()
            releaseSlot(session, ownsSlot)
            log.i("MiPlay 控制连接结束: $peerHost:$peerPort")
        }
    }

    private fun claimSlot(session: MiplayControlSession): Boolean = synchronized(connectionLock) {
        val owner = activeOwner
        if (owner != null && owner !== session) return false
        activeOwner = session
        true
    }

    private fun releaseSlot(session: MiplayControlSession, ownsSlot: Boolean) {
        if (!ownsSlot) return
        synchronized(connectionLock) {
            if (activeOwner === session) {
                activeOwner = null
                currentWfd?.stop()
                currentWfd = null
                CastStatus.miplaySessionActive = false
            }
        }
    }

    private fun startWfd(
        request: MiplayProtocol.OpenRequest,
        session: MiplayControlSession,
        lastActivity: AtomicLong,
    ) {
        synchronized(connectionLock) {
            currentWfd?.stop()
            currentWfd = null
            // 旧 WFD 的 onEnd 可能刚把 activeOwner 清空（重复 OPEN），重新占住输出槽
            activeOwner = session
            val wfd = MiplayWfd(
                host = request.host,
                port = request.port,
                mirrorMode = request.mirrorMode,
                sourceAddress = request.host,
                onMirrorStart = { runCatching { onMirrorStart?.invoke() } },
                onMediaStarted = { session.mediaStarted() },
                onMediaActivity = { lastActivity.set(System.currentTimeMillis()) },
                onEnd = {
                    synchronized(connectionLock) {
                        if (activeOwner === session) {
                            activeOwner = null
                            CastStatus.miplaySessionActive = false
                        }
                    }
                },
            )
            currentWfd = wfd
            CastStatus.miplaySessionActive = true
            log.i("MiPlay OPEN -> WFD ${request.host}:${request.port} mirrorMode=${request.mirrorMode}")
            wfd.connect()
        }
    }

    /** `::ffff:192.168.1.2` → `192.168.1.2`；其它形式原样返回 */
    private fun normalizeHost(host: String?): String {
        val value = host.orEmpty()
        val prefix = "::ffff:"
        return if (value.startsWith(prefix, ignoreCase = true) && value.indexOf('.', prefix.length) > 0) {
            value.substring(prefix.length)
        } else {
            value
        }
    }

    private fun bindServerSocket(): ServerSocket? {
        for (candidate in intArrayOf(PREFERRED_CONTROL_PORT, 0)) {
            val socket = runCatching {
                ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(candidate))
                }
            }.getOrElse {
                log.w("MiPlay TCP 端口 $candidate 绑定失败: ${it.message}")
                null
            }
            if (socket != null) return socket
        }
        return null
    }
}
