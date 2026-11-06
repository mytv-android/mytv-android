package com.github.mytv.android.ui.screensold.videoplayer

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import com.github.mytv.android.ui.screensold.videoplayer.player.PlaybackInterruptWatchdogAction
import com.github.mytv.android.ui.screensold.videoplayer.player.VideoPlayer
import com.github.mytv.android.ui.screensold.videoplayer.player.nextPlaybackInterruptWatchdogAction

class PlaybackPausePolicyTest {
    @Test
    fun userPauseSurvivesLifecycleResume() {
        assertFalse(shouldResumeAfterLifecycle(userPaused = true))
        assertTrue(shouldResumeAfterLifecycle(userPaused = false))
    }

    @Test
    fun lifecyclePauseDoesNotReplaceUserIntent() {
        val player = RecordingVideoPlayer()
        val state = VideoPlayerState(player, CoroutineScope(Dispatchers.Unconfined))

        state.pauseForLifecycle()
        assertFalse(state.userPaused)
        assertEquals(1, player.pauseCalls)

        state.pause()
        assertTrue(state.userPaused)
        assertEquals(2, player.pauseCalls)
    }

    /**
     * 后台期间必须挡住 play：IJK 在 prepare 中会丢弃 pause，内核就绪后 start-on-prepared
     * 自动起播，只有闸门能拦住它继续出声。
     */
    @Test
    fun lifecyclePauseBlocksPlayUntilForegroundAllowed() {
        val player = RecordingVideoPlayer()
        val state = VideoPlayerState(player, CoroutineScope(Dispatchers.Unconfined))

        state.play()
        assertEquals(1, player.playCalls)

        state.pauseForLifecycle()
        state.play()
        assertEquals(1, player.playCalls)

        state.setForegroundPlaybackAllowed(true)
        state.play()
        assertEquals(2, player.playCalls)
    }

    @Test
    fun pausedPositionUpdatesCancelInterruptReload() {
        assertEquals(
            PlaybackInterruptWatchdogAction.CANCEL,
            nextPlaybackInterruptWatchdogAction(
                isPlaying = false,
                positionChanged = true,
            ),
        )
        assertEquals(
            PlaybackInterruptWatchdogAction.KEEP,
            nextPlaybackInterruptWatchdogAction(
                isPlaying = true,
                positionChanged = false,
            ),
        )
    }

    @Test
    fun bufferingAndRetryingPositionUpdatesCancelInterruptReload() {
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
    fun stoppedOrEndedPositionCallbacksCancelInterruptReload() {
        assertEquals(
            PlaybackInterruptWatchdogAction.CANCEL,
            nextPlaybackInterruptWatchdogAction(
                isPlaying = false,
                positionChanged = true,
            ),
        )
    }

    private class RecordingVideoPlayer : VideoPlayer(CoroutineScope(Dispatchers.Unconfined)) {
        var pauseCalls = 0
        var playCalls = 0

        override fun play() { playCalls++ }
        override fun pause() { pauseCalls++ }
        override fun seekTo(position: Long) = Unit
        override fun setVolume(volume: Float) = Unit
        override fun getVolume(): Float = 1f
        override fun setSpeed(speed: Float) = Unit
        override fun getSpeed(): Float = 1f
        override fun selectVideoTrack(track: VideoPlayer.Metadata.Video?) = Unit
        override fun selectAudioTrack(track: VideoPlayer.Metadata.Audio?) = Unit
        override fun selectSubtitleTrack(track: VideoPlayer.Metadata.Subtitle?) = Unit
        override fun setVideoSurfaceView(surfaceView: android.view.SurfaceView) = Unit
        override fun setVideoTextureView(textureView: android.view.TextureView) = Unit
        override fun setSubtitleSurfaceView(surfaceView: android.view.SurfaceView) = Unit
        override fun setSubtitleTextureView(textureView: android.view.TextureView) = Unit
        override fun setSurfaceFrameRate(frameRate: Float) = Unit
        override fun reattachSurface() = Unit
    }
}
