package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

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
        val peak = correlate(
            visible = snapshot.window.values,
            visibleStartBin = snapshot.window.startBin,
            sidecar = snapshot.history.values,
            sidecarStartBin = snapshot.history.startBin,
            expectedSidecarStartBin = expectedSidecarStartBin,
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

    private class Envelope(val values: FloatArray, val startBin: Long)

    private class Snapshot(
        val window: Envelope,
        val history: Envelope,
        val priorOffsetUs: Long?,
        val epoch: Int,
    )

    /** 互相关结果：偏移、峰值与峰外最高的另一个局部峰 */
    internal class Peak(val offsetUs: Long, val value: Float, val secondValue: Float) {
        val isConfident: Boolean
            get() = value >= MIN_PEAK_NCC && (secondValue <= 0f || value >= MIN_PEAK_RATIO * secondValue)
    }

    /**
     * 10 ms RMS 包络的环形缓冲。bin 序号 = 时间 / 10 ms，缺失的 bin 记 NaN。
     * 相邻两块的 PTS 与按采样数推算的位置相差不超过 80 ms 时视为抖动，沿用推算值（FS 的 PTS 取自播放位置，
     * 毫秒粒度且有抖动）；回退超过 1 s 视为时间线不连续，清空重来。
     */
    private class EnvelopeTrack(private val capacity: Int) {
        private val values = FloatArray(capacity)
        private var headBin = NO_BIN
        private var firstBin = NO_BIN
        private var accBin = NO_BIN
        private var accSumSq = 0.0
        private var accCount = 0
        private var expectedNextUs = NO_TIME

        fun clear() {
            headBin = NO_BIN
            firstBin = NO_BIN
            accBin = NO_BIN
            accSumSq = 0.0
            accCount = 0
            expectedNextUs = NO_TIME
        }

        fun pushPcm16(pcm: ByteArray, sampleRate: Int, channelCount: Int, ptsUs: Long) {
            if (channelCount <= 0) return
            val frames = pcm.size / (2 * channelCount)
            val startUs = beginChunk(frames, sampleRate, ptsUs)
            if (startUs == NO_TIME) return
            var index = 0
            for (f in 0 until frames) {
                var mixed = 0
                for (c in 0 until channelCount) {
                    mixed += (pcm[index].toInt() and 0xFF) or (pcm[index + 1].toInt() shl 8)
                    index += 2
                }
                addSample(startUs + f * 1_000_000L / sampleRate, mixed / (channelCount * 32768f))
            }
        }

        fun pushPcm16(samples: ShortArray, sampleRate: Int, channelCount: Int, ptsUs: Long) {
            if (channelCount <= 0) return
            val frames = samples.size / channelCount
            val startUs = beginChunk(frames, sampleRate, ptsUs)
            if (startUs == NO_TIME) return
            var index = 0
            for (f in 0 until frames) {
                var mixed = 0
                for (c in 0 until channelCount) mixed += samples[index++]
                addSample(startUs + f * 1_000_000L / sampleRate, mixed / (channelCount * 32768f))
            }
        }

        /** 全部历史（含 NaN 缺口）；没有数据为 null */
        fun snapshot(): Envelope? {
            if (headBin == NO_BIN || headBin <= firstBin) return null
            val count = (headBin - firstBin).toInt()
            val start = firstBin
            return Envelope(FloatArray(count) { values[slot(start + it)] }, start)
        }

        /** 最近一段连续 [bins] 个有效 bin；没有为 null */
        fun latestValidWindow(bins: Int): Envelope? {
            if (headBin == NO_BIN) return null
            var run = 0
            var bin = headBin - 1
            while (bin >= firstBin) {
                if (values[slot(bin)].isNaN()) {
                    run = 0
                } else if (++run >= bins) {
                    val start = bin
                    return Envelope(FloatArray(bins) { values[slot(start + it)] }, start)
                }
                bin--
            }
            return null
        }

        private fun beginChunk(frames: Int, sampleRate: Int, ptsUs: Long): Long {
            if (frames <= 0 || sampleRate <= 0 || ptsUs == NO_TIME) return NO_TIME
            val expected = expectedNextUs
            val startUs = when {
                expected == NO_TIME -> ptsUs
                abs(ptsUs - expected) <= JITTER_TOLERANCE_US -> expected
                ptsUs < expected - DISCONTINUITY_US -> {
                    clear()
                    ptsUs
                }
                else -> ptsUs
            }
            expectedNextUs = startUs + frames * 1_000_000L / sampleRate
            return startUs
        }

        private fun addSample(timeUs: Long, value: Float) {
            val bin = timeUs.floorDiv(BIN_US)
            if (bin != accBin) {
                flushAccumulator()
                accBin = bin
            }
            accSumSq += value * value
            accCount++
        }

        private fun flushAccumulator() {
            if (accBin != NO_BIN && accCount > 0) write(accBin, sqrt(accSumSq / accCount).toFloat())
            accSumSq = 0.0
            accCount = 0
        }

        private fun write(bin: Long, value: Float) {
            if (headBin == NO_BIN || bin >= headBin + capacity) {
                // 首个 bin，或前跳超过整个缓冲：从这里重新开始
                headBin = bin
                firstBin = bin
            }
            if (bin < headBin) {
                if (bin >= firstBin) values[slot(bin)] = value
                return
            }
            while (headBin < bin) {
                values[slot(headBin)] = Float.NaN
                headBin++
            }
            values[slot(bin)] = value
            headBin = bin + 1
            if (headBin - firstBin > capacity) firstBin = headBin - capacity
        }

        private fun slot(bin: Long): Int = bin.mod(capacity)
    }

    companion object {
        /** 包络分辨率 10 ms（100 Hz） */
        internal const val BIN_US = 10_000L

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

        internal const val MIN_PEAK_NCC = 0.6f
        internal const val MIN_PEAK_RATIO = 1.15f

        /** 次峰排除主峰 ±100 ms */
        private const val PEAK_EXCLUSION_BINS = 10

        /** 包络标准差过小（静音）或相对均值过小（平坦噪声）时不测 */
        private const val MIN_ENVELOPE_STD = 1e-3
        private const val MIN_ENVELOPE_CV = 0.1
        private const val MIN_SEGMENT_VARIANCE_PER_BIN = 1e-8

        private const val MAX_DIRECT_ADJUST_US = 200_000L
        private const val CONFIRM_TOLERANCE_US = 50_000L

        private const val JITTER_TOLERANCE_US = 80_000L
        private const val DISCONTINUITY_US = 1_000_000L

        private const val NO_BIN = Long.MIN_VALUE
        private const val NO_TIME = Long.MIN_VALUE

        private fun sidecarHistoryBins(leadUs: Long): Int =
            (max(leadUs + SIDECAR_EXTRA_HISTORY_US, MIN_SIDECAR_HISTORY_US) / BIN_US).toInt()

        /**
         * 在旁路历史 [sidecar] 里找与可见窗口 [visible]（全部有效）最相似的位置，返回对应偏移。
         * [expectedSidecarStartBin] 非空时只在其 ±[maxDeviationBins] 内搜索。
         * 可见窗口过于平坦，或没有完整可比的旁路片段时返回 null。
         */
        internal fun correlate(
            visible: FloatArray,
            visibleStartBin: Long,
            sidecar: FloatArray,
            sidecarStartBin: Long,
            expectedSidecarStartBin: Long?,
            maxDeviationBins: Int,
        ): Peak? {
            val w = visible.size
            if (w == 0 || sidecar.size < w) return null
            var sum = 0.0
            for (v in visible) sum += v
            val mean = sum / w
            var sumSq = 0.0
            for (v in visible) {
                val d = v - mean
                sumSq += d * d
            }
            val std = sqrt(sumSq / w)
            if (std < MIN_ENVELOPE_STD || std < MIN_ENVELOPE_CV * mean) return null
            val norm = sqrt(sumSq)
            // 去均值、单位范数：之后与旁路片段的点积即协方差，只需再除以旁路片段的标准差
            val x = DoubleArray(w) { (visible[it] - mean) / norm }

            val n = sidecar.size
            val prefix = DoubleArray(n + 1)
            val prefixSq = DoubleArray(n + 1)
            val gaps = IntArray(n + 1)
            for (i in 0 until n) {
                val y = sidecar[i]
                if (y.isNaN()) {
                    prefix[i + 1] = prefix[i]
                    prefixSq[i + 1] = prefixSq[i]
                    gaps[i + 1] = gaps[i] + 1
                } else {
                    prefix[i + 1] = prefix[i] + y
                    prefixSq[i + 1] = prefixSq[i] + y.toDouble() * y
                    gaps[i + 1] = gaps[i]
                }
            }

            var lo = 0L
            var hi = (n - w).toLong()
            if (expectedSidecarStartBin != null) {
                val center = expectedSidecarStartBin - sidecarStartBin
                lo = max(lo, center - maxDeviationBins)
                hi = min(hi, center + maxDeviationBins)
            }
            if (lo > hi) return null
            val first = lo.toInt()
            val ncc = FloatArray((hi - lo + 1).toInt()) { Float.NaN }
            var best = -1
            for (i in ncc.indices) {
                val lag = first + i
                if (gaps[lag + w] != gaps[lag]) continue
                val segmentSum = prefix[lag + w] - prefix[lag]
                val segmentVar = prefixSq[lag + w] - prefixSq[lag] - segmentSum * segmentSum / w
                if (segmentVar <= MIN_SEGMENT_VARIANCE_PER_BIN * w) continue
                var dot = 0.0
                for (k in 0 until w) dot += x[k] * sidecar[lag + k]
                val value = (dot / sqrt(segmentVar)).toFloat()
                ncc[i] = value
                if (best < 0 || value > ncc[best]) best = i
            }
            if (best < 0) return null

            // 次峰：主峰 ±100 ms 以外的局部极大值，避免把主峰的肩部算进去
            var second = -1f
            for (i in ncc.indices) {
                if (abs(i - best) <= PEAK_EXCLUSION_BINS) continue
                val value = ncc[i]
                if (value.isNaN() || value <= second) continue
                val left = if (i > 0) ncc[i - 1] else Float.NaN
                val right = if (i < ncc.lastIndex) ncc[i + 1] else Float.NaN
                if ((left.isNaN() || value >= left) && (right.isNaN() || value >= right)) second = value
            }
            val matchedStartBin = sidecarStartBin + first + best
            return Peak((visibleStartBin - matchedStartBin) * BIN_US, ncc[best], second)
        }
    }
}
