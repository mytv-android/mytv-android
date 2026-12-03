package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import android.util.Base64
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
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
 * 阿里云百炼 Qwen-Livetranslate-Realtime（OpenAI Realtime 风格事件协议）WebSocket 客户端。
 *
 * 单条 WebSocket 连接同时完成识别与翻译：
 * 上行 input_audio_buffer.append 发送 16kHz mono PCM16LE 音频，
 * 下行 conversation.item.input_audio_transcription.delta（原文增量）与
 * response.text.delta（译文增量）两条文本流。
 *
 * 鉴权走 Authorization: Bearer 请求头（与 Gemini 的 query key 不同）；
 * 握手顺序 session.created → session.update → session.updated。
 * 文本回调在 OkHttp reader 线程触发，由调用方（[GeminiTranscriptPairer]）保证线程安全。
 */
internal class AliyunLiveTranslateClient(
    private val endpoint: String,
    private val apiKey: String,
    private val modelId: String,
    private val targetLanguageCode: String,
    private val onSourceText: (String) -> Unit,
    private val onTargetText: (String) -> Unit,
    /** 服务端确认一句话的原文完成（.completed 的 transcript），作为句子边界 */
    private val onSourceComplete: (String) -> Unit = {},
    /** 服务端确认一句话的译文完成（response.done 或 .done 的整段文本），作为句子边界 */
    private val onTargetComplete: (String) -> Unit = {},
    /** 说话过程中的一个译文单元结束（3.8 的 response.inference_unit_finished，不带文本） */
    private val onTargetUnitFinished: () -> Unit = {},
) {
    private val log = Logger.create("AliyunLiveTranslate")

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

    /** 收到 session.updated 后置 true：会话就绪，close() 才需要走 session.finish 握手 */
    @Volatile
    private var sessionReady = false

    @Volatile
    private var closed = false

    private var setupDeferred = CompletableDeferred<Boolean>()

    /** session.finished 到达信号，close() 的结束握手等它（带超时兜底） */
    private val finishedDeferred = CompletableDeferred<Unit>()

    /** 同一轮译文可能同时走 .done 与 response.done，记下已配对的那轮，避免重复配对 */
    private var lastCompletedTargetId: String = ""
    private var lastCompletedTargetText: String = ""

    /** 建立连接并等会话配置生效；超时或失败返回 false */
    suspend fun connect(timeoutMs: Long = 15_000): Boolean {
        intentionalClose = false
        val deferred = CompletableDeferred<Boolean>()
        setupDeferred = deferred
        val url = buildUrl()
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
        return withTimeoutOrNull(timeoutMs) { deferred.await() } ?: false
    }

    /** 发送一帧 PCM16LE 音频 */
    fun sendPcm16le(chunk: ByteArray, sampleRate: Int) {
        val ws = webSocket ?: return
        if (chunk.isEmpty()) return
        // 3.8 输入固定 16kHz PCM，采样率不是协议字段（管线已保证 16k 单声道）
        val payload = JSONObject().apply {
            put("type", "input_audio_buffer.append")
            put("audio", Base64.encodeToString(chunk, Base64.NO_WRAP))
        }.toString()
        ws.send(payload)
    }

    /**
     * 主动关闭。幂等。
     *
     * 会话已建立时先发 session.finish，等服务端 session.finished 到了再断开——
     * 直接关连接会让服务端丢掉最后一句的识别/翻译结果。等待放到后台线程：
     * close() 可能由播放器 release（主线程）触发，不能阻塞调用方；超时则放弃等待。
     * 未就绪时直接关连接也一样：断 TLS 连接（写 close_notify）与清连接池都是网络写，
     * 一律在后台线程做，调用线程上只置位关闭标记。
     */
    @Synchronized
    fun close() {
        if (closed) return
        closed = true
        intentionalClose = true
        setupDeferred.complete(false)
        val ws = webSocket
        webSocket = null
        if (ws == null) {
            thread(name = "aliyun-livetranslate-close", isDaemon = true) { releaseTransport() }
            return
        }
        if (sessionReady) {
            ws.send(FINISH_MESSAGE)
            thread(name = "aliyun-livetranslate-close", isDaemon = true) { finishThenClose(ws) }
        } else {
            thread(name = "aliyun-livetranslate-close", isDaemon = true) {
                ws.close(1000, "client closing")
                releaseTransport()
            }
        }
    }

    private fun finishThenClose(ws: WebSocket) {
        runBlocking { withTimeoutOrNull(FINISH_TIMEOUT_MS) { finishedDeferred.await() } }
        ws.close(1000, "client closing")
        releaseTransport()
    }

    private fun releaseTransport() {
        client.dispatcher.executorService.shutdown()
        client.connectionPool.evictAll()
    }

    private val listener = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            // 握手完成前就被关闭（播放链路取消了引擎初始化）时 close() 拿不到连接，这里补上取消；
            // 否则会话照常建立、靠心跳一直挂着
            synchronized(this@AliyunLiveTranslateClient) {
                if (closed) {
                    webSocket.cancel()
                    return
                }
                this@AliyunLiveTranslateClient.webSocket = webSocket
            }
            // session.update 要等 session.created 到了再发（与官方示例的握手顺序一致）
            log.i("WebSocket opened, waiting session.created")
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
        val type = json.optString("type")

        // 官方示例按 type == "error" 或事件带 code 字段判定错误
        if (type == "error" || (type.isEmpty() && json.has("code"))) {
            log.e("Server error: [${json.optString("code")}] ${json.optString("message")}")
            setupDeferred.complete(false)
            return
        }

        when (type) {
            "session.created" -> {
                log.i("Session created, sending session.update")
                webSocket?.send(buildSessionUpdate())
            }
            "session.updated" -> {
                log.i("Session updated")
                sessionReady = true
                setupDeferred.complete(true)
            }
            "session.finished" -> {
                log.i("Session finished")
                finishedDeferred.complete(Unit)
            }
            // 原文识别（3.8 型号始终开启）。delta 是纯增量，按接收顺序累加；
            // .completed 的 transcript 是整句最终稿，单独作为句子边界，
            // 不能再追加进增量缓冲——追加会把整句再拼一遍
            // 只含空格的 delta 也要保留：3.8 常把两段之间的空格单独发一条，丢掉会把前后两词粘在一起
            "conversation.item.input_audio_transcription.delta" ->
                json.optString("delta").takeIf { it.isNotEmpty() }?.let(onSourceText)
            "conversation.item.input_audio_transcription.completed" ->
                json.optString("transcript").takeIf { it.isNotBlank() }?.let(onSourceComplete)
            // 3.5 型号的原文增量事件名不同，仅做容错
            "conversation.item.input_audio_transcription.text" ->
                json.optString("text").takeIf { it.isNotBlank() }?.let(onSourceText)
            // 译文增量：3.8 仅文本输出走 response.text.delta，带音频输出走
            // response.audio_transcript.delta，承载字段都叫 delta
            "response.text.delta", "response.audio_transcript.delta" ->
                json.optString("delta").takeIf { it.isNotEmpty() }?.let(onTargetText)
            // 3.5 型号用 .text 承载增量、.done 收尾（勿与 3.8 混用），仅做容错
            "response.text.text", "response.audio_transcript.text" ->
                json.optString("text").takeIf { it.isNotBlank() }?.let(onTargetText)
            // 整句译文最终稿：3.8 仅文本输出走 response.text.done（text 字段），
            // 带音频输出走 response.audio_transcript.done（transcript 字段）
            "response.text.done" ->
                json.optString("text").takeIf { it.isNotBlank() }
                    ?.let { emitTargetComplete(it, json.optString("response_id")) }
            "response.audio_transcript.done" ->
                json.optString("transcript").takeIf { it.isNotBlank() }
                    ?.let { emitTargetComplete(it, json.optString("response_id")) }
            // 3.8 的一个 response 覆盖整段连续说话，讲话期间只有单元边界事件，
            // response.done 要等整段说完才来。单元事件不带文本，两侧增量各自
            // 累积到句末再弹出，字幕才会按句替换而不是一路变长。
            "response.inference_unit_finished" -> onTargetUnitFinished()
            // 3.8 的官方事件流以 response.done 表示本轮响应结束，整段译文放在
            // response.output[].content[].text 里；官方示例代码也不处理 .text.done。
            // 漏掉它，译文永远凑不齐一对，partial 只增不减，字幕会滚成一长串。
            "response.done" -> handleResponseDone(json)
        }
    }

    private fun handleResponseDone(json: JSONObject) {
        val response = json.optJSONObject("response") ?: return
        val text = extractResponseText(response) ?: return
        log.i("Response done: ${text.length} chars")
        emitTargetComplete(text, response.optString("id"))
    }

    /** response.output[].content[] 里取本轮整段译文（纯文本在 text，音频伴生文本在 transcript） */
    private fun extractResponseText(response: JSONObject): String? {
        val output = response.optJSONArray("output") ?: return null
        val sb = StringBuilder()
        for (i in 0 until output.length()) {
            val content = output.optJSONObject(i)?.optJSONArray("content") ?: continue
            for (j in 0 until content.length()) {
                val part = content.optJSONObject(j) ?: continue
                val text = part.optString("text").ifBlank { part.optString("transcript") }
                if (text.isNotBlank()) sb.append(text)
            }
        }
        return sb.toString().trim().ifEmpty { null }
    }

    /** 同一轮译文只配对一次：有 response id 时按 id 去重，没有时退回文本比较 */
    private fun emitTargetComplete(text: String, responseId: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        val duplicate = if (responseId.isNotEmpty()) {
            responseId == lastCompletedTargetId
        } else {
            trimmed == lastCompletedTargetText
        }
        if (duplicate) return
        lastCompletedTargetId = responseId
        lastCompletedTargetText = trimmed
        onTargetComplete(trimmed)
    }

    private fun buildSessionUpdate(): String {
        return JSONObject().apply {
            put("type", "session.update")
            put("session", JSONObject().apply {
                // 只订阅字幕文本、不要服务端 TTS 音频：省带宽费用，
                // 译文增量也固定走 response.text.delta
                put("output_modalities", JSONArray().apply { put("text") })
                put("translation", JSONObject().apply {
                    put("language", targetLanguageCode)
                })
            })
        }.toString()
    }

    /** 端点 URL：模型通过 model 查询参数指定；已带 model= 时替换其值 */
    private fun buildUrl(): String {
        val trimmed = endpoint.trim().trim('"', '\'')
        return if (MODEL_PARAM_REGEX.containsMatchIn(trimmed)) {
            MODEL_PARAM_REGEX.replace(trimmed) { m -> m.groupValues[1] + modelId }
        } else {
            trimmed + (if ('?' in trimmed) "&" else "?") + "model=$modelId"
        }
    }

    /** 日志脱敏：密钥走请求头本不入 URL，这里兜底屏蔽端点里被塞入的 key 类参数 */
    private fun redact(url: String): String =
        KEY_PARAM_REGEX.replace(url) { m -> m.groupValues[1] + "***" }

    private companion object {
        /** 等 session.finished 的上限：超时兜底，避免后台线程无限等待 */
        const val FINISH_TIMEOUT_MS = 3_000L

        const val FINISH_MESSAGE = """{"type":"session.finish"}"""

        val MODEL_PARAM_REGEX = Regex("""([?&]model=)[^&]*""")
        val KEY_PARAM_REGEX = Regex("""([?&](?:key|api_key|apikey)=)[^&]*""", RegexOption.IGNORE_CASE)
    }
}
