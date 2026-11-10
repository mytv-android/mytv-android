package com.github.mytv.android.ui.screensold.videoplayer.player

import com.github.mytv.android.ui.screensold.videoplayer.player.asr.GeminiLiveTranslateClient
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.GeminiTranscriptPairer
import java.io.ByteArrayOutputStream

/**
 * 基于 Gemini Live Translate（gemini-3.5-live-translate-preview）的云端流式识别引擎。
 *
 * 与本地 sherpa 流式引擎不同，识别与翻译由云端一条 WebSocket 同时完成：
 * 上行 PCM16LE 音频，下行原文/译文两条增量文本流，由 [GeminiTranscriptPairer]
 * 按句配对后作为 endpoint 结果抛出；译文经 [StreamingAsrResult.translation]
 * 随结果下发，下游不再调用外部翻译引擎。
 *
 * 注意：云端识别有网络往返延迟，服务端不给音频时间戳，也不提供句首到达时刻；
 * 管线按轮询到文本的时刻、估计的识别延迟与语音起点反推句首 PTS，
 * 不再直接取文本到达时正在喂的音频帧。
 */
class GeminiLiveASREngine(
    private val apiKey: String,
    private val endpoint: String,
    private val targetLanguageCode: String,
) : ASRStreamingEngine {

    private val pairer = GeminiTranscriptPairer()

    private var client: GeminiLiveTranslateClient? = null

    /** 待发送 PCM 缓冲：攒够 200ms 一包再发，降低 WS 消息频率 */
    private val sendBuffer = ByteArrayOutputStream(SEND_CHUNK_BYTES * 2)
    private val sendLock = Any()

    /** 上一次 pollResult 返回的 partial 原文，仅在变化时才再次回报，减少下游 churn */
    private var lastPartial: String = ""

    @Volatile
    private var connected = false

    override val isAsync: Boolean get() = true

    suspend fun initialize(): Boolean {
        if (apiKey.isBlank()) return false
        val c = GeminiLiveTranslateClient(
            endpoint = endpoint,
            apiKey = apiKey,
            modelId = MODEL_ID,
            targetLanguageCode = targetLanguageCode,
            onSourceText = { pairer.appendSource(it) },
            onTargetText = { pairer.appendTarget(it) },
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

    override fun pollResult(): StreamingAsrResult? {
        // 已成对的整句优先抛出（带译文）
        pairer.pollPaired()?.let { (src, tgt) ->
            lastPartial = ""
            return StreamingAsrResult(src, isEndpoint = true, translation = tgt)
        }
        // 否则回报未成句的 partial（原文变化时才报）
        val partial = pairer.partialSource()
        if (partial.isBlank() || partial == lastPartial) return null
        lastPartial = partial
        return StreamingAsrResult(
            partial,
            isEndpoint = false,
            translation = pairer.partialTarget().ifBlank { null },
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
    }

    companion object {
        const val MODEL_ID = "gemini-3.5-live-translate-preview"
        const val DEFAULT_ENDPOINT =
            "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"

        /** 每次发送的 PCM 字节数：200ms @16kHz mono PCM16 */
        private const val SEND_CHUNK_BYTES = 6400

        /** 把设置页存储的短语言代码映射为 Gemini 要求的 BCP-47 */
        fun toBcp47(code: String): String = when (code) {
            "zh" -> "zh-Hans"
            "yue" -> "zh-Hant"
            "pt" -> "pt-BR"
            else -> code.ifBlank { "zh-Hans" }
        }
    }
}
