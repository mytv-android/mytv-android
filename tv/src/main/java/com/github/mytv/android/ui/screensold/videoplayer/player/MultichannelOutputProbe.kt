package com.github.mytv.android.ui.screensold.videoplayer.player

import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build

/**
 * 探测输出设备实际支持的最大多声道布局，供播放内核对 AV3A 下混时取上限。
 * 优先取电视/功放（HDMI EDID）上报的声道数；getMinBufferSize 探测只证明
 * AudioFlinger 接受该 mask（末端可能被静默下混），仅作兜底与上限。
 */
internal object MultichannelOutputProbe {

    /** 与内核解码层下混候选一致的声道集合，用于过滤 sink 上报值。 */
    private val downmixChannelCandidates = setOf(12, 10, 8, 6, 2, 1)

    /** 遍历已连接输出设备，取其上报声道数与下混候选交集的最大值；均未上报时返回 null。 */
    fun sinkReportedMaxChannels(context: Context): Int? {
        val audioManager = context.getSystemService(AudioManager::class.java) ?: return null
        var max = 0
        for (device in audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            for (count in device.channelCounts) {
                if (count in downmixChannelCandidates) {
                    max = maxOf(max, count)
                }
            }
        }
        return max.takeIf { it > 0 }
    }

    /** 逐级探测 AudioTrack 接受的最大声道 mask，全失败时兜底立体声。 */
    fun maxBufferSizeChannels(): Int {
        val candidates = buildList {
            if (Build.VERSION.SDK_INT >= 32) {
                add(12 to AudioFormat.CHANNEL_OUT_7POINT1POINT4)
                add(10 to AudioFormat.CHANNEL_OUT_5POINT1POINT4)
            }
            add(8 to AudioFormat.CHANNEL_OUT_7POINT1_SURROUND)
            add(6 to AudioFormat.CHANNEL_OUT_5POINT1)
            add(2 to AudioFormat.CHANNEL_OUT_STEREO)
            add(1 to AudioFormat.CHANNEL_OUT_MONO)
        }
        for ((channels, mask) in candidates) {
            val minBufferSize =
                AudioTrack.getMinBufferSize(48000, mask, AudioFormat.ENCODING_PCM_16BIT)
            if (minBufferSize > 0) return channels
        }
        return 2
    }
}
