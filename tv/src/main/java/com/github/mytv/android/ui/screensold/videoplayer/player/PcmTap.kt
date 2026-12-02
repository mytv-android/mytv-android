package com.github.mytv.android.ui.screensold.videoplayer.player

/**
 * 和字幕无关的解码后 PCM 订阅（融合频道自动对齐、校准页波形），见 [VideoPlayer.setPcmTap]。
 *
 * 在内核的音频线程上回调，不得阻塞、不得回调播放器。样本是 16 位交错 PCM，各内核按手上现成的格式给
 * （字节或 short），不另转换。[presentationTimeUs] 是这批样本第一帧的呈现媒体时间：这批声音会在哪个位置
 * 被播出，和 [VideoPlayer.pcmTapPositionUs] 同一时间轴。
 */
interface PcmTap {
    /** s16le 字节 */
    fun onPcm(pcm: ByteArray, sampleRate: Int, channelCount: Int, presentationTimeUs: Long)

    /** 交错 short 样本 */
    fun onPcm(samples: ShortArray, sampleRate: Int, channelCount: Int, presentationTimeUs: Long)
}
