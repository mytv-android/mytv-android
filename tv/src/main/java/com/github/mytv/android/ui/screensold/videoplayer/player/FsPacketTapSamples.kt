package com.github.mytv.android.ui.screensold.videoplayer.player

import java.nio.ByteBuffer
import java.nio.ByteOrder

/*
 * FS 包级旁路（原生选项 asr-packet-tap）帧的约定。
 *
 * 原生旁路复用输出端的采样回调（OnAudioSamplesListener，AAR 原样透传）送帧：声道数填标记值
 * [FS_PACKET_TAP_CHANNELS]、采样率 16000；前 [FS_PACKET_TAP_PTS_WORDS] 个 short 是 64 位 PTS 微秒
 * （小端 16 位字，低位字在前），已在 getCurrentPosition 的位置时钟上，其后是 16 kHz 单声道 s16 样本。
 * 与 ff_ffplay.c 的 FS_ASR_PACKET_TAP_CHANNELS / ASR_TAP_PTS_WORDS 保持一致。
 */

/** 包级旁路帧的声道数标记（"ASR1"），真实声道数不会是这个值 */
internal const val FS_PACKET_TAP_CHANNELS = 0x41535231

/** 帧头：64 位 PTS 拆成 4 个 16 位字 */
internal const val FS_PACKET_TAP_PTS_WORDS = 4

/** 帧头里的 PTS（微秒），可为负 */
internal fun fsPacketTapPtsUs(samples: ShortArray): Long {
    var ptsUs = 0L
    for (i in 0 until FS_PACKET_TAP_PTS_WORDS) {
        ptsUs = ptsUs or ((samples[i].toLong() and 0xFFFFL) shl (16 * i))
    }
    return ptsUs
}

/** 帧头之后的样本转成小端 s16 字节（与 IJK 旁路帧、AudioFrame 同一格式） */
internal fun fsPacketTapPcm(samples: ShortArray): ByteArray {
    val count = samples.size - FS_PACKET_TAP_PTS_WORDS
    val pcm = ByteArray(count * 2)
    ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        .put(samples, FS_PACKET_TAP_PTS_WORDS, count)
    return pcm
}

/**
 * 采样回调分流：声道数是 [FS_PACKET_TAP_CHANNELS] 的是包级旁路帧，返回 true，解出 PCM 与 PTS 放进
 * [receiver]（为 null 时不解，丢掉；采样率不是 16 kHz 或没有样本也丢掉）；其他回调返回 false，
 * 调用方照旧当输出端 PCM 处理。旁路帧无论能否解出都不能落到输出端那边。在原生线程上调用，只入队、不阻塞。
 */
internal fun dispatchFsPacketTapSamples(
    samples: ShortArray,
    sampleRate: Int,
    channels: Int,
    receiver: IjkPacketTapFrameBuffer?,
): Boolean {
    if (channels != FS_PACKET_TAP_CHANNELS) return false
    if (receiver == null ||
        sampleRate != IJK_PACKET_TAP_SAMPLE_RATE ||
        samples.size <= FS_PACKET_TAP_PTS_WORDS
    ) {
        return true
    }
    receiver.offer(fsPacketTapPcm(samples), fsPacketTapPtsUs(samples))
    return true
}
