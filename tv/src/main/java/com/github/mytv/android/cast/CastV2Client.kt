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
 * TLS 连接接收端（端口来自 mDNS SRV），帧格式 4 字节大端长度 + CastMessage protobuf，
 * 编解码与接收端 [CastV2Server] 共用 [CastV2Codec]，JSON 正文用 JsonObject。
 * 会话：CONNECT → 心跳 PING（收 PING 回 PONG）→ LAUNCH 默认接收器应用 CC1AD845 →
 * CONNECT transportId → LOAD；成功保持连接供后续 [stop]，失败即关。
 */
class CastV2Client(
    private val host: String,
    private val port: Int,
) {

    private val log = Logger.create("CastV2Client")

    private companion object {
        const val DEFAULT_RECEIVER_APP_ID = "CC1AD845"
        const val BACKGROUND_APP_ID = "E8C28D3C"

        /** socket 读写超时：心跳 5 秒一轮，活着的接收端不会让读循环静默超过 10 秒 */
        const val SOCKET_TIMEOUT_MS = 10_000
        const val HEARTBEAT_INTERVAL_MS = 5_000L
        const val LAUNCH_TIMEOUT_MS = 5_000L
        const val LOAD_TIMEOUT_MS = 8_000L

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
            send(CastV2Codec.RECEIVER_ID, CastV2Codec.NS_CONNECTION, jsonOf("type" to "CONNECT"))
            val launchId = nextRequestId()
            send(
                CastV2Codec.RECEIVER_ID, CastV2Codec.NS_RECEIVER,
                buildJsonObject {
                    put("type", "LAUNCH")
                    put("appId", DEFAULT_RECEIVER_APP_ID)
                    put("requestId", launchId)
                },
            )
            val status = awaitResponse(CastV2Codec.NS_RECEIVER, launchId, "RECEIVER_STATUS", LAUNCH_TIMEOUT_MS)
                ?: return@withContext fail("LAUNCH 等待 RECEIVER_STATUS 超时")
            val app = pickApplication(status.obj("status"))
                ?: return@withContext fail("RECEIVER_STATUS 无可用应用")
            val transportId = app.str("transportId")
            val sid = app.str("sessionId")
            if (transportId == null || sid == null) {
                return@withContext fail("应用缺少 transportId/sessionId")
            }
            send(transportId, CastV2Codec.NS_CONNECTION, jsonOf("type" to "CONNECT"))
            val loadId = nextRequestId()
            send(
                transportId, CastV2Codec.NS_MEDIA,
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
            val media = awaitResponse(CastV2Codec.NS_MEDIA, loadId, null, LOAD_TIMEOUT_MS)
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
                        CastV2Codec.RECEIVER_ID, CastV2Codec.NS_RECEIVER,
                        buildJsonObject {
                            put("type", "STOP")
                            put("sessionId", sid)
                            put("requestId", nextRequestId())
                        },
                    )
                }.onFailure { log.w("STOP 下发失败: ${it.message}") }
            }
        }
        // 关闭 TLS socket 会写 close_notify（网络写）。stop() 由投屏面板在主线程调用，
        // 关闭动作切到 IO，调用方等服务端 STOP 已经走的是上面那段 IO 上下文。
        withContext(Dispatchers.IO) { close() }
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
                    send(CastV2Codec.RECEIVER_ID, CastV2Codec.NS_HEARTBEAT, jsonOf("type" to "PING"))
                }.isSuccess
                if (!ok) break
            }
        }
    }

    /** 读循环：拆帧、解 protobuf、按 ns 分发；断流/超时即关连接（超时 = 心跳失联） */
    private fun readLoop(input: InputStream) {
        try {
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

    private fun handlePayload(frame: CastV2Codec.CastV2Frame, payload: JsonObject) {
        when (payload.str("type")) {
            "CLOSE" -> {
                log.w("接收端关闭连接")
                close()
                return
            }
        }
        when (frame.namespace) {
            CastV2Codec.NS_HEARTBEAT -> when (payload.str("type")) {
                "PING" -> runCatching { send(frame.sourceId, CastV2Codec.NS_HEARTBEAT, jsonOf("type" to "PONG")) }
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
        val bytes = CastV2Codec.encodeFrame(CastV2Codec.SOURCE_ID, destinationId, namespace, payload.toString())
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
}

/** 信任一切证书的 TrustManager（仅 [CastV2Client] 的 TLS 使用，见 socketFactory 注释） */
private object TrustAllManager : X509TrustManager {
    override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = Unit
    override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) = Unit
    override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
}
