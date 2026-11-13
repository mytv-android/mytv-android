package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Not run locally; deferred CI command:
 * `./gradlew :tv:testOriginalDebugUnitTest --tests "*.UtteranceAnchorEstimatorTest"`
 */
class UtteranceAnchorEstimatorTest {

    @Test
    fun emptyEstimatorHasNoPosition() {
        val estimator = UtteranceAnchorEstimator(UtteranceAnchorEstimator.Mode.ASYNC, 1_000L)

        assertEquals(-1L, estimator.lastFedPtsUs)
        assertEquals(-1L, estimator.ptsAtSample(0L))
        assertEquals(0L, estimator.samplesAt(T0))
    }

    @Test
    fun fedLogMapsSamplesToPtsAndWallClock() {
        val estimator = realtimeFed(UtteranceAnchorEstimator.Mode.ASYNC)

        assertEquals(CHUNKS * CHUNK_SAMPLES.toLong(), estimator.fedSamples)
        // 第 26 段首采样
        assertEquals(BASE_PTS_US + 520_000L, estimator.ptsAtSample(8_320L))
        // 段内按采样率外推
        assertEquals(BASE_PTS_US + 1_570_000L, estimator.ptsAtSample(25_120L))
        // 早于第一段：取第一段的 PTS
        assertEquals(BASE_PTS_US, estimator.ptsAtSample(-100L))
        // t0+500ms 时已喂完第 0..25 段
        assertEquals(26L * CHUNK_SAMPLES, estimator.samplesAt(T0 + ms(500)))
        assertEquals(0L, estimator.samplesAt(T0 - 1L))
        // 最后一个采样：第 99 段 + 319 个采样
        assertEquals(BASE_PTS_US + 1_980_000L + 319L * 1_000_000L / 16_000L, estimator.lastFedPtsUs)
    }

    @Test
    fun exactAudioStartIsUsedDirectly() {
        val estimator = realtimeFed(UtteranceAnchorEstimator.Mode.ASYNC)

        val anchor = estimator.beginUtterance(
            nowNanos = T0 + ms(2_500),
            arrivalNanos = null,
            audioStartMs = 500L,
        )

        assertEquals(BASE_PTS_US + 500_000L, anchor)
        assertEquals(1_000L, estimator.latencyMs)
    }

    @Test
    fun asyncAnchorSubtractsLatencyFromTextArrival() {
        val estimator = realtimeFed(UtteranceAnchorEstimator.Mode.ASYNC)

        // 文本 t0+1.5s 到达、t0+3s 才被轮询到：按到达时刻减默认 1s 延迟 → t0+0.5s 时已喂的位置
        val anchor = estimator.beginUtterance(
            nowNanos = T0 + ms(3_000),
            arrivalNanos = T0 + ms(1_500),
            audioStartMs = null,
        )

        assertEquals(BASE_PTS_US + 520_000L, anchor)
    }

    @Test
    fun longQuietOnsetCalibratesLatencyAndAnchors() {
        val estimator = realtimeFed(UtteranceAnchorEstimator.Mode.ASYNC)
        // 1.2s 静音后在 1.0s 处开口；该处音频 t0+1.0s 喂入
        estimator.onOnset(SpeechOnsetDetector.Onset(sampleIndex = 16_000L, quietBeforeMs = 1_200L))

        val anchor = estimator.beginUtterance(
            nowNanos = T0 + ms(1_700),
            arrivalNanos = T0 + ms(1_700),
            audioStartMs = null,
        )

        assertEquals(BASE_PTS_US + 1_000_000L, anchor)
        // 实测 700ms：0.7 * 1000 + 0.3 * 700
        assertEquals(910L, estimator.latencyMs)
    }

