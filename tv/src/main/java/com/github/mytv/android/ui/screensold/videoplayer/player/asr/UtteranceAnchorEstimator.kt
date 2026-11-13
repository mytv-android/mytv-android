package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * 流式识别的句首锚点估计：把"文本到达"折算回"这句话在音频里从哪儿开始"。
 *
 * 旧做法拿文本首次到达时正在喂的那一帧当句首，云端往返与识别耗时被原样算进显示时刻，
 * 领先量再大也补不回来。这里记下每段喂入音频的「累计采样序号 ↔ PTS ↔ 喂入时刻」，
 * 按「到达时刻 − 识别延迟 L」反推句首，再用能量起点（[SpeechOnsetDetector]）校准 L、
 * 并把锚点吸附到真实的说话起点上：
 *  - SYNC（本地流式）：解码在喂音频时同步完成，延迟体现在媒体时间上，L 按已喂采样数折算；
 *  - ASYNC（云端）：延迟是墙钟时间，按喂入时刻日志把到达时刻映射回采样序号。
 * 引擎给出句首在输入音频上的准确时间（Soniox 的 start_ms）时直接采用。
 * 按单元整批下发的云端引擎（百炼 3.8）另给上一段文字的到达时刻：文字要等单元说完才到，
 * 「到达 − 延迟」落在单元结尾，改取上一段文字对应的音频结尾之后的开口（见 [anchorAfterPreviousText]）。
 *
 * 纯逻辑类，不依赖 Android；喂音频与轮询结果可能在不同协程，所有公开方法加锁。
 */
