package com.github.mytv.android.ui.screensold.videoplayer.player

import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AliyunLiveTranslateClient
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AliyunTurnPairer
import java.io.ByteArrayOutputStream

/**
 * 基于阿里云百炼 Qwen-Livetranslate-Realtime 的云端流式识别引擎。
 *
 * 与 [GeminiLiveASREngine] 同构：一条 WebSocket 上行 PCM16LE 音频，下行原文/译文
 * 两条增量文本流，由 [AliyunTurnPairer] 按服务端的完成事件配对，成句后作为
 * endpoint 结果抛出；译文经 [StreamingAsrResult.translation] 随结果下发，
 * 下游不再调用外部翻译引擎。不复用 [GeminiTranscriptPairer]：3.8 的增量是纯追加，
 * Gemini 的增量会重发整段文本，切句方式不同。
 *
 * 端点必须指向用户自己的 workspace（无公开默认值）；默认 3.8 型号，会话按仅文本
 * 输出配置（不要 TTS 音频）。结束握手（session.finish → session.finished）由
 * [AliyunLiveTranslateClient.close] 负责。
 *
 * 注意：云端识别有网络往返延迟，服务端不给音频时间戳。3.8 要等一个单元说完、翻译完才把
 * 原文和译文一起下发（实测单元说完后约 1.37s 到达，英文/中文目标一致；译成中文时单元更长）。
 * 结果带上本句首段原文的到达时刻与上一段原文的到达时刻
 * （[StreamingAsrResult.textArrivalNanos] / [StreamingAsrResult.previousTextArrivalNanos]），
 * 由管线据此找回本句开口的 PTS，不再直接取文本到达时正在喂的音频帧。
 */
