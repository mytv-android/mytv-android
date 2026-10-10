package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import java.util.Collections
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import com.github.mytv.android.ui.screensold.videoplayer.player.ASREngine
import com.github.mytv.android.ui.screensold.videoplayer.player.AsrRecognizeResult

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
