package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.URI
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.github.mytv.android.ui.screensold.videoplayer.player.ASREngine
import com.github.mytv.android.ui.screensold.videoplayer.player.ASRStreamingEngine
import com.github.mytv.android.ui.screensold.videoplayer.player.AsrRecognizeResult
import com.github.mytv.android.ui.screensold.videoplayer.player.StreamingAsrResult

/**
 * Not run locally; deferred CI command:
 * `./gradlew :tv:testOriginalDebugUnitTest --tests "*.HlsAheadCoordinatorTest"`
 */
class HlsAheadCoordinatorTest {
    @Test
    fun fallbackOnlyPublishesStartingThenAcceptsOnlyCurrentGeneration() = runBlocking {
        val transport = RecordingTransport(emptyList())
        val adapter = RecordingAdapter()
        val coordinator = coordinator(
            transport.client,
            RecordingPipelineFactory(),
            RecordingDecoderFactory(),
            adapter,
        )

        val first = checkNotNull(coordinator.startFallbackOnly())
        assertEquals(AheadAsrState.FALLBACK_STARTING, adapter.states.last().state)
        assertEquals(first, adapter.fallbackStarts.single())

        val second = checkNotNull(coordinator.startFallbackOnly())
        assertTrue(second.value > first.value)
        coordinator.notifyFallbackFrame(first)
        assertEquals(AheadAsrState.FALLBACK_STARTING, adapter.states.last().state)
        coordinator.notifyFallbackFrame(second)
        assertEquals(AheadAsrState.FALLBACK_ACTIVE, adapter.states.last().state)
        coordinator.close()
    }

    @Test
    fun fallbackOnlyWithoutAvailableFallbackPublishesUnavailable() = runBlocking {
        val transport = RecordingTransport(emptyList())
        val adapter = RecordingAdapter(fallbackAvailable = false)
        val coordinator = coordinator(
            transport.client,
            RecordingPipelineFactory(),
            RecordingDecoderFactory(),
            adapter,
        )

        val generation = coordinator.startFallbackOnly()

        assertTrue(generation != null)
        assertEquals(AheadAsrState.UNAVAILABLE, adapter.states.last().state)
        assertTrue(adapter.fallbackStarts.isEmpty())
        coordinator.close()
    }

    @Test
    fun stopCancelsResponseWhileBodyReadIsBlocked() = runBlocking {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val response = BlockingResponse(entered, release)
        val transport = RecordingTransport(listOf(response))
        val coordinator = coordinator(
            transport.client, RecordingPipelineFactory(), RecordingDecoderFactory(), RecordingAdapter(),
        )

        val start = async(Dispatchers.Default) { coordinator.start(source(transport.client)) }
        assertTrue(entered.await(1, TimeUnit.SECONDS))
        coordinator.stop()
        release.countDown()
        start.await()

        assertTrue(response.cancelled)
    }

    @Test
    fun stopAfterPipelineCreationBarrierRejectsLateAssignment() = runBlocking {
        val transport = RecordingTransport(listOf(response(MEDIA, "https://example.com/media.m3u8")))
        val gate = CompletableDeferred<Unit>()
        val created = CompletableDeferred<Unit>()
        val pipelines = RecordingPipelineFactory(createGate = gate, createEntered = created)
        val decoders = RecordingDecoderFactory()
        val coordinator = coordinator(transport.client, pipelines, decoders, RecordingAdapter())

        coordinator.start(source(transport.client))
        created.await()
        coordinator.stop()
        gate.complete(Unit)
        yield()

        assertTrue(decoders.created.isEmpty())
    }

    @Test
    fun ineligibleSeekAndTrackUpdatesRemainDisabledWithoutWork() = runBlocking {
        val transport = RecordingTransport(emptyList())
        val pipelines = RecordingPipelineFactory()
        val adapter = RecordingAdapter()
        val coordinator = coordinator(transport.client, pipelines, RecordingDecoderFactory(), adapter)

        coordinator.start(source(transport.client, hlsEvidence = false))
        coordinator.seekTo(9_000_000L)
        val generation = adapter.states.last().generation.value
        coordinator.updateSelectedAudio(observation(generation, "https://example.com/audio.m3u8"))

        assertEquals(0, transport.requests.size)
        assertEquals(0, pipelines.createCount)
        assertEquals(AheadAsrState.DISABLED, adapter.states.last().state)
        coordinator.close()
    }

    @Test
    fun closePreventsFutureStartSeekAndTrackUpdates() = runBlocking {
        val transport = RecordingTransport(emptyList())
        val coordinator = coordinator(
            transport.client,
            RecordingPipelineFactory(),
            RecordingDecoderFactory(),
            RecordingAdapter(),
        )

        coordinator.close()
        coordinator.close()
        coordinator.start(source(transport.client))
        coordinator.seekTo(1L)
        coordinator.updateSelectedAudio(null)

        assertTrue(transport.requests.isEmpty())
    }

