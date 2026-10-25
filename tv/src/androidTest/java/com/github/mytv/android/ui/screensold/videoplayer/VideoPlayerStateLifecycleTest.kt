package com.github.mytv.android.ui.screensold.videoplayer

import com.github.mytv.android.ui.screensold.videoplayer.player.VideoPlayer
import com.github.mytv.core.data.entities.channel.ChannelLine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoPlayerStateLifecycleTest {
    @Test
    fun removedSubscriptionsNeverAccumulate() {
        val player = RecordingPlayer()
        val state = VideoPlayerState(player, CoroutineScope(Dispatchers.Unconfined))
        state.initialize()
        var ready = 0
        var errors = 0
        var buffering = 0
        repeat(100) {
            val readyListener: () -> Unit = { ready++ }
            val errorListener: () -> Unit = { errors++ }
            val bufferingListener: (Boolean) -> Unit = { buffering++ }
            state.onReady(readyListener)
            state.onError(errorListener)
            state.onIsBuffering(bufferingListener)
            state.removeOnReadyListener(readyListener)
            state.removeOnErrorListener(errorListener)
            state.removeOnIsBufferingListener(bufferingListener)
        }
        state.onReady { ready++ }
        state.onError { errors++ }
        state.onIsBuffering { buffering++ }
        player.ready()
        state.triggerError("test")
        state.isBuffering = true
        player.buffering(false)
        assertEquals(1, ready)
        assertEquals(1, errors)
        assertEquals(1, buffering)
        state.release()
    }

    @Test
    fun hiddenPreviewDefersLatestTargetAndDoesNotPlayUntilVisible() {
        val player = RecordingPlayer()
        val state = VideoPlayerState(player, CoroutineScope(Dispatchers.Unconfined))
        state.setForegroundPlaybackAllowed(false)
        state.prepare(ChannelLine(name = "first"))
        state.prepare(ChannelLine(name = "latest"))
        state.play()
        state.resumeAfterLifecycle()
        assertTrue(player.prepared.isEmpty())
        assertEquals(0, player.playCalls)
        assertFalse(player.playbackAllowed())
        state.setForegroundPlaybackAllowed(true)
        state.resumeAfterLifecycle()
        assertEquals(listOf("latest"), player.prepared)
        assertTrue(player.playbackAllowed())

        state.setForegroundPlaybackAllowed(false)
        assertEquals(2, player.stopCalls)
        assertEquals(2, player.pauseCalls)
        state.pause()
        state.setForegroundPlaybackAllowed(true)
        state.resumeAfterLifecycle()
        assertEquals(listOf("latest"), player.prepared)
        state.play()
        assertEquals(listOf("latest", "latest"), player.prepared)
        state.release()
    }

    @Test
    fun explicitStopDiscardsDeferredPreview() {
        val player = RecordingPlayer()
        val state = VideoPlayerState(player, CoroutineScope(Dispatchers.Unconfined))
        state.setForegroundPlaybackAllowed(false)
        state.prepare(ChannelLine(name = "discard"))
        state.stop()
        state.setForegroundPlaybackAllowed(true)
        state.resumeAfterLifecycle()
        assertTrue(player.prepared.isEmpty())
        state.release()
    }

    private class RecordingPlayer : VideoPlayer(CoroutineScope(Dispatchers.Unconfined)) {
        val prepared = mutableListOf<String?>()
        var playCalls = 0
        var pauseCalls = 0
        var stopCalls = 0
        override fun prepare(line: ChannelLine) { prepared += line.name }
        override fun play() { playCalls++ }
        override fun pause() { pauseCalls++ }
        override fun stop() { stopCalls++ }
        fun ready() = triggerReady()
        fun buffering(value: Boolean) = triggerBuffering(value)
        override fun seekTo(position: Long) = Unit
        override fun setVolume(volume: Float) = Unit
        override fun getVolume() = 1f
        override fun setSpeed(speed: Float) = Unit
        override fun getSpeed() = 1f
        override fun selectVideoTrack(track: Metadata.Video?) = Unit
        override fun selectAudioTrack(track: Metadata.Audio?) = Unit
        override fun selectSubtitleTrack(track: Metadata.Subtitle?) = Unit
        override fun setVideoSurfaceView(surfaceView: android.view.SurfaceView) = Unit
        override fun setVideoTextureView(textureView: android.view.TextureView) = Unit
        override fun setSubtitleSurfaceView(surfaceView: android.view.SurfaceView) = Unit
        override fun setSubtitleTextureView(textureView: android.view.TextureView) = Unit
        override fun setSurfaceFrameRate(frameRate: Float) = Unit
        override fun reattachSurface() = Unit
    }
}
