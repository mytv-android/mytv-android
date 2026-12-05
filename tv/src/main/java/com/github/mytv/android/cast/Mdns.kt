package com.github.mytv.android.cast

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import com.github.mytv.android.utlis.LanIp
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.core.data.utils.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.SocketException
import java.net.SocketTimeoutException

/**
 * 极简 mDNS（DNS-SD）工具：原生 UDP 组播 224.0.0.251:5353，不用 NsdManager/dnsjava。
 * - 发送端 [MdnsQuerier]：周期 PTR 查询 serviceType（默认 _airplay._tcp.local.，可传
 *   [GOOGLE_CAST_SERVICE] 等），收到 PTR 后对实例补 SRV/TXT 查询、对 SRV 目标主机补
 *   A/AAAA 查询（A/AAAA 答案常随应答在 additional 里，就地取用）
 * - 接收端 [MdnsResponder]：收到匹配的 PTR/ANY 查询回完整服务记录（5353 来的查询组播 + 单播，
 *   其余单播回源）；启动时先向组播地址发一次完整响应（announce），之后每 300 秒重复
 *
 * DNS 报文自编自解：header / question / RR（PTR/SRV/TXT/A/AAAA），域名解析支持压缩指针，
 * 标签按原始 UTF-8 字节收发（解析侧兼容对端 \DDD 文本转义）。
 */
object Mdns {
    private val log = Logger.create("Mdns")

    /** mDNS 组播地址与端口 */
    const val MULTICAST_ADDRESS = "224.0.0.251"
    const val PORT = 5353

    /** AirPlay 服务类型域名 */
    const val AIRPLAY_SERVICE = "_airplay._tcp.local."

    /** RAOP（AirPlay 音频/镜像）服务类型域名 */
    const val RAOP_SERVICE = "_raop._tcp.local."

    /** Google Cast 服务类型域名 */
    const val GOOGLE_CAST_SERVICE = "_googlecast._tcp.local."

    /** 小米米联（MiLink）服务类型域名 */
    const val MILINK_SERVICE = "_milink._tcp.local."

    /** 资源记录类型 */
    private const val TYPE_A = 1
    private const val TYPE_PTR = 12
    private const val TYPE_TXT = 16
    private const val TYPE_AAAA = 28
    private const val TYPE_SRV = 33

    /** class IN；唯一记录（SRV/TXT/A）组播时应答 class 最高位为 cache-flush */
    private const val CLASS_IN = 1
    private const val CACHE_FLUSH = 0x8000

    /** PTR（共享记录）TTL，DNS-SD 推荐 4500 秒 */
    private const val TTL_PTR = 4500L

    /** 唯一记录（SRV/TXT/A）TTL */
    private const val TTL_UNIQUE = 120L

    /** 发送端 PTR 查询周期（毫秒） */
    private const val QUERY_INTERVAL_MS = 3_000L

    /** 服务 15 秒无刷新过期（毫秒） */
    private const val SERVICE_EXPIRE_MS = 15_000L

    /** 接收端通告周期（毫秒） */
    private const val ANNOUNCE_INTERVAL_MS = 300_000L

    /** 同一服务组播应答的最小间隔（毫秒，RFC 6762 §6 每条记录每秒至多组播一次） */
    private const val MULTICAST_REPLY_INTERVAL_MS = 1_000L

    /** 未匹配查询日志节流窗口（毫秒）：同一问题 30 秒内只进运行日志一次 */
    private const val QUERY_LOG_INTERVAL_MS = 30_000L

    private val BACKSLASH = '\\'.code.toByte()

    /** mDNS 解析出的完整服务（PTR + SRV + TXT + A/AAAA 组装齐） */
    data class MdnsService(
        /** 实例名（不含服务类型后缀） */
        val instance: String,
        /** 主机 IP（A/AAAA 解析结果） */
        val host: String,
        val port: Int,
        /** TXT 键值（键统一小写，DNS-SD 键不区分大小写） */
        val txt: Map<String, String>,
    )

