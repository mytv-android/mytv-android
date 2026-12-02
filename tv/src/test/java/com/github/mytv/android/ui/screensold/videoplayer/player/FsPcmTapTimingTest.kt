package com.github.mytv.android.ui.screensold.videoplayer.player

import org.junit.Assert.assertEquals
import org.junit.Test

class FsPcmTapTimingTest {
    @Test
    fun aoutLatencyIsTwiceTheDoubledMinimumBuffer() {
        // 48 kHz 立体声 16 位每秒 192000 字节：最小缓冲 7680 字节，FS 开 2 倍（15360），时钟按 2 倍再扣 = 160 ms
        assertEquals(160_000L, fsAoutLatencyUs(minBufferBytes = 7_680, sampleRate = 48_000, channels = 2))
        assertEquals(320_000L, fsAoutLatencyUs(minBufferBytes = 7_680, sampleRate = 48_000, channels = 1))
    }

    @Test
    fun aoutLatencyIsZeroWhenUnknown() {
        // getMinBufferSize 出错返回负值
        assertEquals(0L, fsAoutLatencyUs(minBufferBytes = -2, sampleRate = 48_000, channels = 2))
        assertEquals(0L, fsAoutLatencyUs(minBufferBytes = 7_680, sampleRate = 0, channels = 2))
        assertEquals(0L, fsAoutLatencyUs(minBufferBytes = 7_680, sampleRate = 48_000, channels = 0))
    }

    @Test
    fun windowIsStampedAtItsFirstFramesPresentationTime() {
        // 一窗 2048 字节 = 1024 个 16 位样本 = 立体声 512 帧，48 kHz 下 10666 µs；
        // 最后一帧在「听到的位置 + 输出延迟」播出，第一帧往前一窗
        assertEquals(
            10_000_000L + 160_000L - 10_666L,
            fsPcmTapPresentationUs(
                positionUs = 10_000_000L,
                latencyUs = 160_000L,
                sampleCount = 1_024,
                sampleRate = 48_000,
                channels = 2,
            ),
        )
        // 延迟还没算出来（0）时退回旧口径附近：只差一窗时长
        assertEquals(
            10_000_000L - 10_666L,
            fsPcmTapPresentationUs(10_000_000L, 0L, 1_024, 48_000, 2),
        )
        // 格式不明不减窗长
        assertEquals(10_160_000L, fsPcmTapPresentationUs(10_000_000L, 160_000L, 1_024, 0, 2))
    }

    @Test
    fun autoMaxBufferIsTenSecondsOfBitrateClampedTo5To50MiB() {
        val mib = 1024L * 1024L
        assertEquals(10_000_000L, fsAutoMaxBufferBytes(8_000_000L))
        assertEquals(5 * mib, fsAutoMaxBufferBytes(1_000_000L))
        assertEquals(50 * mib, fsAutoMaxBufferBytes(100_000_000L))
    }
}
