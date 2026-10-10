package com.github.mytv.android.ui.screensold.videoplayercontroller.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import com.github.mytv.android.ui.screensold.main.components.normalizeEpochPlayerPosition
import com.github.mytv.android.ui.screensold.main.components.reloadPlaybackControllerPosition
import com.github.mytv.android.ui.screensold.main.components.resolveReloadEpochAnchor

class VideoPlayerControllerPositionMappingTest {
    @Test
    fun pausedVirtualPlaybackUsesCapturedEpochPosition() {
        val playbackStartAt = 1_700_000_000_000L
        val pausedPosition = playbackStartAt + 30_000L

        val position = reloadPlaybackControllerPosition(
            playbackStartAt = playbackStartAt,
            isVirtualPlayback = true,
            reloadStartAt = -1L,
            playerPosition = 30_000L,
            isPlaying = false,
            pausedVirtualPosition = pausedPosition,
            pausedVirtualPlayerPosition = 30_000L,
            now = playbackStartAt + 60_000L,
        )

        assertEquals(pausedPosition, position)
        assertTrue(position - playbackStartAt > 1L)
    }

    @Test
    fun pausedVirtualPlaybackMapsRelativePlayerPositionWithoutSnapshot() {
        val playbackStartAt = 1_700_000_000_000L

        assertEquals(
            playbackStartAt + 30_000L,
            reloadPlaybackControllerPosition(
                playbackStartAt = playbackStartAt,
                isVirtualPlayback = true,
                reloadStartAt = -1L,
                playerPosition = 30_000L,
                isPlaying = false,
                pausedVirtualPosition = -1L,
                pausedVirtualPlayerPosition = -1L,
                now = playbackStartAt + 60_000L,
            ),
        )
    }

    @Test
    fun pausedVirtualPlaybackKeepsEpochPlayerPositionWithoutSnapshot() {
        val playbackStartAt = 1_700_000_000_000L
        val epochPosition = playbackStartAt + 30_000L

        assertEquals(
            epochPosition,
            reloadPlaybackControllerPosition(
                playbackStartAt = playbackStartAt,
                isVirtualPlayback = true,
                reloadStartAt = -1L,
                playerPosition = epochPosition,
                isPlaying = false,
                pausedVirtualPosition = -1L,
                pausedVirtualPlayerPosition = -1L,
                now = playbackStartAt + 60_000L,
            ),
        )
    }

    @Test
    fun initialVirtualLivePlaybackWithoutAnchorUsesNow() {
        val playbackStartAt = 1_700_000_000_000L
        val now = playbackStartAt + 60_000L

        assertEquals(
            now,
            reloadPlaybackControllerPosition(
                playbackStartAt = playbackStartAt,
                isVirtualPlayback = true,
                reloadStartAt = -1L,
                playerPosition = 30_000L,
                isPlaying = true,
                pausedVirtualPosition = -1L,
                pausedVirtualPlayerPosition = -1L,
                now = now,
            ),
        )
    }

    @Test
    fun resumedVirtualPlaybackWithRelativePositionUsesMediaIncrement() {
        val playbackStartAt = 1_700_000_000_000L
        val pausedPosition = playbackStartAt + 20_000L

        assertEquals(
            pausedPosition + 10_000L,
            reloadPlaybackControllerPosition(
                playbackStartAt = playbackStartAt,
                isVirtualPlayback = true,
                reloadStartAt = -1L,
                playerPosition = 40_000L,
                isPlaying = true,
                pausedVirtualPosition = pausedPosition,
                pausedVirtualPlayerPosition = 30_000L,
                now = playbackStartAt + 60_000L,
            ),
        )
    }

    @Test
    fun resumedVirtualPlaybackWithEpochPositionUsesMediaIncrement() {
        val playbackStartAt = 1_700_000_000_000L
        val pausedPosition = playbackStartAt + 20_000L
        val pausedPlayerPosition = playbackStartAt + 30_000L

        assertEquals(
            pausedPosition + 10_000L,
            reloadPlaybackControllerPosition(
                playbackStartAt = playbackStartAt,
                isVirtualPlayback = true,
                reloadStartAt = -1L,
                playerPosition = pausedPlayerPosition + 10_000L,
                isPlaying = true,
                pausedVirtualPosition = pausedPosition,
                pausedVirtualPlayerPosition = pausedPlayerPosition,
                now = playbackStartAt + 60_000L,
            ),
        )
    }

