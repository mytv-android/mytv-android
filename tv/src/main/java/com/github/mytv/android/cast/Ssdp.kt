package com.github.mytv.android.cast

import android.content.Context
import android.net.wifi.WifiManager
import com.github.mytv.android.utlis.LanIp
import com.github.mytv.core.data.utils.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.DatagramPacket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.SocketException
import java.net.SocketTimeoutException

/**
 * SSDP（UPnP 发现协议）工具。
 * - 发送端 [SsdpScanner]：周期组播 M-SEARCH、被动收 NOTIFY ssdp:alive/byebye
 * - 接收端 [SsdpResponder]：回应 M-SEARCH（单播回源）、周期 NOTIFY ssdp:alive、停止时发 byebye
 */
object Ssdp {
    private val log = Logger.create("Ssdp")

    /** SSDP 组播地址与端口 */
    const val MULTICAST_ADDRESS = "239.255.255.250"
    const val PORT = 1900

    /** 发现广播的有效期（秒） */
    const val MAX_AGE = 1800

    /** 接收端 NOTIFY alive 周期（毫秒），CACHE-CONTROL 的三分之一 */
    private const val ALIVE_INTERVAL_MS = 600_000L

    /** 发送端 M-SEARCH 周期（毫秒） */
    private const val SEARCH_INTERVAL_MS = 3_000L

    const val NT_ROOT_DEVICE = "upnp:rootdevice"
    const val NT_MEDIARENDERER = "urn:schemas-upnp-org:device:MediaRenderer:1"
    const val NT_AVTRANSPORT = "urn:schemas-upnp-org:service:AVTransport:1"
    const val NT_RENDERING_CONTROL = "urn:schemas-upnp-org:service:RenderingControl:1"
    const val NT_CONNECTION_MANAGER = "urn:schemas-upnp-org:service:ConnectionManager:1"

    const val SERVER_INFO = "Android UPnP/1.0 mytv/1.0"

    /** 接收端对外通告的全部 NT/ST 集合（rootdevice + uuid + 设备类型 + 三个服务） */
    fun rendererNts(udn: String): List<String> = listOf(
        NT_ROOT_DEVICE,
        udn,
        NT_MEDIARENDERER,
        NT_AVTRANSPORT,
        NT_RENDERING_CONTROL,
        NT_CONNECTION_MANAGER,
    )

    /** USN 规则：uuid NT 的 USN 就是 UDN 本身，其余为 UDN::NT */
    fun usnFor(udn: String, nt: String): String = if (nt == udn) udn else "$udn::$nt"

    /** 从 USN 提取设备 UDN（uuid:xxx），形如 "uuid:xxx::urn:..." 或裸 "uuid:xxx" */
    fun usnToUdn(usn: String): String? {
        val udn = usn.trim().substringBefore("::")
        return udn.takeIf { it.startsWith("uuid:") && it.length > 5 }
    }

    /** 解析一帧 SSDP 报文，不关心的报文返回 null */
    fun parse(data: ByteArray, length: Int): SsdpAnnouncement? = runCatching {
        val text = String(data, 0, length, Charsets.UTF_8)
        val lines = text.split("\r\n", "\n")
        val first = lines.firstOrNull()?.trim().orEmpty()
        val headers = HashMap<String, String>()
        for (line in lines.drop(1)) {
            val idx = line.indexOf(':')
            if (idx <= 0) continue
            headers[line.substring(0, idx).trim().uppercase()] = line.substring(idx + 1).trim()
        }
        when {
            // M-SEARCH 单播响应
            first.startsWith("HTTP/1.1 200") || first.startsWith("HTTP/1.0 200") -> {
                val st = headers["ST"].orEmpty()
                if (st != NT_MEDIARENDERER) return@runCatching null
                SsdpAnnouncement(
                    location = headers["LOCATION"].orEmpty(),
                    usn = headers["USN"].orEmpty(),
                    ntOrSt = st,
                    alive = true,
                )
            }
            // NOTIFY 组播（alive/byebye）
            first.startsWith("NOTIFY") -> {
                val nt = headers["NT"].orEmpty()
                // 只关心设备级通告（设备类型或 uuid），服务级通告由同一 USN 去重
                if (nt != NT_MEDIARENDERER && !nt.startsWith("uuid:")) return@runCatching null
                when (headers["NTS"]) {
                    "ssdp:alive" -> SsdpAnnouncement(
                        location = headers["LOCATION"].orEmpty(),
                        usn = headers["USN"].orEmpty(),
                        ntOrSt = nt,
                        alive = true,
                    )
                    "ssdp:byebye" -> SsdpAnnouncement(
                        location = "",
                        usn = headers["USN"].orEmpty(),
                        ntOrSt = nt,
                        alive = false,
                    )
                    else -> null
                }
            }
            else -> null
        }
    }.onFailure {
        log.w("SSDP 报文解析失败: ${it.message}")
    }.getOrNull()

