package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import kotlin.math.log10
import kotlin.math.sqrt

/**
 * 基于能量的语音起点检测（16kHz 单声道 float）。
 *
 * 只回答"静音之后哪一刻开始有人说话"，供 [UtteranceAnchorEstimator] 把识别文本
 * 对齐回音频时间轴；不做完整 VAD，也不判断说话何时结束。
 *
 * 按 20ms 一帧算 RMS 能量（dB），噪声底随静音帧快速下探、随非静音帧缓慢上浮；
 * 连续 3 帧明显高于噪声底才确认起点，起点前的静音时长不足 250ms 视为句中停顿不上报。
 *
 * 纯逻辑类，不依赖 Android；调用方保证单线程使用。
 */
class SpeechOnsetDetector(sampleRate: Int = 16_000) {

    data class Onset(
        /** 起点：第一个活跃帧首个采样在输入流中的序号 */
        val sampleIndex: Long,
        /** 起点之前连续静音的时长（毫秒） */
        val quietBeforeMs: Long,
    )

    private val frameSize = (sampleRate * FRAME_MS / 1000L).toInt().coerceAtLeast(1)

    /** 跨调用拼帧：上次剩下不满一帧的采样 */
    private val pending = FloatArray(frameSize)
    private var pendingCount = 0
    private var pendingStartIndex = 0L

    private var noiseFloorDb = Float.NaN
    private var quietRunFrames = 0L
    private var activeRunFrames = 0
    private var activeStartIndex = 0L

    /**
     * 处理一段连续采样。[firstSampleIndex] 是 [samples] 首个采样在整条输入流里的序号，
     * 相邻两次调用须首尾相接。返回本段内确认的起点（通常为空）。
     */
    fun process(samples: FloatArray, firstSampleIndex: Long): List<Onset> {
        var onsets: MutableList<Onset>? = null
        var offset = 0
        while (offset < samples.size) {
            if (pendingCount == 0) pendingStartIndex = firstSampleIndex + offset
            val n = minOf(frameSize - pendingCount, samples.size - offset)
            System.arraycopy(samples, offset, pending, pendingCount, n)
            pendingCount += n
            offset += n
            if (pendingCount == frameSize) {
                pendingCount = 0
                val onset = processFrame(pendingStartIndex) ?: continue
                val list = onsets ?: mutableListOf<Onset>().also { onsets = it }
                list.add(onset)
            }
        }
        return onsets ?: emptyList()
    }

    private fun processFrame(frameStartIndex: Long): Onset? {
        var sum = 0.0
        for (i in 0 until frameSize) {
            val v = pending[i].toDouble()
            sum += v * v
        }
        val db = (20.0 * log10(sqrt(sum / frameSize) + 1e-9)).toFloat()

        noiseFloorDb = when {
            noiseFloorDb.isNaN() -> db
            db < noiseFloorDb -> 0.8f * noiseFloorDb + 0.2f * db
            else -> noiseFloorDb + FLOOR_RISE_DB
        }.coerceIn(FLOOR_MIN_DB, FLOOR_MAX_DB)

        val quiet = db < noiseFloorDb + QUIET_MARGIN_DB
        val active = db > noiseFloorDb + ACTIVE_MARGIN_DB && db > ACTIVE_MIN_DB
        return when {
            quiet -> {
                quietRunFrames++
                activeRunFrames = 0
                null
            }
            active -> {
                if (activeRunFrames == 0) activeStartIndex = frameStartIndex
                activeRunFrames++
                if (activeRunFrames != CONFIRM_FRAMES) return null
                // 起点确认：之前的静音计数清零，下一个起点重新累计
                val quietBeforeMs = quietRunFrames * FRAME_MS
                quietRunFrames = 0
                if (quietBeforeMs >= MIN_QUIET_BEFORE_MS) Onset(activeStartIndex, quietBeforeMs) else null
            }
            else -> {
                // 介于静音与活跃之间：打断连续活跃帧，但不计入静音
                activeRunFrames = 0
                null
            }
        }
    }

    private companion object {
        const val FRAME_MS = 20L
        const val CONFIRM_FRAMES = 3
        const val MIN_QUIET_BEFORE_MS = 250L
        const val QUIET_MARGIN_DB = 6f
        const val ACTIVE_MARGIN_DB = 12f
        const val ACTIVE_MIN_DB = -55f
        const val FLOOR_RISE_DB = 0.05f
        const val FLOOR_MIN_DB = -80f
        const val FLOOR_MAX_DB = -20f
    }
}
