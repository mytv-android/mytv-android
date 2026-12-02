package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import kotlin.math.abs
import kotlin.math.max

/**
 * 旁路时钟对时器：给出「旁路媒体时间 → 可见播放器时间」的偏移，可见时间 = 旁路时间 + [offsetUs]。
 *
 * 旁路（隐藏 ExoPlayer）的 PCM 一律用旁路自己的单调媒体时间打标；可见内核（IJK/FS）的位置从起播点算起，
 * 直播时两边起点不同，偏移要单独求：
 *  - 点播：两边都从 0 起，偏移恒为 0；
 *  - 直播且两边都给得出绝对时间（PROGRAM-DATE-TIME）：按绝对时间直接相减；
 *  - 直播其余情况：两边各取 10 ms RMS 包络，把可见侧最近 8 s 放到旁路历史里做去均值归一化互相关。
 *    峰值 ≥ 0.6 且比次峰高 15% 以上才采信，静音/平坦段跳过；偏移变化超过 200 ms 须连续两次
 *    测得一致（±50 ms）才应用，期间沿用上一次的结果。
 *
 * 纯逻辑类，不依赖 Android。push* 在音频线程调用，只做包络累加与短暂加锁；[maybeRealign] 在后台线程
 * 调用，锁内只拷贝包络快照，互相关在锁外计算（每次约两三百万次乘加）。
 */
class SidecarClockAligner(leadTimeUs: Long) {

    private val lock = Any()
    private val leadUs = leadTimeUs.coerceAtLeast(0L)
    private val sidecar = EnvelopeTrack(sidecarHistoryBins(leadUs))
    private val visible = EnvelopeTrack(VISIBLE_HISTORY_BINS)
    private val maxDeviationBins = ((leadUs + SEARCH_MARGIN_US) / BIN_US).toInt()

    /** null = 尚不知道是否直播；直播一旦确认不再退回点播（EVENT 列表收尾时两边时钟起点并没有变） */
    private var live: Boolean? = null

    @Volatile private var acceptedOffsetUs: Long? = null
    private var pendingOffsetUs: Long? = null
    private var lastAttemptNanos = NO_TIME
    private var constrainedMisses = 0
    private var epoch = 0
    private var sidecarAbsAtZeroUs: Long? = null
    private var visibleAbsAtZeroUs: Long? = null

    val isAligned: Boolean get() = acceptedOffsetUs != null

    /** 可见时间 = 旁路时间 + 偏移；尚未对齐为 null。任意线程可读 */
    fun offsetUs(): Long? = acceptedOffsetUs

    fun setLive(isLive: Boolean) {
        synchronized(lock) {
            if (live == isLive || live == true) return
            val previous = live
            live = isLive
            // 首次确定类型时保留已攒的包络；类型真的变了才清空
            if (previous != null) clearMeasurementsLocked()
            acceptedOffsetUs = if (isLive) absoluteOffsetLocked() else 0L
        }
    }

    fun reset() {
        synchronized(lock) {
            live = null
            acceptedOffsetUs = null
            sidecarAbsAtZeroUs = null
            visibleAbsAtZeroUs = null
            clearMeasurementsLocked()
        }
    }

    /** 旁路 PCM（s16le，任意采样率/声道），PTS 为旁路媒体时间 */
    fun pushSidecar(pcm: ByteArray, sampleRate: Int, channelCount: Int, ptsUs: Long) {
        synchronized(lock) {
            if (live != false) sidecar.pushPcm16(pcm, sampleRate, channelCount, ptsUs)
        }
    }

    /** 可见侧 PCM（s16le），PTS 为可见播放器位置时钟；只算包络，不送识别 */
    fun pushVisible(pcm: ByteArray, sampleRate: Int, channelCount: Int, ptsUs: Long) {
        synchronized(lock) {
            if (live != false) visible.pushPcm16(pcm, sampleRate, channelCount, ptsUs)
        }
    }

    /** 可见侧 PCM（交错 short 采样），其余同上 */
    fun pushVisible(samples: ShortArray, sampleRate: Int, channelCount: Int, ptsUs: Long) {
        synchronized(lock) {
            if (live != false) visible.pushPcm16(samples, sampleRate, channelCount, ptsUs)
        }
    }

    /** 旁路某一媒体时间对应的绝对时间（微秒，Unix 纪元），来自 PROGRAM-DATE-TIME */
    fun onSidecarAbsoluteTime(sidecarPtsUs: Long, absoluteTimeUs: Long) {
        synchronized(lock) {
            sidecarAbsAtZeroUs = absoluteTimeUs - sidecarPtsUs
            applyAbsoluteLocked()
        }
    }

    /** 可见侧某一位置对应的绝对时间；IJK/FS/VLC 给不出，Media3 可见侧按窗口起点绝对时间提供 */
    fun onVisibleAbsoluteTime(visiblePtsUs: Long, absoluteTimeUs: Long) {
        synchronized(lock) {
            visibleAbsAtZeroUs = absoluteTimeUs - visiblePtsUs
            applyAbsoluteLocked()
        }
    }

