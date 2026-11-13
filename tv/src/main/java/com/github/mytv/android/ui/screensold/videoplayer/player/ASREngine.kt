package com.github.mytv.android.ui.screensold.videoplayer.player

import androidx.media3.common.C
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AsrToken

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
     * @return 识别结果(含 token 级相对时间戳)，失败返回 null
     */
    suspend fun recognize(
        audioData: ByteArray,
        sampleRate: Int,
        channelCount: Int,
        encoding: Int,
    ): AsrRecognizeResult?
}

/**
 * 离线识别结果。rawTokens 的 startSec 相对该段音频起点(秒)，由
 * [com.github.mytv.android.ui.screensold.videoplayer.player.asr.AsrPipeline]
 * 加上段起始 PTS 转为绝对 PTS 后包装成 [AsrToken]。
 */
data class AsrRecognizeResult(
    val text: String,
    val rawTokens: List<RawToken> = emptyList(),
)

/**
 * 引擎直出的 token(相对时间戳)。text 已清洗去 BPE 边界标记。
 */
data class RawToken(
    val text: String,
    val startSec: Float,
) {
    fun toAsrToken(segmentStartPtsUs: Long): AsrToken =
        AsrToken(text, segmentStartPtsUs + (startSec * 1_000_000L).toLong())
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
    ): AsrRecognizeResult? = null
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
    /**
     * true = 云端引擎：结果经网络异步到达，与 [acceptWaveform] 的调用节奏无关，
     * 调用方需按固定间隔轮询；false = 本地引擎，[acceptWaveform] 内同步解码，喂完即可轮询。
     */
    val isAsync: Boolean get() = false

    /** 投递一段单通道 16kHz float PCM（[-1,1]）。引擎自己处理增量解码。 */
    fun acceptWaveform(samples: FloatArray, sampleRate: Int)

    /**
     * 取当前累积文本。仅当文本相对上一次轮询发生变化、或本次轮询触发了 endpoint 时返回非 null。
     */
    fun pollResult(): StreamingAsrResult?

    /** 释放底层资源（recognizer + stream）。 */
    fun release()
}

data class StreamingAsrResult(
    val text: String,
    val isEndpoint: Boolean,
    /** 引擎自带译文时非空（Gemini live-translate），此时下游跳过外部翻译引擎 */
    val translation: String? = null,
    /** 本句在引擎输入音频上的准确起点（毫秒，从喂给本引擎实例的第一个采样起算）；-1 = 未知 */
    val audioStartMs: Long = -1L,
    /** 本句第一段原文从服务端到达时的 System.nanoTime()；-1 = 未知 */
    val textArrivalNanos: Long = -1L,
    /**
     * 本句之前最后一段原文到达时的 System.nanoTime()；-1 = 未知（本会话第一句等）。
     * 按单元整批下发的引擎（百炼 3.8）给出：本句开口 ≈ 上一段文字对应的音频结尾之后
     */
    val previousTextArrivalNanos: Long = -1L,
)