    @Test
    fun reloadStartPositionTakesPriorityForVirtualPlayback() {
        val reloadStartAt = 1_700_000_000_000L

        assertEquals(
            reloadStartAt + 30_000L,
            reloadPlaybackControllerPosition(
                playbackStartAt = reloadStartAt - 60_000L,
                isVirtualPlayback = true,
                reloadStartAt = reloadStartAt,
                playerPosition = 30_000L,
                isPlaying = false,
                pausedVirtualPosition = reloadStartAt + 20_000L,
                pausedVirtualPlayerPosition = 20_000L,
                now = reloadStartAt + 60_000L,
            ),
        )
    }

    @Test
    fun finitePlaybackKeepsRelativePositionMapping() {
        val playbackStartAt = 1_700_000_000_000L

        assertEquals(
            playbackStartAt + 30_000L,
            reloadPlaybackControllerPosition(
                playbackStartAt = playbackStartAt,
                isVirtualPlayback = false,
                reloadStartAt = -1L,
                playerPosition = 30_000L,
                isPlaying = false,
                pausedVirtualPosition = -1L,
                pausedVirtualPlayerPosition = -1L,
                now = playbackStartAt + 60_000L,
            ),
        )
    }

    @Test
    fun dynamicLatestTimeAdvancesWhileSliderEndStaysFrozen() {
        val displayPosition = 1_700_000_030_000L
        val frozenSliderEnd = 1_700_000_060_000L
        val latestEnd = frozenSliderEnd + 10_000L

        val bounds = resolveControllerSliderBounds(
            displayPosition = displayPosition,
            latestEnd = latestEnd,
            sliderEnd = frozenSliderEnd,
            isDynamicDuration = true,
        )

        assertEquals(latestEnd, bounds.latestEnd)
        assertEquals(frozenSliderEnd, bounds.sliderEnd)
    }

    @Test
    fun dynamicSliderEndFollowsLatestTimeAfterPlaybackResumes() {
        val latestEnd = 1_700_000_070_000L

        val bounds = resolveControllerSliderBounds(
            displayPosition = 1_700_000_030_000L,
            latestEnd = latestEnd,
            sliderEnd = latestEnd,
            isDynamicDuration = true,
        )

        assertEquals(latestEnd, bounds.latestEnd)
        assertEquals(latestEnd, bounds.sliderEnd)
    }

    @Test
    fun activeSeekExtendsFrozenSliderRangeToTarget() {
        val seekTarget = 1_700_000_065_000L

        val bounds = resolveControllerSliderBounds(
            displayPosition = seekTarget,
            latestEnd = 1_700_000_070_000L,
            sliderEnd = 1_700_000_060_000L,
            isDynamicDuration = true,
        )

        assertEquals(seekTarget, bounds.sliderEnd)
    }

    @Test
    fun finiteDurationUsesProgrammeEndForTextAndSlider() {
        val programmeEnd = 1_700_000_060_000L

        val bounds = resolveControllerSliderBounds(
            displayPosition = 1_700_000_030_000L,
            latestEnd = programmeEnd,
            sliderEnd = 0L,
            isDynamicDuration = false,
        )

        assertEquals(programmeEnd, bounds.latestEnd)
        assertEquals(programmeEnd, bounds.sliderEnd)
    }

    @Test
    fun epochPlayerPositionIsConvertedToElapsedOnFiniteReplay() {
        val playbackStartAt = 1_790_553_600_000L
        val epochAnchorMs = 1_790_579_500_000L

        assertEquals(
            playbackStartAt + 30_000L,
            reloadPlaybackControllerPosition(
                playbackStartAt = playbackStartAt,
                isVirtualPlayback = false,
                reloadStartAt = -1L,
                playerPosition = epochAnchorMs + 30_000L,
                isPlaying = true,
                pausedVirtualPosition = -1L,
                pausedVirtualPlayerPosition = -1L,
                now = epochAnchorMs + 60_000L,
                epochAnchorMs = epochAnchorMs,
            ),
        )
    }

    @Test
    fun reloadStartAtAlsoUsesEpochElapsed() {
        val playbackStartAt = 1_790_553_600_000L
        val seekTarget = 1_790_560_000_000L
        val epochAnchorMs = 1_790_579_500_000L

        assertEquals(
            seekTarget + 20_000L,
            reloadPlaybackControllerPosition(
                playbackStartAt = playbackStartAt,
                isVirtualPlayback = false,
                reloadStartAt = seekTarget,
                playerPosition = epochAnchorMs + 20_000L,
                isPlaying = true,
                pausedVirtualPosition = -1L,
                pausedVirtualPlayerPosition = -1L,
                now = epochAnchorMs + 60_000L,
                epochAnchorMs = epochAnchorMs,
            ),
        )
    }

