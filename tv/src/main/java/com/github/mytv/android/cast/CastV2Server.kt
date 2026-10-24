package com.github.mytv.android.cast

import com.github.mytv.core.data.utils.Globals
import com.github.mytv.core.data.utils.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.net.InetSocketAddress
import java.net.Socket
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Principal
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.KeyManager
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509KeyManager

/**
 * Google Cast（CASTV2）接收端 PoC：TLS ServerSocket 监听 8009 起首个空闲端口，
 * 自签证书运行期生成（KeyPairGenerator RSA2048 + 手写 DER 自签 X509，只驻内存不落盘），
 * 帧编解码与发送端 [CastV2Client] 共用 [CastV2Codec]，JSON 正文用 JsonObject。
 * 每连接一线程（协程）独立会话状态，无多客户端会话管理（最后 LOAD 者生效）。
 * 按命名空间分发：connection 记录 / heartbeat PONG / receiver GET_STATUS·LAUNCH·STOP /
 * media LOAD·PLAY·PAUSE·STOP·SET_VOLUME·GET_STATUS；未知 ns/type 记日志后忽略。
 * 收到 LOAD 回 MEDIA_STATUS(PLAYING) 并回调 [onPlayRequest]。
 * 已知限制：官方 sender 的设备认证不支持（TLS 层默认不索要客户端证书，sender 若发起
 * 客户端证书挑战则握手失败断开并 log）；MEDIA_STATUS 为最小集。
 */
class CastV2Server(private val preferredPort: Int = DEFAULT_PORT) {

    private val log = Logger.create("CastV2Server")

    /** 收到投屏播放请求（LOAD 成功受理后触发，IO 线程回调） */
    var onPlayRequest: ((url: String, title: String) -> Unit)? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var acceptJob: Job? = null

    /** 在线连接（stop 时全部关闭以打断阻塞读） */
    private val connections = CopyOnWriteArrayList<Connection>()

    @Volatile private var serverSocket: SSLServerSocket? = null

    /** 实际绑定端口（未启动/启动失败为 0） */
    @Volatile private var boundPort = 0

    /**
     * 启动监听（幂等）：生成自签证书 → 8009 起顺延探测空闲端口 → accept 循环。
     * 任一环节失败打日志并保持未启动状态（actualPort() 为 0，调用方据此跳过 mDNS 通告）。
     */
    fun start() {
        if (acceptJob?.isActive == true) return
        val keyManager = runCatching { SelfSignedKeyManager.generate() }
            .getOrElse {
                log.e("自签证书生成失败", it)
                return
            }
        val context = SSLContext.getInstance("TLS").apply {
            init(arrayOf<KeyManager>(keyManager), null, null)
        }
        val server = runCatching { probePort(context) }.getOrNull()
        if (server == null) {
            log.e("端口 $preferredPort 起连续 $PORT_PROBES 个均被占，启动失败")
            return
        }
        serverSocket = server
        boundPort = server.localPort
        CastStatus.castv2Running = true
        CastStatus.castv2Port = boundPort
        acceptJob = scope.launch {
            while (isActive) {
                val socket = runCatching { server.accept() as SSLSocket }.getOrElse { break } // stop 关闭即退出
                CastStatus.castv2Connections.incrementAndGet()
                launch { handleConnection(socket) }
            }
        }
        log.i("CastV2 接收端启动: :$boundPort")
    }

    /** 停止监听并关闭全部连接（幂等） */
    fun stop() {
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        boundPort = 0
        CastStatus.castv2Running = false
        CastStatus.castv2Port = 0
        for (connection in connections) {
            runCatching { connection.socket.close() }
        }
        connections.clear()
    }

    /** 实际监听端口（未启动/启动失败为 0，mDNS 通告前应据此判断） */
    fun actualPort(): Int = boundPort

    // ------------------------------------------------------------------
    // 连接处理
    // ------------------------------------------------------------------

    /** 单连接会话状态（每连接独立，PoC 无多客户端会话管理） */
    private class Connection(val socket: SSLSocket) {
        val writeLock = Any()
        @Volatile var closed = false
        var sessionId = ""
        var transportId = ""
        var appLaunched = false

        /** 媒体播放状态（media ns 的 playerState） */
        @Volatile var playerState = PLAYER_IDLE
    }

