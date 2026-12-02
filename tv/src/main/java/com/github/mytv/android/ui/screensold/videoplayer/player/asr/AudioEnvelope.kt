package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * 两路声音对时共用的 10 ms RMS 包络与去均值归一化互相关：字幕旁路（[SidecarClockAligner]）和
 * 融合频道自动对齐（FusionAligner）都用它。纯逻辑，不依赖 Android，也不加锁，由调用方保证串行。
 */
internal object AudioEnvelope {
    /** 包络分辨率 10 ms（100 Hz） */
    const val BIN_US = 10_000L

    const val MIN_PEAK_NCC = 0.6f
    const val MIN_PEAK_RATIO = 1.15f

    /** 次峰排除主峰 ±100 ms */
    private const val PEAK_EXCLUSION_BINS = 10

    /** 包络标准差过小（静音）或相对均值过小（平坦噪声）时不测 */
    private const val MIN_ENVELOPE_STD = 1e-3
    private const val MIN_ENVELOPE_CV = 0.1
    private const val MIN_SEGMENT_VARIANCE_PER_BIN = 1e-8

    /**
     * 在历史 [history]（可含 NaN 缺口）里找与窗口 [window]（全部有效）最相似的位置，
     * 返回 [Peak.offsetUs] = (窗口起点 bin − 匹配到的历史起点 bin) × 10 ms，即同一段声音在两边时间轴上的差。
     * [expectedHistoryStartBin] 非空时只在其 ±[maxDeviationBins] 内搜索。
     * 窗口过于平坦，或没有完整可比的历史片段时返回 null。
     */
    fun correlate(
        window: FloatArray,
        windowStartBin: Long,
        history: FloatArray,
        historyStartBin: Long,
        expectedHistoryStartBin: Long?,
        maxDeviationBins: Int,
    ): Peak? {
        val w = window.size
        if (w == 0 || history.size < w) return null
        var sum = 0.0
        for (v in window) sum += v
        val mean = sum / w
        var sumSq = 0.0
        for (v in window) {
            val d = v - mean
            sumSq += d * d
        }
        val std = sqrt(sumSq / w)
        if (std < MIN_ENVELOPE_STD || std < MIN_ENVELOPE_CV * mean) return null
        val norm = sqrt(sumSq)
        // 去均值、单位范数：之后与历史片段的点积即协方差，只需再除以历史片段的标准差
        val x = DoubleArray(w) { (window[it] - mean) / norm }

        val n = history.size
        val prefix = DoubleArray(n + 1)
        val prefixSq = DoubleArray(n + 1)
        val gaps = IntArray(n + 1)
        for (i in 0 until n) {
            val y = history[i]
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
        if (expectedHistoryStartBin != null) {
            val center = expectedHistoryStartBin - historyStartBin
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
            for (k in 0 until w) dot += x[k] * history[lag + k]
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
        val matchedStartBin = historyStartBin + first + best
        return Peak((windowStartBin - matchedStartBin) * BIN_US, ncc[best], second)
    }
}

/** 一段包络：第 i 个值对应 bin [startBin] + i，缺失为 NaN */
internal class Envelope(val values: FloatArray, val startBin: Long)

/** 互相关结果：偏移、峰值与峰外最高的另一个局部峰 */
internal class Peak(val offsetUs: Long, val value: Float, val secondValue: Float) {
    val isConfident: Boolean
        get() = value >= AudioEnvelope.MIN_PEAK_NCC &&
            (secondValue <= 0f || value >= AudioEnvelope.MIN_PEAK_RATIO * secondValue)
}

/**
 * 10 ms RMS 包络的环形缓冲，容量 [capacity] 个 bin。bin 序号 = 时间 / 10 ms，缺失的 bin 记 NaN。
 * 相邻两块的 PTS 与按采样数推算的位置相差不超过 80 ms 时视为抖动，沿用推算值（FS 的 PTS 取自播放位置，
 * 毫秒粒度且有抖动）；回退超过 1 s 视为时间线不连续，清空重来。
 */
internal class EnvelopeTrack(private val capacity: Int) {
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

    /** [bin] 处的包络值；不在历史里或缺失为 NaN */
    fun valueAt(bin: Long): Float {
        if (headBin == NO_BIN || bin < firstBin || bin >= headBin) return Float.NaN
        return values[slot(bin)]
    }

    /** 历史里的有效 bin 数 */
    fun validCount(): Int {
        if (headBin == NO_BIN) return 0
        var count = 0
        var bin = firstBin
        while (bin < headBin) {
            if (!values[slot(bin)].isNaN()) count++
            bin++
        }
        return count
    }

    /** 历史里最大的包络值；没有有效 bin 为 0 */
    fun maxValue(): Float {
        if (headBin == NO_BIN) return 0f
        var result = 0f
        var bin = firstBin
        while (bin < headBin) {
            val value = values[slot(bin)]
            if (!value.isNaN() && value > result) result = value
            bin++
        }
        return result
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
        val bin = timeUs.floorDiv(AudioEnvelope.BIN_US)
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

    private companion object {
        const val JITTER_TOLERANCE_US = 80_000L
        const val DISCONTINUITY_US = 1_000_000L
        const val NO_BIN = Long.MIN_VALUE
        const val NO_TIME = Long.MIN_VALUE
    }
}
