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
 * IJK / VLC 实测流统计：按秒向内核要一次「视频流码率」与解码帧数，取最近 [WINDOW_SAMPLES]
 * 秒的滑动窗口平均后发布。
 *
 * 码率由内核按视频轨自己的数据算，不是网络读入速率：IJK / FS 用包队列里视频包的字节与时长
 * 之比（[cachedVideoBitrateBps]），VLC 拿不到按轨数据时该轮不发布。
 *
 * 帧率也可以照抄内核直接给出的速率（如 IJK 解码 fps）；此时 [decodedFramesProvider] 返回
 * null。暂停/停顿时帧采样为 0，只保持上一次已发布的值，不像码率那样衰减到 0。
 *
 * 采样固定跑在 [Dispatchers.IO]：计数来自内核原生接口，内核线程卡住时这类调用会长时间
 * 不返回，占住主线程就是整个 app 卡死（换台/换线时最容易撞上正在停机的内核）。
 */
internal class RealtimeStreamStatsMeter(
    scope: CoroutineScope,
    /** 内核算好的视频流码率（bps）；取不到按轨数据时返回 null，本轮不发布码率 */
    private val videoBitrateProvider: () -> Long?,
    private val onBitrate: (bps: Int) -> Unit,
    private val onFrameRate: (fps: Float) -> Unit,
    /** 累计解码帧数；null 表示改用 [frameRateProvider] */
    private val decodedFramesProvider: () -> Long? = { null },
    private val frameRateProvider: () -> Float? = { null },
) {

    private val bitrateWindow = ArrayDeque<Long>()
    private val frameRateWindow = ArrayDeque<Float>()
    private var lastFrames: Long? = null
    private var lastSampleMs = SystemClock.elapsedRealtime()
    private var lastPublishedFrameRate = 0f

    private val tickJob: Job = scope.launch(Dispatchers.IO) {
        while (isActive) {
            delay(SAMPLE_INTERVAL_MS)
            val nowMs = SystemClock.elapsedRealtime()
            val elapsedMs = (nowMs - lastSampleMs).coerceAtLeast(1L)
            lastSampleMs = nowMs

            runCatching(videoBitrateProvider).getOrNull()?.let(::sampleBitrate)
            val frames = runCatching(decodedFramesProvider).getOrNull()
            if (frames != null) {
                sampleFrames(frames, elapsedMs)
            } else {
                sampleFrameRate(runCatching(frameRateProvider).getOrNull())
            }
        }
    }

    private fun sampleBitrate(bps: Long) {
        // 0 或明显异常的样本（内核统计未就绪）不进窗口，保持上一次已发布的值
        if (bps <= 0L || bps > MAX_BITRATE) return
        bitrateWindow.addLast(bps)
        if (bitrateWindow.size > WINDOW_SAMPLES) {
            bitrateWindow.removeFirst()
        }
        val averaged = bitrateWindow.sum() / bitrateWindow.size
        onBitrate(averaged.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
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

        /** 视频码率合理上限：高于它的采样视为内核统计毛刺。 */
        private const val MAX_BITRATE = 2_000_000_000L

        /**
         * 包队列不足这么长的视频内容时，字节/时长之比误差太大，不采这一轮。
         * 队列通常有几百毫秒到几秒，500ms 以下只在刚起播/严重卡顿时出现。
         */
        private const val MIN_CACHED_DURATION_MS = 500L

        /**
         * 视频包队列里视频包的字节与时长之比就是视频流本身的码率（不是网速）：
         * 队列只装解复用后的视频包，与下载速度、缓冲水位无关。
         */
        fun cachedVideoBitrateBps(cachedBytes: Long, cachedDurationMs: Long): Long? =
            if (cachedBytes > 0L && cachedDurationMs >= MIN_CACHED_DURATION_MS) {
                cachedBytes * 8_000L / cachedDurationMs
            } else {
                null
            }
    }
}
