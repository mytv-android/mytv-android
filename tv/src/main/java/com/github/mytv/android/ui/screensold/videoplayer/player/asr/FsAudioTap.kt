package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * AudioTap fed by FSPlayer's decoded PCM callback.
 *
 * The native side hands over s16 windows of about 10–20 ms on the audio
 * decode thread. There is no PTS in the callback, so the caller derives the
 * media-time position from the playback clock plus the cached (decode-ahead)
 * duration. Frames are dropped under backpressure instead of blocking the
 * native audio thread.
 */
class FsAudioTap : AudioTap {
    private val _frames = MutableSharedFlow<AudioFrame>(
        replay = 0,
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    override val frames: SharedFlow<AudioFrame> = _frames.asSharedFlow()

    private val closed = AtomicBoolean(false)

    override fun start() {
        closed.set(false)
    }

    override fun close() {
        closed.set(true)
    }

    /** Called from the native audio thread: no I/O, no locks, no exceptions. */
    fun onFrame(samples: ShortArray, sampleRate: Int, channels: Int, ptsUs: Long) {
        if (closed.get() || samples.isEmpty() || sampleRate <= 0 || channels <= 0) return
        val bytes = ByteArray(samples.size * 2)
        var index = 0
        for (sample in samples) {
            val value = sample.toInt()
            bytes[index++] = (value and 0xff).toByte()
            bytes[index++] = ((value shr 8) and 0xff).toByte()
        }
        _frames.tryEmit(AudioFrame(bytes, sampleRate, channels, ptsUs))
    }
}
