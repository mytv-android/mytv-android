package top.yogiczy.mytv.tv.ui.screensold.videoplayercontroller.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import top.yogiczy.mytv.tv.ui.screensold.main.components.reloadPlaybackControllerPosition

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
}
