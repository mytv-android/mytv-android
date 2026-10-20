package com.github.mytv.android.cast

import com.github.mytv.core.data.utils.Globals
import com.github.mytv.core.data.utils.Logger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.SocketTimeoutException
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.X509TrustManager

/** [CastV2Client.launchAndLoad] 结果：成功带接收端应用会话 ID；失败带错误信息 */
sealed interface CastV2Result {
    data class Success(val sessionId: String) : CastV2Result
    data class Failure(val message: String) : CastV2Result
}

/**
 * Google Cast（CASTV2）协议客户端：阻塞 IO 封装成协程，不走 GMS。
 * TLS 连接接收端（端口来自 mDNS SRV），帧格式 4 字节大端长度 + CastMessage protobuf
 * （protobuf 手写最小编解码，解码跳过未知字段），JSON 正文用 JsonObject。
 * 会话：CONNECT → 心跳 PING（收 PING 回 PONG）→ LAUNCH 默认接收器应用 CC1AD845 →
 * CONNECT transportId → LOAD；成功保持连接供后续 [stop]，失败即关。
 */
class CastV2Client(
    private val host: String,
    private val port: Int,
) {

    private val log = Logger.create("CastV2Client")

    private companion object {
        const val SOURCE_ID = "sender-0"
        const val RECEIVER_ID = "receiver-0"
        const val NS_CONNECTION = "urn:x-cast:com.google.cast.tp.connection"
        const val NS_HEARTBEAT = "urn:x-cast:com.google.cast.tp.heartbeat"
        const val NS_RECEIVER = "urn:x-cast:com.google.cast.receiver"
        const val NS_MEDIA = "urn:x-cast:com.google.cast.media"
        const val DEFAULT_RECEIVER_APP_ID = "CC1AD845"
        const val BACKGROUND_APP_ID = "E8C28D3C"

        /** socket 读写超时：心跳 5 秒一轮，活着的接收端不会让读循环静默超过 10 秒 */
        const val SOCKET_TIMEOUT_MS = 10_000
        const val HEARTBEAT_INTERVAL_MS = 5_000L
        const val LAUNCH_TIMEOUT_MS = 5_000L
        const val LOAD_TIMEOUT_MS = 8_000L
        const val MAX_FRAME_BYTES = 1 shl 20

        // protobuf wire format
        const val WIRE_VARINT = 0
        const val WIRE_LEN = 2
        const val FIELD_PROTOCOL_VERSION = 1
        const val FIELD_SOURCE_ID = 2
        const val FIELD_DESTINATION_ID = 3
        const val FIELD_NAMESPACE = 4
        const val FIELD_PAYLOAD_TYPE = 5
        const val FIELD_PAYLOAD_UTF8 = 6

        /**
         * Cast 接收端使用自签名证书（不在系统 CA 链内），默认 SSLSocketFactory 握手
         * 必失败；与开源 CASTV2 实现一致信任一切证书，TLS 仅作传输加密。
         */
        private val socketFactory: SSLSocketFactory = SSLContext.getInstance("TLS").apply {
            init(null, arrayOf(TrustAllManager), SecureRandom())
        }.socketFactory
    }

    /** 按命名空间注册的挂起等待器（requestId/消息类型匹配） */
    private class Waiter(
        val requestId: Int?,
        val type: String?,
        val deferred: CompletableDeferred<JsonObject>,
    )

    /** 解出的 CastMessage（只取收发两侧需要的字段） */
    private class CastV2Frame(
        val sourceId: String,
        val namespace: String,
        val payloadUtf8: String?,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val stateLock = Any()
    private val writeLock = Any()
    private val requestCounter = AtomicInteger(0)

    private var socket: SSLSocket? = null
    private var output: OutputStream? = null
    private var readJob: Job? = null
    private var heartbeatJob: Job? = null
    @Volatile private var closed = false
    private var sessionId: String? = null

    private val waiters = HashMap<String, MutableList<Waiter>>()

    /**
     * 连接 → LAUNCH 默认接收器 → LOAD：成功返回 [CastV2Result.Success] 并保持连接
     * （供 [stop] 下发 STOP）；任何失败关连接并返回 [CastV2Result.Failure]。
     */
    suspend fun launchAndLoad(url: String): CastV2Result = withContext(Dispatchers.IO) {
        try {
            connect()
            send(RECEIVER_ID, NS_CONNECTION, jsonOf("type" to "CONNECT"))
            val launchId = nextRequestId()
            send(
                RECEIVER_ID, NS_RECEIVER,
                buildJsonObject {
                    put("type", "LAUNCH")
                    put("appId", DEFAULT_RECEIVER_APP_ID)
                    put("requestId", launchId)
                },
            )
            val status = awaitResponse(NS_RECEIVER, launchId, "RECEIVER_STATUS", LAUNCH_TIMEOUT_MS)
                ?: return@withContext fail("LAUNCH 等待 RECEIVER_STATUS 超时")
            val app = pickApplication(status.obj("status"))
                ?: return@withContext fail("RECEIVER_STATUS 无可用应用")
            val transportId = app.str("transportId")
            val sid = app.str("sessionId")
            if (transportId == null || sid == null) {
                return@withContext fail("应用缺少 transportId/sessionId")
            }
            send(transportId, NS_CONNECTION, jsonOf("type" to "CONNECT"))
            val loadId = nextRequestId()
            send(
                transportId, NS_MEDIA,
                buildJsonObject {
                    put("type", "LOAD")
                    put("requestId", loadId)
                    put("autoplay", true)
                    put("media", buildJsonObject {
                        put("contentId", url)
                        put("streamType", "LIVE")
                        put("contentType", contentTypeOf(url))
                    })
                },
            )
            val media = awaitResponse(NS_MEDIA, loadId, null, LOAD_TIMEOUT_MS)
                ?: return@withContext fail("LOAD 等待 MEDIA_STATUS 超时")
            when (media.str("type")) {
                "MEDIA_STATUS" -> {
                    sessionId = sid
                    log.i("LOAD 成功: $url")
                    CastV2Result.Success(sessionId = sid)
                }
                else -> {
                    // LAUNCH_ERROR（含 INVALID_REQUEST 等），reason 缺省时给消息类型
                    val reason = media.str("reason") ?: media.str("type").orEmpty()
                    fail("LOAD 被拒绝: $reason")
                }
            }
        } catch (e: Exception) {
            log.e("CASTV2 会话失败: ${e.message}", e)
            fail("CASTV2 连接失败: ${e.message}")
        }
    }

    /** 停止接收端应用（STOP + 关连接）；从未成功 LOAD 时仅关连接 */
    suspend fun stop() {
        val sid = sessionId
        if (sid != null && !closed) {
            withContext(Dispatchers.IO) {
                runCatching {
                    send(
                        RECEIVER_ID, NS_RECEIVER,
                        buildJsonObject {
                            put("type", "STOP")
                            put("sessionId", sid)
                            put("requestId", nextRequestId())
                        },
                    )
                }.onFailure { log.w("STOP 下发失败: ${it.message}") }
            }
        }
        close()
    }

    /** 关闭连接并取消心跳/读循环，唤醒所有等待器（幂等） */
    fun close() {
        val pending: List<Waiter>
        synchronized(stateLock) {
            if (closed) return
            closed = true
            pending = waiters.values.flatten()
            waiters.clear()
        }
        // 先关 socket 打断阻塞中的读写，再收协程
        runCatching { socket?.close() }
        output = null
        heartbeatJob?.cancel()
        readJob?.cancel()
        scope.cancel()
        for (waiter in pending) waiter.deferred.completeExceptionally(IOException("CASTV2 连接已关闭"))
    }

    // ------------------------------------------------------------------
    // 连接与消息泵
    // ------------------------------------------------------------------

    private fun connect() {
        val socket = socketFactory.createSocket(host, port) as SSLSocket
        socket.soTimeout = SOCKET_TIMEOUT_MS
        socket.startHandshake()
        val input = socket.inputStream
        this.socket = socket
        this.output = socket.outputStream
        readJob = scope.launch { readLoop(input) }
        heartbeatJob = scope.launch {
            while (isActive) {
                delay(HEARTBEAT_INTERVAL_MS)
                val ok = runCatching {
                    send(RECEIVER_ID, NS_HEARTBEAT, jsonOf("type" to "PING"))
                }.isSuccess
                if (!ok) break
            }
        }
    }

    /** 读循环：拆帧、解 protobuf、按 ns 分发；断流/超时即关连接（超时 = 心跳失联） */
    private fun readLoop(input: InputStream) {
        try {
            while (true) {
                val header = readFully(input, 4)
                val length = ((header[0].toInt() and 0xFF) shl 24) or
                    ((header[1].toInt() and 0xFF) shl 16) or
                    ((header[2].toInt() and 0xFF) shl 8) or
                    (header[3].toInt() and 0xFF)
                if (length <= 0 || length > MAX_FRAME_BYTES) {
                    log.w("帧长度非法: $length")
                    break
                }
                val frame = decodeFrame(readFully(input, length)) ?: continue
                val text = frame.payloadUtf8 ?: continue
                val payload = runCatching { Globals.json.parseToJsonElement(text) }.getOrNull() as? JsonObject
                    ?: continue
                runCatching { handlePayload(frame, payload) }
                    .onFailure { log.w("消息处理失败: ${it.message}") }
            }
        } catch (_: SocketTimeoutException) {
            log.w("读取超时（心跳失联）")
        } catch (e: Exception) {
            if (!closed) log.w("读取中断: ${e.message}")
        } finally {
            close()
        }
    }

    private fun handlePayload(frame: CastV2Frame, payload: JsonObject) {
        when (payload.str("type")) {
            "CLOSE" -> {
                log.w("接收端关闭连接")
                close()
                return
            }
        }
        when (frame.namespace) {
            NS_HEARTBEAT -> when (payload.str("type")) {
                "PING" -> runCatching { send(frame.sourceId, NS_HEARTBEAT, jsonOf("type" to "PONG")) }
                "PONG" -> Unit // 心跳存活
            }
            else -> dispatch(frame.namespace, payload)
        }
    }

    /** 分发到 ns 上第一个匹配的等待器（requestId 一方缺省视为匹配；type 限定消息类型） */
    private fun dispatch(namespace: String, payload: JsonObject) {
        val requestId = payload.str("requestId")?.toIntOrNull()
        val type = payload.str("type")
        val matched = synchronized(stateLock) {
            val list = waiters[namespace] ?: return
            val iterator = list.iterator()
            val hit = ArrayList<Waiter>(1)
            while (iterator.hasNext()) {
                val waiter = iterator.next()
                val idMatch = waiter.requestId == null || requestId == null || waiter.requestId == requestId
                val typeMatch = waiter.type == null || waiter.type == type
                if (idMatch && typeMatch) {
                    iterator.remove()
                    hit.add(waiter)
                }
            }
            hit
        }
        for (waiter in matched) waiter.deferred.complete(payload)
    }

    /** 挂起等待 ns 上匹配的应答，超时/连接已关返回 null */
    private suspend fun awaitResponse(
        namespace: String,
        requestId: Int?,
        type: String?,
        timeoutMs: Long,
    ): JsonObject? {
        val deferred = CompletableDeferred<JsonObject>()
        synchronized(stateLock) {
            if (closed) return null
            waiters.getOrPut(namespace) { ArrayList() }.add(Waiter(requestId, type, deferred))
        }
        return try {
            withTimeoutOrNull(timeoutMs) { deferred.await() }
        } finally {
            synchronized(stateLock) {
                waiters[namespace]?.removeAll { it.deferred === deferred }
            }
        }
    }

    /** 组帧并写入（写锁串行化）；连接已关抛 IOException */
    private fun send(destinationId: String, namespace: String, payload: JsonObject) {
        val bytes = encodeFrame(destinationId, namespace, payload.toString())
        synchronized(writeLock) {
            val out = output ?: throw IOException("CASTV2 连接已关闭")
            out.write(bytes)
            out.flush()
        }
    }

    private fun nextRequestId(): Int = requestCounter.incrementAndGet()

    /** 取目标应用：优先默认接收器，其次第一个非后台应用 */
    private fun pickApplication(status: JsonObject?): JsonObject? {
        val apps = (status?.get("applications") as? JsonArray)?.filterIsInstance<JsonObject>() ?: return null
        return apps.firstOrNull { it.str("appId") == DEFAULT_RECEIVER_APP_ID }
            ?: apps.firstOrNull { it.str("appId") != BACKGROUND_APP_ID && it.str("isIdleScreen") != "true" }
    }

    /** 按地址扩展名猜媒体类型（先去掉查询串/锚点） */
    private fun contentTypeOf(url: String): String {
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        return when {
            path.endsWith(".m3u8") -> "application/x-mpegurl"
            path.endsWith(".mpd") -> "application/dash+xml"
            path.endsWith(".flv") -> "video/x-flv"
            else -> "video/mp2t"
        }
    }

    private fun readFully(input: InputStream, length: Int): ByteArray {
        val buffer = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val read = input.read(buffer, offset, length - offset)
            if (read < 0) throw IOException("CASTV2 连接被接收端关闭")
            offset += read
        }
        return buffer
    }

    /** 失败收尾：关连接并返回原因 */
    private fun fail(message: String): CastV2Result {
        close()
        return CastV2Result.Failure(message)
    }

    private fun jsonOf(vararg pairs: Pair<String, String>): JsonObject = buildJsonObject {
        for ((key, value) in pairs) put(key, value)
    }

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

    /** 取字符串字段（数字/布尔原语取其文本形式；键不存在返回 null） */
    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.content

    // ------------------------------------------------------------------
    // CastMessage protobuf 手写最小编解码
    // ------------------------------------------------------------------

    /** 4 字节大端长度 + CastMessage 各字段（wire format，varint 长度前缀字符串） */
    private fun encodeFrame(destinationId: String, namespace: String, payload: String): ByteArray {
        val out = ByteArrayOutputStream(256)
        out.write((FIELD_PROTOCOL_VERSION shl 3) or WIRE_VARINT)
        out.write(0) // protocol_version = CASTV2_1_0
        writeStringField(out, FIELD_SOURCE_ID, SOURCE_ID)
        writeStringField(out, FIELD_DESTINATION_ID, destinationId)
        writeStringField(out, FIELD_NAMESPACE, namespace)
        out.write((FIELD_PAYLOAD_TYPE shl 3) or WIRE_VARINT)
        out.write(0) // payload_type = STRING
        writeStringField(out, FIELD_PAYLOAD_UTF8, payload)
        val body = out.toByteArray()
        val frame = ByteArray(body.size + 4)
        frame[0] = ((body.size ushr 24) and 0xFF).toByte()
        frame[1] = ((body.size ushr 16) and 0xFF).toByte()
        frame[2] = ((body.size ushr 8) and 0xFF).toByte()
        frame[3] = (body.size and 0xFF).toByte()
        System.arraycopy(body, 0, frame, 4, body.size)
        return frame
    }

    private fun writeStringField(out: ByteArrayOutputStream, field: Int, value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        out.write((field shl 3) or WIRE_LEN)
        writeVarint(out, bytes.size)
        out.write(bytes)
    }

    private fun writeVarint(out: ByteArrayOutputStream, value: Int) {
        var v = value
        while (v and 0x7F.inv() != 0) {
            out.write((v and 0x7F) or 0x80)
            v = v ushr 7
        }
        out.write(v)
    }

    /** 解 CastMessage：未知字段按 wire type 跳过，格式非法返回 null */
    private fun decodeFrame(data: ByteArray): CastV2Frame? {
        var sourceId: String? = null
        var namespace: String? = null
        var payloadUtf8: String? = null
        var pos = 0
        while (pos < data.size) {
            val tag = data[pos++].toInt() and 0xFF
            val field = tag ushr 3
            when (tag and 0x07) {
                WIRE_VARINT -> {
                    var shift = 0
                    while (true) {
                        if (pos >= data.size) return null
                        val b = data[pos++].toInt() and 0xFF
                        if (b and 0x80 == 0) break
                        shift += 7
                        if (shift > 63) return null
                    }
                    // protocol_version / payload_type 恒为 0，只校验不取值
                }
                WIRE_LEN -> {
                    var length = 0
                    var shift = 0
                    while (true) {
                        if (pos >= data.size) return null
                        val b = data[pos++].toInt() and 0xFF
                        length = length or ((b and 0x7F) shl shift)
                        if (b and 0x80 == 0) break
                        shift += 7
                        if (shift > 28) return null
                    }
                    if (length < 0 || length > data.size - pos) return null
                    val bytes = data.copyOfRange(pos, pos + length)
                    when (field) {
                        FIELD_SOURCE_ID -> sourceId = String(bytes, Charsets.UTF_8)
                        FIELD_NAMESPACE -> namespace = String(bytes, Charsets.UTF_8)
                        FIELD_PAYLOAD_UTF8 -> payloadUtf8 = String(bytes, Charsets.UTF_8)
                    }
                    pos += length
                }
                1 -> { // 64-bit 未知字段
                    if (pos + 8 > data.size) return null
                    pos += 8
                }
                5 -> { // 32-bit 未知字段
                    if (pos + 4 > data.size) return null
                    pos += 4
                }
                else -> return null
            }
        }
        val ns = namespace ?: return null
        return CastV2Frame(sourceId.orEmpty(), ns, payloadUtf8)
    }
}

/** 信任一切证书的 TrustManager（仅 [CastV2Client] 的 TLS 使用，见 socketFactory 注释） */
private object TrustAllManager : X509TrustManager {
    override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = Unit
    override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) = Unit
    override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
}