    private fun handleConnection(socket: SSLSocket) {
        val connection = Connection(socket)
        connections.add(connection)
        try {
            // 双向认证场景（官方 sender 的证书挑战）在此握手失败断开，符合已知限制
            socket.startHandshake()
            val input = socket.inputStream
            while (true) {
                val header = CastV2Codec.readFully(input, 4)
                val length = ((header[0].toInt() and 0xFF) shl 24) or
                    ((header[1].toInt() and 0xFF) shl 16) or
                    ((header[2].toInt() and 0xFF) shl 8) or
                    (header[3].toInt() and 0xFF)
                if (length <= 0 || length > CastV2Codec.MAX_FRAME_BYTES) {
                    log.w("帧长度非法: $length")
                    break
                }
                val frame = CastV2Codec.decodeFrame(CastV2Codec.readFully(input, length)) ?: continue
                val text = frame.payloadUtf8 ?: continue
                val payload = runCatching { Globals.json.parseToJsonElement(text) }.getOrNull() as? JsonObject
                    ?: continue
                runCatching { handlePayload(connection, frame, payload) }
                    .onFailure { log.w("消息处理失败: ${it.message}") }
            }
        } catch (_: CastV2Codec.CastV2PeerClosedException) {
            // 对端正常挂断：发送端例行扫描（发现→查询→关闭）的常态，降 debug 免刷屏，
            // 累计连接数在 CastStatus 供面板展示
            log.d("连接结束（对端关闭，累计 ${CastStatus.castv2Connections.get()}）")
        } catch (e: Exception) {
            if (!connection.closed) log.i("连接断开: ${e.javaClass.simpleName}: ${e.message}")
        } finally {
            connection.closed = true
            connections.remove(connection)
            runCatching { socket.close() }
        }
    }

    /** 按命名空间分发（未知 ns/type 记日志后忽略，PoC 从简不回错误帧） */
    private fun handlePayload(connection: Connection, frame: CastV2Codec.CastV2Frame, payload: JsonObject) {
        val type = payload.str("type").orEmpty()
        // 回信地址对称：source 取帧的目的地（receiver-0 或 transportId），dest 取帧的来源
        val replySource = frame.destinationId.ifEmpty { CastV2Codec.RECEIVER_ID }
        val replyDestination = frame.sourceId.ifEmpty { CastV2Codec.SOURCE_ID }
        when (frame.namespace) {
            CastV2Codec.NS_CONNECTION -> when (type) {
                "CONNECT" -> log.i("虚拟连接建立: $replyDestination -> $replySource")
                "CLOSE" -> log.i("虚拟连接关闭: $replyDestination -> $replySource")
                else -> log.w("未知 connection 消息: $type")
            }
            CastV2Codec.NS_HEARTBEAT -> when (type) {
                "PING" -> send(connection, replySource, replyDestination, CastV2Codec.NS_HEARTBEAT, jsonOf("type" to "PONG"))
                else -> log.w("未知 heartbeat 消息: $type")
            }
            CastV2Codec.NS_RECEIVER -> handleReceiver(connection, payload, type, replySource, replyDestination)
            CastV2Codec.NS_MEDIA -> handleMedia(connection, payload, type, replySource, replyDestination)
            else -> log.w("未知命名空间: ${frame.namespace}")
        }
    }

    // ------------------------------------------------------------------
    // receiver ns：GET_STATUS / LAUNCH / STOP
    // ------------------------------------------------------------------

    private fun handleReceiver(
        connection: Connection,
        payload: JsonObject,
        type: String,
        replySource: String,
        replyDestination: String,
    ) {
        when (type) {
            "GET_STATUS" -> sendReceiverStatus(connection, payload.requestId(), replySource, replyDestination)
            "LAUNCH" -> {
                // LAUNCH 失败不发生：任意 appId 直接当作应用已起，回伪 transportId/sessionId
                connection.appLaunched = true
                connection.sessionId = "mytv-" + randomSuffix()
                connection.transportId = "tr-" + randomSuffix()
                connection.playerState = PLAYER_IDLE
                log.i("LAUNCH ${payload.str("appId")} 会话=${connection.sessionId}")
                sendReceiverStatus(connection, payload.requestId(), replySource, replyDestination)
            }
            "STOP" -> {
                connection.appLaunched = false
                connection.playerState = PLAYER_IDLE
                log.i("STOP 会话=${payload.str("sessionId")}")
                sendReceiverStatus(connection, payload.requestId(), replySource, replyDestination)
            }
            else -> log.w("未知 receiver 消息: $type")
        }
    }