    @Test
    fun fallbackUnavailablePublishesOnlyForCurrentGeneration() = runBlocking {
        val transport = RecordingTransport(listOf(response(ENCRYPTED_MASTER, "https://example.com/master.m3u8")))
        val adapter = RecordingAdapter()
        val coordinator = coordinator(
            transport.client,
            RecordingPipelineFactory(),
            RecordingDecoderFactory(),
            adapter,
        )
        coordinator.start(source(transport.client))
        eventually { adapter.states.last().state == AheadAsrState.FALLBACK_STARTING }
        val generation = adapter.states.last().generation

        coordinator.notifyFallbackUnavailable(SourceGeneration(generation.value - 1L))
        assertEquals(AheadAsrState.FALLBACK_STARTING, adapter.states.last().state)
        coordinator.notifyFallbackUnavailable(generation)

        assertEquals(AheadAsrState.UNAVAILABLE, adapter.states.last().state)
        coordinator.close()
    }

    @Test
    fun decoderEventsReplayRapidActiveAndFailureToDelayedCollector() = runBlocking {
        val decoder = FakeDecoder(null)
        decoder.active()
        decoder.failure(UnsupportedMediaFailure("unsupported"))
        val events = mutableListOf<AheadDecoderEvent>()

        val collector = launch { decoder.events.take(2).toList(events) }
        collector.join()

        assertTrue(events[0] is AheadDecoderEvent.Active)
        assertTrue(events[1] is AheadDecoderEvent.Failure)
    }

    @Test
    fun malformedOrEncryptedMediaNeverCreatesPipeline() = runBlocking {
        val responses = listOf(
            response("not m3u", "https://example.com/bad.m3u8"),
            response(ENCRYPTED_MEDIA, "https://example.com/encrypted.m3u8"),
        )
        responses.forEach { mediaResponse ->
            val transport = RecordingTransport(listOf(mediaResponse))
            val pipelines = RecordingPipelineFactory()
            val adapter = RecordingAdapter()
            val coordinator = coordinator(
                transport.client, pipelines, RecordingDecoderFactory(), adapter,
            )

            coordinator.start(source(transport.client, uri = mediaResponse.finalUri.toString()))
            eventually { adapter.fallbackStarts.size == 1 }
            assertEquals(0, pipelines.createCount)
            coordinator.close()
        }
    }

    @Test
    fun transientStatusRetriesThenSucceedsAndPersistentTransientStopsPromptly() = runBlocking {
        val retrying = RecordingTransport(
            listOf(
                response("", "https://example.com/media.m3u8", status = 503),
                response(MEDIA, "https://example.com/media.m3u8"),
            ),
        )
        val retryDecoders = RecordingDecoderFactory()
        val retryCoordinator = coordinator(
            retrying.client, RecordingPipelineFactory(), retryDecoders, RecordingAdapter(),
        )
        retryCoordinator.start(source(retrying.client))
        eventually { retryDecoders.created.size == 1 }
        assertEquals(2, retrying.requests.size)
        retryCoordinator.close()

        val persistent = RecordingTransport(
            List(10) { response("", "https://example.com/media.m3u8", status = 503) },
        )
        val adapter = RecordingAdapter()
        val coordinator = coordinator(
            persistent.client, RecordingPipelineFactory(), RecordingDecoderFactory(), adapter,
        )
        coordinator.start(source(persistent.client))
        eventually { persistent.requests.isNotEmpty() }
        coordinator.stop()
        val countAtStop = persistent.requests.size
        yield()
        assertEquals(countAtStop, persistent.requests.size)
        assertEquals(AheadAsrState.DISABLED, adapter.states.last().state)
    }

    @Test
    fun replacementGenerationRejectsStaleSourceBeforeDecoderCreation() = runBlocking {
        val firstTransport = RecordingTransport(
            listOf(
                response(MEDIA, "https://first.example.com/media.m3u8"),
                response(MEDIA, "https://second.example.com/media.m3u8"),
            ),
        )
        val firstCreateEntered = CompletableDeferred<Unit>()
        val releaseFirstCreate = CompletableDeferred<Unit>()
        val pipelineDelegate = RecordingPipelineFactory()
        var createCount = 0
        val pipelines = AheadPipelineFactory {
            createCount++
            if (createCount == 1) {
                firstCreateEntered.complete(Unit)
                releaseFirstCreate.await()
            }
            pipelineDelegate.create()
        }
        val decoders = RecordingDecoderFactory()
        val coordinator = coordinator(
            firstTransport.client, pipelines, decoders, RecordingAdapter(),
        )
        val firstSource = source(
            firstTransport.client,
            uri = "https://first.example.com/media.m3u8",
        )
        val secondSource = source(
            firstTransport.client,
            uri = "https://second.example.com/media.m3u8",
        )

        coordinator.start(firstSource)
        firstCreateEntered.await()
        coordinator.start(secondSource)
        eventually { decoders.created.size == 1 }
        releaseFirstCreate.complete(Unit)
        yield()

        assertEquals(listOf(secondSource), decoders.sources)
        coordinator.close()
    }

