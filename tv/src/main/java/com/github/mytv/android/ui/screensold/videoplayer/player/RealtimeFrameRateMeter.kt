package com.github.mytv.android.ui.screensold.videoplayer.player

import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Media3 实测帧率：声明帧率缺失时回退用。取相邻渲染帧 PTS 间隔的滑动窗口平均，
 * 得到内容帧率——缓冲停顿、暂停时没有新帧，窗口保持上一次结果，不会掉到 0，
 * 也不受播放倍速影响。隧道解码模式不经此回调，取不到时维持无回退值。
 */
internal class RealtimeFrameRateMeter(
    scope: CoroutineScope,
    private val onUpdate: (fps: Float) -> Unit,
) {

    private val lock = Any()
    private var lastPresentationTimeUs = -1L
    private val intervals = ArrayDeque<Long>()

    private val tickJob: Job = scope.launch {
        var lastPublished = 0f
        while (isActive) {
            delay(SAMPLE_INTERVAL_MS)
            val fps = synchronized(lock) {
                if (intervals.size < MIN_INTERVALS) {
                    null
                } else {
                    // PTS 间隔换算帧率：1000000us / 平均间隔
                    (1_000_000.0 / intervals.average()).toFloat()
                }
            } ?: continue
            val rounded = (fps * 100f).roundToInt() / 100f
            if (rounded > 0f && rounded != lastPublished) {
                lastPublished = rounded
                onUpdate(rounded)
            }
        }
    }

    /** 由 VideoFrameMetadataListener 在播放线程逐帧调用。 */
    fun onVideoFrame(presentationTimeUs: Long) {
        synchronized(lock) {
            if (lastPresentationTimeUs >= 0) {
                val interval = presentationTimeUs - lastPresentationTimeUs
                // 跳变（seek、换源、卡顿恢复）会污染窗口，只收正常帧间隔
                if (interval in MIN_FRAME_INTERVAL_US..MAX_FRAME_INTERVAL_US) {
                    intervals.addLast(interval)
                    if (intervals.size > WINDOW_INTERVALS) {
                        intervals.removeFirst()
                    }
                }
            }
            lastPresentationTimeUs = presentationTimeUs
        }
    }

    fun stop() {
        tickJob.cancel()
    }

    companion object {
        private const val SAMPLE_INTERVAL_MS = 1_000L

        /** 窗口帧数（约 1~2 秒）：太短抖动大，太长跟不上换台后的变化。 */
        private const val WINDOW_INTERVALS = 48

        /** 少于这么多间隔不发布，避免偶发一两帧就报数。 */
        private const val MIN_INTERVALS = 8

        /** 正常帧间隔区间（1000~200000us，即 5~1000fps）。 */
        private const val MIN_FRAME_INTERVAL_US = 1_000L
        private const val MAX_FRAME_INTERVAL_US = 200_000L
    }
}
