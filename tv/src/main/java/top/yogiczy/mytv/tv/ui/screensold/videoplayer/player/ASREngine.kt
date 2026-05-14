package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player

import androidx.media3.common.C

/**
 * ASR 引擎接口
 *
 * 定义语音识别引擎的通用接口，支持插拔不同的 ASR 后端。
 *
 * @see RealTimeASRProcessor
 */
interface ASREngine {

    /**
     * 识别音频数据
     *
     * @param audioData   PCM 音频原始字节数据
     * @param sampleRate  采样率（如 48000）
     * @param channelCount 声道数（如 2）
     * @param encoding    编码格式（[C.ENCODING_PCM_16BIT] 或 [C.ENCODING_PCM_FLOAT]）
     * @return 识别文本，失败返回 null
     */
    suspend fun recognize(
        audioData: ByteArray,
        sampleRate: Int,
        channelCount: Int,
        encoding: Int,
    ): String?
}

/**
 * 空实现的 ASR 引擎，用于默认关闭状态
 */
class NoOpASREngine : ASREngine {
    override suspend fun recognize(
        audioData: ByteArray,
        sampleRate: Int,
        channelCount: Int,
        encoding: Int,
    ): String? = null
}

/**
 * 流式（增量）识别引擎接口
 *
 * 与 [ASREngine] 不同，流式引擎不需要等待整段语音结束，可以边收音边吐增量文本。
 * 这是实现真正"领先字幕"的关键：识别滞后只取决于编码器 chunk 长度（数百毫秒），
 * 而不是 VAD 段尾 + 整段离线识别耗时（数秒）。
 *
 * 调用约定：
 *  1. 持续调用 [acceptWaveform] 投递最新音频；
 *  2. 调用 [pollResult] 拿当前 utterance 的最新文本；
 *  3. [StreamingAsrResult.isEndpoint] 为 true 时表示句子结束，
 *     调用方应记录这一句为 final 并继续给下一句喂音；引擎内部已自动重置流。
 */
interface ASRStreamingEngine {
    /** 投递一段单通道 16kHz float PCM（[-1,1]）。引擎自己处理增量解码。 */
    fun acceptWaveform(samples: FloatArray, sampleRate: Int)

    /**
     * 取当前累积文本。仅当文本相对上一次轮询发生变化、或本次轮询触发了 endpoint 时返回非 null。
     */
    fun pollResult(): StreamingAsrResult?

    /** 释放底层资源（recognizer + stream）。 */
    fun release()
}

data class StreamingAsrResult(val text: String, val isEndpoint: Boolean)