    @Test
    fun factoryReceivesGenerationOwnedSourceForStartAndSeek() = runBlocking {
        val transport = RecordingTransport(
            listOf(
                response(MEDIA, "https://example.com/media.m3u8"),
                response(MEDIA, "https://example.com/media.m3u8"),
            ),
        )
        val decoders = RecordingDecoderFactory()
        val coordinator = coordinator(
            transport.client, RecordingPipelineFactory(), decoders, RecordingAdapter(),
        )
        val startSource = source(transport.client, uri = "https://example.com/media.m3u8")
        coordinator.start(startSource)
        eventually { decoders.created.size == 1 }

        coordinator.seekTo(1L)
        eventually { decoders.created.size == 2 }

        assertEquals(2, decoders.sources.size)
        assertEquals(startSource, decoders.sources[0])
        assertEquals(startSource, decoders.sources[1])
        coordinator.close()
    }

    @Test
    fun seekForwardsExactPositionToReplacementDecoder() = runBlocking {
        val transport = RecordingTransport(
            listOf(
                response(MEDIA, "https://example.com/media.m3u8"),
                response(MEDIA, "https://example.com/media.m3u8"),
            ),
        )
        val decoders = RecordingDecoderFactory()
        val coordinator = coordinator(
            transport.client, RecordingPipelineFactory(), decoders, RecordingAdapter(),
        )
        coordinator.start(source(transport.client))
        eventually { decoders.created.size == 1 }

        coordinator.seekTo(7_654_321L)
        eventually { decoders.created.size == 2 }

        assertEquals(listOf(7_654_321L), decoders.created[1].seeks)
        coordinator.close()
    }

    @Test
    fun ineligibleAndDrmSourcesRemainDisabledWithoutRequestsOrPipeline() = runBlocking {
        val transport = RecordingTransport(emptyList())
        val pipelines = RecordingPipelineFactory()
        val adapter = RecordingAdapter()
        val coordinator = coordinator(transport.client, pipelines, RecordingDecoderFactory(), adapter)

        coordinator.start(source(transport.client, hlsEvidence = false))
        coordinator.start(source(transport.client, hasLicenseOrDrm = true))

        assertEquals(0, transport.requests.size)
        assertEquals(0, pipelines.createCount)
        assertEquals(AheadAsrState.DISABLED, adapter.states.last().state)
        coordinator.close()
    }

    @Test
    fun followsMasterResponseFinalUriForRelativeMediaAndRetriesOnlyOneAlternate() = runBlocking {
        val transport = RecordingTransport(
            listOf(
                response(
                    MASTER,
                    "https://cdn.example.com/redirected/master/index.m3u8",
                ),
                response(MEDIA, "https://cdn.example.com/redirected/master/one.m3u8"),
                response(MEDIA, "https://cdn.example.com/redirected/master/two.m3u8"),
            ),
        )
        val decoderFactory = RecordingDecoderFactory()
        val adapter = RecordingAdapter()
        val lifecycle = Collections.synchronizedList(mutableListOf<String>())
        val pipelines = RecordingPipelineFactory(lifecycle = lifecycle)
        val coordinator = coordinator(
            transport.client,
            pipelines,
            decoderFactory,
            adapter,
        )

        coordinator.start(source(transport.client))
        eventually { decoderFactory.created.size == 1 }
        assertEquals(
            "https://cdn.example.com/redirected/master/one.m3u8",
            transport.requests[1].uri.toString(),
        )

        decoderFactory.created[0].failure(UnsupportedMediaFailure("primary unsupported"))
        eventually { decoderFactory.created.size == 2 }
        assertTrue(lifecycle.indexOf("pipeline-stop-1") < lifecycle.indexOf("pipeline-create-2"))
        assertEquals(
            "https://cdn.example.com/redirected/master/two.m3u8",
            transport.requests[2].uri.toString(),
        )

        decoderFactory.created[1].failure(UnsupportedMediaFailure("retry unsupported"))
        eventually { adapter.fallbackStarts.size == 1 }
        assertEquals(1, adapter.fallbackStarts.distinct().size)
        assertEquals(AheadAsrState.FALLBACK_STARTING, adapter.states.last().state)
        coordinator.close()
    }

    @Test
    fun typedMasterRejectionStartsFallbackWithoutBuildingDecoder() = runBlocking {
        val transport = RecordingTransport(listOf(response(ENCRYPTED_MASTER, "https://example.com/master.m3u8")))
        val decoderFactory = RecordingDecoderFactory()
        val adapter = RecordingAdapter()
        val coordinator = coordinator(
            transport.client,
            RecordingPipelineFactory(),
            decoderFactory,
            adapter,
        )

        coordinator.start(source(transport.client))

        eventually { adapter.fallbackStarts.size == 1 }
        assertTrue(decoderFactory.created.isEmpty())
        assertEquals(AheadAsrState.FALLBACK_STARTING, adapter.states.last().state)
        coordinator.close()
    }