class UtteranceAnchorEstimator(
    private val mode: Mode,
    defaultLatencyMs: Long,
    private val sampleRate: Int = 16_000,
) {
    enum class Mode { SYNC, ASYNC }

    // 喂入日志（环形）：每段的首采样累计序号、首采样 PTS、喂入时刻、喂完后的累计采样数
    private val logStartSample = LongArray(LOG_CAPACITY)
    private val logPtsUs = LongArray(LOG_CAPACITY)
    private val logWallNanos = LongArray(LOG_CAPACITY)
    private val logEndSample = LongArray(LOG_CAPACITY)
    private var logCount = 0L

    private val onsets = ArrayDeque<SpeechOnsetDetector.Onset>()

    private var fed = 0L
    private var latency = clampLatency(defaultLatencyMs)

    /** 整批下发引擎「单元说完 → 文字到达」的墙钟延迟，随停顿处实测校准 */
    private var batchLatency = BATCH_TEXT_END_LATENCY_MS

    /** 上次校准用过的静音起点（采样序号），同一处停顿只算一次 */
    private var lastCalibrationSilenceStart = -1L
    private var lastAnchorSample = -1L

    /** 已喂给引擎的累计采样数 */
    val fedSamples: Long
        @Synchronized get() = fed

    /** 当前识别延迟估计（毫秒）：SYNC 为媒体时间，ASYNC 为墙钟时间 */
    val latencyMs: Long
        @Synchronized get() = latency

    /** 整批下发引擎的「单元说完 → 文字到达」延迟估计（毫秒，墙钟） */
    val batchLatencyMs: Long
        @Synchronized get() = batchLatency

    /** 最后一个已喂采样的 PTS；尚未喂入时为 -1 */
    val lastFedPtsUs: Long
        @Synchronized get() = if (fed > 0) ptsAtSample(fed - 1) else -1L

    /** 记录一段即将送入引擎的音频：[count] 个采样，首采样 PTS 为 [firstSamplePtsUs]，喂入时刻 [wallNanos] */
    @Synchronized
    fun onSamplesFed(count: Int, firstSamplePtsUs: Long, wallNanos: Long) {
        if (count <= 0) return
        val slot = slot(logCount)
        logStartSample[slot] = fed
        logPtsUs[slot] = firstSamplePtsUs
        fed += count
        logWallNanos[slot] = wallNanos
        logEndSample[slot] = fed
        logCount++
    }

    @Synchronized
    fun onOnset(onset: SpeechOnsetDetector.Onset) {
        onsets.addLast(onset)
        while (onsets.size > MAX_ONSETS) onsets.removeFirst()
    }

    /** 采样序号 → PTS：取不晚于它的最近一段，按采样率外推；早于日志最早一段时取最早一段的 PTS */
    @Synchronized
    fun ptsAtSample(s: Long): Long {
        val n = retained()
        if (n == 0L) return -1L
        val first = logCount - n
        var lo = first
        var hi = logCount - 1
        var found = -1L
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (logStartSample[slot(mid)] <= s) {
                found = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        if (found < 0) return logPtsUs[slot(first)]
        val slot = slot(found)
        return logPtsUs[slot] + (s - logStartSample[slot]) * 1_000_000L / sampleRate
    }

    /** 喂入时刻 → 截至该时刻已喂的累计采样数；没有更早的记录时为 0 */
    @Synchronized
    fun samplesAt(wallNanos: Long): Long {
        val n = retained()
        if (n == 0L) return 0L
        val first = logCount - n
        var lo = first
        var hi = logCount - 1
        var found = -1L
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (logWallNanos[slot(mid)] <= wallNanos) {
                found = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return when {
            found >= 0 -> logEndSample[slot(found)]
            // 早于环形日志保留的范围：取保留范围的起点
            n < logCount -> logStartSample[slot(first)]
            else -> 0L
        }
    }

    /**
     * 新的一句开始：返回句首锚点 PTS（微秒）。
     *
     * @param arrivalNanos 本句首段文本到达时刻（引擎提供时）；null 时按 [nowNanos] 计
     * @param audioStartMs 本句在引擎输入音频上的准确起点（引擎提供时）
     * @param previousTextArrivalNanos 本句之前最后一段文本的到达时刻（按单元整批下发的引擎提供）
     */
    @Synchronized
    fun beginUtterance(
        nowNanos: Long,
        arrivalNanos: Long?,
        audioStartMs: Long?,
        previousTextArrivalNanos: Long? = null,
    ): Long {
        val arrival = arrivalNanos ?: nowNanos
        val arrivalSample = if (mode == Mode.ASYNC) samplesAt(arrival) else fed
        val afterPrevious = if (mode == Mode.ASYNC && previousTextArrivalNanos != null) {
            anchorAfterPreviousText(arrival, previousTextArrivalNanos)
        } else {
            null
        }
        var anchor = if (audioStartMs != null && audioStartMs >= 0) {
            audioStartMs * sampleRate / 1000L
        } else if (afterPrevious != null) {
            afterPrevious
        } else {
            val predicted = if (mode == Mode.ASYNC) {
                samplesAt(arrival - latency * 1_000_000L)
            } else {
                arrivalSample - msToSamples(latency)
            }
            calibrateFromOnset(arrival, arrivalSample, predicted)
                ?: snapToOnset(predicted)
                ?: predicted
        }
        // 不晚于文本到达时已喂的位置；但单调递增优先：锚点倒退会让新句在 PTS 表里排到上一句前面而永远不显示
        anchor = anchor.coerceAtMost(arrivalSample)
        if (lastAnchorSample >= 0) {
            anchor = anchor.coerceAtLeast(lastAnchorSample + msToSamples(MIN_ANCHOR_GAP_MS))
        }
        anchor = anchor.coerceAtLeast(0L)
        lastAnchorSample = anchor
        return ptsAtSample(anchor)
    }

    /**
     * 按单元整批下发的引擎：一个单元说完约 [BATCH_TEXT_END_LATENCY_MS] 后，原文与译文才一起到达，
     * 所以「到达 − 延迟」是单元结尾；单元越长（译成中文时更长）按它锚定就越晚。
     * 本句的开口在上一段文字对应的音频结尾之后：那之后先静音再开口的取开口，连着说没停顿的取上一段结尾。
     * 两段文字隔得太久（中间长时间静音/音乐）时返回 null，交回按延迟反推。
     */
    private fun anchorAfterPreviousText(arrivalNanos: Long, previousArrivalNanos: Long): Long? {
        calibrateBatchLatency(arrivalNanos, previousArrivalNanos)
        val latencyNanos = batchLatency * 1_000_000L
        val textEnd = samplesAt(arrivalNanos - latencyNanos)
        val previousEnd = samplesAt(previousArrivalNanos - latencyNanos)
        if (textEnd - previousEnd > msToSamples(BATCH_MAX_SPAN_MS)) return null
        val floor = if (lastAnchorSample >= 0) {
            maxOf(previousEnd, lastAnchorSample + msToSamples(MIN_ANCHOR_GAP_MS))
        } else {
            previousEnd
        }
        val tolerance = msToSamples(BATCH_ONSET_TOLERANCE_MS)
        // 只认「静音从上一段结尾附近一直持续到这里」的开口；句中的小停顿不算本句开头
        val resumed = onsets
            .filter {
                it.sampleIndex > floor && it.sampleIndex <= textEnd &&
                    it.sampleIndex - msToSamples(it.quietBeforeMs) <= floor + tolerance
            }
            .minByOrNull { it.sampleIndex }
        return resumed?.sampleIndex ?: floor
    }

    /**
     * 用停顿校准整批下发延迟：上一段文字之后、本段文字之前有一段明显静音时，静音的起点
     * 就是上一段的结尾，「上一段文字到达 − 那个采样的喂入时刻」即实测延迟。
     * 实测包含上行攒包、网络与喂音节奏的影响，比固定常数更贴合当前设备。
     */
    private fun calibrateBatchLatency(arrivalNanos: Long, previousArrivalNanos: Long) {
        val guessNanos = batchLatency * 1_000_000L
        val previousEndGuess = samplesAt(previousArrivalNanos - guessNanos)
        val textEndGuess = samplesAt(arrivalNanos - guessNanos)
        val window = msToSamples(BATCH_CALIBRATION_WINDOW_MS)
        var bestMeasuredMs = -1L
        var bestSilenceStart = -1L
        var bestDistance = Long.MAX_VALUE
        for (onset in onsets) {
            if (onset.quietBeforeMs < BATCH_CALIBRATION_QUIET_MS) continue
            if (onset.sampleIndex > textEndGuess) continue
            val silenceStart = onset.sampleIndex - msToSamples(onset.quietBeforeMs)
            if (silenceStart == lastCalibrationSilenceStart) continue
            val distance = abs(silenceStart - previousEndGuess)
            if (distance > window) continue
            val sentNanos = sendNanosAt(silenceStart) ?: continue
            val measuredMs = (previousArrivalNanos - sentNanos) / 1_000_000L
            if (measuredMs !in BATCH_MIN_LATENCY_MS..MAX_LATENCY_MS) continue
            if (distance < bestDistance) {
                bestDistance = distance
                bestMeasuredMs = measuredMs
                bestSilenceStart = silenceStart
            }
        }
        if (bestMeasuredMs < 0) return
        lastCalibrationSilenceStart = bestSilenceStart
        batchLatency = (LATENCY_KEEP * batchLatency + (1 - LATENCY_KEEP) * bestMeasuredMs).roundToLong()
            .coerceIn(BATCH_MIN_LATENCY_MS, MAX_LATENCY_MS)
    }

    /** 当前文本大致对应到的说话位置（PTS），作为结果的 endPts 估计 */
    @Synchronized
    fun currentSpeechPts(nowNanos: Long): Long {
        val sample = if (mode == Mode.ASYNC) {
            samplesAt(nowNanos - latency * 1_000_000L)
        } else {
            fed - msToSamples(latency)
        }
        return ptsAtSample(sample.coerceAtLeast(0L))
    }

    /**
     * 用长静音后的起点校准延迟：这类起点几乎必然是本句开头，到达时刻减去它的喂入时刻就是实测延迟。
     * 多个候选取离预测位置最近的一个。
     */
    private fun calibrateFromOnset(arrivalNanos: Long, arrivalSample: Long, predicted: Long): Long? {
        val minExclusive = minOnsetExclusive()
        val maxInclusive = arrivalSample - msToSamples(CALIBRATION_MIN_AGE_MS)
        var best: SpeechOnsetDetector.Onset? = null
        var bestMeasuredMs = 0L
        for (onset in onsets) {
            if (onset.quietBeforeMs < CALIBRATION_QUIET_MS) continue
            if (onset.sampleIndex <= minExclusive || onset.sampleIndex > maxInclusive) continue
            val measuredMs = measuredLatencyMs(onset.sampleIndex, arrivalNanos, arrivalSample) ?: continue
            if (measuredMs !in MIN_LATENCY_MS..MAX_LATENCY_MS) continue
            val current = best
            if (current == null ||
                abs(onset.sampleIndex - predicted) < abs(current.sampleIndex - predicted)
            ) {
                best = onset
                bestMeasuredMs = measuredMs
            }
        }
        val chosen = best ?: return null
        latency = clampLatency((LATENCY_KEEP * latency + (1 - LATENCY_KEEP) * bestMeasuredMs).roundToLong())
        return chosen.sampleIndex
    }

    /** 预测位置附近有说话起点时吸附过去（起点比预测更准） */
    private fun snapToOnset(predicted: Long): Long? {
        val minExclusive = minOnsetExclusive()
        val window = msToSamples(SNAP_WINDOW_MS)
        return onsets
            .filter {
                it.quietBeforeMs >= SNAP_QUIET_MS &&
                    it.sampleIndex > minExclusive &&
                    abs(it.sampleIndex - predicted) <= window
            }
            .minByOrNull { abs(it.sampleIndex - predicted) }
            ?.sampleIndex
    }

    private fun measuredLatencyMs(onsetSample: Long, arrivalNanos: Long, arrivalSample: Long): Long? =
        when (mode) {
            Mode.ASYNC -> sendNanosAt(onsetSample)?.let { (arrivalNanos - it) / 1_000_000L }
            Mode.SYNC -> (arrivalSample - onsetSample) * 1000L / sampleRate
        }

    /** 采样 [sample] 被喂入的时刻：第一段累计采样数超过它（即包含它）的记录；未知时 null */
    private fun sendNanosAt(sample: Long): Long? {
        val n = retained()
        if (n == 0L) return null
        val first = logCount - n
        if (sample < logStartSample[slot(first)]) return null
        var lo = first
        var hi = logCount - 1
        var found = -1L
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (logEndSample[slot(mid)] > sample) {
                found = mid
                hi = mid - 1
            } else {
                lo = mid + 1
            }
        }
        return if (found >= 0) logWallNanos[slot(found)] else null
    }

    /** 上一句锚点之后 0.3 秒内的起点仍算上一句，不参与本句定位 */
    private fun minOnsetExclusive(): Long =
        if (lastAnchorSample >= 0) lastAnchorSample + msToSamples(PREVIOUS_ANCHOR_GUARD_MS) else -1L

    private fun msToSamples(ms: Long): Long = ms * sampleRate / 1000L

    private fun retained(): Long = minOf(logCount, LOG_CAPACITY.toLong())

    private fun slot(index: Long): Int = (index % LOG_CAPACITY).toInt()

    private companion object {
        const val LOG_CAPACITY = 4096
        const val MAX_ONSETS = 64

        const val MIN_LATENCY_MS = 150L
        const val MAX_LATENCY_MS = 4000L

        /** 校准时旧延迟的权重（指数平滑） */
        const val LATENCY_KEEP = 0.7

        /** 可用于校准的起点：之前至少静音 1 秒，且早于到达位置 0.15 秒以上 */
        const val CALIBRATION_QUIET_MS = 1000L
        const val CALIBRATION_MIN_AGE_MS = 150L

        /** 吸附：起点前静音至少 250ms，且离预测位置不超过 0.8 秒 */
        const val SNAP_QUIET_MS = 250L
        const val SNAP_WINDOW_MS = 800L

        const val PREVIOUS_ANCHOR_GUARD_MS = 300L

        /**
         * 整批下发引擎：单元说完到文字到达的墙钟延迟初值，之后按停顿实测校准。
         * 2026-11-13 百炼 3.8 宿主机直连 1x 喂音实测中位 1.37s（英文/中文目标一致）；
         * App 内多了上行攒包、模拟器网络与 1.25 倍喂音节奏，上机反推约 1.6–1.8s
         */
        const val BATCH_TEXT_END_LATENCY_MS = 1_500L

        /** 校准用的停顿：开口前静音至少这么长，且静音起点离上一段结尾的估计不超过窗口 */
        const val BATCH_CALIBRATION_QUIET_MS = 800L
        const val BATCH_CALIBRATION_WINDOW_MS = 1_500L

        /** 整批下发延迟的下限：短于它说明静音起点并不是上一段的结尾 */
        const val BATCH_MIN_LATENCY_MS = 500L

        /** 本段与上一段文字对应的音频相隔超过此值时，不再从上一段结尾找开口 */
        const val BATCH_MAX_SPAN_MS = 8_000L

        /** 开口前的静音须从上一段结尾起这么近的地方就开始 */
        const val BATCH_ONSET_TOLERANCE_MS = 300L

        /** 相邻两句锚点的最小间隔 */
        const val MIN_ANCHOR_GAP_MS = 100L

        fun clampLatency(ms: Long): Long = ms.coerceIn(MIN_LATENCY_MS, MAX_LATENCY_MS)
    }
}
