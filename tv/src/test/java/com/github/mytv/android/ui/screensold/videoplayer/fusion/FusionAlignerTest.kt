package com.github.mytv.android.ui.screensold.videoplayer.fusion

import com.github.mytv.android.ui.screensold.videoplayer.fusion.FusionAligner.Measurement
import com.github.mytv.android.ui.screensold.videoplayer.fusion.FusionPlaybackCoordinator.Side
import java.util.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [FusionAligner] 纯逻辑测试：同一段类语音信号（随机长短的音节包络调制白噪声）由两路各自按不同的媒体时间轴
 * 打标送进来，两路「此刻正在播」的内容位置不同；验证测得的 e（声音一路在内容上早多少）。
 * 时间轴起点、位置都取 10 ms 的整数倍，两路包络逐 bin 一致，结果应精确相等。
 *
 * 记号：内容时间 c（秒）在某一路的媒体时间 = c + 该路的 base；该路此刻播到内容 cNow，位置 = cNow + base。
 * 声音一路早 e = 声音的 cNow − 画面的 cNow。
 */
class FusionAlignerTest {

    @Test
    fun `audio ahead is found as positive lead`() {
        val content = speechLike(SECONDS, seed = 11L)
        val aligner = FusionAligner()
        // 画面一路是 IJK 那样的 16 kHz 单声道字节，声音一路是 FS 那样的 48 kHz 立体声 short
        pushBytes16kMono(aligner, Side.VIDEO, content, 10_000, 50_500, VIDEO_BASE_US)
        pushShorts48kStereo(aligner, Side.AUDIO, content, 13_200, 53_700, AUDIO_BASE_US)

        val result = measure(aligner, videoNowMs = 50_000, audioNowMs = 53_200)

        assertFound(3_200L, result)
    }

    @Test
    fun `audio behind is found as negative lead`() {
        val content = speechLike(SECONDS, seed = 12L)
        val aligner = FusionAligner()
        pushBytes16kMono(aligner, Side.VIDEO, content, 10_000, 50_500, VIDEO_BASE_US)
        pushBytes16kMono(aligner, Side.AUDIO, content, 7_500, 48_000, AUDIO_BASE_US)

        val result = measure(aligner, videoNowMs = 50_000, audioNowMs = 47_500)

        assertFound(-2_500L, result)
    }

    @Test
    fun `leads up to 25 seconds are found in both directions`() {
        val content = speechLike(SECONDS, seed = 13L)

        val ahead = FusionAligner()
        pushBytes16kMono(ahead, Side.VIDEO, content, 10_000, 50_500, VIDEO_BASE_US)
        pushBytes16kMono(ahead, Side.AUDIO, content, 35_500, 75_500, AUDIO_BASE_US)
        assertFound(25_000L, measure(ahead, videoNowMs = 50_000, audioNowMs = 75_000))

        val behind = FusionAligner()
        pushBytes16kMono(behind, Side.VIDEO, content, 10_000, 50_500, VIDEO_BASE_US)
        pushBytes16kMono(behind, Side.AUDIO, content, 0, 25_500, AUDIO_BASE_US)
        assertFound(-25_000L, measure(behind, videoNowMs = 50_000, audioNowMs = 25_000))
    }

    @Test
    fun `suggested offset does not change once applied`() {
        val content = speechLike(SECONDS, seed = 14L)
        val aligner = FusionAligner()
        pushBytes16kMono(aligner, Side.VIDEO, content, 10_000, 50_500, VIDEO_BASE_US)
        pushBytes16kMono(aligner, Side.AUDIO, content, 11_500, 52_000, AUDIO_BASE_US)

        // 第一次：协调器眼里 lag = 300（之前手调过一点），声音早 1.5 秒
        val lag1 = 300L
        val first = measure(aligner, videoNowMs = 50_000, audioNowMs = 51_500)
        assertFound(1_500L, first)
        val suggested = lag1 + (first as Measurement.Found).audioLeadMs

        // 采用建议：协调器让声音一路停 1.5 秒，画面一路继续放（多解出 1.5 秒），lag 随之多 1.5 秒
        pushBytes16kMono(aligner, Side.VIDEO, content, 50_500, 52_000, VIDEO_BASE_US)
        val lag2 = lag1 + 1_500L
        val second = measure(aligner, videoNowMs = 51_500, audioNowMs = 51_500)
        assertFound(0L, second)
        assertEquals(suggested, lag2 + (second as Measurement.Found).audioLeadMs)

        // 只纠正了一半（声音停了 600 ms）时再测，建议也不变
        val lag3 = lag1 + 600L
        val third = measure(aligner, videoNowMs = 50_600, audioNowMs = 51_500)
        assertFound(900L, third)
        assertEquals(suggested, lag3 + (third as Measurement.Found).audioLeadMs)
    }

