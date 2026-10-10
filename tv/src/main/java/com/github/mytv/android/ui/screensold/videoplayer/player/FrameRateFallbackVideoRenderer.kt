package com.github.mytv.android.ui.screensold.videoplayer.player

import android.content.Context
import android.media.MediaFormat
import androidx.media3.common.Format
import androidx.media3.common.util.Log
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener
import android.os.Handler

/**
 * 在 Media3 没有解析出帧率时，按设备国家的广播电视制式补上 `KEY_FRAME_RATE`。
 *
 * 只在 [Format.frameRate] 为 [Format.NO_VALUE] 时补，解析出的帧率一律原样保留。
 * 补的是解码器配置，供 Codec2 去隔行合场使用，与屏幕刷新率无关。
 */
@OptIn(UnstableApi::class)
class FrameRateFallbackVideoRenderer(
    context: Context,
    codecAdapterFactory: MediaCodecAdapter.Factory,
    mediaCodecSelector: MediaCodecSelector,
    allowedJoiningTimeMs: Long,
    enableDecoderFallback: Boolean,
    eventHandler: Handler?,
    eventListener: VideoRendererEventListener?,
    maxDroppedFramesToNotify: Int,
    private val fallbackFrameRate: Float,
) : MediaCodecVideoRenderer(
    Builder(context)
        .setCodecAdapterFactory(codecAdapterFactory)
        .setMediaCodecSelector(mediaCodecSelector)
        .setAllowedJoiningTimeMs(allowedJoiningTimeMs)
        .setEnableDecoderFallback(enableDecoderFallback)
        .setEventHandler(eventHandler)
        .setEventListener(eventListener)
        .setMaxDroppedFramesToNotify(maxDroppedFramesToNotify)
) {
    override fun getMediaFormat(
        format: Format,
        codecMimeType: String,
        codecMaxValues: CodecMaxValues,
        codecOperatingRate: Float,
        deviceNeedsNoPostProcessWorkaround: Boolean,
        tunnelingAudioSessionId: Int,
    ): MediaFormat {
        val mediaFormat = super.getMediaFormat(
            format,
            codecMimeType,
            codecMaxValues,
            codecOperatingRate,
            deviceNeedsNoPostProcessWorkaround,
            tunnelingAudioSessionId,
        )
        if (format.frameRate == Format.NO_VALUE.toFloat() && fallbackFrameRate > 0) {
            mediaFormat.setFloat(MediaFormat.KEY_FRAME_RATE, fallbackFrameRate)
            Log.i(TAG, "流未给出帧率，按广播电视制式补 $fallbackFrameRate fps")
        }
        return mediaFormat
    }

    private companion object {
        const val TAG = "FrameRateFallback"
    }
}