class AliyunLiveTranslateASREngine(
    private val apiKey: String,
    private val endpoint: String,
    private val modelId: String,
    private val targetLanguageCode: String,
) : ASRStreamingEngine {

    // 整句成条：只在句末标点处换字幕；一直没有句末标点时才按兜底长度切
    private val pairer = AliyunTurnPairer(hardCutChars = MAX_CUE_CHARS)

    private var client: AliyunLiveTranslateClient? = null

    /** 待发送 PCM 缓冲：攒够 200ms 一包再发，降低 WS 消息频率 */
    private val sendBuffer = ByteArrayOutputStream(SEND_CHUNK_BYTES * 2)
    private val sendLock = Any()

    /** 上一次 pollResult 返回的 partial 原文，仅在变化时才再次回报，减少下游 churn */
    private var lastPartial: String = ""

    @Volatile
    private var connected = false

    override val isAsync: Boolean get() = true

    suspend fun initialize(): Boolean {
        val normalizedEndpoint = normalizeEndpoint(endpoint)
        if (apiKey.isBlank() || normalizedEndpoint.isBlank()) return false
        val c = AliyunLiveTranslateClient(
            endpoint = normalizedEndpoint,
            apiKey = apiKey,
            modelId = modelId,
            targetLanguageCode = toAliyunLanguage(targetLanguageCode),
            onSourceText = { pairer.appendSource(it) },
            onTargetText = { pairer.appendTarget(it) },
            onSourceComplete = { pairer.completeSource(it) },
            onTargetComplete = { pairer.completeTarget(it) },
            onTargetUnitFinished = { pairer.finishTargetUnit() },
        )
        client = c
        connected = c.connect()
        if (!connected) {
            c.close()
            client = null
        }
        return connected
    }

    override fun acceptWaveform(samples: FloatArray, sampleRate: Int) {
        if (!connected) return
        val c = client ?: return
        // 管线已转换为 16k mono float [-1,1]，这里转 PCM16LE 小端字节
        val out = ByteArray(samples.size * 2)
        for (i in samples.indices) {
            val v = (samples[i].coerceIn(-1f, 1f) * 32767f).toInt()
            out[i * 2] = (v and 0xFF).toByte()
            out[i * 2 + 1] = (v shr 8 and 0xFF).toByte()
        }
        synchronized(sendLock) {
            sendBuffer.write(out)
            if (sendBuffer.size() >= SEND_CHUNK_BYTES) {
                val chunk = sendBuffer.toByteArray()
                sendBuffer.reset()
                c.sendPcm16le(chunk, sampleRate)
            }
        }
    }

    /** 按长度切出的碎句可能同时到齐，逐条放出来，避免后一条瞬间顶掉前一条 */
    private var pendingPair: AliyunTurnPairer.PairedText? = null
    private var lastPairAtMs = 0L

    override fun pollResult(): StreamingAsrResult? {
        // 已成对的整句优先抛出（带译文）
        if (pendingPair == null) pendingPair = pairer.pollPairedWithStart()
        pendingPair?.let { pair ->
            val nowMs = System.nanoTime() / 1_000_000
            if (nowMs - lastPairAtMs < MIN_CUE_INTERVAL_MS) {
                // 上一条还没停留够：这段时间不推 partial，免得把上一条顶掉
                return null
            }
            pendingPair = null
            lastPairAtMs = nowMs
            lastPartial = ""
            return StreamingAsrResult(
                pair.source,
                isEndpoint = true,
                translation = pair.target,
                audioStartMs = pair.start?.audioStartMs ?: -1L,
                textArrivalNanos = pair.start?.arrivalNanos ?: -1L,
                previousTextArrivalNanos = pair.start?.previousArrivalNanos ?: -1L,
            )
        }
        // 否则回报未成句的 partial（原文变化时才报）
        val partial = pairer.partialSource()
        if (partial.isBlank() || partial == lastPartial) return null
        lastPartial = partial
        val start = pairer.partialStart()
        return StreamingAsrResult(
            partial,
            isEndpoint = false,
            translation = pairer.partialTarget().ifBlank { null },
            audioStartMs = start?.audioStartMs ?: -1L,
            textArrivalNanos = start?.arrivalNanos ?: -1L,
            previousTextArrivalNanos = start?.previousArrivalNanos ?: -1L,
        )
    }

    @Synchronized
    override fun release() {
        connected = false
        client?.close()
        client = null
        pairer.reset()
        synchronized(sendLock) { sendBuffer.reset() }
        lastPartial = ""
        pendingPair = null
        lastPairAtMs = 0L
    }

    companion object {
        const val DEFAULT_MODEL_ID = "qwen3.8-livetranslate-flash-realtime"

        /** 阿里云端点必须绑定用户自己的 workspace，无法提供默认值 */
        const val DEFAULT_ENDPOINT = ""

        /** 每次发送的 PCM 字节数：200ms @16kHz mono PCM16 */
        private const val SEND_CHUNK_BYTES = 6400

        /** 无句末标点长句的兜底字符上限（正常整句不按此截断） */
        private const val MAX_CUE_CHARS = 40

        /** 相邻两条字幕的最小间隔（毫秒） */
        private const val MIN_CUE_INTERVAL_MS = 900L

        /** App 的 16 个语言码与阿里云同名可直接使用，只兜底空值 */
        fun toAliyunLanguage(code: String): String = code.trim().ifBlank { "en" }

        /**
         * 用户只需填业务空间 ID，完整地址由这里拼出。兼容四种输入：
         * 裸业务空间 ID、控制台域名（可带路径）、完整 ws(s) 地址、误带 http(s) 前缀的地址。
         */
        fun normalizeEndpoint(raw: String): String {
            val input = raw.trim().trim('"', '\'')
            if (input.isBlank()) return ""
            val noHttpScheme = input.replace(Regex("^https?://", RegexOption.IGNORE_CASE), "")
            return when {
                input.startsWith("ws://", true) || input.startsWith("wss://", true) -> input
                noHttpScheme.contains("maas.aliyuncs.com", true) ->
                    if ('/' in noHttpScheme) "wss://$noHttpScheme"
                    else "wss://$noHttpScheme/api-ws/v1/realtime"
                '.' in noHttpScheme -> "wss://$noHttpScheme/api-ws/v1/realtime"
                else -> "wss://$noHttpScheme.cn-beijing.maas.aliyuncs.com/api-ws/v1/realtime"
            }
        }
    }
}