    /** RECEIVER_STATUS：未 LAUNCH/已 STOP 时 applications 空 */
    private fun sendReceiverStatus(
        connection: Connection,
        requestId: Int,
        replySource: String,
        replyDestination: String,
    ) {
        send(
            connection, replySource, replyDestination, CastV2Codec.NS_RECEIVER,
            buildJsonObject {
                put("type", "RECEIVER_STATUS")
                put("requestId", requestId)
                put("status", buildJsonObject {
                    put("applications", buildJsonArray {
                        // 冒充默认接收器应用（appId=CC1AD845），发送端 pickApplication 才能选中；
                        // isIdleScreen 不给
                        if (connection.appLaunched) add(buildJsonObject {
                            put("appId", RECEIVER_APP_ID)
                            put("displayName", DISPLAY_NAME)
                            put("statusText", DISPLAY_NAME)
                            put("sessionId", connection.sessionId)
                            put("transportId", connection.transportId)
                            put("namespaces", buildJsonArray {
                                add(buildJsonObject { put("name", CastV2Codec.NS_MEDIA) })
                            })
                        })
                    })
                    put("volume", buildJsonObject {
                        put("controlType", "master")
                        put("level", 1.0)
                        put("muted", false)
                        put("stepInterval", 0.05)
                    })
                })
            },
        )
    }

    // ------------------------------------------------------------------
    // media ns：LOAD / PLAY / PAUSE / STOP / SET_VOLUME / GET_STATUS
    // ------------------------------------------------------------------

    private fun handleMedia(
        connection: Connection,
        payload: JsonObject,
        type: String,
        replySource: String,
        replyDestination: String,
    ) {
        when (type) {
            "LOAD" -> {
                val media = payload.obj("media")
                val url = media?.str("contentId").orEmpty()
                if (url.isEmpty()) {
                    log.w("LOAD 缺少 media.contentId")
                    return
                }
                val title = media?.obj("metadata")?.str("title").orEmpty()
                connection.playerState = PLAYER_PLAYING
                log.i("LOAD: $title -> $url")
                sendMediaStatus(connection, payload.requestId(), replySource, replyDestination)
                runCatching { onPlayRequest?.invoke(url, title) }
                    .onFailure { log.w("onPlayRequest 回调失败: ${it.message}") }
            }
            "PLAY" -> {
                connection.playerState = PLAYER_PLAYING
                sendMediaStatus(connection, payload.requestId(), replySource, replyDestination)
            }
            "PAUSE" -> {
                connection.playerState = PLAYER_PAUSED
                sendMediaStatus(connection, payload.requestId(), replySource, replyDestination)
            }
            "STOP" -> {
                connection.playerState = PLAYER_IDLE
                sendMediaStatus(connection, payload.requestId(), replySource, replyDestination)
            }
            // 音量不落状态（PoC 从简），只回当前媒体状态
            "SET_VOLUME" -> sendMediaStatus(connection, payload.requestId(), replySource, replyDestination)
            "GET_STATUS" -> sendMediaStatus(connection, payload.requestId(), replySource, replyDestination)
            else -> log.w("未知 media 消息: $type")
        }
    }

    /** MEDIA_STATUS：最小集（mediaSessionId 固定、currentTime 恒 0），应用未起时 status 空 */
    private fun sendMediaStatus(
        connection: Connection,
        requestId: Int,
        replySource: String,
        replyDestination: String,
    ) {
        send(
            connection, replySource, replyDestination, CastV2Codec.NS_MEDIA,
            buildJsonObject {
                put("type", "MEDIA_STATUS")
                put("requestId", requestId)
                put("status", buildJsonArray {
                    if (connection.appLaunched) add(buildJsonObject {
                        put("mediaSessionId", MEDIA_SESSION_ID)
                        put("playerState", connection.playerState)
                        put("currentTime", 0.0)
                    })
                })
            },
        )
    }

