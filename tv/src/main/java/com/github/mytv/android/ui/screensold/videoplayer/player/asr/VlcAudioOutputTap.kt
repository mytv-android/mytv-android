package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * VLC audio PCM tap.
 *
 * libVLC Android 3.x does NOT expose a public PCM callback API.
 * AudioPlaybackCaptureConfiguration would require a MediaProjection
 * (user permission via Activity), which is not practical for a TV remote UX.
 *
 * This implementation is therefore a no-op placeholder that keeps the AudioTap
 * contract so the rest of the pipeline stays wired. When libVLC 4.x bindings
 * ship (or a forked .so adds a JNI hook), wire the actual PCM callback into
 * [onPcm] and the AsrPipeline will start producing subtitles automatically.
 */
class VlcAudioOutputTap : AudioTap {
    private val _frames = MutableSharedFlow<AudioFrame>(extraBufferCapacity = 64)
    override val frames: SharedFlow<AudioFrame> = _frames.asSharedFlow()

    override fun start() {}
    override fun close() {}

    /**
     * Forward a decoded PCM chunk into the pipeline.
     *
     * @param pcm s16le bytes
     * @param sampleRate Hz
     * @param channelCount channels
     * @param ptsUs presentation timestamp in microseconds, on the same
     *              clock as `mediaPlayer.time * 1000`
     */
    fun onPcm(pcm: ByteArray, sampleRate: Int, channelCount: Int, ptsUs: Long) {
        _frames.tryEmit(
            AudioFrame(
                data = pcm,
                sampleRate = sampleRate,
                channelCount = channelCount,
                ptsUs = ptsUs,
            )
        )
    }
}
