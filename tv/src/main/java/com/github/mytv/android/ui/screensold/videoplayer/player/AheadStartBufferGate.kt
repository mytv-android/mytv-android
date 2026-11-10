package com.github.mytv.android.ui.screensold.videoplayer.player

import androidx.media3.common.C
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.source.MediaSource.MediaPeriodId

/**
 * 渐进式直播领先字幕的起播缓冲门槛，只在该模式下按片源打开。
 *
 * 渐进式直播（HTTP-TS / HTTP-FLV）服务器按实时推送，领先只能来自起播前多等：可见播放器缓冲到
 * 「提前量 + 500 ms」才起播，卡顿后同样缓冲够了才恢复，旁路解出的音频就始终领先可见画面这么多。
 * 没打开、或当前片源不是渐进式直播时不改变任何起播判断。
 *
 * [activate] / [deactivate] 在应用线程上随片源切换；[thresholdUs] 由 [HeapAwareLoadControl] 在播放线程上调用。
 *
 * @param isProgressiveLive 判断当前加载的片源是否渐进式直播；默认按时间轴窗口判断（直播、没有清单），单测可替换
 * @param onApplied 每个片源第一次按门槛判断时回调一次（播放线程），用于记日志
 */
@UnstableApi
internal class AheadStartBufferGate(
    private val isProgressiveLive: ((Timeline, MediaPeriodId) -> Boolean)? = null,
    private val onApplied: ((leadMs: Long, thresholdUs: Long) -> Unit)? = null,
) {
    @Volatile
    private var leadMs = INACTIVE

    @Volatile
    private var applied = false

    // 默认判断用的复用对象，只在播放线程上使用；用到时才创建
    private var window: Timeline.Window? = null
    private var period: Timeline.Period? = null

    /** 当前片源进入渐进式直播领先模式：起播门槛按 [leadMs] 计算 */
    fun activate(leadMs: Long) {
        applied = false
        this.leadMs = leadMs.coerceAtLeast(0L)
    }

    /** 退出领先模式（换源、回退渲染器取音）：恢复原有起播判断 */
    fun deactivate() {
        leadMs = INACTIVE
    }

    /** 当前需要的起播缓冲（微秒）；不在领先模式或不是渐进式直播返回 null */
    fun thresholdUs(parameters: LoadControl.Parameters): Long? {
        val lead = leadMs
        if (lead == INACTIVE) return null
        val progressiveLive = isProgressiveLive?.invoke(parameters.timeline, parameters.mediaPeriodId)
            ?: isProgressiveLiveWindow(parameters.timeline, parameters.mediaPeriodId)
        if (!progressiveLive) return null
        val threshold = aheadStartThresholdUs(lead)
        if (!applied) {
            applied = true
            onApplied?.invoke(lead, threshold)
        }
        return threshold
    }

    /** 渐进式直播：直播窗口且没有清单（HLS/DASH 直播的窗口带清单），占位窗口不算 */
    private fun isProgressiveLiveWindow(timeline: Timeline, mediaPeriodId: MediaPeriodId): Boolean {
        val periodIndex = timeline.getIndexOfPeriod(mediaPeriodId.periodUid)
        if (periodIndex == C.INDEX_UNSET) return false
        val reusedPeriod = period ?: Timeline.Period().also { period = it }
        val reusedWindow = window ?: Timeline.Window().also { window = it }
        val windowIndex = timeline.getPeriod(periodIndex, reusedPeriod).windowIndex
        val currentWindow = timeline.getWindow(windowIndex, reusedWindow)
        return currentWindow.isLive && currentWindow.manifest == null && !currentWindow.isPlaceholder
    }

    private companion object {
        const val INACTIVE = -1L
    }
}

/** 起播前在提前量之外多留的余量 */
internal const val AHEAD_START_MARGIN_MS = 500L

/** 门槛至少比最大缓冲小这么多，缓冲上限不会先于门槛卡住加载 */
internal const val AHEAD_START_MAX_BUFFER_HEADROOM_MS = 3_000L

/** 起播门槛（微秒）= 提前量 + 500 ms，封顶在最大缓冲（[HeapAwareLoadControl.MAX_PREFETCH_MS]）减 3 秒 */
internal fun aheadStartThresholdUs(leadMs: Long): Long =
    (leadMs.coerceAtLeast(0L) + AHEAD_START_MARGIN_MS)
        .coerceAtMost(HeapAwareLoadControl.MAX_PREFETCH_MS - AHEAD_START_MAX_BUFFER_HEADROOM_MS) * 1_000L

/**
 * 起播门槛是否放行：没有门槛放行；加载已停（缓冲字节到顶、堆余量不足）时再等也攒不到门槛，放行免得卡死在缓冲；
 * 否则缓冲够门槛才放行。
 */
internal fun aheadStartGateAllows(thresholdUs: Long?, bufferedDurationUs: Long, loadingContinues: Boolean): Boolean =
    thresholdUs == null || !loadingContinues || bufferedDurationUs >= thresholdUs