    /**
     * 投屏设备显示名：设置面板可自定义（[Configs.castDeviceName]，空则用机型名），
     * DLNA friendlyName / CastV2 fn / 各 mDNS 实例名共用同一来源，
     * 发送端扫描排除自己（[AirPlaySender]）也据此匹配，改名后保持一致。
     */
    fun deviceDisplayName(): String {
        val custom = Configs.castDeviceName.trim()
        return if (custom.isNotEmpty()) custom else Build.MODEL
    }

    /** 本机默认实例名：显示名中空格和点替换为 '-'（发送端排除自己、接收端通告共用） */
    fun deviceInstanceName(): String = deviceDisplayName().replace(' ', '-').replace('.', '-')

    private val querySeen = HashMap<String, Long>()

    /**
     * 记录收到但本应答器不负责的 mDNS 查询：排查「手机投屏列表搜不到设备」时，
     * 在运行日志里能看到手机实际在找哪些服务类型（如 _airkan._tcp / _miplay_lan._tcp）。
     */
    private fun logQuerySeen(name: String, type: Int) {
        val key = "$name/$type"
        val now = System.currentTimeMillis()
        synchronized(querySeen) {
            if (now - (querySeen[key] ?: 0L) < QUERY_LOG_INTERVAL_MS) return
            if (querySeen.size > 128) querySeen.clear()
            querySeen[key] = now
        }
        log.i("mDNS 收到查询: $name type=$type")
    }

    /** 绑定 [listenPort]（默认 5353）并加入组播组；无参构造会先绑随机端口，再 bind 必抛 already bound */
    private fun buildSocket(listenPort: Int = PORT): MulticastSocket {
        val socket = MulticastSocket(null as java.net.SocketAddress?)
        socket.reuseAddress = true
        socket.bind(InetSocketAddress(listenPort))
        val group = InetAddress.getByName(MULTICAST_ADDRESS)
        // 逐网卡加入组播组（与 Ssdp 同一套处理）：盒子多网卡时只按默认路由加入，
        // 手机/iPhone 的 mDNS 查询从另一块网卡进来就收不到，表现为投屏列表里搜不到设备
        val joined = mutableListOf<String>()
        for (intf in Ssdp.multicastInterfaces()) {
            val ok = runCatching {
                socket.joinGroup(InetSocketAddress(group, listenPort), intf)
                true
            }.getOrDefault(false)
            if (ok) joined.add(intf.name)
        }
        if (joined.isEmpty()) {
            runCatching { socket.joinGroup(group) }
                .onFailure { log.w("mDNS 加入组播组失败: ${it.message}") }
        } else {
            Ssdp.multicastInterfaces().firstOrNull { intf ->
                intf.inetAddresses.toList().any { it.hostAddress == LanIp.get() }
            }?.let { intf -> runCatching { socket.networkInterface = intf } }
            log.i("mDNS 组播组已加入: ${joined.joinToString()}")
        }
        socket.soTimeout = 1000
        return socket
    }

    /** 组播发送一帧 DNS 报文（端口默认 5353；MiPlay 的 5355 通道走同一份编解码） */
    private fun send(socket: MulticastSocket, data: ByteArray, port: Int = PORT) {
        socket.send(DatagramPacket(data, data.size, InetAddress.getByName(MULTICAST_ADDRESS), port))
    }

    // ------------------------------------------------------------------
    // DNS 报文编解码
    // ------------------------------------------------------------------

    private class DnsQuestion(val name: String, val type: Int)

    private class DnsSrv(val port: Int, val target: String)

    /** 一条资源记录：RDATA 按 PTR/SRV/TXT/A/AAAA 解出，其余类型只留元信息 */
    private class DnsRecord(
        val name: String,
        val type: Int,
        val ttl: Long,
        val ptr: String? = null,
        val srv: DnsSrv? = null,
        val txt: Map<String, String>? = null,
        val address: String? = null,
    )

