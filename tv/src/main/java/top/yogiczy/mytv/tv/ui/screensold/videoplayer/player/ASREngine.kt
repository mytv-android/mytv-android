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
