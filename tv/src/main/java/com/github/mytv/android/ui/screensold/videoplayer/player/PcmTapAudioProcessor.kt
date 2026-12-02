package com.github.mytv.android.ui.screensold.videoplayer.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.SidecarPcmCaptureProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Media3 的 [PcmTap] 来源：排在音频处理链最前，原样放行，有订阅时顺手抄一份解码后的 PCM。
 *
 * 时间戳与领先字幕旁路同口径：flush 时给出的流位置（点播 = 窗口位置，直播 = 周期坐标，直播窗口滑动时不跳），
 * 加上自 flush 起放行的帧数。没人订阅时只多一次缓冲拷贝。在播放线程上调用。
 */
@UnstableApi
internal class PcmTapAudioProcessor : BaseAudioProcessor() {

    @Volatile var tap: PcmTap? = null

    /** 上次 flush 时下一采样的媒体时间（微秒）及其后放行的帧数；未知时不交出 PCM */
    private var mediaTimeBaseUs = NO_MEDIA_TIME
    private var framesSinceFlush = 0L

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat =
        when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT,
            C.ENCODING_PCM_FLOAT,
            -> inputAudioFormat
            else -> AudioProcessor.AudioFormat.NOT_SET
        }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val format = inputAudioFormat
        val float = format.encoding == C.ENCODING_PCM_FLOAT
        val bytesPerFrame = (if (float) 4 else 2) * format.channelCount.coerceAtLeast(1)
        val sink = tap
        if (sink != null && mediaTimeBaseUs != NO_MEDIA_TIME && format.sampleRate > 0) {
            val source = inputBuffer.duplicate().order(ByteOrder.nativeOrder())
            val pcm16 = if (float) {
                SidecarPcmCaptureProcessor.convertFloatPcmTo16Bit(source)
            } else {
                ByteArray(size).also { source.get(it) }
            }
            sink.onPcm(
                pcm16,
                format.sampleRate,
                format.channelCount,
                mediaTimeBaseUs + framesSinceFlush * 1_000_000L / format.sampleRate,
            )
        }
        framesSinceFlush += size / bytesPerFrame
        val out = replaceOutputBuffer(size)
        out.put(inputBuffer)
        out.flip()
    }

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        framesSinceFlush = 0L
        mediaTimeBaseUs = SidecarPcmCaptureProcessor.streamMediaTimeUs(streamMetadata)
        super.onFlush(streamMetadata)
    }

    override fun onReset() {
        mediaTimeBaseUs = NO_MEDIA_TIME
        framesSinceFlush = 0L
    }

    private companion object {
        const val NO_MEDIA_TIME = Long.MIN_VALUE
    }
}
