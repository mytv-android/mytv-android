package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import java.util.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [SidecarClockAligner] 纯逻辑测试：用固定种子的类语音信号（随机长短的音节包络调制白噪声）
 * 模拟同一段音频在旁路与可见侧被打上不同时间坐标，验证能求出已知偏移。
 * 偏移都取 10 ms 的整数倍，两侧包络逐 bin 一致，结果应精确相等。
 */
class SidecarClockAlignerTest {

    @Test
    fun `live negative offset is found when sidecar labels period time`() {
        // 旁路用周期坐标（2 小时起），可见侧从 12.34 s 处起播记为 0
        val content = speechLike(SECONDS, seed = 1L)
        val sidecarBaseUs = 7_200_000_000L
        val visibleBaseUs = -12_340_000L
        val aligner = SidecarClockAligner(leadTimeUs = 3_000_000L)
        aligner.setLive(true)

        pushSidecar(aligner, content, 0, 30, sidecarBaseUs)
        // 可见侧不足 8 s：不测
        pushVisible(aligner, content, 15, 22, visibleBaseUs)
        assertFalse(aligner.maybeRealign(0L))
        assertNull(aligner.offsetUs())

        pushVisible(aligner, content, 22, 25, visibleBaseUs)
        assertTrue(aligner.maybeRealign(1_000_000_000L))
        assertEquals(visibleBaseUs - sidecarBaseUs, aligner.offsetUs())
    }

    @Test
    fun `live positive offset is found`() {
        val content = speechLike(SECONDS, seed = 2L)
        val sidecarBaseUs = 0L
        val visibleBaseUs = 123_450_000L
        val aligner = SidecarClockAligner(leadTimeUs = 3_000_000L)
        aligner.setLive(true)

        pushSidecar(aligner, content, 0, 30, sidecarBaseUs)
        pushVisible(aligner, content, 10, 25, visibleBaseUs)

        assertTrue(aligner.maybeRealign(0L))
        assertEquals(123_450_000L, aligner.offsetUs())
    }

    @Test
    fun `offset is found when actual lead exceeds configured lead`() {
        // 配置提前量 3 s，旁路实际领先 15 s
        val content = speechLike(SECONDS, seed = 3L)
        val sidecarBaseUs = 3_600_000_000L
        val visibleBaseUs = -5_000_000L
        val aligner = SidecarClockAligner(leadTimeUs = 3_000_000L)
        aligner.setLive(true)

        pushSidecar(aligner, content, 0, 40, sidecarBaseUs)
        pushVisible(aligner, content, 10, 25, visibleBaseUs)

        assertTrue(aligner.maybeRealign(0L))
        assertEquals(visibleBaseUs - sidecarBaseUs, aligner.offsetUs())
    }

    @Test
    fun `visible 48k stereo samples align with 16k mono sidecar`() {
        val content = speechLike(SECONDS, seed = 4L)
        val sidecarBaseUs = 1_000_000_000L
        val visibleBaseUs = 37_420_000L
        val aligner = SidecarClockAligner(leadTimeUs = 3_000_000L)
        aligner.setLive(true)

        pushSidecar(aligner, content, 0, 30, sidecarBaseUs)
        pushVisible48kStereo(aligner, content, 10, 25, visibleBaseUs)

        assertTrue(aligner.maybeRealign(0L))
        assertEquals(visibleBaseUs - sidecarBaseUs, aligner.offsetUs())
    }

    @Test
    fun `silence never aligns`() {
        val silence = ShortArray(SECONDS * RATE)
        val aligner = SidecarClockAligner(leadTimeUs = 3_000_000L)
        aligner.setLive(true)

        pushSidecar(aligner, silence, 0, 30, 0L)
        pushVisible(aligner, silence, 10, 25, 0L)

        assertFalse(aligner.maybeRealign(0L))
        assertFalse(aligner.isAligned)
        assertNull(aligner.offsetUs())
    }

    @Test
    fun `periodic envelope is rejected as ambiguous`() {
        // 周期 500 ms 的脉冲：每个周期都同样相似，主峰与次峰几乎一样高
        val sidecar = FloatArray(3_000) { if (it % 50 < 20) 0.5f else 0.05f }
        val visible = sidecar.copyOfRange(1_000, 1_800)

        val peak = SidecarClockAligner.correlate(
            visible = visible,
            visibleStartBin = 1_000L,
            sidecar = sidecar,
            sidecarStartBin = 0L,
            expectedSidecarStartBin = null,
            maxDeviationBins = 0,
        )

        assertNotNull(peak)
        assertFalse(peak!!.isConfident)
    }

    @Test
    fun `large offset change needs two agreeing measurements`() {
        val content = speechLike(SECONDS, seed = 5L)
        val sidecarBaseUs = 500_000_000L
        val visibleBaseUs = 0L
        val aligner = SidecarClockAligner(leadTimeUs = 3_000_000L)
        aligner.setLive(true)

        pushSidecar(aligner, content, 0, 30, sidecarBaseUs)
        pushVisible(aligner, content, 10, 25, visibleBaseUs)
        assertTrue(aligner.maybeRealign(0L))
        val firstOffsetUs = visibleBaseUs - sidecarBaseUs
        assertEquals(firstOffsetUs, aligner.offsetUs())

        // 可见侧时钟前跳 2 s
        val jumpedBaseUs = visibleBaseUs + 2_000_000L
        pushSidecar(aligner, content, 30, 45, sidecarBaseUs)
        pushVisible(aligner, content, 25, 35, jumpedBaseUs)

        // 距上次不足 10 s：不测
        assertFalse(aligner.maybeRealign(5 * NANOS_PER_SECOND))
        // 第一次测得 +2 s：只记为待确认，仍用旧偏移
        assertFalse(aligner.maybeRealign(10 * NANOS_PER_SECOND))
        assertEquals(firstOffsetUs, aligner.offsetUs())
        // 第二次一致：采信
        assertTrue(aligner.maybeRealign(20 * NANOS_PER_SECOND))
        assertEquals(jumpedBaseUs - sidecarBaseUs, aligner.offsetUs())
    }