    /** 组播锁：不持锁 Android 会过滤组播包，收不到 NOTIFY 与 M-SEARCH */
    internal fun acquireMulticastLock(context: Context, tag: String): WifiManager.MulticastLock? =
        runCatching {
            val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                ?: return@runCatching null
            wifi.createMulticastLock(tag).apply {
                setReferenceCounted(false)
                acquire()
            }
        }.onFailure {
            log.w("MulticastLock 获取失败: ${it.message}")
        }.getOrNull()

    /** 绑定 1900 并加入组播组的 socket（无参构造会先绑随机端口，再 bind 必抛 already bound——必须用未绑定构造） */
    private fun buildSocket(): MulticastSocket {
        val socket = MulticastSocket(null as java.net.SocketAddress?)
        socket.reuseAddress = true
        socket.bind(InetSocketAddress(PORT))
        val group = InetAddress.getByName(MULTICAST_ADDRESS)
        // 逐网卡加入组播组：盒子常同时有以太网/Wi-Fi/p2p 多块网卡，只按默认路由加入时，
        // 手机那边的 M-SEARCH 从另一块网卡进来就收不到（表现为「搜不到设备」）
        val joined = mutableListOf<String>()
        for (intf in multicastInterfaces()) {
            val ok = runCatching {
                socket.joinGroup(InetSocketAddress(group, PORT), intf)
                true
            }.getOrDefault(false)
            if (ok) joined.add(intf.name)
        }
        if (joined.isEmpty()) {
            runCatching { socket.joinGroup(group) }
                .onFailure { log.w("SSDP 加入组播组失败: ${it.message}") }
        } else {
            multicastInterfaces().firstOrNull { it.inetAddresses.toList().any { a -> a.hostAddress == LanIp.get() } }
                ?.let { intf -> runCatching { socket.networkInterface = intf } }
            log.i("SSDP 组播组已加入: ${joined.joinToString()}")
        }
        socket.soTimeout = 1000
        return socket
    }

    /** 参与组播的物理网卡：启用、支持组播、有 IPv4 地址；排除 p2p/rmnet/tun 等虚拟网卡（mDNS 共用） */
    internal fun multicastInterfaces(): List<NetworkInterface> = runCatching {
        NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
    }.getOrDefault(emptyList())
        .filter { intf ->
            runCatching {
                intf.isUp && intf.supportsMulticast() && !intf.isLoopback &&
                    intf.inetAddresses.toList().any { it is Inet4Address && !it.isLinkLocalAddress } &&
                    !isVirtualInterface(intf.name)
            }.getOrDefault(false)
        }
        .sortedBy { if (it.name.startsWith("wlan") || it.name.startsWith("eth")) 0 else 1 }

    /** 虚拟/移动数据网卡：局域网投屏发现不应走这些接口 */
    private fun isVirtualInterface(name: String): Boolean =
        name.startsWith("p2p") || name.startsWith("rmnet") || name.startsWith("tun") ||
            name.startsWith("dummy") || name.startsWith("ip6tnl")

    /** 组播发送一帧 SSDP 报文 */
    private fun sendMulticast(socket: MulticastSocket, message: String) {
        val bytes = message.toByteArray(Charsets.UTF_8)
        socket.send(DatagramPacket(bytes, bytes.size, InetAddress.getByName(MULTICAST_ADDRESS), PORT))
    }

    private fun message(vararg lines: String): String = lines.joinToString("\r\n") + "\r\n\r\n"

