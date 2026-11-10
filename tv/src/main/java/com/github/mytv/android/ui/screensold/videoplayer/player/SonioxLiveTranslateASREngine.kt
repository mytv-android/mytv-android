package com.github.mytv.android.ui.screensold.videoplayer.player

import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AliyunTurnPairer
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.SonioxLiveTranslateClient
import java.io.ByteArrayOutputStream

/**
 * 基于 Soniox 实时翻译（stt-rt-v5）的云端流式识别引擎。
 *
 * 与 [GeminiLiveASREngine] 同构：一条 WebSocket 上行 PCM16LE 音频，下行单条 token 流
 * （由客户端按 translation_status 分流为原文/译文两路），由 [AliyunTurnPairer]
 * 按 <end> 端点配对，成句后作为 endpoint 结果抛出；译文经 [StreamingAsrResult.translation]
 * 随结果下发，下游不再调用外部翻译引擎。不复用 [GeminiTranscriptPairer]：Soniox 的
 * 定稿 token 是纯追加，Gemini 的增量会重发整段文本，切句方式不同。
 *
 * 注意：云端识别有网络往返延迟。原文 token 带 start_ms（相对本连接上行音频的起点），
 * 结果经 [StreamingAsrResult.audioStartMs] 带出句首在输入音频上的准确位置，
 * 管线据此直接换算句首 PTS，不受往返延迟影响。
 */
class SonioxLiveTranslateASREngine(
    private val apiKey: String,
    private val endpoint: String,
    private val targetLanguageCode: String,
) : ASRStreamingEngine {

    private val pairer = AliyunTurnPairer()

    private var client: SonioxLiveTranslateClient? = null

    /** 待发送 PCM 缓冲：攒够 200ms 一包再发，降低 WS 消息频率 */
    private val sendBuffer = ByteArrayOutputStream(SEND_CHUNK_BYTES * 2)
    private val sendLock = Any()

    /** 上一次 pollResult 返回的 partial 原文，仅在变化时才再次回报，减少下游 churn */
    private var lastPartial: String = ""

    @Volatile
    private var connected = false

    override val isAsync: Boolean get() = true

    suspend fun initialize(): Boolean {
        if (apiKey.isBlank() || endpoint.isBlank()) return false
        val c = SonioxLiveTranslateClient(
            endpoint = endpoint,
            apiKey = apiKey,
            modelId = MODEL_ID,
            // 引擎内统一归一化语言码，调用方直接传设置页的短码即可
            targetLanguageCode = toIso639(targetLanguageCode),
            // start_ms 是该 token 在本连接上行音频里的起点，与管线喂入的采样序号同一起点
            onSourceText = { text, startMs -> pairer.appendSource(text, System.nanoTime(), startMs) },
            onTargetText = { pairer.appendTarget(it) },
            // <end> 哨兵不带文本，两侧都以本轮已追加的定稿 token 收句
            onEndpoint = { pairer.completeTurn() },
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
        pairer.pollPairedWithStart()?.let { pair ->
            lastPartial = ""
            return StreamingAsrResult(
                pair.source,
                isEndpoint = true,
                translation = pair.target,
                audioStartMs = pair.start?.audioStartMs ?: -1L,
                textArrivalNanos = pair.start?.arrivalNanos ?: -1L,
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
        const val DEFAULT_ENDPOINT = "wss://stt-rt.soniox.com/transcribe-websocket"
        const val MODEL_ID = "stt-rt-v5"

        /** 每次发送的 PCM 字节数：200ms @16kHz mono PCM16 */
        private const val SEND_CHUNK_BYTES = 6400

        /** 把设置页存储的短语言码映射为 Soniox 语言码。app 的 16 个码有 15 个与 Soniox 同名；
         *  仅 yue（粤语）不在 Soniox 语言表里，回退 zh（粤语语音用普通话模型识别最接近）；空值兜底 en。 */
        fun toIso639(code: String): String = when (val c = code.trim()) {
            "yue" -> "zh"
            "" -> "en"
            else -> c
        }
    }
}
