package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.github.mytv.android.ui.screensold.videoplayer.player.ASREngine
import com.github.mytv.android.ui.screensold.videoplayer.player.ASRStreamingEngine
import com.github.mytv.android.ui.screensold.videoplayer.player.AsrRecognizeResult
import com.github.mytv.android.ui.screensold.videoplayer.player.StreamingAsrResult

class AsrPipelineBackpressureTest {
    @Test
    fun fifoAheadWaitsForRecognitionAndPreservesOrder() = runBlocking {
        val gates = listOf(CompletableDeferred<Unit>(), CompletableDeferred<Unit>())
        val engine = BlockingEngine(gates)
        val pipeline = AsrPipeline(
            engine = engine,
            scope = CoroutineScope(Dispatchers.Default),
            offlineScheduling = AsrOfflineScheduling.FIFO_BACKPRESSURED,
        )
        pipeline.start()

        val first = async { pipeline.feedAhead(frame(1_000_000L, 1)) }
        engine.started[0].await()
        val second = async { pipeline.feedAhead(frame(3_000_000L, 2)) }

        assertFalse(second.isCompleted)
        gates[0].complete(Unit)
        first.await()
        engine.started[1].await()
        gates[1].complete(Unit)
        second.await()

        assertEquals(listOf(1, 2), engine.markers)
        pipeline.stop()
    }

    @Test
    fun cancelledAheadRecognitionDoesNotEmitStaleResult() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val engine = BlockingEngine(listOf(gate))
        val pipeline = AsrPipeline(
            engine = engine,
            scope = CoroutineScope(Dispatchers.Default),
            offlineScheduling = AsrOfflineScheduling.FIFO_BACKPRESSURED,
        )
        pipeline.start()

        val staleResult = async(start = CoroutineStart.UNDISPATCHED) {
            withTimeoutOrNull(100L) { pipeline.subtitleFlow.first() }
        }
        val feed = async { pipeline.feedAhead(frame(1_000_000L, 1)) }
        engine.started[0].await()
        feed.cancelAndJoin()
        gate.complete(Unit)
        pipeline.stop()

