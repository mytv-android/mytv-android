package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import com.github.mytv.core.data.utils.Logger
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Soniox 实时翻译 WebSocket 客户端。
 *
 * 与 Gemini 的原文/译文两条流不同，Soniox 只有一条 token 流：每个 token 带
 * translation_status，值为 "translation" 的是译文，其余（缺省/none/original）是原文，
 * 这里按该字段分流给 onSourceText / onTargetText。音频走原生二进制帧，
 * 格式在建连配置里声明；鉴权是 Authorization: Bearer 请求头。
 *
 * 只转发 is_final=true 的 token：非 final 官方语义是"每次响应整体重置、还会重写"，
 * 而下游 Pairer 的缓冲只能追加不能回改，喂临时结果会重复或残留错误文本；
 * final token 官方保证只发一次、不再变化，可安全按序追加。
 *
 * 文本回调在 OkHttp reader 线程触发，由调用方（[GeminiTranscriptPairer]）保证线程安全。
 */
internal class SonioxLiveTranslateClient(
    private val endpoint: String,
    private val apiKey: String,
    private val modelId: String,
    private val targetLanguageCode: String,
    /** 原文 token：文本 + start_ms（相对本连接上行音频起点的毫秒数，缺省为 -1） */
    private val onSourceText: (String, Long) -> Unit,
    private val onTargetText: (String) -> Unit,
    /** 端点检测的 <end> 哨兵：本段说话结束，两侧都以已定稿的 token 收句 */
    private val onEndpoint: () -> Unit = {},
) {
    private val log = Logger.create("SonioxLiveTranslate")

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .pingInterval(15, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    @Volatile
    private var webSocket: WebSocket? = null

    /** 主动关闭后置 true，onFailure/onClosed 不再按错误记日志 */
    @Volatile
    private var intentionalClose = false

    @Volatile
    private var closed = false

    private var setupDeferred = CompletableDeferred<Boolean>()

    /** 无音频流动时服务器 >20s 会按 idle 断开（官方 keepalive 页），定时补 JSON keepalive 兜底 */
    private val keepaliveExecutor = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "soniox-keepalive").apply { isDaemon = true }
    }

    /** 建立连接并发送配置消息。协议没有显式 ready 回执，onOpen 即视为已连接；超时或失败返回 false */
    suspend fun connect(timeoutMs: Long = 15_000): Boolean {
        intentionalClose = false
        val deferred = CompletableDeferred<Boolean>()
        setupDeferred = deferred
        val url = endpoint.trim().trim('"', '\'')
        log.i("Connecting: ${redact(url)}")
        val request = try {
            Request.Builder().url(url)
                .header("Authorization", "Bearer ${apiKey.trim()}")
                .build()
        } catch (e: Exception) {
            // 端点/密钥来自用户设置，非法（含换行等）时判连接失败而不是抛出
            log.e("Invalid endpoint or header: ${redact(url)}", e)
            return false
        }
        client.newWebSocket(request, listener)
        // keepalive 任务里再做状态检查，避免 close() 之后误发
        keepaliveExecutor.scheduleAtFixedRate(
            { if (!closed) webSocket?.send(KEEPALIVE_MESSAGE) },
            KEEPALIVE_INTERVAL_SECONDS, KEEPALIVE_INTERVAL_SECONDS, TimeUnit.SECONDS,
        )
        return withTimeoutOrNull(timeoutMs) { deferred.await() } ?: false
    }

    /** 发送一帧 PCM16LE 音频。裸流格式已在建连配置里声明，二进制帧本身不带元数据，sampleRate 仅为与其它客户端同签名 */
    fun sendPcm16le(chunk: ByteArray, sampleRate: Int) {
        val ws = webSocket ?: return
        if (chunk.isEmpty()) return
        ws.send(chunk.toByteString())
    }

    /**
     * 主动关闭连接。幂等。
     *
     * 向服务端补发空文本帧（官方约定的结束流信号，空二进制帧只是空音频块不结束流），
     * 随即断开传输层；本客户端的使用场景（引擎 release / 连接失败收尾）没有后续消费者，
     * 不等服务端 finished 回包。
     *
     * 断 TLS 连接与清连接池是网络写，close() 由播放器 release / 换台（主线程）触发，
     * 必须丢到后台线程：先置位关闭标记与停掉 keepalive，调用返回后不会再有任何发送。
     */
    @Synchronized
    fun close() {
        if (closed) return
        closed = true
        intentionalClose = true
        setupDeferred.complete(false)
        keepaliveExecutor.shutdownNow()
        val ws = webSocket
        webSocket = null
        thread(name = "soniox-livetranslate-close", isDaemon = true) {
            if (ws != null) {
                ws.send("")
                ws.close(1000, "client closing")
            }
            client.dispatcher.executorService.shutdown()
            client.connectionPool.evictAll()
        }
    }

    private val listener = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            // 握手完成前就被关闭（播放链路取消了引擎初始化）时 close() 拿不到连接，这里补上取消；
            // 否则会话照常建立、靠心跳一直挂着
            synchronized(this@SonioxLiveTranslateClient) {
                if (closed) {
                    webSocket.cancel()
                    return
                }
                this@SonioxLiveTranslateClient.webSocket = webSocket
            }
            log.i("WebSocket opened, sending config")
            webSocket.send(buildConfigMessage())
            setupDeferred.complete(true)
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            handleMessage(text)
        }

        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
            handleMessage(bytes.utf8())
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(code, reason)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            if (!intentionalClose) log.w("WebSocket closed: [$code] $reason")
            setupDeferred.complete(false)
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            // 带头带走 HTTP 状态码：密钥/端点错误（401/403）最常见，便于排查
            if (!intentionalClose) log.e("WebSocket failure [${response?.code}]: ${t.message}", t)
            setupDeferred.complete(false)
        }
    }

    private fun handleMessage(text: String) {
        val json = try {
            JSONObject(text)
        } catch (e: Exception) {
            log.w("Unparsable message: ${e.message}")
            return
        }

        if (json.has("error_code")) {
            log.e(
                "Server error: [${json.optInt("error_code")}] " +
                    "${json.optString("error_type")}: ${json.optString("error_message")}",
            )
            setupDeferred.complete(false)
            return
        }

        val tokens = json.optJSONArray("tokens")
        if (tokens != null) {
            for (i in 0 until tokens.length()) {
                val token = tokens.optJSONObject(i) ?: continue
                // 非 final 是会被重写、每次响应整体重置的临时结果，只喂已定稿的
                if (!token.optBoolean("is_final", false)) continue
                val t = token.optString("text")
                if (t.isBlank()) continue
                // <end> 是端点检测的段尾哨兵，标记本段已定稿，作为句子边界而不是转写内容。
                // 文档没有说明它带不带 translation_status，所以不分路，整段收句
                if (t == END_TOKEN) {
                    onEndpoint()
                    continue
                }
                // 译文 token 的 translation_status 为 "translation"，其余（缺省/none/original）是原文
                if (token.optString("translation_status") == "translation") {
                    onTargetText(t)
                } else {
                    onSourceText(t, token.optLong("start_ms", -1L))
                }
            }
        }

        // finished 响应可能带上最后一批 token（官方示例先处理 token 再判 finished）
        if (json.optBoolean("finished", false)) log.i("Stream finished by server")
    }

    private fun buildConfigMessage(): String {
        return JSONObject().apply {
            put("model", modelId)
            // 裸 PCM 必须在配置里声明格式（音频帧本身不带元数据）；引擎固定喂 16kHz mono
            put("audio_format", "pcm_s16le")
            put("sample_rate", SAMPLE_RATE)
            put("num_channels", 1)
            // 端点检测让说话停顿处立即定稿未决 token，字幕成句更快
            put("enable_endpoint_detection", true)
            put("translation", JSONObject().apply {
                // one_way 语义：所有语言都翻成 target_language
                put("type", "one_way")
                put("target_language", targetLanguageCode)
            })
        }.toString()
    }

    /** 日志脱敏：密钥走请求头本不入日志，这里兜底屏蔽端点里被塞入的 key 类参数 */
    private fun redact(url: String): String =
        KEY_PARAM_REGEX.replace(url) { m -> m.groupValues[1] + "***" }

    private companion object {
        /** 官方文档：空文本帧（不是空二进制帧）表示音频结束 */
        const val END_TOKEN = "<end>"

        const val SAMPLE_RATE = 16_000

        const val KEEPALIVE_INTERVAL_SECONDS = 15L

        const val KEEPALIVE_MESSAGE = """{"type": "keepalive"}"""

        val KEY_PARAM_REGEX = Regex("""([?&](?:key|api_key|apikey)=)[^&]*""", RegexOption.IGNORE_CASE)
    }
}
