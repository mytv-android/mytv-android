package com.github.mytv.android.ui.screensold.videoplayer.player

import android.os.SystemClock
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * IJK / VLC 实测流统计：按秒读取内核累计计数（网络字节数、解码帧数），差分后取最近
 * [WINDOW_SAMPLES] 秒的滑动窗口平均，发布实测码率与实测帧率。直播装载会暂停或追赶缓冲，
 * 秒级瞬时值抖动大，窗口平均才接近真实流速率。
 *
 * 帧率也可以照抄内核直接给出的速率（如 IJK 解码 fps）；此时 [StreamCounters.frames] 返回
 * null。暂停/停顿时帧采样为 0，只保持上一次已发布的值，不像码率那样衰减到 0。
 *
 * 采样固定跑在 [Dispatchers.IO]：计数来自内核原生接口，内核线程卡住时这类调用会长时间
 * 不返回，占住主线程就是整个 app 卡死（换台/换线时最容易撞上正在停机的内核）。
 */
internal class RealtimeStreamStatsMeter(
    scope: CoroutineScope,
    private val countersProvider: () -> StreamCounters?,
    private val onBitrate: (bps: Int) -> Unit,
    private val onFrameRate: (fps: Float) -> Unit,
    private val frameRateProvider: () -> Float? = { null },
) {

    /** 内核累计计数；取不到的项给 null。 */
    data class StreamCounters(val bytes: Long?, val frames: Long?)

    private val bitrateWindow = ArrayDeque<Long>()
    private val frameRateWindow = ArrayDeque<Float>()
    private var lastBytes: Long? = null
    private var lastFrames: Long? = null
    private var lastSampleMs = SystemClock.elapsedRealtime()
    private var hasBytes = false
    private var lastPublishedFrameRate = 0f

    private val tickJob: Job = scope.launch(Dispatchers.IO) {
        while (isActive) {
            delay(SAMPLE_INTERVAL_MS)
            val nowMs = SystemClock.elapsedRealtime()
            val elapsedMs = (nowMs - lastSampleMs).coerceAtLeast(1L)
            lastSampleMs = nowMs

            val counters = runCatching(countersProvider).getOrNull()
            counters?.bytes?.let { bytes -> sampleBitrate(bytes, elapsedMs) }
            counters?.frames?.let { frames -> sampleFrames(frames, elapsedMs) }
            if (counters?.frames == null) {
                sampleFrameRate(runCatching(frameRateProvider).getOrNull())
            }
        }
    }

    private fun sampleBitrate(bytes: Long, elapsedMs: Long) {
        val previous = lastBytes
        lastBytes = bytes
        if (previous == null || bytes < previous) {
            // 首次采样或计数被重置（换源/回绕）：窗口换新，本轮作废
            bitrateWindow.clear()
            return
        }
        bitrateWindow.addLast((bytes - previous) * 8_000L / elapsedMs)
        if (bitrateWindow.size > WINDOW_SAMPLES) {
            bitrateWindow.removeFirst()
        }
        if (!hasBytes) {
            // 本地文件或尚未起播：始终没有网络字节，不发布，避免显示误导性的 0
            if (bitrateWindow.none { it > 0L }) return
            hasBytes = true
        }
        val bps = bitrateWindow.sum() / bitrateWindow.size
        onBitrate(bps.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
    }

    private fun sampleFrames(frames: Long, elapsedMs: Long) {
        val previous = lastFrames
        lastFrames = frames
        if (previous == null || frames < previous) {
            frameRateWindow.clear()
            return
        }
        pushFrameRate((frames - previous) * 1_000f / elapsedMs)
    }

    private fun sampleFrameRate(fps: Float?) {
        fps?.let { pushFrameRate(it) }
    }

    private fun pushFrameRate(fps: Float) {
        // 0 或毛刺（内核统计未就绪/异常）不进窗口：暂停、停顿时保持上一次已发布的值
        if (fps <= 0f || fps > MAX_FRAME_RATE) return
        frameRateWindow.addLast(fps)
        if (frameRateWindow.size > WINDOW_SAMPLES) {
            frameRateWindow.removeFirst()
        }
        val rounded = (frameRateWindow.average().toFloat() * 100f).roundToInt() / 100f
        if (rounded > 0f && rounded != lastPublishedFrameRate) {
            lastPublishedFrameRate = rounded
            onFrameRate(rounded)
        }
    }

    fun stop() {
        tickJob.cancel()
    }

    companion object {
        private const val SAMPLE_INTERVAL_MS = 1_000L
        private const val WINDOW_SAMPLES = 5

        /** 实测帧率合理上限：高于它的采样视为内核统计毛刺。 */
        private const val MAX_FRAME_RATE = 240f
    }
}
