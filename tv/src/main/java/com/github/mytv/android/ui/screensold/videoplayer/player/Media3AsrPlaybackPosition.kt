package com.github.mytv.android.ui.screensold.videoplayer.player

import androidx.media3.common.C

internal data class Media3AsrPlaybackPositionState(
    val currentPositionMs: Long,
    val currentLiveOffsetMs: Long,
    val isLive: Boolean,
    val isHls: Boolean,
    val positionInFirstPeriodMs: Long?,
    /** 窗口起点的绝对时间（DASH availabilityStartTime / HLS PROGRAM-DATE-TIME）；没有为 C.TIME_UNSET */
    val windowStartTimeMs: Long = C.TIME_UNSET,
)

internal data class Media3PlaybackPositions(
    val playerPositionMs: Long,
    val asrPositionMs: Long,
)

internal object Media3AsrPlaybackPosition {
    fun resolve(
        state: Media3AsrPlaybackPositionState,
        nowMs: Long,
    ): Media3PlaybackPositions {
        if (state.isLive && state.currentLiveOffsetMs != C.TIME_UNSET) {
            val positionMs = nowMs - state.currentLiveOffsetMs
            return Media3PlaybackPositions(positionMs, positionMs)
        }

        val playerPositionMs = state.currentPositionMs
        val asrPositionMs = if (usesPeriodPosition(state)) {
            playerPositionMs + checkNotNull(state.positionInFirstPeriodMs)
        } else {
            playerPositionMs
        }
        return Media3PlaybackPositions(playerPositionMs, asrPositionMs)
    }

    fun resolveAsrSeekPositionMs(
        requestedPlayerPositionMs: Long,
        state: Media3AsrPlaybackPositionState,
    ): Long = if (usesPeriodPosition(state) && requestedPlayerPositionMs != C.TIME_UNSET) {
        requestedPlayerPositionMs + checkNotNull(state.positionInFirstPeriodMs)
    } else {
        requestedPlayerPositionMs
    }

    /**
     * 本播放器「媒体时间」（音频处理器 flush 给出的口径，与领先旁路相同：点播 = 窗口位置，直播 = 周期坐标）
     * 加上这个偏移（微秒）即落在 ASR 时钟上。点播与无 PDT 的直播 HLS 为 0；墙钟口径的直播为常量。
     */
    fun mediaTimeToAsrOffsetUs(
        state: Media3AsrPlaybackPositionState,
        positions: Media3PlaybackPositions,
    ): Long? {
        if (state.currentPositionMs == C.TIME_UNSET) return null
        val mediaTimeMs = if (state.isLive) {
            state.currentPositionMs + (state.positionInFirstPeriodMs ?: 0L)
        } else {
            state.currentPositionMs
        }
        return (positions.asrPositionMs - mediaTimeMs) * 1_000L
    }

    /**
     * 直播且知道窗口起点绝对时间时，ASR 时钟零点对应的绝对时间（微秒，Unix 纪元）：
     * 当前位置的绝对时间（窗口起点 + 窗口内位置）减去同一时刻的 ASR 位置。其余情况为 null。
     */
    fun absoluteTimeAtAsrZeroUs(
        state: Media3AsrPlaybackPositionState,
        positions: Media3PlaybackPositions,
    ): Long? {
        if (!state.isLive || state.windowStartTimeMs == C.TIME_UNSET || state.currentPositionMs == C.TIME_UNSET) {
            return null
        }
        return (state.windowStartTimeMs + state.currentPositionMs - positions.asrPositionMs) * 1_000L
    }

    private fun usesPeriodPosition(state: Media3AsrPlaybackPositionState): Boolean =
        state.isLive &&
            state.isHls &&
            state.currentLiveOffsetMs == C.TIME_UNSET &&
            state.currentPositionMs != C.TIME_UNSET &&
            state.positionInFirstPeriodMs != null
}