    private class DnsMessage(
        val txId: Int,
        val isResponse: Boolean,
        val questions: List<DnsQuestion>,
        /** 应答/权威/附加三段全部合并（mDNS 解析侧通常不区分） */
        val records: List<DnsRecord>,
    )

    /** DNS 报文读取器（整数全大端），域名支持压缩指针 */
    private class Reader(val data: ByteArray) {
        var pos = 0

        fun u8(): Int {
            if (pos >= data.size) throw IllegalArgumentException("报文越界")
            return data[pos++].toInt() and 0xFF
        }

        fun u16(): Int = (u8() shl 8) or u8()

        fun u32(): Long {
            var value = 0L
            repeat(4) { value = (value shl 8) or u8().toLong() }
            return value
        }

        /**
         * 读一个域名：标签逐段拼接；遇压缩指针（高两位 11，后 14 位偏移）跳过去继续读，
         * 本域名的最终读取位置回到第一个指针之后（指针参与防环）
         */
        fun name(): String {
            val labels = ArrayList<String>(4)
            var jumped = false
            var resumePos = 0
            val seen = HashSet<Int>()
            while (true) {
                val len = u8()
                if (len == 0) break
                if (len and 0xC0 == 0xC0) {
                    if (pos >= data.size) throw IllegalArgumentException("压缩指针越界")
                    if (!jumped) {
                        resumePos = pos + 1
                        jumped = true
                    }
                    val offset = ((len and 0x3F) shl 8) or (data[pos++].toInt() and 0xFF)
                    if (!seen.add(offset)) throw IllegalArgumentException("压缩指针循环")
                    pos = offset
                    continue
                }
                if (len > 63 || pos + len > data.size) throw IllegalArgumentException("标签长度非法")
                labels.add(unescapeLabel(data, pos, len))
                pos += len
            }
            if (jumped) pos = resumePos
            // 末尾补根标签的点（DNS 名字都以根结束），与写入侧 "xxx.local." 形式对称
            return labels.joinToString(".") + "."
        }
    }

    /** 标签内容解析：\DDD 十进制转义还原（未转义的原始字节原样保留） */
    private fun unescapeLabel(data: ByteArray, offset: Int, len: Int): String {
        val out = ByteArray(len)
        var n = 0
        var i = 0
        while (i < len) {
            val b = data[offset + i]
            if (b == BACKSLASH && i + 3 < len &&
                isDigit(data[offset + i + 1]) && isDigit(data[offset + i + 2]) && isDigit(data[offset + i + 3])
            ) {
                out[n++] = (
                    digit(data[offset + i + 1]) * 100 + digit(data[offset + i + 2]) * 10 + digit(data[offset + i + 3])
                    ).toByte()
                i += 4
            } else {
                out[n++] = b
                i++
            }
        }
        return String(out, 0, n, Charsets.UTF_8)
    }

    private fun isDigit(b: Byte): Boolean = b >= '0'.code.toByte() && b <= '9'.code.toByte()

    private fun digit(b: Byte): Int = b - '0'.code.toByte()

    /** DNS 报文写入器（整数全大端），名字不做压缩（报文小） */
    private class Writer {
        val out = ByteArrayOutputStream(512)

        fun u8(value: Int) {
            out.write(value and 0xFF)
        }

        fun u16(value: Int) {
            u8(value ushr 8)
            u8(value)
        }

        fun u32(value: Long) {
            u16((value ushr 16).toInt())
            u16((value and 0xFFFF).toInt())
        }

        /** 写域名：按 '.' 拆标签（结尾根标签的空段跳过），最后补 0 结束 */
        fun name(name: String) {
            for (label in name.split('.')) {
                if (label.isEmpty()) continue
                val bytes = encodeLabel(label)
                out.write(bytes.size)
                out.write(bytes)
            }
            out.write(0)
        }