    @Test
    fun predictedAnchorSnapsToNearbyOnset() {
        val estimator = realtimeFed(UtteranceAnchorEstimator.Mode.ASYNC)
        // 静音不足 250ms：不参与吸附，即使离预测位置更近
        estimator.onOnset(SpeechOnsetDetector.Onset(sampleIndex = 9_000L, quietBeforeMs = 200L))
        estimator.onOnset(SpeechOnsetDetector.Onset(sampleIndex = 9_600L, quietBeforeMs = 300L))
        // 离预测位置超过 0.8s：不吸附
        estimator.onOnset(SpeechOnsetDetector.Onset(sampleIndex = 30_000L, quietBeforeMs = 300L))

        val anchor = estimator.beginUtterance(
            nowNanos = T0 + ms(1_500),
            arrivalNanos = T0 + ms(1_500),
            audioStartMs = null,
        )

        // 预测 8320（t0+0.5s 时已喂），吸附到 9600
        assertEquals(BASE_PTS_US + 600_000L, anchor)
        assertEquals(1_000L, estimator.latencyMs)
    }

    @Test
    fun onsetOutsideSnapWindowKeepsPrediction() {
        val estimator = realtimeFed(UtteranceAnchorEstimator.Mode.ASYNC)
        estimator.onOnset(SpeechOnsetDetector.Onset(sampleIndex = 30_000L, quietBeforeMs = 300L))

        val anchor = estimator.beginUtterance(
            nowNanos = T0 + ms(1_500),
            arrivalNanos = T0 + ms(1_500),
            audioStartMs = null,
        )

        assertEquals(BASE_PTS_US + 520_000L, anchor)
    }

    @Test
    fun anchorsStayMonotonicAndNotAfterArrival() {
        val estimator = realtimeFed(UtteranceAnchorEstimator.Mode.ASYNC)

        // 起点晚于文本到达时已喂的位置：收到到达位置（t0+0.5s 时已喂 8320）
        val first = estimator.beginUtterance(
            nowNanos = T0 + ms(500),
            arrivalNanos = null,
            audioStartMs = 1_000L,
        )
        assertEquals(BASE_PTS_US + 520_000L, first)

        // 下一句的估计落在上一句之前：至少比上一句晚 0.1s
        val second = estimator.beginUtterance(
            nowNanos = T0 + ms(2_000),
            arrivalNanos = null,
            audioStartMs = 100L,
        )
        assertEquals(BASE_PTS_US + 620_000L, second)
    }

    @Test
    fun syncModeMeasuresLatencyInFedAudio() {
        val estimator = realtimeFed(UtteranceAnchorEstimator.Mode.SYNC, defaultLatencyMs = 400L)

        // 已喂 2s：句首 = 2s - 400ms
        val anchor = estimator.beginUtterance(nowNanos = 0L, arrivalNanos = null, audioStartMs = null)
        assertEquals(BASE_PTS_US + 1_600_000L, anchor)
    }

    @Test
    fun syncModeCalibratesFromOnset() {
        val estimator = realtimeFed(UtteranceAnchorEstimator.Mode.SYNC, defaultLatencyMs = 400L)
        estimator.onOnset(SpeechOnsetDetector.Onset(sampleIndex = 24_000L, quietBeforeMs = 1_500L))

        val anchor = estimator.beginUtterance(nowNanos = 0L, arrivalNanos = null, audioStartMs = null)

        assertEquals(BASE_PTS_US + 1_500_000L, anchor)
        // 实测 (32000 - 24000) / 16 = 500ms：0.7 * 400 + 0.3 * 500
        assertEquals(430L, estimator.latencyMs)
        // 当前说话位置 = 已喂 - 新延迟 = 32000 - 6880
        assertEquals(BASE_PTS_US + 1_570_000L, estimator.currentSpeechPts(0L))
    }

    @Test
    fun asyncCurrentSpeechLagsWallClockByLatency() {
        val estimator = realtimeFed(UtteranceAnchorEstimator.Mode.ASYNC)

        // t0+2s - 1s → t0+1s 时已喂完第 0..50 段
        assertEquals(BASE_PTS_US + 1_020_000L, estimator.currentSpeechPts(T0 + ms(2_000)))
    }

    @Test
    fun batchedTextAnchorsAtEndOfPreviousText() {
        val estimator = realtimeFed(UtteranceAnchorEstimator.Mode.ASYNC)

        // 整批下发：本段 t0+2.6s 到、上一段 t0+1.7s 到；各减初值 1.5s → 本句从 t0+0.2s 喂的位置开始
        val anchor = estimator.beginUtterance(
            nowNanos = T0 + ms(2_600),
            arrivalNanos = T0 + ms(2_600),
            audioStartMs = null,
            previousTextArrivalNanos = T0 + ms(1_700),
        )

        // t0+0.2s 时已喂完第 0..10 段 = 3520 个采样
        assertEquals(BASE_PTS_US + 220_000L, anchor)
        assertEquals(1_000L, estimator.latencyMs)
        assertEquals(1_500L, estimator.batchLatencyMs)
    }

