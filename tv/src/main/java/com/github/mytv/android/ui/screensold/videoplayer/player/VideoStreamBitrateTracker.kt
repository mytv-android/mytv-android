package com.github.mytv.android.ui.screensold.videoplayer.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.CryptoInfo
import androidx.media3.exoplayer.mediacodec.ForwardingMediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter

/**
 * 视频流实测码率：统计送进视频解码器的编码样本字节与它们的时间戳跨度，两者之比就是视频轨
 * 自己的码率。与网络下载速度无关——缓冲多少、提前预取多少、ASR 旁路另下多少流量，都不影响它。
 *
 * 挂一层 [MediaCodecAdapter.Factory]：Media3 所有源（HLS / 渐进式 / DASH / RTSP）的编码样本
 * 最后都要经这里进解码器。音频样本按轨类型过滤，不计入。
 *
 * 跨度要从首个样本累到足够长才发布（见 [MIN_SPAN_US]）：解码器刚建好时只喂进关键帧附近的
 * 少量样本，跨度只有一两百毫秒，比值会被起始关键帧涨大（同一路 6.3Mbps 实测会先报 6.99）。
 *
 * 设备解码跟不上时 Media3 会丢弃预计迟到的样本，这时比值会暂时偏低；等实际解码速度跟上、
 * 或换到能实时解的流，比值就回到真值（模拟器实测 1080p60 稳定在 6.31，与裸流精确值 6.32 一致）。
 */
@OptIn(UnstableApi::class)
internal class VideoStreamBitrateTracker(
    private val delegate: MediaCodecAdapter.Factory,
) : MediaCodecAdapter.Factory {

    private val lock = Any()
    private var bytes = 0L
    private var minPtsUs = C.TIME_UNSET
    private var maxPtsUs = C.TIME_UNSET
    private var lastPtsUs = C.TIME_UNSET

    override fun createAdapter(configuration: MediaCodecAdapter.Configuration): MediaCodecAdapter {
        val adapter = delegate.createAdapter(configuration)
        if (!MimeTypes.isVideo(configuration.format.sampleMimeType)) return adapter
        reset()
        return CountingAdapter(adapter)
    }

    /** 视频轨实测码率（bps）；统计跨度还不够长（刚起播/换源）时为 null */
    fun bitrateBps(): Long? = synchronized(lock) {
        if (minPtsUs == C.TIME_UNSET || maxPtsUs - minPtsUs < MIN_SPAN_US || bytes <= 0L) {
            null
        } else {
            bytes * 8_000_000L / (maxPtsUs - minPtsUs)
        }
    }

    /** 换台/换源时清零；解码器被复用没重建时也要调，避免把上一路源的样本算进这一路 */
    fun reset() = synchronized(lock) {
        bytes = 0L
        minPtsUs = C.TIME_UNSET
        maxPtsUs = C.TIME_UNSET
        lastPtsUs = C.TIME_UNSET
    }

    private fun record(presentationTimeUs: Long, size: Long) {
        if (size <= 0L || presentationTimeUs < 0L) return
        synchronized(lock) {
            // 大跨度回退（seek、换源）时旧样本作废；B 帧解码顺序带来的小幅回退不算
            if (lastPtsUs != C.TIME_UNSET && presentationTimeUs < lastPtsUs - RESET_BACKWARD_US) {
                bytes = 0L
                minPtsUs = C.TIME_UNSET
                maxPtsUs = C.TIME_UNSET
            }
            if (minPtsUs == C.TIME_UNSET || presentationTimeUs < minPtsUs) minPtsUs = presentationTimeUs
            if (maxPtsUs == C.TIME_UNSET || presentationTimeUs > maxPtsUs) maxPtsUs = presentationTimeUs
            lastPtsUs = presentationTimeUs
            bytes += size
        }
    }

    private inner class CountingAdapter(delegate: MediaCodecAdapter) :
        ForwardingMediaCodecAdapter(delegate) {

        override fun queueInputBuffer(
            index: Int,
            offset: Int,
            size: Int,
            presentationTimeUs: Long,
            flags: Int,
        ) {
            record(presentationTimeUs, size.toLong())
            super.queueInputBuffer(index, offset, size, presentationTimeUs, flags)
        }

        override fun queueSecureInputBuffer(
            index: Int,
            offset: Int,
            info: CryptoInfo,
            presentationTimeUs: Long,
            flags: Int,
        ) {
            record(presentationTimeUs, sampleSize(info))
            super.queueSecureInputBuffer(index, offset, info, presentationTimeUs, flags)
        }
    }

    private companion object {
        /** 时间戳回退超过这个量按换源/seek 处理（B 帧重排只有几十毫秒） */
        const val RESET_BACKWARD_US = 2_000_000L

        /** 统计跨度至少 2 秒才发布，避开起播时以关键帧为主的短窗口 */
        const val MIN_SPAN_US = 2_000_000L

        /** 加密样本没有总长度字段，按 clear + encrypted 各子样本长度求和 */
        fun sampleSize(info: CryptoInfo): Long {
            var size = 0L
            info.numBytesOfClearData?.forEach { size += it.toLong() }
            info.numBytesOfEncryptedData?.forEach { size += it.toLong() }
            return size
        }
    }
}
