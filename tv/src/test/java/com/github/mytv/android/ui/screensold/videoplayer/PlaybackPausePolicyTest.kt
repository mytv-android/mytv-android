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
import com.github.mytv.core.data.entities.channel.ChannelLine
import java.util.concurrent.atomic.AtomicInteger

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

    /**
     * 去设置页（ON_STOP 只 pause）之后内核才补发「进缓冲」：这条事件以前被
     * triggerError 的 playbackAllowed 守卫整条跳过，起播超时定时器因此留在后台继续跑，
     * 回前台它才到点，误报一次 ERROR_LOAD_TIMEOUT。
     */
    @Test
    fun backgroundedBufferingStillCancelsLoadTimeout() {
        val player = RecordingVideoPlayer(testLoadTimeoutMs = 100)
        val state = VideoPlayerState(player, CoroutineScope(Dispatchers.Unconfined))
        state.initialize()

        val errors = AtomicInteger()
        state.onError { errors.incrementAndGet() }

        state.prepare(ChannelLine(name = "cctv1"))
        // 起播：定时器已武装
        player.prepared()
        // 离开播放页：pauseForLifecycle 把 playbackAllowed 置 false，但不取消定时器
        player.playbackAllowed = { false }
        // 内核此刻才补发「进缓冲」
        player.emitError(null)
        // 从设置页回来
        player.playbackAllowed = { true }

        Thread.sleep(500)
        assertEquals(0, errors.get())
        state.release()
    }

    /** 对照组：真的没人取消定时器时它必须到点，否则上面那条会假绿 */
    @Test
    fun uncancelledLoadTimeoutStillFires() {
        val player = RecordingVideoPlayer(testLoadTimeoutMs = 100)
        val state = VideoPlayerState(player, CoroutineScope(Dispatchers.Unconfined))
        state.initialize()

        val errors = AtomicInteger()
        state.onError { errors.incrementAndGet() }

        state.prepare(ChannelLine(name = "cctv1"))
        player.prepared()

        Thread.sleep(500)
        assertEquals(1, errors.get())
        state.release()
    }

    private class RecordingVideoPlayer(
        private val testLoadTimeoutMs: Long = 10_000L,
    ) : VideoPlayer(CoroutineScope(Dispatchers.Unconfined)) {
        var pauseCalls = 0
        var playCalls = 0

        override val loadTimeoutMs: Long get() = testLoadTimeoutMs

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

        /** 内核在 ExoPlayer.prepare() 之后调用：武装起播超时定时器 */
        fun prepared() = triggerPrepared()

        /** 模拟内核补发的播放器事件；null 即「进缓冲」 */
        fun emitError(error: VideoPlayer.PlaybackException?) = triggerError(error)
    }
}
