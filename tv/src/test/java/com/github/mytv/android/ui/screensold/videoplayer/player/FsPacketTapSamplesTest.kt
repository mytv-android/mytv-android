package com.github.mytv.android.ui.screensold.videoplayer.player

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FsPacketTapSamplesTest {
    /** 按 ff_ffplay.c asr_tap_send_chunk 的写法组帧：4 个小端 16 位字的 PTS，后接样本 */
    private fun tagged(ptsUs: Long, samples: ShortArray = ShortArray(0)): ShortArray {
        val header = ShortArray(FS_PACKET_TAP_PTS_WORDS) { i -> ((ptsUs ushr (16 * i)) and 0xFFFFL).toShort() }
        return header + samples
    }

    @Test
    fun ptsWordsAreLittleEndianLowWordFirst() {
        val samples = shortArrayOf(0xCDEF.toShort(), 0x89AB.toShort(), 0x4567, 0x0123, 7)
        assertEquals(0x0123_4567_89AB_CDEFL, fsPacketTapPtsUs(samples))
    }

    @Test
    fun ptsRoundTripsNegativeAndLargeValues() {
        val values = listOf(
            0L,
            100_000L,
            32_767L,
            32_768L,
            65_535L,
            65_536L,
            -1L,
            -1_000_000L,
            1_234_567_890_123L,
            // 直播 TS 33 位时钟（2^33 / 90 kHz）换成微秒后的量级
            95_443_717_688L,
            Long.MAX_VALUE,
            Long.MIN_VALUE + 1,
        )
        for (value in values) {
            assertEquals("pts=$value", value, fsPacketTapPtsUs(tagged(value, shortArrayOf(1))))
        }
    }

    @Test
    fun pcmAfterHeaderIsLittleEndianS16() {
        val pcm = fsPacketTapPcm(tagged(0L, shortArrayOf(0x0102, -2, Short.MAX_VALUE, Short.MIN_VALUE)))
        assertArrayEquals(
            byteArrayOf(0x02, 0x01, 0xFE.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0x7F, 0x00, 0x80.toByte()),
            pcm,
        )
    }

    @Test
    fun outputStageCallbacksAreNotRouted() {
        val buffer = IjkPacketTapFrameBuffer()

        assertFalse(dispatchFsPacketTapSamples(ShortArray(1_024), 48_000, 2, buffer))
        // 输出端恰好是 16 kHz 单声道也不能当旁路帧
        assertFalse(dispatchFsPacketTapSamples(tagged(1_000_000L, ShortArray(1_600)), 16_000, 1, buffer))
        assertFalse(buffer.hasReceivedFrame)
        assertEquals(0L, buffer.bufferedDurationUs)
    }

    @Test
    fun taggedFrameGoesToPacketTapBufferWithItsPts() {
        val buffer = IjkPacketTapFrameBuffer()
        val samples = ShortArray(1_600) { it.toShort() }

        assertTrue(dispatchFsPacketTapSamples(tagged(5_000_000L, samples), 16_000, FS_PACKET_TAP_CHANNELS, buffer))
        assertTrue(buffer.hasReceivedFrame)
        // 1600 个样本 @16 kHz = 100 ms
        assertEquals(100_000L, buffer.bufferedDurationUs)

        val frame = buffer.take(positionUs = 5_000_000L, leadUs = 0L)
        assertNotNull(frame)
        assertEquals(5_000_000L, frame!!.ptsUs)
        assertEquals(16_000, frame.sampleRate)
        assertEquals(1, frame.channelCount)
        assertEquals(3_200, frame.data.size)
        assertEquals(1, frame.data[2].toInt())
    }

    @Test
    fun taggedFramesNeverFallThroughToOutputStage() {
        val buffer = IjkPacketTapFrameBuffer()

        // 还没挂缓冲（旧源 / 已改用其他来源）：吞掉
        assertTrue(dispatchFsPacketTapSamples(tagged(0L, ShortArray(1_600)), 16_000, FS_PACKET_TAP_CHANNELS, null))
        // 采样率不对、只有帧头：吞掉，不入队
        assertTrue(dispatchFsPacketTapSamples(tagged(0L, ShortArray(1_600)), 48_000, FS_PACKET_TAP_CHANNELS, buffer))
        assertTrue(dispatchFsPacketTapSamples(tagged(0L), 16_000, FS_PACKET_TAP_CHANNELS, buffer))
        assertTrue(dispatchFsPacketTapSamples(ShortArray(2), 16_000, FS_PACKET_TAP_CHANNELS, buffer))
        assertFalse(buffer.hasReceivedFrame)
        assertEquals(0L, buffer.bufferedDurationUs)
    }

    @Test
    fun channelsMarkerMatchesNativeConstant() {
        // ff_ffplay.c FS_ASR_PACKET_TAP_CHANNELS（"ASR1"）
        assertEquals(0x41535231, FS_PACKET_TAP_CHANNELS)
        assertEquals(16_000, IJK_PACKET_TAP_SAMPLE_RATE)
    }
}