    @Test
    fun batchedTextPrefersSpeechResumingAfterPreviousText() {
        val estimator = realtimeFed(UtteranceAnchorEstimator.Mode.ASYNC)
        // 上一段结尾（3520）后静音 300ms 再开口：取这个开口
        estimator.onOnset(SpeechOnsetDetector.Onset(sampleIndex = 8_000L, quietBeforeMs = 300L))
        // 句中停顿后的开口：静音不是从上一段结尾附近开始的，不算句首
        estimator.onOnset(SpeechOnsetDetector.Onset(sampleIndex = 15_000L, quietBeforeMs = 300L))

        val anchor = estimator.beginUtterance(
            nowNanos = T0 + ms(2_600),
            arrivalNanos = T0 + ms(2_600),
            audioStartMs = null,
            previousTextArrivalNanos = T0 + ms(1_700),
        )

        assertEquals(BASE_PTS_US + 500_000L, anchor)
    }

    @Test
    fun pauseAfterPreviousTextCalibratesBatchLatency() {
        val estimator = realtimeFed(UtteranceAnchorEstimator.Mode.ASYNC)
        // 上一段在 0 处说完（t0 喂入），静音 1s 后 1.0s 处开口；上一段文字 t0+1.8s 到 → 实测 1800ms
        estimator.onOnset(SpeechOnsetDetector.Onset(sampleIndex = 16_000L, quietBeforeMs = 1_000L))

        val anchor = estimator.beginUtterance(
            nowNanos = T0 + ms(3_000),
            arrivalNanos = T0 + ms(3_000),
            audioStartMs = null,
            previousTextArrivalNanos = T0 + ms(1_800),
        )

        // 0.7 * 1500 + 0.3 * 1800
        assertEquals(1_590L, estimator.batchLatencyMs)
        // 静音之后的开口即本句开头
        assertEquals(BASE_PTS_US + 1_000_000L, anchor)
    }

    @Test
    fun batchedTextFarFromPreviousFallsBackToLatency() {
        val estimator = UtteranceAnchorEstimator(UtteranceAnchorEstimator.Mode.ASYNC, 1_000L)
        for (k in 0 until 600) {
            estimator.onSamplesFed(CHUNK_SAMPLES, BASE_PTS_US + k * 20_000L, T0 + ms(k * 20L))
        }

        // 两段文字对应的音频相隔超过 8s：不从上一段结尾找，按到达 − 1s 反推（t0+10s 时已喂 501 段）
        val anchor = estimator.beginUtterance(
            nowNanos = T0 + ms(11_000),
            arrivalNanos = T0 + ms(11_000),
            audioStartMs = null,
            previousTextArrivalNanos = T0 + ms(100),
        )

        assertEquals(BASE_PTS_US + 10_020_000L, anchor)
    }

    /** 按实时节奏喂 [CHUNKS] 段 20ms 音频：第 k 段 PTS = BASE + k*20ms，喂入时刻 = t0 + k*20ms */
    private fun realtimeFed(
        mode: UtteranceAnchorEstimator.Mode,
        defaultLatencyMs: Long = 1_000L,
    ): UtteranceAnchorEstimator {
        val estimator = UtteranceAnchorEstimator(mode, defaultLatencyMs)
        for (k in 0 until CHUNKS) {
            estimator.onSamplesFed(CHUNK_SAMPLES, BASE_PTS_US + k * 20_000L, T0 + ms(k * 20L))
        }
        return estimator
    }

    private fun ms(value: Long): Long = value * 1_000_000L

    private fun ms(value: Int): Long = ms(value.toLong())

    private companion object {
        const val CHUNKS = 100
        const val CHUNK_SAMPLES = 320
        const val BASE_PTS_US = 10_000_000L
        const val T0 = 5_000_000_000L
    }
}