    /** SSDP 发现结果（alive/M-SEARCH 响应）或下线通知（byebye） */
    data class SsdpAnnouncement(
        /** 设备描述 XML 地址（byebye 时为空） */
        val location: String,
        /** USN，含设备 uuid */
        val usn: String,
        /** NOTIFY 的 NT 或 M-SEARCH 响应的 ST */
        val ntOrSt: String,
        /** true=设备在线；false=byebye 下线 */
        val alive: Boolean,
    )

    /**
     * 发送端（DMC）SSDP 扫描器：周期 M-SEARCH + 被动收 NOTIFY。
     * 回调在 IO 线程触发。
     */
    class SsdpScanner(
        private val scope: CoroutineScope,
        private val onAnnouncement: (SsdpAnnouncement) -> Unit,
    ) {
        private val log = Logger.create("SsdpScanner")
        private var job: Job? = null

        fun start(context: Context) {
            if (job?.isActive == true) return
            job = scope.launch(Dispatchers.IO) {
                val lock = acquireMulticastLock(context, "mytv-dlna-scan")
                val socket = try {
                    buildSocket()
                } catch (e: Exception) {
                    log.e("SSDP socket 创建失败", e)
                    runCatching { lock?.release() }
                    return@launch
                }
                val buf = ByteArray(4096)
                val packet = DatagramPacket(buf, buf.size)
                var lastSearch = 0L
                try {
                    while (isActive) {
                        // 每 3 秒发一轮 M-SEARCH
                        val now = System.currentTimeMillis()
                        if (now - lastSearch >= SEARCH_INTERVAL_MS) {
                            lastSearch = now
                            runCatching {
                                sendMulticast(
                                    socket,
                                    message(
                                        "M-SEARCH * HTTP/1.1",
                                        "HOST: $MULTICAST_ADDRESS:$PORT",
                                        "MAN: \"ssdp:discover\"",
                                        "MX: 3",
                                        "ST: $NT_MEDIARENDERER",
                                    )
                                )
                            }.onFailure { log.w("M-SEARCH 发送失败: ${it.message}") }
                        }
                        try {
                            packet.length = buf.size
                            socket.receive(packet)
                        } catch (_: SocketTimeoutException) {
                            continue
                        } catch (_: SocketException) {
                            break
                        }
                        parse(buf, packet.length)?.let(onAnnouncement)
                    }
                } finally {
                    runCatching { socket.close() }
                    runCatching { lock?.release() }
                }
            }
        }

        fun stop() {
            job?.cancel()
            job = null
        }
    }

