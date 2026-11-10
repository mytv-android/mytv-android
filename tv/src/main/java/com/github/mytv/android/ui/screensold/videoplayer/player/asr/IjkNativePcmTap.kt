package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.util.concurrent.atomic.AtomicBoolean

/**
 * AudioTap fed by IJK's native PCM callback.
 *
 * Native ffmpeg/ijk hook (see plan §6.5) resamples decoded audio to
 * 16 kHz / mono / s16le and invokes [onFrame] roughly every 50 ms via
 * [tv.danmaku.ijk.media.player.IjkMediaPlayer.OnNativeAudioFrameListener].
 *
 * 原生侧给的 PTS 是码流原始 PTS（微秒），并不是 `getCurrentPosition() * 1000` 的时钟：
 * 后者还减去了 ic->start_time。调用方须先经 ijkNativePcmPtsToPositionUs 换算再传给 [onFrame]，
 * 这里收到的 PTS 视为已在播放位置时钟上。
 *
 * On HLS / live streams ijk demux + audio_thread typically runs ahead of
 * the audio output by 5–30 s — that lead becomes the head start for ASR
 * to finish before the player reaches the corresponding position.
 *
 * Backpressure: if the ASR pipeline can't keep up, drop the oldest frame
 * rather than blocking the native audio thread.
 */
class IjkNativePcmTap : AudioTap {
    private val _frames = MutableSharedFlow<AudioFrame>(
        replay = 0,
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    override val frames: SharedFlow<AudioFrame> = _frames.asSharedFlow()

    /** Invoked once for the first non-empty frame after each [start]. */
    @Volatile var onFirstFrame: ((Long) -> Unit)? = null
    private val awaitingFirstFrame = AtomicBoolean(true)
    private val closed = AtomicBoolean(false)

    override fun start() {
        closed.set(false)
        awaitingFirstFrame.set(true)
    }

    override fun close() {
        closed.set(true)
        onFirstFrame = null
        awaitingFirstFrame.set(true)
    }

    /**
     * Called from the IJK native audio thread (~20 Hz).
     *
     * Must return immediately — no I/O, no allocations beyond the
     * SharedFlow's internal book-keeping. The contract with the JNI side
     * is "fast and non-throwing".
     */
    fun onFrame(pcm: ByteArray, ptsUs: Long) {
        if (closed.get() || pcm.isEmpty()) return
        val firstFrameCallback = if (awaitingFirstFrame.compareAndSet(true, false)) {
            onFirstFrame
        } else null
        _frames.tryEmit(
            AudioFrame(
                data = pcm,
                sampleRate = 16_000,
                channelCount = 1,
                ptsUs = ptsUs,
            )
        )
        firstFrameCallback?.invoke(ptsUs)
    }
}
