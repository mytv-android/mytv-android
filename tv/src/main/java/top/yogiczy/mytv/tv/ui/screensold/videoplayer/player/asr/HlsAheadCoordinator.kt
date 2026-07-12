package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr

import java.net.URI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/** Input owned by a player adapter; the coordinator never imports player-specific APIs. */
data class HlsAheadSource(
    val uri: String,
    val httpClient: AheadHttpClient,
    val hasLicenseOrDrm: Boolean,
    val hlsEvidence: Boolean,
)

data class AheadPipelineSession(
    val pipeline: AsrPipeline,
    val isStreaming: Boolean,
    val usesVad: Boolean,
)

fun interface AheadPipelineFactory {
    suspend fun create(): AheadPipelineSession?
}

interface HlsAheadPlayerAdapter {
    val fallbackAvailable: Boolean
    fun playbackPositionUs(): Long
    fun selectionPositionUs(): Long
    fun selectedAudioObservation(): HlsAudioTrackObservation?
    fun startFallback(generation: SourceGeneration)
    fun stopFallback()
    fun onAheadState(snapshot: AheadStateSnapshot)
    fun onAheadResult(generation: SourceGeneration, result: AsrResult)
}

class HlsAheadCoordinator(
    private val scope: CoroutineScope,
    private val pipelineFactory: AheadPipelineFactory,
    private val decoderFactory: HlsAheadDecoderFactory,
    private val adapter: HlsAheadPlayerAdapter,
    private val masterParser: HlsMasterPlaylistParser = HlsMasterPlaylistParser(),
    private val renditionSelector: HlsRenditionSelector = HlsRenditionSelector(),
) : AutoCloseable {
    private val stateMachine = HlsAheadStateMachine()
    private val lock = Any()

    private var source: HlsAheadSource? = null
    private var pinnedPlaylistUri: String? = null
    private var retrySelection: HlsMediaSelection? = null
    private var retryUsed = false
    private var resolverJob: Job? = null
    private var decoderEventJob: Job? = null
    private var decoderFrameJob: Job? = null
    private var resultJob: Job? = null
    private var decoder: MediaAheadDecoder? = null
    private var pipelineSession: AheadPipelineSession? = null
    private var resolvingResponse: AheadHttpResponse? = null

    fun start(source: HlsAheadSource) {
        stopCurrent(notifyDisabled = false)
        val snapshot = stateMachine.newGeneration(source.hlsEvidence && !source.hasLicenseOrDrm)
        synchronized(lock) {
            this.source = source
            pinnedPlaylistUri = null
            retrySelection = null
            retryUsed = false
        }
        publish(snapshot)
        if (snapshot.state != AheadAsrState.STARTING_AHEAD) return
        resolveAndStart(snapshot.generation, source)
    }

    fun seekTo(positionUs: Long) {
        val currentSource = synchronized(lock) { source } ?: return
        replaceGeneration(currentSource, positionUs.coerceAtLeast(0L), pinnedPlaylistUri)
    }

    fun updateSelectedAudio(observation: HlsAudioTrackObservation?) {
        val currentSource = synchronized(lock) { source } ?: return
        val currentGeneration = stateMachine.snapshot.generation
        if (observation != null && observation.generation != currentGeneration.value) return
        replaceGeneration(currentSource, adapter.playbackPositionUs().coerceAtLeast(0L), observation?.playlistUri)
    }

    fun notifyFallbackFrame(generation: SourceGeneration) {
        if (stateMachine.onFallbackActive(generation)) publish(stateMachine.snapshot)
    }

    fun stop() {
        stopCurrent(notifyDisabled = true)
    }

    override fun close() {
        stop()
    }

    private fun replaceGeneration(
        source: HlsAheadSource,
        positionUs: Long,
        pinnedPlaylistUri: String?,
    ) {
        stopCurrent(notifyDisabled = false)
        val snapshot = stateMachine.newGeneration(true)
        synchronized(lock) {
            this.source = source
            this.pinnedPlaylistUri = pinnedPlaylistUri
            retrySelection = null
            retryUsed = false
        }
        publish(snapshot)
        resolveAndStart(snapshot.generation, source, positionUs)
    }

    private fun resolveAndStart(
        generation: SourceGeneration,
        source: HlsAheadSource,
        initialPositionUs: Long? = null,
    ) {
        resolverJob = scope.launch {
            val masterResponse = try {
                source.httpClient.request(
                    AheadHttpRequest(
                        uri = URI(source.uri),
                        mode = AheadRequestMode.BLOCKING_PLAYLIST,
                    ),
                ).also { response ->
                    synchronized(lock) {
                        if (isCurrentGeneration(generation)) resolvingResponse = response
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onFailure(generation, AheadNetworkFailure("master request failed"))
                return@launch
            }
            val master = masterResponse.use { response ->
                clearResolvingResponse(response)
                if (response.status !in 200..299) {
                    onFailure(generation, AheadNetworkFailure("master response status=${response.status}"))
                    return@launch
                }
                response.finalUri.toString() to response.byteStream.bufferedReader().use { it.readText() }
            }
            if (!isStartingGeneration(generation)) return@launch

            when (val parsed = masterParser.parse(master.first, master.second)) {
                is HlsMasterParseResult.Rejected -> onFailure(generation, parsed.failure)
                HlsMasterParseResult.NotMaster -> startMedia(
                    generation = generation,
                    source = source,
                    playlistUri = master.first,
                    initialPositionUs = initialPositionUs,
                )
                is HlsMasterParseResult.Success -> {
                    val selection = renditionSelector.select(
                        master = parsed.playlist,
                        observation = adapter.selectedAudioObservation(),
                        pinnedPlaylistUri = synchronized(lock) { pinnedPlaylistUri },
                    ) ?: run {
                        onFailure(generation, NoCompatibleRenditionFailure("no compatible audio rendition"))
                        return@launch
                    }
                    synchronized(lock) {
                        if (isCurrentGeneration(generation)) {
                            retrySelection = selection.retry
                        }
                    }
                    startMedia(generation, source, selection.primary.playlistUri, initialPositionUs)
                }
            }
        }
    }

    private fun startMedia(
        generation: SourceGeneration,
        source: HlsAheadSource,
        playlistUri: String,
        initialPositionUs: Long?,
    ) {
        resolverJob = scope.launch {
            val response = try {
                source.httpClient.request(
                    AheadHttpRequest(
                        uri = URI(playlistUri),
                        mode = AheadRequestMode.BLOCKING_PLAYLIST,
                    ),
                ).also { fetched ->
                    synchronized(lock) {
                        if (isCurrentGeneration(generation)) resolvingResponse = fetched
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onFailure(generation, AheadNetworkFailure("media request failed"))
                return@launch
            }
            val fetchedMedia = response.use { mediaResponse ->
                clearResolvingResponse(mediaResponse)
                if (mediaResponse.status !in 200..299) {
                    onFailure(generation, AheadNetworkFailure("media response status=${mediaResponse.status}"))
                    return@launch
                }
                mediaResponse.finalUri.toString()
            }
            if (!isStartingGeneration(generation)) return@launch

            val session = pipelineFactory.create() ?: run {
                onFailure(generation, UnsupportedMediaFailure("ASR pipeline is unavailable"))
                return@launch
            }
            if (!isStartingGeneration(generation)) {
                session.pipeline.stop()
                return@launch
            }
            session.pipeline.start()
            val newDecoder = decoderFactory.create(fetchedMedia) {
                adapter.playbackPositionUs().coerceAtLeast(0L) to adapter.selectionPositionUs().coerceAtLeast(0L)
            }
            synchronized(lock) {
                if (!isCurrentGeneration(generation)) {
                    newDecoder.close()
                    session.pipeline.stop()
                    return@launch
                }
                pipelineSession = session
                decoder = newDecoder
            }
            attach(generation, session, newDecoder)
            initialPositionUs?.let(newDecoder::seekTo)
            newDecoder.start()
        }
    }

    private fun attach(
        generation: SourceGeneration,
        session: AheadPipelineSession,
        decoder: MediaAheadDecoder,
    ) {
        decoderEventJob = scope.launch {
            decoder.events.collect { event ->
                if (!isCurrentGeneration(generation) || currentDecoder() !== decoder) return@collect
                when (event) {
                    AheadDecoderEvent.Active -> {
                        if (stateMachine.onAheadActive(generation)) publish(stateMachine.snapshot)
                    }
                    is AheadDecoderEvent.Failure -> onFailure(generation, event.failure)
                }
            }
        }
        decoderFrameJob = scope.launch {
            decoder.frames.collect { frame ->
                if (!isCurrentGeneration(generation) || currentDecoder() !== decoder) return@collect
                if (session.isStreaming) {
                    session.pipeline.feed(frame)
                } else {
                    session.pipeline.feedAhead(frame)
                }
            }
        }
        resultJob = scope.launch {
            session.pipeline.subtitleFlow.collect { result ->
                if (isCurrentGeneration(generation) && currentSession() === session) {
                    adapter.onAheadResult(generation, result)
                }
            }
        }
    }

    private fun onFailure(generation: SourceGeneration, failure: HlsAheadFailure) {
        if (!isCurrentGeneration(generation) || !failure.isPermanent) return
        val retry = synchronized(lock) {
            if (!retryUsed && retrySelection != null) {
                retryUsed = true
                retrySelection.also { retrySelection = null }
            } else {
                null
            }
        }
        if (retry != null) {
            stopDecoderOnly()
            startMedia(generation, requireNotNull(synchronized(lock) { source }), retry.playlistUri, null)
            return
        }
        val snapshot = stateMachine.onPermanentFailure(generation, adapter.fallbackAvailable) ?: return
        stopDecoderAndPipeline()
        publish(snapshot)
        if (snapshot.state == AheadAsrState.FALLBACK_STARTING) adapter.startFallback(generation)
    }

    private fun stopCurrent(notifyDisabled: Boolean) {
        cancelRequestJobs()
        stopDecoderAndPipeline()
        adapter.stopFallback()
        synchronized(lock) {
            source = null
            pinnedPlaylistUri = null
            retrySelection = null
            retryUsed = false
        }
        val snapshot = stateMachine.disable()
        if (notifyDisabled) publish(snapshot)
    }

    private fun cancelRequestJobs() {
        val response = synchronized(lock) {
            resolvingResponse.also { resolvingResponse = null }
        }
        response?.cancel()
        resolverJob?.cancel()
        resolverJob = null
    }

    private fun clearResolvingResponse(response: AheadHttpResponse) {
        synchronized(lock) {
            if (resolvingResponse === response) resolvingResponse = null
        }
    }

    private fun stopDecoderOnly() {
        decoderEventJob?.cancel()
        decoderEventJob = null
        decoderFrameJob?.cancel()
        decoderFrameJob = null
        val decoderToClose = synchronized(lock) {
            decoder.also { decoder = null }
        }
        decoderToClose?.close()
    }

    private fun stopDecoderAndPipeline() {
        stopDecoderOnly()
        resultJob?.cancel()
        resultJob = null
        val sessionToStop = synchronized(lock) {
            pipelineSession.also { pipelineSession = null }
        }
        sessionToStop?.pipeline?.stop()
    }

    private fun publish(snapshot: AheadStateSnapshot) {
        adapter.onAheadState(snapshot)
    }

    private fun isStartingGeneration(generation: SourceGeneration): Boolean =
        isCurrentGeneration(generation) && stateMachine.snapshot.state == AheadAsrState.STARTING_AHEAD

    private fun isCurrentGeneration(generation: SourceGeneration): Boolean =
        stateMachine.snapshot.generation == generation

    private fun currentDecoder(): MediaAheadDecoder? = synchronized(lock) { decoder }

    private fun currentSession(): AheadPipelineSession? = synchronized(lock) { pipelineSession }
}