    @Test
    fun `different audio is not found instead of a wrong offset`() {
        val aligner = FusionAligner()
        pushBytes16kMono(aligner, Side.VIDEO, speechLike(SECONDS, seed = 15L), 10_000, 50_500, VIDEO_BASE_US)
        pushBytes16kMono(aligner, Side.AUDIO, speechLike(SECONDS, seed = 16L), 10_000, 50_500, AUDIO_BASE_US)

        val result = measure(aligner, videoNowMs = 50_000, audioNowMs = 50_000)

        assertTrue("expected NotFound but was $result", result is Measurement.NotFound)
    }

    @Test
    fun `not enough data before both sides have 8 seconds`() {
        val content = speechLike(SECONDS, seed = 17L)
        val aligner = FusionAligner()
        pushBytes16kMono(aligner, Side.VIDEO, content, 10_000, 50_500, VIDEO_BASE_US)
        pushBytes16kMono(aligner, Side.AUDIO, content, 45_000, 52_000, AUDIO_BASE_US)

        assertEquals(Measurement.NotEnoughData, measure(aligner, videoNowMs = 50_000, audioNowMs = 51_500))
    }

    @Test
    fun `silent video source is detected and never aligns`() {
        val content = speechLike(SECONDS, seed = 18L)
        val silence = ShortArray(SECONDS * RATE)
        val aligner = FusionAligner()
        assertEquals(FusionAligner.VideoSound.UNKNOWN, aligner.videoSound())

        pushBytes16kMono(aligner, Side.VIDEO, silence, 10_000, 50_500, VIDEO_BASE_US)
        pushBytes16kMono(aligner, Side.AUDIO, content, 10_000, 50_500, AUDIO_BASE_US)

        assertEquals(FusionAligner.VideoSound.SILENT, aligner.videoSound())
        assertFalse(measure(aligner, videoNowMs = 50_000, audioNowMs = 50_000) is Measurement.Found)
    }

    @Test
    fun `video without any pcm counts as silent once audio has 15 seconds`() {
        val content = speechLike(SECONDS, seed = 19L)
        val aligner = FusionAligner()

        pushBytes16kMono(aligner, Side.AUDIO, content, 0, 10_000, AUDIO_BASE_US)
        assertEquals(FusionAligner.VideoSound.UNKNOWN, aligner.videoSound())

        pushBytes16kMono(aligner, Side.AUDIO, content, 10_000, 16_000, AUDIO_BASE_US)
        assertEquals(FusionAligner.VideoSound.SILENT, aligner.videoSound())

        pushBytes16kMono(aligner, Side.VIDEO, content, 0, 9_000, VIDEO_BASE_US)
        assertEquals(FusionAligner.VideoSound.PRESENT, aligner.videoSound())
    }

    @Test
    fun `reset side drops its envelope`() {
        val content = speechLike(SECONDS, seed = 20L)
        val aligner = FusionAligner()
        pushBytes16kMono(aligner, Side.VIDEO, content, 10_000, 50_500, VIDEO_BASE_US)
        pushBytes16kMono(aligner, Side.AUDIO, content, 10_000, 50_500, AUDIO_BASE_US)
        val epoch = aligner.epoch

        aligner.reset(Side.AUDIO)

        assertTrue(aligner.epoch != epoch)
        assertEquals(Measurement.NotEnoughData, measure(aligner, videoNowMs = 50_000, audioNowMs = 50_000))
    }

