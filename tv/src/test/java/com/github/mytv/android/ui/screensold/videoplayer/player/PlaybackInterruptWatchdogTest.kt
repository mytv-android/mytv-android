package com.github.mytv.android.ui.screensold.videoplayer.player

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackInterruptWatchdogTest {

    @Test
    fun notPlayingCancelsWatchdog() {
        assertEquals(
            PlaybackInterruptWatchdogAction.CANCEL,
            nextPlaybackInterruptWatchdogAction(isPlaying = false, positionChanged = true),
        )
    }

    @Test
    fun bufferingOrRetryingCancelsWatchdog() {
        assertEquals(
            PlaybackInterruptWatchdogAction.CANCEL,
            nextPlaybackInterruptWatchdogAction(
                isPlaying = true,
                positionChanged = true,
                isBuffering = true,
            ),
        )
        assertEquals(
            PlaybackInterruptWatchdogAction.CANCEL,
            nextPlaybackInterruptWatchdogAction(
                isPlaying = true,
                positionChanged = true,
                isRetrying = true,
            ),
        )
    }

    @Test
    fun positionAndVideoBothProgressingRestartsWatchdog() {
        assertEquals(
            PlaybackInterruptWatchdogAction.RESTART,
            nextPlaybackInterruptWatchdogAction(
                isPlaying = true,
                positionChanged = true,
                videoProgress = true,
            ),
        )
    }

    /** 画面冻结但音频继续：位置在走却不出帧，必须保留看门狗而不是无限重置。 */
    @Test
    fun frozenPictureWithAdvancingPositionKeepsWatchdog() {
        assertEquals(
            PlaybackInterruptWatchdogAction.KEEP,
            nextPlaybackInterruptWatchdogAction(
                isPlaying = true,
                positionChanged = true,
                videoProgress = false,
            ),
        )
    }

    @Test
    fun stalledPositionKeepsWatchdog() {
        assertEquals(
            PlaybackInterruptWatchdogAction.KEEP,
            nextPlaybackInterruptWatchdogAction(
                isPlaying = true,
                positionChanged = false,
                videoProgress = true,
            ),
        )
    }

    /** 不上报渲染帧的内核（纯音频、隧道解码、IJK/VLC）沿用只看位置的老逻辑。 */
    @Test
    fun videoProgressDefaultsToPositionOnlyBehaviour() {
        assertEquals(
            PlaybackInterruptWatchdogAction.RESTART,
            nextPlaybackInterruptWatchdogAction(isPlaying = true, positionChanged = true),
        )
    }
}