    /** 组帧并写入（写锁串行化）；写失败由调用方的 runCatching 记日志，连接由读循环收尾 */
    private fun send(connection: Connection, sourceId: String, destinationId: String, namespace: String, payload: JsonObject) {
        val bytes = CastV2Codec.encodeFrame(sourceId, destinationId, namespace, payload.toString())
        synchronized(connection.writeLock) {
            connection.socket.outputStream.write(bytes)
            connection.socket.outputStream.flush()
        }
    }

    /** 请求里的 requestId（缺省回 0；类型恒回数字） */
    private fun JsonObject.requestId(): Int = str("requestId")?.toIntOrNull() ?: 0

    /** 取字符串字段（数字/布尔原语取其文本形式；键不存在返回 null） */
    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.content

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

    private fun jsonOf(vararg pairs: Pair<String, String>): JsonObject = buildJsonObject {
        for ((key, value) in pairs) put(key, value)
    }

    // ------------------------------------------------------------------
    // 自签证书（运行期生成，只驻内存）
    // ------------------------------------------------------------------

    /**
     * 只持有单张自签证书的最小 X509KeyManager（等价于内存 keystore，免 KeyStore
     * 类型/Provider 兼容问题）。服务端单向认证：只出示证书，不索要客户端证书。
     */
    private class SelfSignedKeyManager private constructor(
        private val certificate: X509Certificate,
        private val privateKey: PrivateKey,
    ) : X509KeyManager {

        override fun chooseClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?): String? = null

        override fun chooseServerAlias(keyType: String?, issuers: Array<out Principal>?, socket: Socket?): String? =
            SERVER_ALIAS