    @Test
    fun `waveforms line up on the wall clock grid`() {
        val content = speechLike(SECONDS, seed = 21L)
        val aligner = FusionAligner()
        pushBytes16kMono(aligner, Side.VIDEO, content, 10_000, 50_500, VIDEO_BASE_US)
        pushShorts48kStereo(aligner, Side.AUDIO, content, 10_000, 50_500, AUDIO_BASE_US)

        // 对齐时：同一点就是同一段声音
        val video = aligner.waveform(Side.VIDEO, positionUs(50_000, VIDEO_BASE_US), POINTS)
        val audio = aligner.waveform(Side.AUDIO, positionUs(50_000, AUDIO_BASE_US), POINTS)
        for (i in 0 until POINTS) assertEquals("point $i", video[i], audio[i], 1e-6f)

        // 声音早 300 ms：声音的第 i 点等于画面的第 i + 30 点
        val early = aligner.waveform(Side.AUDIO, positionUs(50_300, AUDIO_BASE_US), POINTS)
        for (i in 0 until POINTS - 30) assertEquals("point $i", video[i + 30], early[i], 1e-6f)
    }

    @Test
    fun `recheck needs two agreeing deviations over 200 ms`() {
        val gate = FusionRecheckGate()

        assertFalse(gate.offer(500L))
        assertTrue(gate.offer(560L))

        // 采信后清空：再来一次只是记下
        assertFalse(gate.offer(520L))
        // 方向相反不算一致
        assertFalse(gate.offer(-520L))
        // 大小差超过 100 ms 不算一致，记下新的
        assertFalse(gate.offer(-700L))
        assertTrue(gate.offer(-650L))

        // 200 ms 以内说明还对着：清掉待确认的
        assertFalse(gate.offer(400L))
        assertFalse(gate.offer(150L))
        assertFalse(gate.offer(400L))

        gate.reset()
        assertFalse(gate.offer(400L))
    }

    private fun measure(aligner: FusionAligner, videoNowMs: Int, audioNowMs: Int): Measurement =
        FusionAligner.measure(
            snapshot = aligner.snapshot(),
            videoPositionUs = positionUs(videoNowMs, VIDEO_BASE_US),
            audioPositionUs = positionUs(audioNowMs, AUDIO_BASE_US),
        )

    private fun assertFound(expectedLeadMs: Long, result: Measurement) {
        assertTrue("expected Found but was $result", result is Measurement.Found)
        assertEquals(expectedLeadMs, (result as Measurement.Found).audioLeadMs)
        assertTrue(result.similarity >= 0.6f)
    }

    private fun positionUs(contentMs: Int, baseUs: Long): Long = contentMs * 1_000L + baseUs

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

    /** s16le 字节、16 kHz 单声道（IJK 原生回调的格式），每块 50 ms；PTS = 内容时间 + [baseUs] */
    private fun pushBytes16kMono(
        aligner: FusionAligner,
        side: Side,
        content: ShortArray,
        fromMs: Int,
        toMs: Int,
        baseUs: Long,
    ) {
        forEachChunk(fromMs, toMs) { start, count ->
            val bytes = ByteArray(count * 2)
            for (k in 0 until count) {
                val value = content[start + k].toInt()
                bytes[2 * k] = value.toByte()
                bytes[2 * k + 1] = (value shr 8).toByte()
            }
            aligner.push(side, bytes, RATE, 1, baseUs + start * 1_000_000L / RATE)
        }
    }

    /** 48 kHz 立体声 short（FS 输出端回调的格式），每个 16 kHz 采样重复 3 次、左右声道相同 */
    private fun pushShorts48kStereo(
        aligner: FusionAligner,
        side: Side,
        content: ShortArray,
        fromMs: Int,
        toMs: Int,
        baseUs: Long,
    ) {
        forEachChunk(fromMs, toMs) { start, count ->
            val samples = ShortArray(count * 3 * 2)
            var index = 0
            for (k in 0 until count) {
                repeat(3 * 2) { samples[index++] = content[start + k] }
            }
            aligner.push(side, samples, 48_000, 2, baseUs + start * 1_000_000L / RATE)
        }
    }

    private inline fun forEachChunk(fromMs: Int, toMs: Int, block: (start: Int, count: Int) -> Unit) {
        var start = fromMs * (RATE / 1_000)
        val end = toMs * (RATE / 1_000)
        while (start < end) {
            val count = minOf(CHUNK_SAMPLES, end - start)
            block(start, count)
            start += count
        }
    }

    private companion object {
        const val RATE = 16_000
        const val SECONDS = 90

        /** 50 ms */
        const val CHUNK_SAMPLES = 800

        /** 画面一路像 Media3 直播的周期坐标（2 小时起），声音一路像 IJK 从起播点算起（负数也行） */
        const val VIDEO_BASE_US = 7_200_000_000L
        const val AUDIO_BASE_US = -12_340_000L

        const val POINTS = 900
    }
}