    @Test
    fun transientDecoderFailureStaysAheadAndDoesNotStartFallback() = runBlocking {
        val transport = RecordingTransport(listOf(response(MEDIA, "https://example.com/media.m3u8")))
        val decoderFactory = RecordingDecoderFactory()
        val adapter = RecordingAdapter()
        val coordinator = coordinator(
            transport.client,
            RecordingPipelineFactory(),
            decoderFactory,
            adapter,
        )

        coordinator.start(source(transport.client))
        eventually { decoderFactory.created.size == 1 }
        decoderFactory.created.single().failure(TransientNotReadyFailure("segment pending"))
        yield()

        assertTrue(adapter.fallbackStarts.isEmpty())
        assertEquals(AheadAsrState.AHEAD_ACTIVE, adapter.states.last().state)
        coordinator.close()
    }

    @Test
    fun encryptedMediaRetriesWithDelegatedDecoderAndKeepsItForSeek() = runBlocking {
        val transport = RecordingTransport(listOf(response(ENCRYPTED_MEDIA, "https://example.com/media.m3u8")))
        val decoders = RecordingDecoderFactory()
        val adapter = RecordingAdapter()
        val coordinator = coordinator(transport.client, RecordingPipelineFactory(), decoders, adapter)

        coordinator.start(source(transport.client).copy(retryEncryptedWithDecoder = true))
        eventually { decoders.created.size == 1 }
        eventually { adapter.states.last().state == AheadAsrState.AHEAD_ACTIVE }

        assertTrue(adapter.fallbackStarts.isEmpty())
        assertEquals(1, transport.requests.size)
        assertTrue(decoders.sources.single().delegateMediaResolutionToDecoder)

        // 之后的 seek 直接交给解码器，不再请求播放列表
        coordinator.seekTo(1L)
        eventually { decoders.created.size == 2 }

        assertEquals(1, decoders.created[0].closeCount)
        assertEquals(1, transport.requests.size)
        assertTrue(decoders.sources[1].delegateMediaResolutionToDecoder)
        assertEquals(listOf(1L), decoders.created[1].seeks)
        assertTrue(adapter.fallbackStarts.isEmpty())
        coordinator.close()
    }

    @Test
    fun decoderEncryptionFailureSwitchesToDelegatedDecoderWithoutFallback() = runBlocking {
        val transport = RecordingTransport(listOf(response(MEDIA, "https://example.com/media.m3u8")))
        val decoders = RecordingDecoderFactory()
        val adapter = RecordingAdapter()
        val coordinator = coordinator(transport.client, RecordingPipelineFactory(), decoders, adapter)

        coordinator.start(source(transport.client).copy(retryEncryptedWithDecoder = true))
        eventually { decoders.created.size == 1 }
        assertFalse(decoders.sources[0].delegateMediaResolutionToDecoder)

        decoders.created[0].failure(EncryptionOrDrmFailure("encrypted HLS is unsupported: AES-128"))
        eventually { decoders.created.size == 2 }

        assertEquals(1, decoders.created[0].closeCount)
        assertEquals(0, decoders.created[1].closeCount)
        assertTrue(decoders.sources[1].delegateMediaResolutionToDecoder)
        assertEquals(1, transport.requests.size)
        assertTrue(adapter.fallbackStarts.isEmpty())
        eventually { adapter.states.last().state == AheadAsrState.AHEAD_ACTIVE }
        coordinator.close()
    }

    @Test
    fun encryptedMediaWithoutDecoderRetryStillFallsBack() = runBlocking {
        val transport = RecordingTransport(listOf(response(MEDIA, "https://example.com/media.m3u8")))
        val decoders = RecordingDecoderFactory()
        val adapter = RecordingAdapter()
        val coordinator = coordinator(transport.client, RecordingPipelineFactory(), decoders, adapter)

        coordinator.start(source(transport.client))
        eventually { decoders.created.size == 1 }
        decoders.created[0].failure(EncryptionOrDrmFailure("encrypted HLS is unsupported: AES-128"))
        eventually { adapter.fallbackStarts.size == 1 }

        assertEquals(1, decoders.created.size)
        assertEquals(1, decoders.created[0].closeCount)
        coordinator.close()
    }