    /**
     * 到点就测一次（未对齐时每 2 s、已对齐后每 10 s；首次在可见侧攒满 8 s 包络后立即测），
     * 返回已采信的偏移是否有变化。在后台线程调用。
     */
    fun maybeRealign(nowNanos: Long): Boolean {
        val snapshot = synchronized(lock) {
            if (live != true || absoluteOffsetLocked() != null) return false
            val interval = if (acceptedOffsetUs == null) UNALIGNED_RETRY_NANOS else REALIGN_INTERVAL_NANOS
            if (lastAttemptNanos != NO_TIME && nowNanos - lastAttemptNanos < interval) return false
            val window = visible.latestValidWindow(WINDOW_BINS) ?: return false
            val history = sidecar.snapshot() ?: return false
            lastAttemptNanos = nowNanos
            // 约束搜索连续几次都没找到可信峰（多半是某一侧时钟跳了），下一次放开到整段历史
            val prior = acceptedOffsetUs?.takeIf { constrainedMisses < MAX_CONSTRAINED_MISSES }
            Snapshot(window, history, prior, epoch)
        }
        val expectedSidecarStartBin = snapshot.priorOffsetUs?.let { prior ->
            snapshot.window.startBin - (prior + BIN_US / 2).floorDiv(BIN_US)
        }
        val peak = AudioEnvelope.correlate(
            window = snapshot.window.values,
            windowStartBin = snapshot.window.startBin,
            history = snapshot.history.values,
            historyStartBin = snapshot.history.startBin,
            expectedHistoryStartBin = expectedSidecarStartBin,
            maxDeviationBins = maxDeviationBins,
        )
        synchronized(lock) {
            if (epoch != snapshot.epoch || live != true) return false
            // 静音/平坦或没有可比的历史：不算一次失败
            if (peak == null) return false
            if (!peak.isConfident) {
                if (snapshot.priorOffsetUs != null) constrainedMisses++
                return false
            }
            constrainedMisses = 0
            return acceptMeasurementLocked(peak.offsetUs)
        }
    }

    private fun acceptMeasurementLocked(measuredUs: Long): Boolean {
        val accepted = acceptedOffsetUs
        if (accepted == null || abs(measuredUs - accepted) <= MAX_DIRECT_ADJUST_US) {
            pendingOffsetUs = null
            if (accepted == measuredUs) return false
            acceptedOffsetUs = measuredUs
            return true
        }
        val pending = pendingOffsetUs
        if (pending != null && abs(measuredUs - pending) <= CONFIRM_TOLERANCE_US) {
            pendingOffsetUs = null
            acceptedOffsetUs = measuredUs
            return true
        }
        pendingOffsetUs = measuredUs
        return false
    }

    private fun clearMeasurementsLocked() {
        sidecar.clear()
        visible.clear()
        pendingOffsetUs = null
        lastAttemptNanos = NO_TIME
        constrainedMisses = 0
        epoch++
    }

    private fun absoluteOffsetLocked(): Long? {
        val sidecarAbs = sidecarAbsAtZeroUs ?: return null
        val visibleAbs = visibleAbsAtZeroUs ?: return null
        return sidecarAbs - visibleAbs
    }

    private fun applyAbsoluteLocked() {
        if (live != true) return
        absoluteOffsetLocked()?.let {
            acceptedOffsetUs = it
            pendingOffsetUs = null
        }
    }

    private class Snapshot(
        val window: Envelope,
        val history: Envelope,
        val priorOffsetUs: Long?,
        val epoch: Int,
    )

    companion object {
        /** 包络分辨率 10 ms（100 Hz） */
        internal const val BIN_US = AudioEnvelope.BIN_US

        /** 可见侧取最近 8 s 做相关 */
        internal const val WINDOW_BINS = 800

        /** 可见侧保留 12 s 包络 */
        private const val VISIBLE_HISTORY_BINS = 1_200

        /** 旁路保留「提前量 + 20 s」包络，至少 40 s（实际领先常是两个分片，可能远大于设定的提前量） */
        private const val SIDECAR_EXTRA_HISTORY_US = 20_000_000L
        private const val MIN_SIDECAR_HISTORY_US = 40_000_000L

        /** 已对齐后只在先前偏移 ±（提前量 + 10 s）内搜索 */
        private const val SEARCH_MARGIN_US = 10_000_000L
        private const val MAX_CONSTRAINED_MISSES = 3

        private const val UNALIGNED_RETRY_NANOS = 2_000_000_000L
        private const val REALIGN_INTERVAL_NANOS = 10_000_000_000L

        private const val MAX_DIRECT_ADJUST_US = 200_000L
        private const val CONFIRM_TOLERANCE_US = 50_000L

        private const val NO_TIME = Long.MIN_VALUE

        private fun sidecarHistoryBins(leadUs: Long): Int =
            (max(leadUs + SIDECAR_EXTRA_HISTORY_US, MIN_SIDECAR_HISTORY_US) / BIN_US).toInt()
    }
}