        /** 写一条 TXT 键值段：1 字节长度 + "key=value"（UTF-8，超 255 字节丢弃） */
        fun txtEntry(key: String, value: String) {
            val bytes = (if (value.isEmpty()) key else "$key=$value").toByteArray(Charsets.UTF_8)
            if (bytes.isEmpty() || bytes.size > 255) return
            out.write(bytes.size)
            out.write(bytes)
        }
    }

    /**
     * 标签编码：DNS 线上标签就是原始字节，中文按 UTF-8 直接写入。
     * \DDD 只是文本表示法，写进报文会被接收端当字面字符显示（iOS 投屏列表乱码根因）。
     * 超 63 字节上限时按 UTF-8 字符边界截断（实例名远短于此，仅防御）。
     */
    private fun encodeLabel(label: String): ByteArray {
        val bytes = label.toByteArray(Charsets.UTF_8)
        if (bytes.size <= 63) return bytes
        var end = 63
        while (end > 0 && (bytes[end].toInt() and 0xC0) == 0x80) end--
        return bytes.copyOf(end)
    }

    /** 解析一帧 DNS 报文，格式非法返回 null */
    private fun parse(data: ByteArray, length: Int): DnsMessage? = runCatching {
        val reader = Reader(data.copyOf(length))
        val txId = reader.u16() // 标准 mDNS 为 0；MiPlay 的 5355 解析器要求回显
        val flags = reader.u16()
        val questionCount = reader.u16()
        val answerCount = reader.u16()
        val authorityCount = reader.u16()
        val additionalCount = reader.u16()
        val questions = ArrayList<DnsQuestion>(questionCount)
        repeat(questionCount) {
            val name = reader.name()
            val type = reader.u16()
            reader.u16() // qclass
            questions.add(DnsQuestion(name, type))
        }
        val total = answerCount + authorityCount + additionalCount
        val records = ArrayList<DnsRecord>(total)
        repeat(total) { records.add(readRecord(reader)) }
        DnsMessage(
            txId = txId,
            isResponse = flags and 0x8000 != 0,
            questions = questions,
            records = records,
        )
    }.onFailure {
        log.w("mDNS 报文解析失败: ${it.message}")
    }.getOrNull()

    private fun readRecord(reader: Reader): DnsRecord {
        val name = reader.name()
        val type = reader.u16()
        reader.u16() // class
        val ttl = reader.u32()
        val rdLength = reader.u16()
        val end = reader.pos + rdLength
        if (end > reader.data.size) throw IllegalArgumentException("RDATA 越界")
        var ptr: String? = null
        var srv: DnsSrv? = null
        var txt: Map<String, String>? = null
        var address: String? = null
        when (type) {
            TYPE_PTR -> ptr = reader.name()
            TYPE_SRV -> {
                reader.u16() // priority
                reader.u16() // weight
                val port = reader.u16()
                val target = reader.name()
                srv = DnsSrv(port, target)
            }
            TYPE_TXT -> txt = parseTxt(reader, rdLength)
            TYPE_A -> if (rdLength == 4) {
                val a = reader.u8()
                val b = reader.u8()
                val c = reader.u8()
                val d = reader.u8()
                address = "$a.$b.$c.$d"
            }
            TYPE_AAAA -> if (rdLength == 16) {
                val sb = StringBuilder(39)
                for (i in 0 until 8) {
                    if (i > 0) sb.append(':')
                    sb.append(reader.u16().toString(16))
                }
                address = sb.toString()
            }
        }
        // 无论上面按类型读到哪，都对齐到记录末尾（未知类型直接跳过）
        reader.pos = end
        return DnsRecord(name, type, ttl, ptr, srv, txt, address)
    }