    @Test
    fun seekAndSelectedTrackReplacementDiscardOldDecoderResults() = runBlocking {
        val transport = RecordingTransport(
            listOf(
                response(MEDIA, "https://example.com/first.m3u8"),
                response(MEDIA, "https://example.com/first.m3u8"),
                response(MEDIA, "https://example.com/first.m3u8"),
            ),
        )
        val streamingEngine = RecordingStreamingEngine()
        val pipelines = RecordingPipelineFactory(
            streaming = true,
            streamingEngine = streamingEngine,
        )
        val decoderFactory = RecordingDecoderFactory()
        val adapter = RecordingAdapter()
        val coordinator = coordinator(transport.client, pipelines, decoderFactory, adapter)

        coordinator.start(source(transport.client, uri = "https://example.com/first.m3u8"))
        eventually { decoderFactory.created.size == 1 }
        val first = decoderFactory.created[0]
        first.frame()
        eventually { adapter.results.size == 1 }
        val firstGeneration = adapter.results.single().first

        coordinator.seekTo(5_000_000L)
        eventually { decoderFactory.created.size == 2 }
        first.frame()
        yield()
        assertEquals(1, adapter.results.size)

        val seekGeneration = adapter.states.last().generation.value
        coordinator.updateSelectedAudio(
            observation(generation = seekGeneration, playlistUri = "https://example.com/first.m3u8"),
        )
        eventually { decoderFactory.created.size == 3 }
        decoderFactory.created[1].frame()
        yield()
        assertEquals(1, adapter.results.size)

        decoderFactory.created[2].frame()
        eventually { adapter.results.size == 2 }
        assertFalse(firstGeneration == adapter.results.last().first)
        coordinator.close()
    }

    @Test
    fun offlineAndStreamingAheadBothFeedThroughFeedAhead() = runBlocking {
        val offlineTransport = RecordingTransport(listOf(response(MEDIA, "https://example.com/offline.m3u8")))
        val offlineEngine = RecordingOfflineEngine()
        val offlinePipelines = RecordingPipelineFactory(
            streaming = false,
            offlineEngine = offlineEngine,
        )
        val offlineDecoders = RecordingDecoderFactory()
        val offlineCoordinator = coordinator(
            offlineTransport.client,
            offlinePipelines,
            offlineDecoders,
            RecordingAdapter(),
        )

        offlineCoordinator.start(source(offlineTransport.client, uri = "https://example.com/offline.m3u8"))
        eventually { offlineDecoders.created.size == 1 }
        offlineDecoders.created.single().frame(size = 64_000)
        eventually { offlineEngine.recognitions == 1 }
        offlineCoordinator.close()

        val streamingTransport = RecordingTransport(listOf(response(MEDIA, "https://example.com/streaming.m3u8")))
        val streamingEngine = RecordingStreamingEngine()
        val streamingPipelines = RecordingPipelineFactory(
            streaming = true,
            streamingEngine = streamingEngine,
        )
        val streamingDecoders = RecordingDecoderFactory()
        val streamingCoordinator = coordinator(
            streamingTransport.client,
            streamingPipelines,
            streamingDecoders,
            RecordingAdapter(),
        )

        streamingCoordinator.start(source(streamingTransport.client, uri = "https://example.com/streaming.m3u8"))
        eventually { streamingDecoders.created.size == 1 }
        streamingDecoders.created.single().frame()
        eventually { streamingEngine.accepted == 1 }
        streamingCoordinator.close()
    }

    @Test
    fun currentLeadReportsFedAudioAheadOfPlaybackOnlyWhileActive() = runBlocking {
        val transport = RecordingTransport(listOf(response(MEDIA, "https://example.com/media.m3u8")))
        val decoderFactory = RecordingDecoderFactory()
        val adapter = RecordingAdapter()
        val coordinator = coordinator(
            transport.client,
            RecordingPipelineFactory(streaming = true, streamingEngine = RecordingStreamingEngine()),
            decoderFactory,
            adapter,
        )

        coordinator.start(source(transport.client))
        eventually { adapter.states.lastOrNull()?.state == AheadAsrState.AHEAD_ACTIVE }
        // 还没喂音：未知
        assertNull(coordinator.currentLeadUs())

        // 喂入 PTS=1s 的音频，播放位置为 0
        decoderFactory.created.single().frame()
        eventually { coordinator.currentLeadUs() == 1_000_000L }

        coordinator.stop()
        assertNull(coordinator.currentLeadUs())
        coordinator.close()
    }

    @Test
    fun stopSuppressesLateDecoderCallbacksAndStopsDecoderBeforePipeline() = runBlocking {
        val transport = RecordingTransport(listOf(response(MEDIA, "https://example.com/media.m3u8")))
        val lifecycle = Collections.synchronizedList(mutableListOf<String>())
        val streamingEngine = RecordingStreamingEngine(lifecycle)
        val decoderFactory = RecordingDecoderFactory(lifecycle)
        val adapter = RecordingAdapter()
        val coordinator = coordinator(
            transport.client,
            RecordingPipelineFactory(streaming = true, streamingEngine = streamingEngine),
            decoderFactory,
            adapter,
        )

        coordinator.start(source(transport.client))
        eventually { decoderFactory.created.size == 1 }
        val decoder = decoderFactory.created.single()
        coordinator.stop()
        decoder.active()
        decoder.failure(UnsupportedMediaFailure("late"))
        decoder.frame()
        yield()

        assertEquals(AheadAsrState.DISABLED, adapter.states.last().state)
        assertTrue(adapter.fallbackStarts.isEmpty())
        assertTrue(lifecycle.indexOf("decoder-close") < lifecycle.indexOf("pipeline-release"))
        coordinator.close()
    }