        override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?): Array<String> =
            arrayOf(SERVER_ALIAS)

        override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?): Array<String> = arrayOf()

        override fun getCertificateChain(alias: String?): Array<X509Certificate>? =
            if (alias == SERVER_ALIAS) arrayOf(certificate) else null

        override fun getPrivateKey(alias: String?): PrivateKey? =
            if (alias == SERVER_ALIAS) privateKey else null

        companion object {

            /** 生成 RSA2048 密钥对 + 自签 X509 并包装成 KeyManager */
            fun generate(): SelfSignedKeyManager {
                val keyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
                val certificate = generateSelfSigned(keyPair)
                return SelfSignedKeyManager(certificate, keyPair.private)
            }

            /** 手写 DER 组自签 X509（v3），经 CertificateFactory 解析即完成结构自检 */
            private fun generateSelfSigned(keyPair: KeyPair): X509Certificate {
                val publicKey = keyPair.public as RSAPublicKey
                val sigAlgId = derSequence(derOid(OID_SHA256_RSA), derNull())
                // X.501 Name = RDNSequence：SEQ { SET { SEQ { CN OID, UTF8String } } }
                val subject = derSequence(derSet(derSequence(derOid(OID_COMMON_NAME), derUtf8(DISPLAY_NAME))))
                val now = System.currentTimeMillis()
                fun utcTime(millis: Long): ByteArray {
                    val format = SimpleDateFormat("yyMMddHHmmss'Z'", Locale.US)
                    format.timeZone = TimeZone.getTimeZone("UTC")
                    return der(0x17, format.format(Date(millis)).toByteArray(Charsets.US_ASCII))
                }
                val validity = derSequence(utcTime(now), utcTime(now + VALIDITY_MS))
                val rsaKey = derSequence(derInteger(publicKey.modulus), derInteger(publicKey.publicExponent))
                val subjectPublicKeyInfo = derSequence(derSequence(derOid(OID_RSA_ENCRYPTION), derNull()), derBitString(rsaKey))
                val tbs = derSequence(
                    derExplicit(0, derInteger(BigInteger.valueOf(2))), // version = v3
                    derInteger(BigInteger(64, SecureRandom()).or(BigInteger.ONE)), // 随机正序列号
                    sigAlgId,
                    subject, // issuer（自签，与 subject 相同）
                    validity,
                    subject, // subject
                    subjectPublicKeyInfo,
                )
                val signature = Signature.getInstance("SHA256withRSA").apply {
                    initSign(keyPair.private)
                    update(tbs)
                }.sign()
                val der = derSequence(tbs, sigAlgId, derBitString(signature))
                return CertificateFactory.getInstance("X.509")
                    .generateCertificate(ByteArrayInputStream(der)) as X509Certificate
            }

            // ---- DER 编码最小组件 ----

            /** 证书有效期 10 年 */
            private const val VALIDITY_MS = 10L * 365 * 24 * 60 * 60 * 1000
            private const val OID_COMMON_NAME = "2.5.4.3"
            private const val OID_RSA_ENCRYPTION = "1.2.840.113549.1.1.1"
            private const val OID_SHA256_RSA = "1.2.840.113549.1.1.11"

            private fun der(tag: Int, content: ByteArray): ByteArray {
                val out = ByteArrayOutputStream(content.size + 5)
                out.write(tag)
                val length = content.size
                when {
                    length < 0x80 -> out.write(length)
                    length < 0x100 -> out.write(byteArrayOf(0x81.toByte(), length.toByte()))
                    length < 0x10000 -> out.write(
                        byteArrayOf(0x82.toByte(), (length ushr 8).toByte(), length.toByte()),
                    )
                    else -> out.write(
                        byteArrayOf(0x83.toByte(), (length ushr 16).toByte(), (length ushr 8).toByte(), length.toByte()),
                    )
                }
                out.write(content)
                return out.toByteArray()
            }

            private fun derSequence(vararg parts: ByteArray): ByteArray = der(0x30, parts.concat())

            private fun derSet(vararg parts: ByteArray): ByteArray = der(0x31, parts.concat())

            private fun derExplicit(index: Int, content: ByteArray): ByteArray = der(0xA0 + index, content)

            private fun derNull(): ByteArray = der(0x05, ByteArray(0))

            private fun derInteger(value: BigInteger): ByteArray = der(0x02, value.toByteArray())

            private fun derUtf8(text: String): ByteArray = der(0x0C, text.toByteArray(Charsets.UTF_8))

            /** BIT STRING 首字节为未用位数（恒 0） */
            private fun derBitString(data: ByteArray): ByteArray = der(0x03, byteArrayOf(0) + data)

            /** OID 点分十进制 → DER 内容字节（首字节 40*a+b，其余 base-128 高位续传） */
            private fun derOid(oid: String): ByteArray {
                val parts = oid.split('.').map { it.toInt() }
                val out = ByteArrayOutputStream(16)
                out.write(parts[0] * 40 + parts[1])
                for (part in parts.drop(2)) {
                    val temp = ByteArray(5)
                    var n = 0
                    var value = part
                    temp[n++] = (value and 0x7F).toByte()
                    while (value >= 0x80) {
                        value = value ushr 7
                        temp[n++] = ((value and 0x7F) or 0x80).toByte()
                    }
                    for (i in n - 1 downTo 0) out.write(temp[i].toInt())
                }
                return der(0x06, out.toByteArray())
            }

            private fun Array<out ByteArray>.concat(): ByteArray {
                val out = ByteArrayOutputStream(sumOf { it.size })
                for (part in this) out.write(part)
                return out.toByteArray()
            }
        }
    }

    private companion object {
        const val DEFAULT_PORT = 8009

        /** 端口探测次数（8009 起顺延） */
        const val PORT_PROBES = 20

        /** 冒充 Google 默认接收器应用，发送端 pickApplication 优先命中 */
        const val RECEIVER_APP_ID = "CC1AD845"
        const val DISPLAY_NAME = "mytv Cast"
        const val MEDIA_SESSION_ID = 1
        const val SERVER_ALIAS = "cast"

        // media ns playerState
        const val PLAYER_IDLE = "IDLE"
        const val PLAYER_PLAYING = "PLAYING"
        const val PLAYER_PAUSED = "PAUSED"

        /** 伪会话后缀熵源（sessionId/transportId 计数 + 随机） */
        val RANDOM = SecureRandom()
        val SESSION_COUNTER = AtomicLong(0)
        fun randomSuffix(): String = "${SESSION_COUNTER.incrementAndGet()}-${RANDOM.nextInt(0x10000)}"
    }

    /** 顺延探测空闲端口并绑定（reuseAddress 便于快速重启） */
    private fun probePort(context: SSLContext): SSLServerSocket? {
        for (offset in 0 until PORT_PROBES) {
            val server = runCatching {
                context.serverSocketFactory.createServerSocket() as SSLServerSocket
            }.getOrElse { return null } // 工厂失败无重试意义
            runCatching {
                server.reuseAddress = true
                server.bind(InetSocketAddress(preferredPort + offset))
            }.getOrElse {
                runCatching { server.close() }
                continue
            }
            return server
        }
        return null
    }
}