    /** TXT rdata：一串单字节长度前缀的 "k=v" 段，键统一小写 */
    private fun parseTxt(reader: Reader, rdLength: Int): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        val end = reader.pos + rdLength
        while (reader.pos < end) {
            val len = reader.u8()
            if (len == 0 || reader.pos + len > end) break
            val entry = String(reader.data, reader.pos, len, Charsets.UTF_8)
            reader.pos += len
            val key = entry.substringBefore('=')
            if (key.isNotEmpty()) map[key.lowercase()] = entry.substringAfter('=', "")
        }
        return map
    }

    /** 构造查询报文（一次可带多个问题） */
    private fun buildQuery(questions: List<DnsQuestion>): ByteArray {
        val writer = Writer()
        writer.u16(0) // 事务 ID 固定 0
        writer.u16(0) // 标准查询（QR=0）
        writer.u16(questions.size)
        writer.u16(0)
        writer.u16(0)
        writer.u16(0)
        for (question in questions) {
            writer.name(question.name)
            writer.u16(question.type)
            writer.u16(CLASS_IN)
        }
        return writer.out.toByteArray()
    }

    /**
     * 构造一条服务的完整响应报文：应答段 PTR（共享记录，不 cache-flush），
     * 附加段 SRV + TXT + A（唯一记录，cache-flush；IP 非法时缺 A）
     */
    private fun buildServiceResponse(
        instance: String,
        serviceType: String = AIRPLAY_SERVICE,
        port: Int,
        txt: Map<String, String>,
        ip: String,
        hostLabel: String = instance,
        txId: Int = 0,
    ): ByteArray {
        val service = "$instance.$serviceType"
        val host = "$hostLabel.local."
        val ipBytes = ipv4Bytes(ip)
        val writer = Writer()
        writer.u16(txId)
        writer.u16(0x8400) // QR=1 应答 + AA=1 权威
        writer.u16(0)
        writer.u16(1)
        writer.u16(0)
        writer.u16(if (ipBytes == null) 2 else 3)
        // PTR：<serviceType> → <instance>.<serviceType>
        val ptr = Writer().apply { name(service) }.out.toByteArray()
        writer.name(serviceType)
        writer.u16(TYPE_PTR)
        writer.u16(CLASS_IN)
        writer.u32(TTL_PTR)
        writer.u16(ptr.size)
        writer.out.write(ptr)
        // SRV：端口 + 目标主机名
        val srv = Writer().apply {
            u16(0) // 优先级
            u16(0) // 权重
            u16(port)
            name(host)
        }.out.toByteArray()
        writer.name(service)
        writer.u16(TYPE_SRV)
        writer.u16(CLASS_IN or CACHE_FLUSH)
        writer.u32(TTL_UNIQUE)
        writer.u16(srv.size)
        writer.out.write(srv)
        // TXT
        val txtData = Writer().apply {
            for ((key, value) in txt) txtEntry(key, value)
        }.out.toByteArray()
        writer.name(service)
        writer.u16(TYPE_TXT)
        writer.u16(CLASS_IN or CACHE_FLUSH)
        writer.u32(TTL_UNIQUE)
        writer.u16(txtData.size)
        writer.out.write(txtData)
        // A：主机地址
        if (ipBytes != null) {
            writer.name(host)
            writer.u16(TYPE_A)
            writer.u16(CLASS_IN or CACHE_FLUSH)
            writer.u32(TTL_UNIQUE)
            writer.u16(ipBytes.size)
            writer.out.write(ipBytes)
        }
        return writer.out.toByteArray()
    }

    /** 点分十进制 IPv4 转 4 字节，非法返回 null */
    private fun ipv4Bytes(ip: String): ByteArray? {
        val parts = ip.split('.')
        if (parts.size != 4) return null
        val bytes = ByteArray(4)
        for (i in 0..3) {
            val value = parts[i].toIntOrNull() ?: return null
            if (value < 0 || value > 255) return null
            bytes[i] = value.toByte()
        }
        return bytes
    }

    /** 从 "<instance>.<serviceType>" 取实例名（大小写不敏感，非该服务类型返回 null） */
    private fun instanceOf(serviceName: String, serviceType: String = AIRPLAY_SERVICE): String? {
        if (!serviceName.endsWith(".$serviceType", ignoreCase = true)) return null
        val instance = serviceName.dropLast(serviceType.length + 1)
        return instance.takeIf { it.isNotEmpty() }
    }

    // ------------------------------------------------------------------
    // 发送端：查询器
    // ------------------------------------------------------------------

    /**
     * 发送端 mDNS 查询器。信息齐（实例 + IP + 端口）后回调 [onService]（IO 线程）；
     * [serviceType] 指定要发现的服务类型（默认 AirPlay）；
     * [excludeInstance] 与实例名相同的服务忽略（用于排除本机接收端）；
     * 按 instance 去重，15 秒无刷新过期。
     */
    class MdnsQuerier(
        private val scope: CoroutineScope,
        private val onService: (MdnsService) -> Unit,
        private val serviceType: String = AIRPLAY_SERVICE,
        private val excludeInstance: String? = null,
    ) {
        private val log = Logger.create("MdnsQuerier")
        private var job: Job? = null

        /** 服务解析中间态，只在收包循环协程里访问，无需加锁 */
        private class Entry {
            var hostName: String? = null
            var port = 0
            var txt: Map<String, String> = emptyMap()
            var address: String? = null
            var lastSeen = 0L
            var lastServiceQueried = 0L
            var lastHostQueried = 0L
        }

        private val entries = LinkedHashMap<String, Entry>()

        fun start(context: Context) {
            if (job?.isActive == true) return
            job = scope.launch(Dispatchers.IO) {
                val lock = Ssdp.acquireMulticastLock(context, "mytv-mdns-query")
                val socket = try {
                    buildSocket()
                } catch (e: Exception) {
                    log.e("mDNS socket 创建失败", e)
                    runCatching { lock?.release() }
                    return@launch
                }
                val buf = ByteArray(4096)
                val packet = DatagramPacket(buf, buf.size)
                var lastQuery = 0L
                try {
                    while (isActive) {
                        // 每 3 秒发一轮 PTR 查询，顺带清理过期服务
                        val now = System.currentTimeMillis()
                        if (now - lastQuery >= QUERY_INTERVAL_MS) {
                            lastQuery = now
                            pruneExpired(now)
                            runCatching {
                                send(socket, buildQuery(listOf(DnsQuestion(serviceType, TYPE_PTR))))
                            }.onFailure { log.w("PTR 查询发送失败: ${it.message}") }
                        }
                        try {
                            packet.length = buf.size
                            socket.receive(packet)
                        } catch (_: SocketTimeoutException) {
                            continue
                        } catch (_: SocketException) {
                            break
                        }
                        runCatching { handlePacket(socket, buf, packet) }
                    }
                } finally {
                    runCatching { socket.close() }
                    runCatching { lock?.release() }
                    entries.clear()
                }
            }
        }

        fun stop() {
            job?.cancel()
            job = null
        }

        /** 处理一帧应答/通告：收集记录、补发缺失问题、回调已组装齐的服务 */
        private fun handlePacket(socket: MulticastSocket, buf: ByteArray, packet: DatagramPacket) {
            val message = parse(buf, packet.length) ?: return
            if (!message.isResponse) return
            val now = System.currentTimeMillis()
            // 本包 A/AAAA 记录：主机名（小写）→ IP
            val addrMap = HashMap<String, String>()
            for (record in message.records) {
                if ((record.type == TYPE_A || record.type == TYPE_AAAA) && record.address != null) {
                    addrMap[record.name.lowercase()] = record.address
                }
            }
            val queries = ArrayList<DnsQuestion>()
            for (record in message.records) {
                when (record.type) {
                    TYPE_PTR -> {
                        val target = record.ptr ?: continue
                        val instance = instanceOf(target, serviceType) ?: continue
                        if (instance == excludeInstance) continue
                        val entry = entries.getOrPut(instance) { Entry() }
                        entry.lastSeen = now
                        // 还没组装齐就补发 SRV+TXT 查询（节流）
                        if (now - entry.lastServiceQueried >= QUERY_INTERVAL_MS &&
                            (entry.hostName == null || entry.address == null)
                        ) {
                            entry.lastServiceQueried = now
                            queries.add(DnsQuestion(target, TYPE_SRV))
                            queries.add(DnsQuestion(target, TYPE_TXT))
                        }
                    }
                    TYPE_SRV -> {
                        val instance = instanceOf(record.name, serviceType) ?: continue
                        if (instance == excludeInstance) continue
                        val srv = record.srv ?: continue
                        val entry = entries.getOrPut(instance) { Entry() }
                        entry.hostName = srv.target
                        entry.port = srv.port
                        entry.lastSeen = now
                        // SRV 应答的 additional 里常直接带主机 A/AAAA，就地回填，缺了再补查
                        entry.address = entry.address ?: addrMap[srv.target.lowercase()]
                        if (entry.address == null && now - entry.lastHostQueried >= QUERY_INTERVAL_MS) {
                            entry.lastHostQueried = now
                            queries.add(DnsQuestion(srv.target, TYPE_A))
                            queries.add(DnsQuestion(srv.target, TYPE_AAAA))
                        }
                    }
                    TYPE_TXT -> {
                        val instance = instanceOf(record.name, serviceType) ?: continue
                        if (instance == excludeInstance) continue
                        val entry = entries.getOrPut(instance) { Entry() }
                        entry.txt = record.txt.orEmpty()
                        entry.lastSeen = now
                    }
                }
            }
            if (queries.isNotEmpty()) {
                runCatching { send(socket, buildQuery(queries)) }
                    .onFailure { log.w("SRV/TXT/A 查询发送失败: ${it.message}") }
            }
            // 独立 A/AAAA 应答包场景：回填仍缺地址的条目
            for (entry in entries.values) {
                if (entry.address == null) {
                    val hostName = entry.hostName ?: continue
                    entry.address = addrMap[hostName.lowercase()] ?: continue
                }
            }
            emitReady()
        }

        /** 组装齐的服务回调出去（SRV 目标本身是 IP 字面量时兜底直接用） */
        private fun emitReady() {
            for ((instance, entry) in entries) {
                val hostName = entry.hostName ?: continue
                if (entry.port <= 0) continue
                val host = entry.address
                    ?: hostName.removeSuffix(".").takeIf { ipv4Bytes(it) != null }
                    ?: continue
                runCatching { onService(MdnsService(instance, host, entry.port, entry.txt)) }
                    .onFailure { log.w("onService 回调失败: ${it.message}") }
            }
        }

        /** 15 秒无刷新的服务移除（设备离线后不再应答的兜底） */
        private fun pruneExpired(now: Long) {
            val iterator = entries.entries.iterator()
            while (iterator.hasNext()) {
                if (now - iterator.next().value.lastSeen > SERVICE_EXPIRE_MS) iterator.remove()
            }
        }
    }

    // ------------------------------------------------------------------
    // 接收端：应答器
    // ------------------------------------------------------------------

    /**
     * 接收端 mDNS 应答器：收到问题名匹配 [serviceType]（默认 _airplay._tcp.local.）、
     * "<instance>.<serviceType>" 或主机名 "<instance>.local." 的查询时回完整服务记录
     * （PTR+SRV+TXT+A 一包给全，客户端会忽略多余记录；组播/单播见 handlePacket）；
     * 启动时先向组播地址发一次完整响应（announce），之后每 300 秒重复。
     */
    class MdnsResponder(
        private val instance: String,
        private val serviceType: String = AIRPLAY_SERVICE,
        private val port: Int,
        private val txt: Map<String, String>,
        private val ipProvider: () -> String,
        /** 监听/发送端口；标准 mDNS 为 5353，MiPlay 的 _miplay_lan 通道为 5355 */
        private val listenPort: Int = PORT,
        /** SRV 目标主机标签；默认与实例名相同（MiPlay 5355 用 miplay-XXXXXX） */
        private val hostLabel: String = instance,
    ) {
        private val log = Logger.create("MdnsResponder")
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private var loopJob: Job? = null

        @Volatile private var socket: MulticastSocket? = null
        private var lock: WifiManager.MulticastLock? = null

        /** 上次组播应答时刻（只在收包线程读写） */
        private var lastMulticastReply = 0L

        fun start(context: Context) {
            if (loopJob?.isActive == true) return
            loopJob = scope.launch(Dispatchers.IO) {
                val multicastLock = Ssdp.acquireMulticastLock(context, "mytv-mdns-responder")
                lock = multicastLock
                val s = try {
                    buildSocket(listenPort)
                } catch (e: Exception) {
                    log.e("mDNS socket 创建失败", e)
                    runCatching { multicastLock?.release() }
                    return@launch
                }
                socket = s
                val buf = ByteArray(4096)
                val packet = DatagramPacket(buf, buf.size)
                var lastAnnounce = 0L
                try {
                    while (isActive) {
                        // 启动立即通告一次，之后每 300 秒一轮
                        val now = System.currentTimeMillis()
                        if (now - lastAnnounce >= ANNOUNCE_INTERVAL_MS) {
                            lastAnnounce = now
                            runCatching { announce(s) }
                                .onFailure { log.w("mDNS 通告发送失败: ${it.message}") }
                        }
                        try {
                            packet.length = buf.size
                            s.receive(packet)
                        } catch (_: SocketTimeoutException) {
                            continue
                        } catch (_: SocketException) {
                            break
                        }
                        runCatching { handlePacket(s, buf, packet) }
                    }
                } finally {
                    runCatching { s.close() }
                    runCatching { multicastLock?.release() }
                    socket = null
                    lock = null
                }
            }
        }

        /** 停止收包循环（无下线通告：查询器按 15 秒无刷新自行过期） */
        fun stop() {
            loopJob?.cancel()
            loopJob = null
            // 提前关 socket 打断阻塞的 receive；协程 finally 里会再关/释放一次，均幂等
            runCatching { socket?.close() }
            runCatching { lock?.release() }
            socket = null
            lock = null
        }

        /**
         * 收到匹配的查询则回完整响应，名字对得上就答，不挑问题类型：
         * 浏览（服务类型 PTR）、解析（实例名 SRV/TXT）、解析地址（<instance>.local. A/AAAA）。
         * 只答 PTR 时，未缓存到通告附加段的客户端拿不到 SRV/TXT，表现为「设备看得见、连不上」。
         */
        private fun handlePacket(socket: MulticastSocket, buf: ByteArray, packet: DatagramPacket) {
            val message = parse(buf, packet.length) ?: return
            if (message.isResponse) return
            val service = "$instance.$serviceType"
            val host = "$hostLabel.local."
            val match = message.questions.any { question ->
                question.name.equals(serviceType, ignoreCase = true) ||
                    question.name.equals(service, ignoreCase = true) ||
                    question.name.equals(host, ignoreCase = true)
            }
            if (!match) {
                for (question in message.questions) logQuerySeen(question.name, question.type)
                return
            }
            val response = buildServiceResponse(
                instance, serviceType, port, txt, ipProvider(), hostLabel, message.txId,
            )
            // RFC 6762 §6：来自 5353 的查询要组播应答。安卓手机的 5353 常被系统 mDNS 与多个 App
            // 同时绑定，单播回 5353 只会交给其中一个 socket（多半不是发起浏览的投屏服务），
            // 手机投屏列表就永远搜不到；单播照旧发，兼容只认单播的查询方
            if (listenPort == PORT && packet.port == PORT) {
                val now = System.currentTimeMillis()
                if (now - lastMulticastReply >= MULTICAST_REPLY_INTERVAL_MS) {
                    lastMulticastReply = now
                    send(socket, response)
                }
            }
            socket.send(DatagramPacket(response, response.size, packet.address, packet.port))
        }

        /** 主动通告：把完整响应发到组播地址 */
        private fun announce(socket: MulticastSocket) {
            send(socket, buildServiceResponse(instance, serviceType, port, txt, ipProvider(), hostLabel), listenPort)
        }
    }
}
