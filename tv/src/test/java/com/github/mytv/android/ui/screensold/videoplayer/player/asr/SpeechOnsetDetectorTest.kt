package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import kotlin.math.PI
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Not run locally; deferred CI command:
 * `./gradlew :tv:testOriginalDebugUnitTest --tests "*.SpeechOnsetDetectorTest"`
 */
class SpeechOnsetDetectorTest {

    @Test
    fun toneAfterSilenceIsOnsetAtFirstActiveFrame() {
        val detector = SpeechOnsetDetector()
        val samples = silence(500) + tone(500)

        val onsets = detector.process(samples, firstSampleIndex = 1_000L)

        // 500ms 静音 = 25 帧；起点是第一个活跃帧的首采样
        assertEquals(listOf(SpeechOnsetDetector.Onset(1_000L + 8_000L, 500L)), onsets)
    }

    @Test
    fun chunkBoundariesDoNotChangeOnset() {
        val detector = SpeechOnsetDetector()
        val samples = silence(500) + tone(500)

        // 不满一帧的余量跨调用拼接，序号连续
        val onsets = mutableListOf<SpeechOnsetDetector.Onset>()
        var index = 0
        while (index < samples.size) {
            val end = minOf(index + 777, samples.size)
            onsets += detector.process(samples.copyOfRange(index, end), index.toLong())
            index = end
        }

        assertEquals(listOf(SpeechOnsetDetector.Onset(8_000L, 500L)), onsets)
    }

    @Test
    fun shortPauseInsideSpeechIsNotReported() {
        val detector = SpeechOnsetDetector()
        val samples = silence(500) + tone(300) + silence(100) + tone(300)

        val onsets = detector.process(samples, firstSampleIndex = 0L)

        // 句中 100ms 停顿不足 250ms，不算新起点
        assertEquals(listOf(SpeechOnsetDetector.Onset(8_000L, 500L)), onsets)
    }

    @Test
    fun longPauseReportsNextOnset() {
        val detector = SpeechOnsetDetector()
        val samples = silence(500) + tone(300) + silence(400) + tone(300)

        val onsets = detector.process(samples, firstSampleIndex = 0L)

        assertEquals(
            listOf(
                SpeechOnsetDetector.Onset(8_000L, 500L),
                SpeechOnsetDetector.Onset((500L + 300L + 400L) * 16L, 400L),
            ),
            onsets,
        )
    }

    @Test
    fun faintSignalIsNotSpeech() {
        val detector = SpeechOnsetDetector()
        // 约 -63 dB：高于噪声底但低于 -55 dB 的绝对门限
        val samples = silence(500) + tone(500, amplitude = 0.001f)

        assertTrue(detector.process(samples, firstSampleIndex = 0L).isEmpty())
    }

    private fun silence(ms: Int): FloatArray = FloatArray(ms * SAMPLES_PER_MS)

    private fun tone(ms: Int, amplitude: Float = 0.3f): FloatArray =
        FloatArray(ms * SAMPLES_PER_MS) { i ->
            (amplitude * sin(2.0 * PI * 440.0 * i / 16_000.0)).toFloat()
        }

    private companion object {
        const val SAMPLES_PER_MS = 16
    }
}