    @Test
    fun pipelineConfiguredCallbackFiresExactlyOnceBeforeDecoderStart() = runBlocking {
        val transport = RecordingTransport(listOf(response(MEDIA, "https://example.com/media.m3u8")))
        val lifecycle = Collections.synchronizedList(mutableListOf<String>())
        val streamingEngine = RecordingStreamingEngine(lifecycle)
        val pipelines = RecordingPipelineFactory(
            streaming = true,
            streamingEngine = streamingEngine,
            lifecycle = lifecycle,
        )
        val decoderFactory = RecordingDecoderFactory(lifecycle)
        val adapter = RecordingAdapter(lifecycle = lifecycle)
        val coordinator = coordinator(transport.client, pipelines, decoderFactory, adapter)

        coordinator.start(source(transport.client))
        eventually { decoderFactory.created.size == 1 }

        assertEquals(1, adapter.pipelineConfigs.size)
        val config = adapter.pipelineConfigs.single()
        assertEquals(true, config.second)
        assertEquals(false, config.third)
        assertTrue(lifecycle.indexOf("pipeline-config") < lifecycle.indexOf("decoder-start"))
        coordinator.close()
    }

    @Test
    fun pipelineConfigCallbackCanSynchronouslyStopWithoutDoubleTeardown() = runBlocking {
        val transport = RecordingTransport(listOf(response(MEDIA, "https://example.com/media.m3u8")))
        val engine = RecordingStreamingEngine()
        val decoderFactory = RecordingDecoderFactory()
        val adapter = RecordingAdapter()
        lateinit var targetCoordinator: HlsAheadCoordinator
        adapter.onPipelineConfigured = { _, _, _ -> targetCoordinator.stop() }
        targetCoordinator = coordinator(
            transport.client,
            RecordingPipelineFactory(streaming = true, streamingEngine = engine),
            decoderFactory,
            adapter,
        )

        targetCoordinator.start(source(transport.client))

        val decoder = decoderFactory.created.single()
        assertEquals(1, adapter.pipelineConfigCalls.size)
        assertTrue(adapter.pipelineConfigs.isEmpty())
        assertEquals(0, decoder.startCount)
        assertEquals(1, decoder.closeCount)
        assertEquals(1, engine.releaseCount)
        assertEquals(AheadAsrState.DISABLED, adapter.states.last().state)
        targetCoordinator.close()
    }

    @Test
    fun pipelineConfigCallbackCanSynchronouslyStartReplacementWithoutTouchingReplacement() = runBlocking {
        val transport = RecordingTransport(
            listOf(
                response(MEDIA, "https://first.example.com/media.m3u8"),
                response(MEDIA, "https://second.example.com/media.m3u8"),
            ),
        )
        val engines = listOf(RecordingStreamingEngine(), RecordingStreamingEngine())
        var sessionCount = 0
        val pipelines = AheadPipelineFactory {
            val index = sessionCount++
            AheadPipelineSession(
                pipeline = AsrPipeline(engines[index], CoroutineScope(Dispatchers.Unconfined)),
                isStreaming = true,
                usesVad = index == 1,
            )
        }
        val decoderFactory = RecordingDecoderFactory()
        val adapter = RecordingAdapter()
        lateinit var targetCoordinator: HlsAheadCoordinator
        var replacementStarted = false
        val replacementSource = source(
            transport.client,
            uri = "https://second.example.com/media.m3u8",
        )
        adapter.onPipelineConfigured = { _, _, _ ->
            if (!replacementStarted) {
                replacementStarted = true
                targetCoordinator.start(replacementSource)
            }
        }
        targetCoordinator = coordinator(transport.client, pipelines, decoderFactory, adapter)

        targetCoordinator.start(
            source(transport.client, uri = "https://first.example.com/media.m3u8"),
        )

        assertEquals(2, adapter.pipelineConfigCalls.size)
        assertEquals(1, adapter.pipelineConfigs.size)
        val replacementConfig = adapter.pipelineConfigs.single()
        assertEquals(adapter.states.last().generation, replacementConfig.first)
        assertTrue(replacementConfig.second)
        assertTrue(replacementConfig.third)
        assertEquals(2, decoderFactory.created.size)
        assertEquals(0, decoderFactory.created[0].startCount)
        assertEquals(1, decoderFactory.created[0].closeCount)
        assertEquals(1, engines[0].releaseCount)
        assertEquals(1, decoderFactory.created[1].startCount)
        assertEquals(0, decoderFactory.created[1].closeCount)
        assertEquals(0, engines[1].releaseCount)
        targetCoordinator.close()
    }

    private fun coordinator(
        client: AheadHttpClient,
        pipelineFactory: AheadPipelineFactory,
        decoderFactory: HlsAheadDecoderFactory,
        adapter: RecordingAdapter,
    ) = HlsAheadCoordinator(
        scope = CoroutineScope(Dispatchers.Unconfined),
        pipelineFactory = pipelineFactory,
        decoderFactory = decoderFactory,
        adapter = adapter,
        ioDispatcher = Dispatchers.Unconfined,
    )

