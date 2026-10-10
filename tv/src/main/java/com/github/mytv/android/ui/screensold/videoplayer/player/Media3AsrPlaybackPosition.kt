package com.github.mytv.android.ui.screensold.videoplayer.player

import androidx.media3.common.C

internal data class Media3AsrPlaybackPositionState(
    val currentPositionMs: Long,
    val currentLiveOffsetMs: Long,
    val isLive: Boolean,
    val isHls: Boolean,
    val positionInFirstPeriodMs: Long?,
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

    private fun usesPeriodPosition(state: Media3AsrPlaybackPositionState): Boolean =
        state.isLive &&
            state.isHls &&
            state.currentLiveOffsetMs == C.TIME_UNSET &&
            state.currentPositionMs != C.TIME_UNSET &&
            state.positionInFirstPeriodMs != null
}
