package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr

import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.URI
import java.util.Collections
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.ASREngine
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.ASRStreamingEngine
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.AsrRecognizeResult
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.StreamingAsrResult

/**
 * Not run locally; deferred CI command:
 * `./gradlew :tv:testOriginalDebugUnitTest --tests "*.HlsAheadCoordinatorTest"`
 */
class HlsAheadCoordinatorTest {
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
        val coordinator = coordinator(
            transport.client,
            RecordingPipelineFactory(),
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

        coordinator.updateSelectedAudio(observation(generation = 2L, playlistUri = "https://example.com/first.m3u8"))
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
    fun offlineAheadUsesFeedAheadAndStreamingAheadUsesFeed() = runBlocking {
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

    private class RecordingAdapter : HlsAheadPlayerAdapter {
        override val fallbackAvailable: Boolean = true
        val states = Collections.synchronizedList(mutableListOf<AheadStateSnapshot>())
        val fallbackStarts = Collections.synchronizedList(mutableListOf<SourceGeneration>())
        val results = Collections.synchronizedList(mutableListOf<Pair<SourceGeneration, AsrResult>>())

        override fun playbackPositionUs(): Long = 0L
        override fun selectionPositionUs(): Long = 0L
        override fun selectedAudioObservation(): HlsAudioTrackObservation? = null
        override fun startFallback(generation: SourceGeneration) {
            fallbackStarts += generation
        }
        override fun stopFallback() = Unit
        override fun onAheadState(snapshot: AheadStateSnapshot) {
            states += snapshot
        }
        override fun onAheadResult(generation: SourceGeneration, result: AsrResult) {
            results += generation to result
        }
    }

    private class RecordingDecoderFactory(
        private val lifecycle: MutableList<String>? = null,
    ) : HlsAheadDecoderFactory {
        val created = Collections.synchronizedList(mutableListOf<FakeDecoder>())

        override fun create(
            playlistUri: String,
            playbackPositionsUsProvider: () -> Pair<Long, Long>,
        ): MediaAheadDecoder = FakeDecoder(lifecycle).also { created += it }
    }

    private class FakeDecoder(
        private val lifecycle: MutableList<String>?,
    ) : MediaAheadDecoder {
        private val _frames = MutableSharedFlow<AudioFrame>()
        private val _events = MutableSharedFlow<AheadDecoderEvent>(replay = 1)
        override val frames: SharedFlow<AudioFrame> = _frames.asSharedFlow()
        override val events: SharedFlow<AheadDecoderEvent> = _events.asSharedFlow()
        override var decodedUntilUs: Long = 0L
        override var unsupportedReason: String? = null
        override var lastIterationSummary: String = "fake"

        override fun start(frameSink: (suspend (AudioFrame) -> Unit)?) {
            active()
        }
        override fun seekTo(positionUs: Long) = Unit
        override fun close() {
            lifecycle?.add("decoder-close")
        }
        fun active() {
            _events.tryEmit(AheadDecoderEvent.Active)
        }
        fun failure(failure: HlsAheadFailure) {
            _events.tryEmit(AheadDecoderEvent.Failure(failure))
        }
        fun frame(size: Int = 2) {
            _frames.tryEmit(
                AudioFrame(
                    data = ByteArray(size),
                    sampleRate = 16_000,
                    channelCount = 1,
                    ptsUs = 1_000_000L,
                ),
            )
        }
    }

    private class RecordingPipelineFactory(
        private val streaming: Boolean = false,
        private val offlineEngine: RecordingOfflineEngine = RecordingOfflineEngine(),
        private val streamingEngine: RecordingStreamingEngine = RecordingStreamingEngine(),
    ) : AheadPipelineFactory {
        var createCount = 0
            private set

        override suspend fun create(): AheadPipelineSession {
            createCount++
            return if (streaming) {
                AheadPipelineSession(
                    pipeline = AsrPipeline(streamingEngine, CoroutineScope(Dispatchers.Unconfined)),
                    isStreaming = true,
                    usesVad = false,
                )
            } else {
                AheadPipelineSession(
                    pipeline = AsrPipeline(
                        engine = offlineEngine,
                        scope = CoroutineScope(Dispatchers.Unconfined),
                        offlineScheduling = AsrOfflineScheduling.FIFO_BACKPRESSURED,
                    ),
                    isStreaming = false,
                    usesVad = false,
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
    ) : ASRStreamingEngine {
        var accepted: Int = 0
        override fun acceptWaveform(samples: FloatArray, sampleRate: Int) {
            accepted++
        }
        override fun pollResult(): StreamingAsrResult = StreamingAsrResult("stream", isEndpoint = true)
        override fun release() {
            lifecycle?.add("pipeline-release")
        }
    }

    private class RecordingTransport(responses: List<FakeResponse>) : AheadHttpTransport {
        private val remaining = responses.toMutableList()
        val requests = Collections.synchronizedList(mutableListOf<AheadHttpRequest>())
        val client = AheadHttpClient(this)

        override suspend fun execute(request: AheadHttpRequest): AheadHttpResponse {
            requests += request
            return remaining.removeAt(0)
        }
    }

    private class FakeResponse(
        private val text: String,
        override val finalUri: URI,
        override val status: Int = 200,
    ) : AheadHttpResponse {
        override val responseHeaders: Map<String, List<String>> = emptyMap()
        override val byteStream: InputStream = ByteArrayInputStream(text.toByteArray())
        override fun cancel() = Unit
        override fun close() = Unit
    }

    private fun response(text: String, finalUri: String) = FakeResponse(text, URI(finalUri))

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
    }
}
