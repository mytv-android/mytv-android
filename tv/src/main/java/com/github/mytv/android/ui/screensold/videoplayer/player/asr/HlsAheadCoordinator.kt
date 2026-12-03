package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import java.net.URI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class HlsAheadSource(
    val uri: String,
    val httpClient: AheadHttpClient,
    val hasLicenseOrDrm: Boolean,
    val hlsEvidence: Boolean,
    /** Whether the configured decoder can handle this source without the legacy HLS parser. */
    val decoderEligible: Boolean = hlsEvidence,
    val inheritedHeaders: Map<String, String> = emptyMap(),
    val sensitiveHeaderNames: Set<String> = emptySet(),
    /** Let a Media3-backed decoder resolve the original manifest and media timeline itself. */
    val delegateMediaResolutionToDecoder: Boolean = false,
    /** Generation-owned network stack used by the hidden Media3 decoder. */
    val httpStack: PlayerHttpStack? = null,
    /** 自解析器因加密拒绝时，同一代改由 Media3 解码器接手（等同 [delegateMediaResolutionToDecoder]），不走兜底 */
    val retryEncryptedWithDecoder: Boolean = false,
    /** 交给 Media3 解码器的 MIME 提示：清单类型只写在线路配置里、地址没有扩展名时用 */
    val mimeType: String? = null,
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
    fun onAheadPipelineConfigured(generation: SourceGeneration, isStreaming: Boolean, usesVad: Boolean)
}