    /**
     * 接收端（DMR）SSDP 应答器。
     * M-SEARCH 按 ST 匹配后单播回源；周期 NOTIFY ssdp:alive（600 秒一轮全部 NT）；
     * stop 时先发 ssdp:byebye 再收尾。
     */
    class SsdpResponder(
        private val udn: String,
        private val locationProvider: () -> String,
    ) {
        private val log = Logger.create("SsdpResponder")
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private var loopJob: Job? = null

        @Volatile private var socket: MulticastSocket? = null
        private var lock: WifiManager.MulticastLock? = null

        private val nts = rendererNts(udn)

        fun start(context: Context) {
            if (loopJob?.isActive == true) return
            loopJob = scope.launch(Dispatchers.IO) {
                val l = acquireMulticastLock(context, "mytv-dlna-responder")
                lock = l
                val s = try {
                    buildSocket()
                } catch (e: Exception) {
                    log.e("SSDP socket 创建失败", e)
                    runCatching { l?.release() }
                    return@launch
                }
                socket = s
                val buf = ByteArray(4096)
                val packet = DatagramPacket(buf, buf.size)
                var lastAlive = 0L
                try {
                    while (isActive) {
                        // 启动立即发一轮 alive，之后每 600 秒一轮
                        val now = System.currentTimeMillis()
                        if (now - lastAlive >= ALIVE_INTERVAL_MS) {
                            lastAlive = now
                            runCatching { sendAliveAll(s) }
                                .onFailure { log.w("alive 通告发送失败: ${it.message}") }
                        }
                        try {
                            packet.length = buf.size
                            s.receive(packet)
                        } catch (_: SocketTimeoutException) {
                            continue
                        } catch (_: SocketException) {
                            break
                        }
                        try {
                            handlePacket(s, buf, packet)
                        } catch (e: Exception) {
                            // 应答是单播回源：发送失败（网卡/路由异常）以前被静默吞掉，表现为「搜不到设备」
                            log.w("SSDP 应答失败: ${e.message}")
                        }
                    }
                } finally {
                    runCatching { s.close() }
                    runCatching { l?.release() }
                    socket = null
                    lock = null
                }
            }
        }

        /** 停止：先发 byebye（IO 线程异步发送），再停收包循环 */
        fun stop() {
            loopJob?.cancel()
            loopJob = null
            scope.launch(Dispatchers.IO) {
                val s = socket
                if (s != null && !s.isClosed) {
                    runCatching { sendByebyeAll(s) }
                    runCatching { s.close() }
                }
                runCatching { lock?.release() }
                lock = null
                socket = null
            }
        }

        private fun handlePacket(socket: MulticastSocket, buf: ByteArray, packet: DatagramPacket) {
            val text = String(buf, 0, packet.length, Charsets.UTF_8)
            val lines = text.split("\r\n", "\n")
            if (!lines.firstOrNull()?.trim().orEmpty().startsWith("M-SEARCH", ignoreCase = true)) return
            val headers = HashMap<String, String>()
            for (line in lines.drop(1)) {
                val idx = line.indexOf(':')
                if (idx <= 0) continue
                headers[line.substring(0, idx).trim().uppercase()] = line.substring(idx + 1).trim()
            }
            val source = "${packet.address?.hostAddress}:${packet.port}"
            // MAN 按规范必须是 "ssdp:discover"；个别发送端省略，按缺省值放行
            val man = headers["MAN"].orEmpty()
            if (man.isNotEmpty() && !man.contains("ssdp:discover", ignoreCase = true)) {
                log.d("SSDP M-SEARCH 忽略（MAN=$man, 来自 $source）")
                return
            }
            val st = headers["ST"].orEmpty()
            // ssdp:all 回应全部，否则大小写不敏感地匹配自己通告的 NT
            val matchSts = when {
                st.equals("ssdp:all", ignoreCase = true) -> nts
                nts.any { it.equals(st, ignoreCase = true) } -> listOf(st)
                else -> {
                    log.i("SSDP M-SEARCH 未匹配 ST=$st（来自 $source）")
                    return
                }
            }
            log.i("SSDP 回应 M-SEARCH ST=$st（来自 $source，共 ${matchSts.size} 条）")
            val location = locationProvider()
            for (matchSt in matchSts) {
                val response = message(
                    "HTTP/1.1 200 OK",
                    "CACHE-CONTROL: max-age=$MAX_AGE",
                    "EXT:",
                    "LOCATION: $location",
                    "SERVER: $SERVER_INFO",
                    "ST: $matchSt",
                    "USN: ${usnFor(udn, matchSt)}",
                )
                val bytes = response.toByteArray(Charsets.UTF_8)
                socket.send(DatagramPacket(bytes, bytes.size, packet.address, packet.port))
            }
        }

        private fun sendAliveAll(socket: MulticastSocket) {
            val location = locationProvider()
            for (nt in nts) {
                sendMulticast(
                    socket,
                    message(
                        "NOTIFY * HTTP/1.1",
                        "HOST: $MULTICAST_ADDRESS:$PORT",
                        "CACHE-CONTROL: max-age=$MAX_AGE",
                        "LOCATION: $location",
                        "NT: $nt",
                        "NTS: ssdp:alive",
                        "SERVER: $SERVER_INFO",
                        "USN: ${usnFor(udn, nt)}",
                    )
                )
            }
        }

        private fun sendByebyeAll(socket: MulticastSocket) {
            for (nt in nts) {
                sendMulticast(
                    socket,
                    message(
                        "NOTIFY * HTTP/1.1",
                        "HOST: $MULTICAST_ADDRESS:$PORT",
                        "NT: $nt",
                        "NTS: ssdp:byebye",
                        "USN: ${usnFor(udn, nt)}",
                    )
                )
            }
        }
    }
}
