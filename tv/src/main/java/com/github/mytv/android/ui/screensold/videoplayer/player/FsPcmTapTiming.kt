package com.github.mytv.android.ui.screensold.videoplayer.player

/*
 * FSPlayer 输出端采样回调的时间口径与缓冲上限（纯函数，单测覆盖）。
 *
 * 采样回调在 sdl_audio_callback 里交出样本：aout 线程每次要 256 字节，回调攒满 2048 字节一窗才交，交出时这一窗
 * 最后一帧刚写进去，随后写进 AudioTrack，要过输出延迟才播出。FS 的音频时钟（getCurrentPosition）按它自己的口径
 * 扣掉了这段延迟：ff_ffplay audio_open 里 `SDL_AoutSetDefaultLatencySeconds(2 × spec.size / bytes_per_sec)`，
 * spec.size = AudioTrack.getMinBufferSize × 2（倍速余量 AUDIOTRACK_PLAYBACK_MAXSPEED）；Android 的 aout 没有
 * 实测延迟接口（func_get_latency_seconds 为空），Java 层也没暴露这个值，只能按同一口径复算。
 */

private const val MIB = 1024L * 1024L

/** FS 音频时钟扣掉的输出延迟（微秒）：2 × (2 × 最小缓冲) ÷ 每秒字节（16 位交错）；取不到为 0 */
internal fun fsAoutLatencyUs(minBufferBytes: Int, sampleRate: Int, channels: Int): Long {
    if (minBufferBytes <= 0 || sampleRate <= 0 || channels <= 0) return 0L
    return 4L * minBufferBytes * 1_000_000L / (sampleRate.toLong() * channels * 2)
}

/**
 * 一窗输出端样本第一帧的呈现时间（微秒），和播放位置同一时间轴：此刻的播放位置（已扣掉输出延迟，
 * 就是此刻听到的那一点）加回输出延迟，是这一窗最后一帧播出的位置，再减去这一窗自身的时长。
 */
internal fun fsPcmTapPresentationUs(
    positionUs: Long,
    latencyUs: Long,
    sampleCount: Int,
    sampleRate: Int,
    channels: Int,
): Long {
    if (sampleRate <= 0 || channels <= 0) return positionUs + latencyUs
    val durationUs = sampleCount.toLong() / channels * 1_000_000L / sampleRate
    return positionUs + latencyUs - durationUs
}

/** 没设 max-buffer-size 时 FS 自动定的包队列字节上限（auto_decide_buffer_size）：10 秒码率，夹在 5–50 MB */
internal fun fsAutoMaxBufferBytes(bitrateBps: Long): Long =
    (bitrateBps / 8 * 10).coerceIn(5 * MIB, 50 * MIB)