    private fun source(
        client: AheadHttpClient,
        uri: String = "https://example.com/media.m3u8",
        hasLicenseOrDrm: Boolean = false,
        hlsEvidence: Boolean = true,
    ) = HlsAheadSource(uri, client, hasLicenseOrDrm, hlsEvidence)

    private fun observation(generation: Long, playlistUri: String) = HlsAudioTrackObservation(
        playlistUri = playlistUri,
        generation = generation,
    )

    private suspend fun eventually(condition: () -> Boolean) {
        withTimeout(1_000L) {
            while (!condition()) yield()
        }
    }

    private class RecordingAdapter(
        override val fallbackAvailable: Boolean = true,
        private val lifecycle: MutableList<String>? = null,
    ) : HlsAheadPlayerAdapter {
        val states = Collections.synchronizedList(mutableListOf<AheadStateSnapshot>())
        val fallbackStarts = Collections.synchronizedList(mutableListOf<SourceGeneration>())
        val results = Collections.synchronizedList(mutableListOf<Pair<SourceGeneration, AsrResult>>())
        val pipelineConfigs = Collections.synchronizedList(
            mutableListOf<Triple<SourceGeneration, Boolean, Boolean>>(),
        )
        val pipelineConfigCalls = Collections.synchronizedList(
            mutableListOf<Triple<SourceGeneration, Boolean, Boolean>>(),
        )
        var onPipelineConfigured: ((SourceGeneration, Boolean, Boolean) -> Unit)? = null
        @Volatile
        private var latestGeneration = SourceGeneration(0L)

        override fun playbackPositionUs(): Long = 0L
        override fun selectionPositionUs(): Long = 0L
        override fun selectedAudioObservation(): HlsAudioTrackObservation? = null
        override fun startFallback(generation: SourceGeneration) {
            fallbackStarts += generation
        }
        override fun stopFallback() = Unit
        override fun onAheadState(snapshot: AheadStateSnapshot) {
            latestGeneration = snapshot.generation
            states += snapshot
        }
        override fun onAheadResult(generation: SourceGeneration, result: AsrResult) {
            results += generation to result
        }
        override fun onAheadPipelineConfigured(
            generation: SourceGeneration,
            isStreaming: Boolean,
            usesVad: Boolean,
        ) {
            val config = Triple(generation, isStreaming, usesVad)
            pipelineConfigCalls += config
            onPipelineConfigured?.invoke(generation, isStreaming, usesVad)
            if (generation != latestGeneration) return
            lifecycle?.add("pipeline-config")
            pipelineConfigs += config
        }
    }

    private class RecordingDecoderFactory(
        private val lifecycle: MutableList<String>? = null,
    ) : HlsAheadDecoderFactory {
        val created = Collections.synchronizedList(mutableListOf<FakeDecoder>())
        val sources = Collections.synchronizedList(mutableListOf<HlsAheadSource>())

        override fun create(
            source: HlsAheadSource,
            playlistUri: String,
            playbackPositionsUsProvider: () -> Pair<Long, Long>,
        ): MediaAheadDecoder {
            sources += source
            return FakeDecoder(lifecycle).also { created += it }
        }
    }

    private class FakeDecoder(
        private val lifecycle: MutableList<String>?,
    ) : MediaAheadDecoder {
        private val _events = MutableSharedFlow<AheadDecoderEvent>(replay = 2, extraBufferCapacity = 2)
        private var frameSink: (suspend (AudioFrame) -> Unit)? = null
        val seeks = mutableListOf<Long>()
        var startCount = 0
            private set
        var closeCount = 0
            private set
        override val frames: SharedFlow<AudioFrame> = MutableSharedFlow<AudioFrame>()
        override val events: SharedFlow<AheadDecoderEvent> = _events.asSharedFlow()
        override var decodedUntilUs: Long = 0L
        override var unsupportedReason: String? = null
        override var lastIterationSummary: String = "fake"

        override fun start(frameSink: (suspend (AudioFrame) -> Unit)?) {
            this.frameSink = frameSink
            startCount++
            lifecycle?.add("decoder-start")
            active()
        }
        override fun seekTo(positionUs: Long) {
            seeks += positionUs
        }
        override fun close() {
            closeCount++
            lifecycle?.add("decoder-close")
        }
        fun active() {
            _events.tryEmit(AheadDecoderEvent.Active)
        }
        fun failure(failure: HlsAheadFailure) {
            _events.tryEmit(AheadDecoderEvent.Failure(failure))
        }
        fun frame(size: Int = 2) {
            val frame = AudioFrame(
                data = ByteArray(size),
                sampleRate = 16_000,
                channelCount = 1,
                ptsUs = 1_000_000L,
            )
            frameSink?.let { sink ->
                runBlocking { sink(frame) }
            }
        }
    }