    @Test
    fun virtualReloadStartAlsoUsesEpochElapsed() {
        val reloadStartAt = 1_790_553_600_000L
        val epochAnchorMs = 1_790_579_500_000L

        assertEquals(
            reloadStartAt + 15_000L,
            reloadPlaybackControllerPosition(
                playbackStartAt = reloadStartAt - 172_800_000L,
                isVirtualPlayback = true,
                reloadStartAt = reloadStartAt,
                playerPosition = epochAnchorMs + 15_000L,
                isPlaying = true,
                pausedVirtualPosition = -1L,
                pausedVirtualPlayerPosition = -1L,
                now = epochAnchorMs + 60_000L,
                epochAnchorMs = epochAnchorMs,
            ),
        )
    }

    @Test
    fun timeShiftedPastPositionIsNotAddedTwice() {
        // 回归：直播型动态流播放中播放器位置是 epoch 毫秒，直接与节目起点相加会得到
        // 约两倍 epoch 的巨值，导致进度条钉在最右、位置与总长显示同一个值。
        val playbackStartAt = 1_790_553_600_000L
        val epochAnchorMs = 1_790_579_500_000L
        val playerPosition = epochAnchorMs + 5_000L

        val position = reloadPlaybackControllerPosition(
            playbackStartAt = playbackStartAt,
            isVirtualPlayback = false,
            reloadStartAt = -1L,
            playerPosition = playerPosition,
            isPlaying = true,
            pausedVirtualPosition = -1L,
            pausedVirtualPlayerPosition = -1L,
            now = epochAnchorMs + 60_000L,
            epochAnchorMs = epochAnchorMs,
        )

        assertEquals(playbackStartAt + 5_000L, position)
        assertTrue(position < playbackStartAt + 900_000L)
    }

    @Test
    fun relativePlayerPositionIgnoresEpochAnchor() {
        val playbackStartAt = 1_790_553_600_000L
        val epochAnchorMs = 1_790_579_500_000L

        assertEquals(
            playbackStartAt + 30_000L,
            reloadPlaybackControllerPosition(
                playbackStartAt = playbackStartAt,
                isVirtualPlayback = false,
                reloadStartAt = -1L,
                playerPosition = 30_000L,
                isPlaying = false,
                pausedVirtualPosition = -1L,
                pausedVirtualPlayerPosition = -1L,
                now = epochAnchorMs + 60_000L,
                epochAnchorMs = epochAnchorMs,
            ),
        )
    }

    @Test
    fun elapsedBelowAnchorClampsToZero() {
        val playbackStartAt = 1_790_553_600_000L
        val epochAnchorMs = 1_790_579_500_000L

        assertEquals(
            playbackStartAt,
            reloadPlaybackControllerPosition(
                playbackStartAt = playbackStartAt,
                isVirtualPlayback = false,
                reloadStartAt = -1L,
                playerPosition = epochAnchorMs - 5_000L,
                isPlaying = true,
                pausedVirtualPosition = -1L,
                pausedVirtualPlayerPosition = -1L,
                now = epochAnchorMs + 60_000L,
                epochAnchorMs = epochAnchorMs,
            ),
        )
    }

    @Test
    fun reloadAnchorPrefersPlayingEpochPosition() {
        assertEquals(
            1_790_579_500_000L,
            resolveReloadEpochAnchor(
                playerPosition = 1_790_579_500_000L,
                isPlaying = true,
                wallClockMs = 1_790_579_600_000L,
            ),
        )
    }

    @Test
    fun reloadAnchorFallsBackToWallClockWhenPaused() {
        assertEquals(
            1_790_579_600_000L,
            resolveReloadEpochAnchor(
                playerPosition = 1_790_579_500_000L,
                isPlaying = false,
                wallClockMs = 1_790_579_600_000L,
            ),
        )
    }

    @Test
    fun reloadAnchorFallsBackToWallClockForRelativePosition() {
        assertEquals(
            1_790_579_600_000L,
            resolveReloadEpochAnchor(
                playerPosition = 30_000L,
                isPlaying = true,
                wallClockMs = 1_790_579_600_000L,
            ),
        )
    }

    @Test
    fun normalizeEpochPlayerPositionConvertsEpochScaleOnly() {
        val epochAnchorMs = 1_790_579_500_000L

        assertEquals(
            30_000L,
            normalizeEpochPlayerPosition(epochAnchorMs + 30_000L, epochAnchorMs),
        )
        assertEquals(30_000L, normalizeEpochPlayerPosition(30_000L, epochAnchorMs))
        assertEquals(
            epochAnchorMs + 30_000L,
            normalizeEpochPlayerPosition(epochAnchorMs + 30_000L, -1L),
        )
    }
}