    @Test
    fun `VOD offset is zero without measuring`() {
        val aligner = SidecarClockAligner(leadTimeUs = 3_000_000L)
        assertNull(aligner.offsetUs())

        aligner.setLive(false)

        assertTrue(aligner.isAligned)
        assertEquals(0L, aligner.offsetUs())
        assertFalse(aligner.maybeRealign(0L))
    }

    @Test
    fun `absolute times on both sides give offset directly`() {
        val aligner = SidecarClockAligner(leadTimeUs = 3_000_000L)
        aligner.setLive(true)
        val wallUs = 1_700_000_000_000_000L

        // 旁路 1 s 处 = wallUs；可见侧 0.5 s 处 = wallUs + 2 s
        aligner.onSidecarAbsoluteTime(sidecarPtsUs = 1_000_000L, absoluteTimeUs = wallUs)
        assertNull(aligner.offsetUs())
        aligner.onVisibleAbsoluteTime(visiblePtsUs = 500_000L, absoluteTimeUs = wallUs + 2_000_000L)

        assertEquals(-2_500_000L, aligner.offsetUs())
        assertFalse(aligner.maybeRealign(0L))
    }

    /** 类语音信号：60–250 ms 的「音节」（随机响度的白噪声）与 40–200 ms 的近静音停顿交替，16 kHz 单声道 */
    private fun speechLike(seconds: Int, seed: Long): ShortArray {
        val random = Random(seed)
        val out = ShortArray(seconds * RATE)
        var i = 0
        while (i < out.size) {
            val syllableEnd = minOf(out.size, i + ((0.06 + random.nextDouble() * 0.19) * RATE).toInt())
            val amplitude = 0.05 + random.nextDouble() * 0.85
            while (i < syllableEnd) {
                out[i] = (random.nextGaussian() * amplitude * 6_000).toInt().coerceIn(-32_768, 32_767).toShort()
                i++
            }
            val pauseEnd = minOf(out.size, i + ((0.04 + random.nextDouble() * 0.16) * RATE).toInt())
            while (i < pauseEnd) {
                out[i] = (random.nextGaussian() * 30).toInt().toShort()
                i++
            }
        }
        return out
    }

    /** 旁路侧：s16le 字节、16 kHz 单声道，每块 50 ms；PTS = 内容时间 + [baseUs] */
    private fun pushSidecar(aligner: SidecarClockAligner, content: ShortArray, fromSec: Int, toSec: Int, baseUs: Long) {
        forEachChunk(fromSec, toSec) { start, count ->
            val bytes = ByteArray(count * 2)
            for (k in 0 until count) {
                val value = content[start + k].toInt()
                bytes[2 * k] = value.toByte()
                bytes[2 * k + 1] = (value shr 8).toByte()
            }
            aligner.pushSidecar(bytes, RATE, 1, baseUs + start * 1_000_000L / RATE)
        }
    }

    /** 可见侧：与旁路同格式（IJK 原生回调即 16 kHz 单声道） */
    private fun pushVisible(aligner: SidecarClockAligner, content: ShortArray, fromSec: Int, toSec: Int, baseUs: Long) {
        forEachChunk(fromSec, toSec) { start, count ->
            val bytes = ByteArray(count * 2)
            for (k in 0 until count) {
                val value = content[start + k].toInt()
                bytes[2 * k] = value.toByte()
                bytes[2 * k + 1] = (value shr 8).toByte()
            }
            aligner.pushVisible(bytes, RATE, 1, baseUs + start * 1_000_000L / RATE)
        }
    }

    /** 可见侧：48 kHz 立体声 short（FS 输出端回调），每个 16 kHz 采样重复 3 次、左右声道相同 */
    private fun pushVisible48kStereo(
        aligner: SidecarClockAligner,
        content: ShortArray,
        fromSec: Int,
        toSec: Int,
        baseUs: Long,
    ) {
        forEachChunk(fromSec, toSec) { start, count ->
            val samples = ShortArray(count * 3 * 2)
            var index = 0
            for (k in 0 until count) {
                repeat(3 * 2) { samples[index++] = content[start + k] }
            }
            aligner.pushVisible(samples, 48_000, 2, baseUs + start * 1_000_000L / RATE)
        }
    }

    private inline fun forEachChunk(fromSec: Int, toSec: Int, block: (start: Int, count: Int) -> Unit) {
        var start = fromSec * RATE
        val end = toSec * RATE
        while (start < end) {
            val count = minOf(CHUNK_SAMPLES, end - start)
            block(start, count)
            start += count
        }
    }

    private companion object {
        const val RATE = 16_000
        const val SECONDS = 45

        /** 50 ms */
        const val CHUNK_SAMPLES = 800
        const val NANOS_PER_SECOND = 1_000_000_000L
    }
}