    private class RecordingPipelineFactory(
        private val streaming: Boolean = false,
        private val usesVad: Boolean = false,
        private val offlineEngine: RecordingOfflineEngine = RecordingOfflineEngine(),
        private val streamingEngine: RecordingStreamingEngine = RecordingStreamingEngine(),
        private val lifecycle: MutableList<String>? = null,
        private val createGate: CompletableDeferred<Unit>? = null,
        private val createEntered: CompletableDeferred<Unit>? = null,
    ) : AheadPipelineFactory {
        var createCount = 0
            private set

        override suspend fun create(): AheadPipelineSession {
            createCount++
            createEntered?.complete(Unit)
            createGate?.await()
            lifecycle?.add("pipeline-create-$createCount")
            val trackedStreamingEngine = if (lifecycle == null) streamingEngine else RecordingStreamingEngine(
                lifecycle = lifecycle,
                releaseLabel = "pipeline-stop-$createCount",
            )
            return if (streaming || lifecycle != null) {
                AheadPipelineSession(
                    pipeline = AsrPipeline(trackedStreamingEngine, CoroutineScope(Dispatchers.Unconfined)),
                    isStreaming = true,
                    usesVad = usesVad,
                )
            } else {
                AheadPipelineSession(
                    pipeline = AsrPipeline(
                        engine = offlineEngine,
                        scope = CoroutineScope(Dispatchers.Unconfined),
                        offlineScheduling = AsrOfflineScheduling.FIFO_BACKPRESSURED,
                    ),
                    isStreaming = false,
                    usesVad = usesVad,
                )
            }
        }
    }

    private class RecordingOfflineEngine : ASREngine {
        var recognitions: Int = 0
        override suspend fun recognize(
            audioData: ByteArray,
            sampleRate: Int,
            channelCount: Int,
            encoding: Int,
        ): AsrRecognizeResult {
            recognitions++
            return AsrRecognizeResult("offline")
        }
    }

    private class RecordingStreamingEngine(
        private val lifecycle: MutableList<String>? = null,
        private val releaseLabel: String = "pipeline-release",
    ) : ASRStreamingEngine {
        var accepted: Int = 0
        var releaseCount: Int = 0
            private set
        override fun acceptWaveform(samples: FloatArray, sampleRate: Int) {
            accepted++
        }
        override fun pollResult(): StreamingAsrResult = StreamingAsrResult("stream", isEndpoint = true)
        override fun release() {
            releaseCount++
            lifecycle?.add(releaseLabel)
        }
    }

    private class RecordingTransport(responses: List<AheadHttpResponse>) : AheadHttpTransport {
        private val remaining = responses.toMutableList()
        val requests = Collections.synchronizedList(mutableListOf<AheadHttpRequest>())
        val client = AheadHttpClient(this)

        override suspend fun execute(request: AheadHttpRequest): AheadHttpResponse {
            requests += request
            return remaining.removeAt(0)
        }
    }

    private class BlockingResponse(
        private val entered: CountDownLatch,
        private val release: CountDownLatch,
    ) : AheadHttpResponse {
        override val status: Int = 200
        override val finalUri: URI = URI("https://example.com/media.m3u8")
        override val responseHeaders: Map<String, List<String>> = emptyMap()
        var cancelled = false
        override val byteStream: InputStream = object : InputStream() {
            override fun read(): Int {
                entered.countDown()
                release.await(1, TimeUnit.SECONDS)
                return -1
            }
        }
        override fun cancel() {
            cancelled = true
            release.countDown()
        }
        override fun close() = Unit
    }

    private class FakeResponse(
        private val text: String,
        override val finalUri: URI,
        override val status: Int = 200,
    ) : AheadHttpResponse {
        override val responseHeaders: Map<String, List<String>> = emptyMap()
        override val byteStream: InputStream = ByteArrayInputStream(text.toByteArray())
        var cancelled = false
        override fun cancel() {
            cancelled = true
        }
        override fun close() = Unit
    }

    private fun response(text: String, finalUri: String, status: Int = 200): FakeResponse =
        FakeResponse(text, URI(finalUri), status)

    private companion object {
        const val MASTER = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",NAME="one",URI="one.m3u8",DEFAULT=YES
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",NAME="two",URI="two.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=1000,AUDIO="audio"
            video.m3u8
        """
        const val ENCRYPTED_MASTER = """
            #EXTM3U
            #EXT-X-SESSION-KEY:METHOD=AES-128,URI="key"
            #EXT-X-STREAM-INF:BANDWIDTH=1000
            video.m3u8
        """
        const val MEDIA = """
            #EXTM3U
            #EXT-X-TARGETDURATION:4
            #EXTINF:4,
            segment.ts
        """
        const val ENCRYPTED_MEDIA = """
            #EXTM3U
            #EXT-X-KEY:METHOD=AES-128,URI="key"
            #EXTINF:4,
            segment.ts
        """
    }
}