class HlsAheadCoordinator(
    private val scope: CoroutineScope,
    private val pipelineFactory: AheadPipelineFactory,
    private val decoderFactory: HlsAheadDecoderFactory,
    private val adapter: HlsAheadPlayerAdapter,
    private val masterParser: HlsMasterPlaylistParser = HlsMasterPlaylistParser(),
    private val mediaParser: HlsMediaPlaylistParser = HlsMediaPlaylistParser(),
    private val renditionSelector: HlsRenditionSelector = HlsRenditionSelector(),
    /** 读/关播放列表响应体用（[scope] 通常是主线程） */
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    /** 设定的提前量（微秒）：领先喂音按它决定追赶到多远 */
    private val leadTimeUsProvider: () -> Long = { 0L },
) : AutoCloseable {
    private data class Ownership(val generation: SourceGeneration, val token: Long)
    private data class FetchedPlaylist(val finalUri: String, val text: String)
    private data class Teardown(
        val response: AheadHttpResponse?, val resolverJob: Job?,
        val decoderEventJob: Job?, val decoderFrameJob: Job?,
        val decoder: MediaAheadDecoder?, val resultJob: Job?,
        val pipelineSession: AheadPipelineSession?,
    )

    private val stateMachine = HlsAheadStateMachine()
    private val lock = Any()
    private var ownershipToken = 0L
    private var closed = false
    private var source: HlsAheadSource? = null
    private var sourceEligible = false
    private var selectedObservation: HlsAudioTrackObservation? = null
    private var pinnedPlaylistUri: String? = null
    private var retrySelection: HlsMediaSelection? = null
    private var retryUsed = false
    private var resolverJob: Job? = null
    private var resolvingResponse: AheadHttpResponse? = null
    private var decoderEventJob: Job? = null
    private var decoderFrameJob: Job? = null
    private var resultJob: Job? = null
    private var decoder: MediaAheadDecoder? = null
    private var pipelineSession: AheadPipelineSession? = null

    fun start(source: HlsAheadSource) {
        synchronized(lock) { if (closed) return }
        tearDown(invalidate(clearSource = true))
        val eligible = source.decoderEligible && !source.hasLicenseOrDrm
        val ownership = beginGeneration(source, eligible, adapter.selectedAudioObservation(), null) ?: return
        publish(stateMachine.snapshot)
        if (eligible) {
            if (source.delegateMediaResolutionToDecoder) {
                startMedia(ownership, source, source.uri, null, null, validatePlaylist = false)
            } else {
                resolveAndStart(ownership, source, null)
            }
        }
    }

    /** Starts a fallback-only generation with the same monotonic stale-callback guard as ahead. */
    fun startFallbackOnly(): SourceGeneration? {
        synchronized(lock) { if (closed) return null }
        tearDown(invalidate(clearSource = true))
        val snapshot = synchronized(lock) {
            if (closed) return null
            ownershipToken++
            val starting = stateMachine.newGeneration(enabled = true)
            source = null
            sourceEligible = false
            selectedObservation = adapter.selectedAudioObservation()
            pinnedPlaylistUri = null
            retrySelection = null
            retryUsed = false
            stateMachine.onPermanentFailure(starting.generation, adapter.fallbackAvailable)
                ?: return null
        }
        publish(snapshot)
        if (snapshot.state == AheadAsrState.FALLBACK_STARTING) {
            adapter.startFallback(snapshot.generation)
        }
        return snapshot.generation
    }

    fun seekTo(positionUs: Long) {
        val current = synchronized(lock) {
            if (closed) return
            Triple(source ?: return, sourceEligible, selectedObservation)
        }
        val pinned = synchronized(lock) { pinnedPlaylistUri }
        tearDown(invalidate(clearSource = true))
        val ownership = beginGeneration(current.first, current.second, current.third, pinned) ?: return
        publish(stateMachine.snapshot)
        if (current.second) {
            if (current.first.delegateMediaResolutionToDecoder) {
                startMedia(
                    ownership,
                    current.first,
                    current.first.uri,
                    null,
                    positionUs,
                    validatePlaylist = false,
                )
            } else {
                resolveAndStart(ownership, current.first, positionUs)
            }
        }
    }

    fun updateSelectedAudio(observation: HlsAudioTrackObservation?) {
        val current = synchronized(lock) {
            if (closed) return
            val currentSource = source ?: return
            if (observation != null && observation.generation != stateMachine.snapshot.generation.value) return
            currentSource to sourceEligible
        }
        tearDown(invalidate(clearSource = true))
        val ownership = beginGeneration(current.first, current.second, observation, observation?.playlistUri) ?: return
        publish(stateMachine.snapshot)
        if (current.second) {
            val initialPositionUs = adapter.playbackPositionUs().coerceAtLeast(0L)
            if (current.first.delegateMediaResolutionToDecoder) {
                startMedia(
                    ownership,
                    current.first,
                    current.first.uri,
                    null,
                    initialPositionUs,
                    validatePlaylist = false,
                )
            } else {
                resolveAndStart(ownership, current.first, initialPositionUs)
            }
        }
    }

    /**
     * 实际领先量（微秒）：已送入识别的最新音频 PTS 减去当前播放位置。
     * 仅领先识别运行中且管线能报告喂音位置时有值，供播放器信息显示。
     */
    fun currentLeadUs(): Long? {
        val session = synchronized(lock) {
            if (closed || stateMachine.snapshot.state != AheadAsrState.AHEAD_ACTIVE) return null
            pipelineSession
        } ?: return null
        val fedPtsUs = session.pipeline.lastFedPtsUs
        if (fedPtsUs < 0) return null
        return fedPtsUs - adapter.playbackPositionUs()
    }

    fun notifyFallbackFrame(generation: SourceGeneration) {
        val publish = synchronized(lock) {
            !closed && stateMachine.onFallbackActive(generation)
        }
        if (publish) publish(stateMachine.snapshot)
    }

    fun notifyFallbackUnavailable(generation: SourceGeneration) {
        val publish = synchronized(lock) {
            !closed && stateMachine.onFallbackUnavailable(generation)
        }
        if (publish) publish(stateMachine.snapshot)
    }

    fun stop() {
        synchronized(lock) { if (closed) return }
        val teardown = invalidate(clearSource = true)
        tearDown(teardown)
        publish(stateMachine.snapshot)
    }

    override fun close() {
        synchronized(lock) {
            if (closed) return
            closed = true
        }
        val teardown = invalidate(clearSource = true)
        tearDown(teardown)
        publish(stateMachine.snapshot)
    }

    private fun beginGeneration(
        source: HlsAheadSource,
        eligible: Boolean,
        observation: HlsAudioTrackObservation?,
        pinnedUri: String?,
    ): Ownership? = synchronized(lock) {
        if (closed) return null
        ownershipToken++
        val snapshot = stateMachine.newGeneration(eligible)
        this.source = source
        sourceEligible = eligible
        selectedObservation = observation
        pinnedPlaylistUri = pinnedUri
        retrySelection = null
        retryUsed = false
        Ownership(snapshot.generation, ownershipToken)
    }

    private fun invalidate(clearSource: Boolean): Teardown = synchronized(lock) {
        ownershipToken++
        stateMachine.newGeneration(false)
        val teardown = Teardown(
            resolvingResponse, resolverJob, decoderEventJob, decoderFrameJob,
            decoder, resultJob, pipelineSession,
        )
        resolvingResponse = null
        resolverJob = null
        decoderEventJob = null
        decoderFrameJob = null
        decoder = null
        resultJob = null
        pipelineSession = null
        retrySelection = null
        retryUsed = false
        if (clearSource) {
            source = null
            sourceEligible = false
            selectedObservation = null
            pinnedPlaylistUri = null
        }
        teardown
    }

    private fun tearDown(teardown: Teardown) {
        teardown.response?.cancel()
        teardown.resolverJob?.cancel()
        teardown.decoderEventJob?.cancel()
        teardown.decoderFrameJob?.cancel()
        teardown.decoder?.close()
        teardown.resultJob?.cancel()
        teardown.pipelineSession?.pipeline?.stop()
        adapter.stopFallback()
    }

    private fun resolveAndStart(
        ownership: Ownership,
        source: HlsAheadSource,
        initialPositionUs: Long?,
    ) {
        assignResolver(ownership) {
            val master = fetchPlaylist(ownership, source, source.uri) ?: return@assignResolver
            if (!owns(ownership, AheadAsrState.STARTING_AHEAD)) return@assignResolver
            when (val parsed = masterParser.parse(master.finalUri, master.text)) {
                is HlsMasterParseResult.Rejected -> onFailure(ownership, parsed.failure)
                HlsMasterParseResult.NotMaster -> startMedia(
                    ownership, source, master.finalUri, master, initialPositionUs,
                )
                is HlsMasterParseResult.Success -> {
                    val plan = renditionSelector.select(
                        parsed.playlist,
                        synchronized(lock) { selectedObservation },
                        synchronized(lock) { pinnedPlaylistUri },
                    ) ?: run {
                        onFailure(ownership, NoCompatibleRenditionFailure("no compatible audio rendition"))
                        return@assignResolver
                    }
                    synchronized(lock) {
                        if (!ownsLocked(ownership, AheadAsrState.STARTING_AHEAD)) return@assignResolver
                        retrySelection = plan.retry
                    }
                    startMedia(ownership, source, plan.primary.playlistUri, null, initialPositionUs)
                }
            }
        }
    }

    private fun startMedia(
        ownership: Ownership,
        source: HlsAheadSource,
        playlistUri: String,
        prefetched: FetchedPlaylist?,
        initialPositionUs: Long?,
        validatePlaylist: Boolean = true,
    ) {
        assignResolver(ownership) {
            val media = if (validatePlaylist) {
                prefetched ?: fetchPlaylist(ownership, source, playlistUri)
                    ?: return@assignResolver
            } else {
                FetchedPlaylist(playlistUri, "")
            }
            if (!owns(ownership, AheadAsrState.STARTING_AHEAD, AheadAsrState.AHEAD_ACTIVE)) return@assignResolver
            if (validatePlaylist) {
                validateMediaPlaylist(media)?.let {
                    onFailure(ownership, it)
                    return@assignResolver
                }
            }
            val session = pipelineFactory.create() ?: run {
                onFailure(ownership, UnsupportedMediaFailure("ASR pipeline is unavailable"))
                return@assignResolver
            }
            if (!owns(ownership, AheadAsrState.STARTING_AHEAD, AheadAsrState.AHEAD_ACTIVE)) {
                session.pipeline.stop()
                return@assignResolver
            }
            session.pipeline.aheadPlayheadUs = { adapter.playbackPositionUs() }
            session.pipeline.aheadTargetLeadUs = leadTimeUsProvider
            session.pipeline.start()
            if (!owns(ownership, AheadAsrState.STARTING_AHEAD, AheadAsrState.AHEAD_ACTIVE)) {
                session.pipeline.stop()
                return@assignResolver
            }
            val newDecoder = decoderFactory.create(source, media.finalUri) {
                adapter.playbackPositionUs().coerceAtLeast(0L) to
                    adapter.selectionPositionUs().coerceAtLeast(0L)
            }
            if (!owns(ownership, AheadAsrState.STARTING_AHEAD, AheadAsrState.AHEAD_ACTIVE)) {
                newDecoder.close()
                session.pipeline.stop()
                return@assignResolver
            }
            initialPositionUs?.let(newDecoder::seekTo)
            if (!attach(ownership, session, newDecoder)) {
                newDecoder.close()
                session.pipeline.stop()
                return@assignResolver
            }
            // Snapshot pipeline config under lock; callback outside lock to avoid
            // reentrant teardown (adapter may publish state that triggers one).
            var rejectedTeardown: Teardown? = null
            val pipelineConfig = synchronized(lock) {
                if (!ownsAttachedLocked(ownership, session, newDecoder)) {
                    rejectedTeardown = takeAttachedRuntimeLocked(ownership, session, newDecoder)
                    null
                } else {
                    Triple(ownership.generation, session.isStreaming, session.usesVad)
                }
            }
            if (pipelineConfig == null) {
                releaseRuntime(rejectedTeardown)
                return@assignResolver
            }
            adapter.onAheadPipelineConfigured(
                pipelineConfig.first, pipelineConfig.second, pipelineConfig.third,
            )
            // Re-check ownership and exact attachment after the unlocked callback.
            // A reentrant stop/start/seek may already own and tear down this runtime.
            var callbackTeardown: Teardown? = null
            val startDecoder = synchronized(lock) {
                if (!ownsAttachedLocked(ownership, session, newDecoder)) {
                    callbackTeardown = takeAttachedRuntimeLocked(ownership, session, newDecoder)
                    false
                } else {
                    newDecoder.start { frame ->
                        if (!owns(
                                ownership,
                                AheadAsrState.STARTING_AHEAD,
                                AheadAsrState.AHEAD_ACTIVE,
                            ) || currentDecoder() !== newDecoder
                        ) return@start
                        // 流式与离线都走挂起式背压：解码器整段突发输出时不丢帧
                        session.pipeline.feedAhead(frame)
                    }
                    true
                }
            }
            if (!startDecoder) {
                releaseRuntime(callbackTeardown)
                return@assignResolver
            }
            if (!owns(ownership, AheadAsrState.STARTING_AHEAD, AheadAsrState.AHEAD_ACTIVE)) {
                detachRuntime(ownership)
            }
        }
    }

    private fun assignResolver(
        ownership: Ownership,
        block: suspend CoroutineScope.() -> Unit,
    ) {
        val job = scope.launch(start = CoroutineStart.LAZY) { block() }
        synchronized(lock) {
            if (!ownsLocked(ownership, AheadAsrState.STARTING_AHEAD, AheadAsrState.AHEAD_ACTIVE)) {
                job.cancel()
                return
            }
            resolverJob = job
        }
        job.start()
    }

    private suspend fun fetchPlaylist(
        ownership: Ownership,
        source: HlsAheadSource,
        uri: String,
    ): FetchedPlaylist? {
        var backoffMs = INITIAL_RETRY_DELAY_MS
        while (owns(ownership, AheadAsrState.STARTING_AHEAD, AheadAsrState.AHEAD_ACTIVE)) {
            try {
                val response = source.httpClient.request(
                    AheadHttpRequest(
                        uri = URI(uri),
                        inheritedHeaders = source.inheritedHeaders,
                        sensitiveHeaderNames = source.sensitiveHeaderNames,
                        mode = AheadRequestMode.BLOCKING_PLAYLIST,
                    ),
                )
                if (!registerResponse(ownership, response)) return null
                try {
                    if (response.status in 200..299) {
                        // 协调器跑在播放器主线程作用域：读响应体、关闭响应都可能读 socket，在主线程上会抛
                        // NetworkOnMainThreadException，被当成网络失败按退避重试，领先起步要晚好几秒
                        val text = withContext(ioDispatcher) {
                            response.byteStream.bufferedReader().use { it.readText() }
                        }
                        if (!owns(
                                ownership,
                                AheadAsrState.STARTING_AHEAD,
                                AheadAsrState.AHEAD_ACTIVE,
                            )
                        ) return null
                        return FetchedPlaylist(response.finalUri.toString(), text)
                    }
                    if (!isTransientStatus(response.status)) {
                        onFailure(
                            ownership,
                            AheadNetworkFailure(
                                "playlist response status=${response.status}",
                                isPermanent = true,
                            ),
                        )
                        return null
                    }
                } finally {
                    clearResponse(response)
                    withContext(NonCancellable + ioDispatcher) { response.close() }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (!owns(ownership, AheadAsrState.STARTING_AHEAD, AheadAsrState.AHEAD_ACTIVE)) return null
            }
            delay(backoffMs)
            backoffMs = (backoffMs * 2L).coerceAtMost(MAX_RETRY_DELAY_MS)
        }
        return null
    }

    private suspend fun registerResponse(ownership: Ownership, response: AheadHttpResponse): Boolean {
        val accepted = synchronized(lock) {
            if (ownsLocked(ownership, AheadAsrState.STARTING_AHEAD, AheadAsrState.AHEAD_ACTIVE)) {
                resolvingResponse = response
                true
            } else false
        }
        if (!accepted) {
            response.cancel()
            // close() 会为回收连接去读/排空响应体（socket 读）；协调器跑在播放器主线程作用域，
            // 换台恰好撞上播放列表请求返回时会走到这里，必须切到 IO 上关
            withContext(NonCancellable + ioDispatcher) { response.close() }
        }
        return accepted
    }

    private fun clearResponse(response: AheadHttpResponse) {
        synchronized(lock) { if (resolvingResponse === response) resolvingResponse = null }
    }

    private fun validateMediaPlaylist(media: FetchedPlaylist): HlsAheadFailure? {
        val playlist = mediaParser.parse(media.finalUri, media.text)
            ?: return UnsupportedPlaylistFeatureFailure("selected URI is not a valid media playlist")
        val reason = playlist.unsupportedReason ?: return null
        return if (playlist.segments.any { it.encryption != null } || reason.contains("encrypt", true)) {
            EncryptionOrDrmFailure(reason)
        } else UnsupportedPlaylistFeatureFailure(reason)
    }

    private fun attach(
        ownership: Ownership,
        session: AheadPipelineSession,
        newDecoder: MediaAheadDecoder,
    ): Boolean {
        val eventJob = scope.launch(start = CoroutineStart.LAZY) {
            newDecoder.events.collect { event ->
                if (!owns(ownership, AheadAsrState.STARTING_AHEAD, AheadAsrState.AHEAD_ACTIVE) ||
                    currentDecoder() !== newDecoder
                ) return@collect
                when (event) {
                    AheadDecoderEvent.Active -> if (stateMachine.onAheadActive(ownership.generation)) {
                        publish(stateMachine.snapshot)
                    }
                    is AheadDecoderEvent.Failure -> onFailure(ownership, event.failure)
                }
            }
        }
        val subtitleJob = scope.launch(start = CoroutineStart.LAZY) {
            session.pipeline.subtitleFlow.collect { result ->
                if (owns(ownership, AheadAsrState.STARTING_AHEAD, AheadAsrState.AHEAD_ACTIVE) &&
                    currentSession() === session
                ) adapter.onAheadResult(ownership.generation, result)
            }
        }
        synchronized(lock) {
            if (!ownsLocked(ownership, AheadAsrState.STARTING_AHEAD, AheadAsrState.AHEAD_ACTIVE)) {
                eventJob.cancel(); subtitleJob.cancel()
                return false
            }
            pipelineSession = session
            decoder = newDecoder
            decoderEventJob = eventJob
            decoderFrameJob = null
            resultJob = subtitleJob
            resolverJob = null
        }
        eventJob.start(); subtitleJob.start()
        return owns(ownership, AheadAsrState.STARTING_AHEAD, AheadAsrState.AHEAD_ACTIVE)
    }

    private fun ownsAttachedLocked(
        ownership: Ownership,
        session: AheadPipelineSession,
        attachedDecoder: MediaAheadDecoder,
    ): Boolean = ownsLocked(ownership, AheadAsrState.STARTING_AHEAD, AheadAsrState.AHEAD_ACTIVE) &&
        decoder === attachedDecoder && pipelineSession === session

    private fun takeAttachedRuntimeLocked(
        ownership: Ownership,
        session: AheadPipelineSession,
        attachedDecoder: MediaAheadDecoder,
    ): Teardown? {
        if (ownership.token != ownershipToken ||
            ownership.generation != stateMachine.snapshot.generation ||
            decoder !== attachedDecoder || pipelineSession !== session
        ) return null
        val teardown = Teardown(
            null,
            null,
            decoderEventJob,
            decoderFrameJob,
            attachedDecoder,
            resultJob,
            session,
        )
        decoderEventJob = null
        decoderFrameJob = null
        decoder = null
        resultJob = null
        pipelineSession = null
        return teardown
    }

    private fun releaseRuntime(teardown: Teardown?) {
        teardown ?: return
        teardown.decoderEventJob?.cancel()
        teardown.decoderFrameJob?.cancel()
        teardown.decoder?.close()
        teardown.resultJob?.cancel()
        teardown.pipelineSession?.pipeline?.stop()
    }

    private fun onFailure(ownership: Ownership, failure: HlsAheadFailure) {
        if (!failure.isPermanent ||
            !owns(ownership, AheadAsrState.STARTING_AHEAD, AheadAsrState.AHEAD_ACTIVE)
        ) return
        // 加密的备选音轨同样是加密的，不必先试备选
        if (failure is EncryptionOrDrmFailure && retryEncryptedWithDecoder(ownership)) return
        val retry = synchronized(lock) {
            if (!retryUsed && retrySelection != null) {
                retryUsed = true
                retrySelection.also { retrySelection = null }
            } else null
        }
        if (retry != null) {
            val currentSource = synchronized(lock) { source } ?: return
            detachRuntime(ownership)
            if (owns(ownership, AheadAsrState.STARTING_AHEAD, AheadAsrState.AHEAD_ACTIVE)) {
                startMedia(ownership, currentSource, retry.playlistUri, null, null)
            }
            return
        }
        val snapshot = synchronized(lock) {
            stateMachine.onPermanentFailure(
                ownership.generation, adapter.fallbackAvailable,
            )
        } ?: return
        detachRuntime(ownership)
        publish(snapshot)
        if (snapshot.state == AheadAsrState.FALLBACK_STARTING) adapter.startFallback(ownership.generation)
    }

    /**
     * 自解析器因加密拒绝（EXT-X-KEY 的 AES-128 / SAMPLE-AES、SESSION-KEY）且来源允许时，同一代改由
     * Media3 解码器解析原始地址（Media3 能解密），不走兜底；之后的 seek / 换音轨也直接用它。返回是否已接手。
     */
    private fun retryEncryptedWithDecoder(ownership: Ownership): Boolean {
        val delegated = synchronized(lock) {
            val current = source ?: return false
            if (!current.retryEncryptedWithDecoder || current.delegateMediaResolutionToDecoder ||
                !ownsLocked(ownership, AheadAsrState.STARTING_AHEAD, AheadAsrState.AHEAD_ACTIVE)
            ) return false
            current.copy(delegateMediaResolutionToDecoder = true).also {
                source = it
                retrySelection = null
                pinnedPlaylistUri = null
            }
        }
        detachRuntime(ownership)
        if (owns(ownership, AheadAsrState.STARTING_AHEAD, AheadAsrState.AHEAD_ACTIVE)) {
            startMedia(ownership, delegated, delegated.uri, null, null, validatePlaylist = false)
        }
        return true
    }

    private fun detachRuntime(ownership: Ownership) {
        val teardown = synchronized(lock) {
            if (ownership.token != ownershipToken ||
                ownership.generation != stateMachine.snapshot.generation
            ) return
            val result = Teardown(
                null,
                null,
                decoderEventJob,
                decoderFrameJob,
                decoder,
                resultJob,
                pipelineSession,
            )
            decoderEventJob = null
            decoderFrameJob = null
            decoder = null
            resultJob = null
            pipelineSession = null
            result
        }
        releaseRuntime(teardown)
    }

    private fun owns(ownership: Ownership, vararg states: AheadAsrState): Boolean = synchronized(lock) {
        ownsLocked(ownership, *states)
    }

    private fun ownsLocked(ownership: Ownership, vararg states: AheadAsrState): Boolean {
        val snapshot = stateMachine.snapshot
        return !closed && ownership.token == ownershipToken && ownership.generation == snapshot.generation &&
            snapshot.state in states
    }

    private fun publish(snapshot: AheadStateSnapshot) = adapter.onAheadState(snapshot)
    private fun currentDecoder(): MediaAheadDecoder? = synchronized(lock) { decoder }
    private fun currentSession(): AheadPipelineSession? = synchronized(lock) { pipelineSession }
    private fun isTransientStatus(status: Int) = status == 408 || status == 425 || status == 429 || status >= 500

    private companion object {
        const val INITIAL_RETRY_DELAY_MS = 250L
        const val MAX_RETRY_DELAY_MS = 2_000L
    }
}
