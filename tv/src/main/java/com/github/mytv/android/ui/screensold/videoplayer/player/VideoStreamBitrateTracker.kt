package com.github.mytv.android.ui.screensold.videoplayer.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.CryptoInfo
import androidx.media3.exoplayer.mediacodec.ForwardingMediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import java.util.Arrays

/**
 * 视频流实测码率：统计送进视频解码器的编码样本字节，除以这些样本覆盖的时长，得到视频轨自己的
 * 码率。与网络下载速度无关——缓冲多少、提前预取多少、ASR 旁路另下多少流量，都不影响它。
 *
 * 挂一层 [MediaCodecAdapter.Factory]：Media3 所有源（HLS / 渐进式 / DASH / RTSP）的编码样本
 * 最后都要经这里进解码器。音频样本按轨类型过滤，不计入。
 *
 * 时长按「样本数 × 单帧时长」算，单帧时长取相邻样本 PTS 差值的中位数。不用首末 PTS 之差：
 * 设备解码跟不上时 Media3 会把预计迟到的样本直接丢掉、不再送来解码，PTS 却照常往前走——
 * 用首末跨度做分母会把丢掉的时长算进码率，显示值随卡顿越来越低。按样本数算，丢帧时分子分母
 * 同比例缩小；取中位数又避开了丢帧造成的个别大间隔。
 */
@OptIn(UnstableApi::class)
internal class VideoStreamBitrateTracker(
    private val delegate: MediaCodecAdapter.Factory,
) : MediaCodecAdapter.Factory {

    private val lock = Any()
    private var bytes = 0L
    private var samples = 0L
    private val intervals = LongArray(INTERVAL_WINDOW)
    private var intervalCount = 0
    private var intervalNext = 0
    private var lastPtsUs = C.TIME_UNSET

    override fun createAdapter(configuration: MediaCodecAdapter.Configuration): MediaCodecAdapter {
        val adapter = delegate.createAdapter(configuration)
        if (!MimeTypes.isVideo(configuration.format.sampleMimeType)) return adapter
        reset()
        return CountingAdapter(adapter)
    }

    /** 视频轨实测码率（bps）；样本还太少、推不出帧间隔时为 null */
    fun bitrateBps(): Long? = synchronized(lock) {
        if (samples < MIN_SAMPLES || bytes <= 0L || intervalCount < MIN_INTERVALS) {
            null
        } else {
            val frameUs = medianIntervalUs()
            if (frameUs <= 0L) null else bytes * 8_000_000L / (samples * frameUs)
        }
    }

    /** 换台/换源时清零；解码器被复用没重建时也要调，避免把上一路源的样本算进这一路 */
    fun reset() = synchronized(lock) {
        bytes = 0L
        samples = 0L
        intervalCount = 0
        intervalNext = 0
        lastPtsUs = C.TIME_UNSET
    }

    private fun record(presentationTimeUs: Long, size: Long) {
        if (size <= 0L || presentationTimeUs < 0L) return
        synchronized(lock) {
            val previous = lastPtsUs
            // 大跨度回退（seek、换源）时旧样本作废；B 帧解码顺序带来的小幅回退不算
            if (previous != C.TIME_UNSET && presentationTimeUs < previous - RESET_BACKWARD_US) {
                bytes = 0L
                samples = 0L
                intervalCount = 0
                intervalNext = 0
            } else if (previous != C.TIME_UNSET) {
                val interval = presentationTimeUs - previous
                // 只收正常帧间隔：丢帧产生的大间隔不进中位数
                if (interval in MIN_FRAME_INTERVAL_US..MAX_FRAME_INTERVAL_US) {
                    intervals[intervalNext] = interval
                    intervalNext = (intervalNext + 1) % INTERVAL_WINDOW
                    if (intervalCount < INTERVAL_WINDOW) intervalCount++
                }
            }
            lastPtsUs = presentationTimeUs
            bytes += size
            samples += 1
        }
    }

    /** 窗口内帧间隔的中位数；窗口只存 [0, intervalCount) 这一段 */
    private fun medianIntervalUs(): Long {
        if (intervalCount == 0) return 0L
        val sorted = intervals.copyOf(intervalCount)
        Arrays.sort(sorted)
        return sorted[intervalCount / 2]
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

        /** 少于这么多样本不发布：几帧的采样误差太大 */
        const val MIN_SAMPLES = 30L

        /** 中位数至少要这么多间隔才可信 */
        const val MIN_INTERVALS = 8

        /** 帧间隔窗口（约 1~2 秒） */
        const val INTERVAL_WINDOW = 48

        /** 正常帧间隔区间（5~200 fps）；丢帧、跳变产生的间隔落在区间外，不进中位数 */
        const val MIN_FRAME_INTERVAL_US = 5_000L
        const val MAX_FRAME_INTERVAL_US = 200_000L

        /** 加密样本没有总长度字段，按 clear + encrypted 各子样本长度求和 */
        fun sampleSize(info: CryptoInfo): Long {
            var size = 0L
            info.numBytesOfClearData?.forEach { size += it.toLong() }
            info.numBytesOfEncryptedData?.forEach { size += it.toLong() }
            return size
        }
    }
}