        assertNull(staleResult.await())
    }

    @Test(expected = IllegalStateException::class)
    fun chaseLatestRejectsAheadFeed() = runBlocking {
        val pipeline = AsrPipeline(
            engine = BlockingEngine(emptyList()),
            scope = CoroutineScope(Dispatchers.Default),
        )
        pipeline.start()
        try {
            pipeline.feedAhead(frame(1_000_000L, 1))
        } finally {
            pipeline.stop()
        }
    }

    @Test
    fun streamingAheadBurstIsNeverDropped() = runBlocking {
        val engine = CountingStreamingEngine()
        val pipeline = AsrPipeline(engine, CoroutineScope(Dispatchers.Default))
        pipeline.start()

        // 远超队列容量的整段突发：旧的 tryEmit 通道会丢帧
        repeat(500) { index -> pipeline.feedAhead(pcmFrame(index * 20_000L, FloatArray(320))) }
        withTimeout(5_000L) {
            while (engine.acceptedChunks.get() < 500) delay(10L)
        }

        assertEquals(500, engine.acceptedChunks.get())
        assertEquals(500L * 320L, engine.acceptedSamples.get())
        pipeline.stop()
    }

    @Test
    fun streamingAheadSuspendsWhileEngineIsBusy() = runBlocking {
        val release = CountDownLatch(1)
        val engine = CountingStreamingEngine(blockFirstAccept = release)
        val pipeline = AsrPipeline(engine, CoroutineScope(Dispatchers.Default))
        pipeline.start()

        val feeding = async(Dispatchers.Default) {
            repeat(100) { index -> pipeline.feedAhead(pcmFrame(index * 20_000L, FloatArray(320))) }
        }
        withTimeout(5_000L) {
            while (engine.enteredChunks.get() < 1) delay(10L)
        }
        delay(200L)
        // 引擎卡在第一帧：队列满后 feedAhead 挂起，不丢帧、不越过
        assertFalse(feeding.isCompleted)

        release.countDown()
        feeding.await()
        withTimeout(5_000L) {
            while (engine.acceptedChunks.get() < 100) delay(10L)
        }
        assertEquals(100, engine.acceptedChunks.get())
        pipeline.stop()
    }

    @Test
    fun cloudEngineIsPacedToBoundedMediaRate() = runBlocking {
        val engine = CountingStreamingEngine(cloud = true)
        val pipeline = AsrPipeline(engine, CoroutineScope(Dispatchers.Default))
        pipeline.start()

        val startNanos = System.nanoTime()
        // 2 秒媒体：不超过 1.25 倍速，至少要 1.6 秒才送完
        repeat(100) { index -> pipeline.feedAhead(pcmFrame(index * 20_000L, FloatArray(320))) }
        withTimeout(10_000L) {
            while (engine.acceptedChunks.get() < 100) delay(10L)
        }
        val elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L

        assertTrue("elapsed=$elapsedMs", elapsedMs >= 1_400L)
        pipeline.stop()
    }

    @Test
    fun cloudEngineCatchesUpFasterWhileLeadIsShort() = runBlocking {
        val engine = CountingStreamingEngine(cloud = true)
        val pipeline = AsrPipeline(engine, CoroutineScope(Dispatchers.Default))
        // 播放已在 10 秒：喂入的 0–2 秒全落后于播放位置，按追赶倍速送（约 0.67 秒），不再按 1.25 倍拖 1.6 秒
        pipeline.aheadPlayheadUs = { 10_000_000L }
        pipeline.start()

        val startNanos = System.nanoTime()
        repeat(100) { index -> pipeline.feedAhead(pcmFrame(index * 20_000L, FloatArray(320))) }
        withTimeout(10_000L) {
            while (engine.acceptedChunks.get() < 100) delay(10L)
        }
        val elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L

        assertTrue("elapsed=$elapsedMs", elapsedMs in 500L until 1_300L)
        pipeline.stop()
    }

    @Test
    fun cloudEngineKeepsBoundedRateOnceLeadIsEnough() = runBlocking {
        val engine = CountingStreamingEngine(cloud = true)
        val pipeline = AsrPipeline(engine, CoroutineScope(Dispatchers.Default))
        // 帧已领先播放位置 5 秒以上：维持 1.25 倍
        pipeline.aheadPlayheadUs = { 0L }
        pipeline.start()

        val startNanos = System.nanoTime()
        repeat(100) { index -> pipeline.feedAhead(pcmFrame(5_000_000L + index * 20_000L, FloatArray(320))) }
        withTimeout(10_000L) {
            while (engine.acceptedChunks.get() < 100) delay(10L)
        }
        val elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L

        assertTrue("elapsed=$elapsedMs", elapsedMs >= 1_400L)
        pipeline.stop()
    }

    @Test
    fun cloudResultArrivingBetweenFramesIsPolledWithoutNewAudio() = runBlocking {
        val engine = CountingStreamingEngine(cloud = true)
        val pipeline = AsrPipeline(engine, CoroutineScope(Dispatchers.Default))
        pipeline.start()
        pipeline.feedAhead(pcmFrame(5_000_000L, FloatArray(16_000)))
        withTimeout(5_000L) {
            while (engine.acceptedChunks.get() < 1) delay(10L)
        }

        val result = async(start = CoroutineStart.UNDISPATCHED) {
            withTimeoutOrNull(3_000L) { pipeline.subtitleFlow.first() }
        }
        // 不再喂音：结果靠定时轮询取走
        engine.nextResult = StreamingAsrResult("hello", isEndpoint = true)

        val emitted = result.await()
        assertEquals("hello", emitted?.text)
        // 句首反推落在已喂的这 1s 音频内（刚喂入不足默认 1s 云端延迟时即为起点）
        val ptsUs = checkNotNull(emitted).ptsUs
        assertTrue("ptsUs=$ptsUs", ptsUs in 5_000_000L..6_000_000L)
        pipeline.stop()
    }

    @Test
    fun localStreamingAnchorsUtteranceAtSpeechOnset() = runBlocking {
        val engine = CountingStreamingEngine(resultAfterSamples = 24_000L)
        val pipeline = AsrPipeline(engine, CoroutineScope(Dispatchers.Default))
        pipeline.start()
        val result = async(start = CoroutineStart.UNDISPATCHED) {
            withTimeoutOrNull(5_000L) { pipeline.subtitleFlow.first() }
        }

        // 1s 静音后开口；文本在开口 0.5s 后（累计 1.5s 音频）才出来
        repeat(100) { index ->
            val samples = if (index < 50) FloatArray(320) else tone(320, index * 320)
            pipeline.feedAhead(pcmFrame(index * 20_000L, samples))
        }

        val emitted = result.await()
        assertEquals("partial", emitted?.text)
        // 锚定到能量起点（1.0s），而不是文本到达时正在喂的那一帧（1.5s）
        assertEquals(1_000_000L, emitted?.ptsUs)
        pipeline.stop()
    }

    private fun pcmFrame(ptsUs: Long, samples: FloatArray): AudioFrame {
        val data = ByteArray(samples.size * 2)
        for (i in samples.indices) {
            val v = (samples[i].coerceIn(-1f, 1f) * 32767f).toInt()
            data[i * 2] = (v and 0xFF).toByte()
            data[i * 2 + 1] = (v shr 8 and 0xFF).toByte()
        }
        return AudioFrame(data = data, sampleRate = 16_000, channelCount = 1, ptsUs = ptsUs)
    }

    private fun tone(count: Int, firstSample: Int): FloatArray = FloatArray(count) { i ->
        (0.3 * sin(2.0 * PI * 440.0 * (firstSample + i) / 16_000.0)).toFloat()
    }

    private class CountingStreamingEngine(
        private val cloud: Boolean = false,
        private val blockFirstAccept: CountDownLatch? = null,
        private val resultAfterSamples: Long = -1L,
    ) : ASRStreamingEngine {
        val enteredChunks = AtomicInteger(0)
        val acceptedChunks = AtomicInteger(0)
        val acceptedSamples = AtomicLong(0L)
        @Volatile var nextResult: StreamingAsrResult? = null
        private var resultReported = false

        override val isAsync: Boolean get() = cloud

        override fun acceptWaveform(samples: FloatArray, sampleRate: Int) {
            if (enteredChunks.getAndIncrement() == 0) blockFirstAccept?.await(5, TimeUnit.SECONDS)
            acceptedSamples.addAndGet(samples.size.toLong())
            acceptedChunks.incrementAndGet()
        }

        override fun pollResult(): StreamingAsrResult? {
            if (resultAfterSamples >= 0 && !resultReported && acceptedSamples.get() >= resultAfterSamples) {
                resultReported = true
                return StreamingAsrResult("partial", isEndpoint = false)
            }
            return nextResult?.also { nextResult = null }
        }

        override fun release() = Unit
    }

    private fun frame(ptsUs: Long, marker: Int): AudioFrame {
        val data = ByteArray(64_000)
        data[0] = marker.toByte()
        return AudioFrame(
            data = data,
            sampleRate = 16_000,
            channelCount = 1,
            ptsUs = ptsUs,
        )
    }

    private class BlockingEngine(
        private val gates: List<CompletableDeferred<Unit>>,
    ) : ASREngine {
        val markers = Collections.synchronizedList(mutableListOf<Int>())
        val started = List(gates.size.coerceAtLeast(1)) { CompletableDeferred<Unit>() }

        override suspend fun recognize(
            audioData: ByteArray,
            sampleRate: Int,
            channelCount: Int,
            encoding: Int,
        ): AsrRecognizeResult {
            val index = markers.size
            markers += audioData.first().toInt()
            started[index.coerceAtMost(started.lastIndex)].complete(Unit)
            gates.getOrNull(index)?.await()
            return AsrRecognizeResult("${audioData.first().toInt()}")
        }
    }
}
