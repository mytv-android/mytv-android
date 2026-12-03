package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import android.util.Base64
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import com.github.mytv.core.data.utils.Logger
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Gemini Live Translate WebSocket 客户端。
 *
 * 单条 WebSocket 连接同时完成识别与翻译：
 * 上行发送 16kHz mono PCM16LE 音频帧，下行接收
 * inputTranscription（原文增量）与 outputTranscription（译文增量）两条文本流。
 *
 * 文本回调在 OkHttp reader 线程触发，由调用方（[GeminiTranscriptPairer]）保证线程安全。
 */
internal class GeminiLiveTranslateClient(
    private val endpoint: String,
    private val apiKey: String,
    private val modelId: String,
    private val targetLanguageCode: String,
    private val onSourceText: (String) -> Unit,
    private val onTargetText: (String) -> Unit,
) {
    private val log = Logger.create("GeminiLiveTranslate")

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

    /** close() 幂等标记：失败收尾与 release 可能各调一次 */
    @Volatile
    private var closed = false

    private var setupDeferred = CompletableDeferred<Boolean>()

    /** 建立连接并等待 setupComplete；超时或失败返回 false */
    suspend fun connect(timeoutMs: Long = 15_000): Boolean {
        intentionalClose = false
        val deferred = CompletableDeferred<Boolean>()
        setupDeferred = deferred
        val url = buildUrl()
        log.i("Connecting: ${redact(url)}")
        // 握手请求不要额外设置 Content-Type
        client.newWebSocket(Request.Builder().url(url).build(), listener)
        return withTimeoutOrNull(timeoutMs) { deferred.await() } ?: false
    }

    /** 发送一帧 PCM16LE 音频 */
    fun sendPcm16le(chunk: ByteArray, sampleRate: Int) {
        val ws = webSocket ?: return
        if (chunk.isEmpty()) return
        val payload = JSONObject().apply {
            put("realtimeInput", JSONObject().apply {
                put("audio", JSONObject().apply {
                    put("data", Base64.encodeToString(chunk, Base64.NO_WRAP))
                    put("mimeType", "audio/pcm;rate=$sampleRate")
                })
            })
        }.toString()
        ws.send(payload)
    }

    /**
     * 主动关闭连接。幂等。
     *
     * 关闭 TLS WebSocket 会写 close_notify，清连接池会关底层 socket，都是网络写。
     * close() 由播放器 release / 换台/停止触发，通常在主线程上；这些操作不能留在调用线程，
     * 统一丢到后台线程（先置位关闭标记，调用返回后不会再有任何发送）。
     */
    @Synchronized
    fun close() {
        if (closed) return
        closed = true
        intentionalClose = true
        setupDeferred.complete(false)
        val ws = webSocket
        webSocket = null
        thread(name = "gemini-livetranslate-close", isDaemon = true) {
            ws?.close(1000, "client closing")
            client.dispatcher.executorService.shutdown()
            client.connectionPool.evictAll()
        }
    }

    private val listener = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            // 握手完成前就被关闭（播放链路取消了引擎初始化）时 close() 拿不到连接，这里补上取消；
            // 否则会话照常建立、靠心跳一直挂着
            synchronized(this@GeminiLiveTranslateClient) {
                if (intentionalClose) {
                    webSocket.cancel()
                    return
                }
                this@GeminiLiveTranslateClient.webSocket = webSocket
            }
            log.i("WebSocket opened, sending setup")
            webSocket.send(buildSetupMessage())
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
            if (!intentionalClose) log.e("WebSocket failure: ${t.message}", t)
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

        if (json.has("setupComplete") || json.has("setup_complete")) {
            log.i("Setup complete")
            setupDeferred.complete(true)
            return
        }

        json.optJSONObject("error")?.let { err ->
            val code = err.optInt("code", -1)
            val status = err.optString("status", "")
            val message = err.optString("message", "")
            log.e("Server error: [$code] $status: $message")
            setupDeferred.complete(false)
            return
        }

        val content = json.optJSONObject("serverContent")
            ?: json.optJSONObject("server_content")
            ?: return
        // modelTurn（译文音频）整体忽略：AUDIO 模态是 API 强制要求的，但本项目不使用音频负载
        val input = content.optJSONObject("inputTranscription")
            ?: content.optJSONObject("input_transcription")
        input?.optString("text")?.takeIf { it.isNotBlank() }?.let(onSourceText)
        val output = content.optJSONObject("outputTranscription")
            ?: content.optJSONObject("output_transcription")
        output?.optString("text")?.takeIf { it.isNotBlank() }?.let(onTargetText)
    }

    private fun buildSetupMessage(): String {
        return JSONObject().apply {
            put("setup", JSONObject().apply {
                put("model", "models/$modelId")
                put("generationConfig", JSONObject().apply {
                    put("responseModalities", JSONArray().apply { put("AUDIO") })
                    put("translationConfig", JSONObject().apply {
                        put("targetLanguageCode", targetLanguageCode)
                        put("echoTargetLanguage", true)
                    })
                })
                put("inputAudioTranscription", JSONObject())
                put("outputAudioTranscription", JSONObject())
            })
        }.toString()
    }

    /** 拼接 key 查询参数：已存在 key= 时替换其值，否则按 ?/& 规则追加 */
    private fun buildUrl(): String {
        val trimmed = endpoint.trim().trim('"', '\'')
        return if (KEY_PARAM_REGEX.containsMatchIn(trimmed)) {
            KEY_PARAM_REGEX.replace(trimmed) { m -> m.groupValues[1] + apiKey }
        } else {
            trimmed + (if ('?' in trimmed) "&" else "?") + "key=$apiKey"
        }
    }

    /** 日志用的 URL 脱敏：绝不输出 API key */
    private fun redact(url: String): String =
        KEY_PARAM_REGEX.replace(url) { m -> m.groupValues[1] + "***" }

    private companion object {
        val KEY_PARAM_REGEX = Regex("""([?&]key=)[^&]*""")
    }
}
