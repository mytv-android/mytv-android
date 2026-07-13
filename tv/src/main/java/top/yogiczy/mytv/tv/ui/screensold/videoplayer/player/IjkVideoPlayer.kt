package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player

import android.content.Context
import android.graphics.SurfaceTexture
import android.os.Build
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.TextureView
import android.view.TextureView.SurfaceTextureListener
import androidx.annotation.OptIn
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import com.google.common.collect.ImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yogiczy.mytv.core.data.entities.channel.ChannelLine
import top.yogiczy.mytv.core.data.utils.Globals
import top.yogiczy.mytv.core.data.utils.Logger
import top.yogiczy.mytv.core.data.utils.Loggable
import top.yogiczy.mytv.core.util.utils.toHeaders
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr.AheadAsrState
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr.AheadHttpClient
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr.AheadHttpRequest
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr.AheadHttpResponse
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr.AheadHttpTransport
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr.AheadLogSanitizer
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr.AheadPipelineFactory
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr.AheadPipelineSession
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr.AheadStateSnapshot
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr.AsrOfflineScheduling
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr.AsrPipeline
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr.AsrResult
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr.HlsAheadCoordinator
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr.HlsAheadDecoderFactory
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr.HlsAheadMediaDecoder
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr.HlsAheadPlayerAdapter
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr.HlsAheadSource
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr.HlsAudioTrackObservation
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr.IjkNativePcmTap
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr.PlayerHttpStack
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr.PlayerHttpStackFactory
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr.SourceGeneration
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr.VadDetector
import top.yogiczy.mytv.tv.ui.utils.Configs
import tv.danmaku.ijk.media.player.misc.IjkTrackInfo
import tv.danmaku.ijk.media.player.IMediaPlayer
import tv.danmaku.ijk.media.player.IjkLibLoader
import tv.danmaku.ijk.media.player.IjkMediaMeta
import tv.danmaku.ijk.media.player.IjkMediaPlayer
import tv.danmaku.ijk.media.player.IjkTimedText
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resumeWithException
import kotlin.math.max
import okhttp3.Call
import okhttp3.Request
import okhttp3.Response

internal data class IjkAudioTrackIdentity(
    val nativeTrackId: String?,
    val language: String?,
    val label: String?,
    val codec: String?,
    val channelCount: Int?,
    val bitrate: Int?,
) {
    fun toObservation(generation: Long) = HlsAudioTrackObservation(
        language = language,
        label = label,
        channelCount = channelCount,
        codec = codec,
        bitrate = bitrate,
        nativeTrackId = nativeTrackId,
        generation = generation,
    )
}

internal data class IjkObservationReduction(
    val identity: IjkAudioTrackIdentity?,
    val generation: Long,
    val changed: Boolean,
)

internal fun reduceIjkSelectedAudioObservation(
    previousIdentity: IjkAudioTrackIdentity?,
    selectedIdentity: IjkAudioTrackIdentity?,
    generation: Long,
): IjkObservationReduction = if (previousIdentity == selectedIdentity) {
    IjkObservationReduction(previousIdentity, generation, changed = false)
} else {
    IjkObservationReduction(selectedIdentity, generation + 1L, changed = true)
}

internal fun ijkPlaybackPositionUs(currentPositionMs: Long): Long =
    currentPositionMs.coerceAtLeast(0L) * 1_000L

internal fun shouldDeferIjkNativePipeline(hlsAheadEligible: Boolean): Boolean = hlsAheadEligible

internal fun acceptsIjkFallbackFrame(activeGeneration: Long, frameGeneration: Long): Boolean =
    activeGeneration == frameGeneration

internal class IjkFallbackLiveness(private val timeoutMs: Long) {
    private var playingElapsedMs = 0L

    fun advance(elapsedMs: Long, isPlaying: Boolean): Boolean {
        if (isPlaying) playingElapsedMs += elapsedMs.coerceAtLeast(0L)
        return playingElapsedMs >= timeoutMs
    }
}

private const val FALLBACK_LIVENESS_TIMEOUT_MS = 5_000L
private const val FALLBACK_LIVENESS_TICK_MS = 100L

@OptIn(UnstableApi::class)
class IjkVideoPlayer(
    private val context: Context,
    private val coroutineScope: CoroutineScope,
) : VideoPlayer(coroutineScope),
    IMediaPlayer.OnPreparedListener,
    IMediaPlayer.OnVideoSizeChangedListener,
    IMediaPlayer.OnErrorListener,
    IMediaPlayer.OnTimedTextListener,
    IMediaPlayer.OnSeekCompleteListener,
    IMediaPlayer.OnCompletionListener {

    private val logger = Logger.create("IjkVideoPlayer")
    private var ijkLibLoader: IjkLibLoader? = null
    private var initJob: Job? = null
    private var initialized = false

    private fun createIjkLibLoader(): IjkLibLoader {
        val abi = Build.SUPPORTED_ABIS.firstOrNull { it in NativeComponent.IJK.sha256ByAbi }
            ?: throw UnsatisfiedLinkError("No supported ABI for IJK")
        val abiDir = File(File(Globals.fileDir, NativeComponent.IJK.dirName), abi)
        return IjkLibLoader { libName ->
            val soFile = File(abiDir, "lib${libName}.so")
            if (!soFile.exists()) {
                throw UnsatisfiedLinkError("IJK native lib not found: $soFile")
            }
            // .so already loaded by NativeLibraryManager.ensureLoaded() — just verify existence
        }
    }

    private var _player: IjkMediaPlayer? = null
    private val player: IjkMediaPlayer
        get() = _player ?: run {
            val loader = ijkLibLoader
            if (loader == null || !initialized) {
                logger.w("Player accessed before initialization completed")
                throw IllegalStateException("IJK player not initialized")
            }
            IjkMediaPlayer(loader).also { _player = it }
        }
    private var cacheSurfaceView: SurfaceView? = null
    private var cacheSurfaceHolderCallback: SurfaceHolder.Callback? = null
    private var cacheSurfaceTexture: Surface? = null
    private var updateJob: Job? = null
    private var prepareJob: Job? = null

    private var asrPipeline: AsrPipeline? = null
    private var ijkAudioTap: IjkNativePcmTap? = null
    private var asrTapCollectJob: Job? = null
    private var asrSubtitleCollectJob: Job? = null
    private var fallbackPipelineInitJob: Job? = null
    private var fallbackLivenessJob: Job? = null
    private var hlsAheadEnabled = false
    private var activeAheadDataSourceFactory: androidx.media3.datasource.DefaultDataSource.Factory? = null
    private var selectedAudioIdentity: IjkAudioTrackIdentity? = null
    private var audioObservationGeneration = 0L
    private var selectedAudioObservation: HlsAudioTrackObservation? = null
    private var latestAheadGeneration = SourceGeneration(0L)
    private val fallbackFrameGeneration = AtomicLong(Long.MIN_VALUE)
    private val fallbackFirstFrameGeneration = AtomicLong(Long.MIN_VALUE)

    private val aheadCoordinator = HlsAheadCoordinator(
        scope = coroutineScope,
        pipelineFactory = AheadPipelineFactory { createAheadPipelineSession() },
        decoderFactory = HlsAheadDecoderFactory { playlistUri, playbackPositionsUsProvider ->
            HlsAheadMediaDecoder(
                playlistUrl = playlistUri,
                dataSourceFactory = checkNotNull(activeAheadDataSourceFactory),
                scope = coroutineScope,
                playbackPositionsUsProvider = playbackPositionsUsProvider,
                leadTimeUsProvider = { Configs.videoPlayerASRLeadTimeMs.coerceAtLeast(0) * 1_000L },
            )
        },
        adapter = IjkAheadAdapter(),
    )

    private fun attachSurfaceHolder(holder: SurfaceHolder) {
        if (!initialized) return
        if (!holder.surface.isValid) return
        try {
            player.setDisplay(holder)
        } catch (e: Exception) {
            logger.e("绑定IJK SurfaceHolder失败: ${e.message}", e)
        }
    }

    private fun detachSurfaceHolder() {
        try {
            _player?.setDisplay(null)
        } catch (e: Exception) {
            logger.e("解绑IJK SurfaceHolder失败: ${e.message}", e)
        }
    }

    private suspend fun copyModelBinToCache(): File? = withContext(Dispatchers.IO) {
        val file = File(context.cacheDir, "model.bin")
        try {
            context.assets.open("model.bin").use { inputStream ->
                file.outputStream().use { outputStream ->
                    inputStream.copyTo(outputStream)
                }
            }
            file
        } catch (e: java.io.IOException) {
            e.printStackTrace()
            logger.e("复制av3a模型文件失败: ${e.message}")
            null
        }
    }

    private fun setOption(
        userAgent: String = "okhttp",
        proxy: String? = null,
        av3aModelFile: File? = null,
    ) {
        // IjkMediaPlayer.native_setLogLevel(IjkMediaPlayer.IJK_LOG_DEBUG)
        av3aModelFile?.let { file ->
            player.setOption(IjkMediaPlayer.OPT_CATEGORY_CODEC, "av3a_model_path", file.absolutePath)
        }
        player.apply {
            // setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "dns_cache_clear", 1)
            // setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "dns_cache_timeout", 0)
            // 回看 MPEG-TS：允许使用 HTTP Range 从断点透明重连
            setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "seekable", 1)
            setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "reconnect", 1)
            setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "reconnect_streamed", 0)
            setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "multiple_requests", 1)  // 允许多次请求
            // 当前 FFmpeg 中无效，删除
            // setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "auto_reconnect", 1)
            // setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "http-detect-range-support", 0)
            // 禁用ICY metadata，避免某些HTTP流解析失败
            setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "icy", 0)
            setOption(
                IjkMediaPlayer.OPT_CATEGORY_FORMAT,
                "timeout",
                (Configs.videoPlayerLoadTimeout * 1000L).toLong()
            )
            var fflags = ""
            if (Configs.videoPlayerApplyBetterDetection) {
                setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "enable-accurate-seek", 1)
                setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "seek2any", 1)
                fflags = "+discardcorrupt+genpts+nobuffer"
                setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "analyzeduration", 5000000L) //5s
                setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "probesize", 10000000L) //10MB
                // setOption(IjkMediaPlayer.OPT_CATEGORY_CODEC, "skip_loop_filter",0) //设置是否开启环路过滤: 0开启，画面质量高，解码开销大，48关闭，画面质量差点，解码开销小
            }else{
                fflags = "+fastseek+nobuffer"
                setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "seek2any", 0)
                setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "enable-accurate-seek", 0)
                setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "analyzeduration", 1000L * 100) //100ms
                setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "probesize", 10240L) //10KB
                // setOption(IjkMediaPlayer.OPT_CATEGORY_CODEC, "skip_loop_filter",48) //设置是否开启环路过滤: 0开启，画面质量高，解码开销大，48关闭，画面质量差点，解码开销小
            }
            setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "fflags", fflags)
            setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "allowed_extensions", "ALL")
            setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "soundtouch", 1)
            if (Configs.videoPlayerForceSoftDecode)
                setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "mediacodec", 0)
            else{
                setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "mediacodec", 1)
                setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "mediacodec-all-videos", 1)
                setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "mediacodec-hevc", 1)
                setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "mediacodec-handle-resolution-change", 1)
            }
            setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "protocol_whitelist", "async,cache,crypto,file,http,https,ijkhttphook,ijkinject,ijklivehook,ijklongurl,ijksegment,ijktcphook,pipe,rtp,tcp,tls,udp,rtmp,rtsp,data")
            setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "opensles", 0)
            setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "framedrop", 5)
            setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "fast", 1)

            if (!proxy.isNullOrBlank()) {
                // FFmpeg支持HTTP/HTTPS/SOCKS5代理
                setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "http_proxy", proxy)
                try {
                    val proxyUri = android.net.Uri.parse(proxy)
                    val scheme = proxyUri.scheme?.lowercase()
                    val proxyType = when (scheme) {
                        "socks", "socks5", "socks4" -> "SOCKS5"
                        "https" -> "HTTPS"
                        "http" -> "HTTP"
                        else -> "HTTP"
                    }
                    logger.i("应用${proxyType}代理: $proxy")
                } catch (e: Exception) {
                    logger.i("应用代理: $proxy")
                }
            }

            // rtsp设置 https://ffmpeg.org/ffmpeg-protocols.html#rtsp
            val transport = if (Configs.videoPlayerRtspTransport == Configs.RtspTransport.TCP) "tcp" else "udp"
            setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "rtsp_transport", transport)
            // setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "buffer_size", 1316 * 512)
            setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "max-buffer-size", getAvailableMemory(context).toLong())
            setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "infbuf", 1)  // 无限读
            setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "flush_packets", 1L)
            setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "min-frames",
                    max(25L, (Configs.videoPlayerBufferTime.toLong() * 0.03).toLong())
            )
            setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "start-on-prepared", 1)
            setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "user_agent", userAgent)
            //  关闭播放器缓冲，这个必须关闭，否则会出现播放一段时间后，一直卡住，控制台打印 FFP_MSG_BUFFERING_START
            setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "packet-buffering", 0)
            setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "subtitle", 1)

            // ASR PCM hook (only meaningful when the patched libijkplayer.so is in place)
            if (Configs.videoPlayerRealTimeASR) {
                setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "asr-pcm-callback", 1L)
            }
        }
    }

    private fun resolveASRModelForPlayback(preferredModelId: String): ASRModel? {
        val selected = ASRModels.findById(preferredModelId) ?: return null
        if (!Configs.videoPlayerASRAutoStreamingFallback || selected.isStreaming) return selected
        return ASRModelManager.findDownloadedStreamingModel(selected.language) ?: selected
    }

    private suspend fun createPipelineSession(ahead: Boolean): AheadPipelineSession? {
        if (!Configs.videoPlayerRealTimeASR) return null
        val configuredModel = ASRModels.findById(Configs.videoPlayerASRModel) ?: return null
        val model = if (ahead) configuredModel else resolveASRModelForPlayback(configuredModel.id) ?: return null
        if (!SherpaNativeLoader.ensureLoaded()) return null
        return withContext(Dispatchers.IO) {
            if (model.isStreaming) {
                val engine = SherpaOnnxStreamingASREngine(model)
                try {
                    if (!engine.initialize()) {
                        engine.release()
                        return@withContext null
                    }
                    currentCoroutineContext().ensureActive()
                } catch (e: CancellationException) {
                    engine.release()
                    throw e
                }
                AheadPipelineSession(AsrPipeline(engine, coroutineScope), true, false)
            } else {
                val engine = SherpaOnnxASREngine(model)
                try {
                    if (!engine.initialize()) {
                        engine.release()
                        return@withContext null
                    }
                    currentCoroutineContext().ensureActive()
                } catch (e: CancellationException) {
                    engine.release()
                    throw e
                }
                val vad = VadDetector(
                    minSilenceDuration = Configs.videoPlayerASRSilenceThresholdMs / 1000f,
                    vadType = Configs.videoPlayerASRVadType,
                )
                val usesVad = try {
                    vad.initialize().also { currentCoroutineContext().ensureActive() }
                } catch (e: CancellationException) {
                    vad.release()
                    engine.release()
                    throw e
                }
                if (!usesVad) vad.release()
                AheadPipelineSession(
                    AsrPipeline(
                        engine,
                        coroutineScope,
                        vad.takeIf { usesVad },
                        if (ahead) AsrOfflineScheduling.FIFO_BACKPRESSURED else AsrOfflineScheduling.CHASE_LATEST,
                    ),
                    false,
                    usesVad,
                )
            }
        }
    }

    private suspend fun createAheadPipelineSession(): AheadPipelineSession? = createPipelineSession(ahead = true)

    private fun clearAheadSubtitleState() {
        ptsStore.clear()
        translationStore.clear()
        resetASRSentenceState()
        lastASRText = null
        triggerCues(lastCues)
    }

    private fun stopNativeFallback() {
        fallbackFrameGeneration.set(Long.MIN_VALUE)
        fallbackFirstFrameGeneration.set(Long.MIN_VALUE)
        fallbackLivenessJob?.cancel()
        fallbackLivenessJob = null
        fallbackPipelineInitJob?.cancel()
        fallbackPipelineInitJob = null
        asrTapCollectJob?.cancel()
        asrTapCollectJob = null
        asrSubtitleCollectJob?.cancel()
        asrSubtitleCollectJob = null
        ijkAudioTap?.onFirstFrame = null
        ijkAudioTap?.close()
        ijkAudioTap = null
        asrPipeline?.stop()
        asrPipeline = null
        _player?.setOnNativeAudioFrameListener(null)
        asrUseStreaming = false
        asrUseVad = false
    }

    private fun startNativeFallback(generation: SourceGeneration) {
        stopNativeFallback()
        if (!initialized || !Configs.videoPlayerRealTimeASR) {
            aheadCoordinator.notifyFallbackUnavailable(generation)
            return
        }
        val targetPlayer = try { player } catch (_: IllegalStateException) {
            aheadCoordinator.notifyFallbackUnavailable(generation)
            return
        }
        fallbackFrameGeneration.set(generation.value)
        fallbackFirstFrameGeneration.set(generation.value)
        fallbackPipelineInitJob = coroutineScope.launch(Dispatchers.IO) {
            val session = createPipelineSession(ahead = false) ?: run {
                aheadCoordinator.notifyFallbackUnavailable(generation)
                return@launch
            }
            if (_player !== targetPlayer || fallbackFrameGeneration.get() != generation.value) {
                session.pipeline.stop()
                return@launch
            }
            session.pipeline.start()
            asrPipeline = session.pipeline
            asrUseStreaming = session.isStreaming
            asrUseVad = session.usesVad
            asrUseGatedDisplay = true
            val tap = IjkNativePcmTap()
            tap.onFirstFrame = {
                if (fallbackFirstFrameGeneration.compareAndSet(generation.value, Long.MIN_VALUE)) {
                    // PCM confirmed — cancel the liveness timeout so it cannot tear down
                    // a working fallback after the 5-second window elapses.
                    fallbackLivenessJob?.cancel()
                    fallbackLivenessJob = null
                    coroutineScope.launch { aheadCoordinator.notifyFallbackFrame(generation) }
                }
            }
            tap.start()
            ijkAudioTap = tap
            asrTapCollectJob = launch {
                tap.frames.collect { frame ->
                    while (currentCoroutineContext().isActive &&
                        frame.ptsUs > ijkPlaybackPositionUs(targetPlayer.currentPosition) +
                            Configs.videoPlayerASRLeadTimeMs.coerceAtLeast(0) * 1_000L
                    ) delay(50L)
                    if (fallbackFrameGeneration.get() == generation.value) session.pipeline.feed(frame)
                }
            }
            asrSubtitleCollectJob = launch {
                session.pipeline.subtitleFlow.collect { result ->
                    if (asrPipeline === session.pipeline) triggerASRResult(result)
                }
            }
            if (_player !== targetPlayer || fallbackFrameGeneration.get() != generation.value) {
                session.pipeline.stop()
                return@launch
            }
            targetPlayer.setOnNativeAudioFrameListener { pcm, ptsUs ->
                if (fallbackFrameGeneration.get() == generation.value) tap.onFrame(pcm, ptsUs)
            }
            startFallbackLivenessWatch(generation, targetPlayer)
        }
    }

    private fun startFallbackLivenessWatch(generation: SourceGeneration, targetPlayer: IjkMediaPlayer) {
        // First PCM may have arrived between listener registration and this call;
        // if so, the one-shot already cancelled the timeout and we must not arm a new one.
        if (fallbackFirstFrameGeneration.get() != generation.value) return
        fallbackLivenessJob?.cancel()
        fallbackLivenessJob = coroutineScope.launch {
            val liveness = IjkFallbackLiveness(FALLBACK_LIVENESS_TIMEOUT_MS)
            var previousMs = System.currentTimeMillis()
            // Loop while the generation is still valid AND no PCM has confirmed liveness yet.
            // The first-frame callback races with this job from another thread; checking
            // fallbackFirstFrameGeneration here ensures the loop exits even if the callback's
            // cancel() fires before this field is observed.
            while (fallbackFrameGeneration.get() == generation.value &&
                fallbackFirstFrameGeneration.get() == generation.value
            ) {
                delay(FALLBACK_LIVENESS_TICK_MS)
                // Re-check after the delay: the first-frame callback may have fired
                // during the sleep, in which case the timeout must not fire.
                if (fallbackFirstFrameGeneration.get() != generation.value) return@launch
                val nowMs = System.currentTimeMillis()
                if (liveness.advance(nowMs - previousMs, targetPlayer.isPlaying)) {
                    if (fallbackFrameGeneration.compareAndSet(generation.value, Long.MIN_VALUE)) {
                        targetPlayer.setOnNativeAudioFrameListener(null)
                        stopNativeFallback()
                        aheadCoordinator.notifyFallbackUnavailable(generation)
                    }
                    return@launch
                }
                previousMs = nowMs
            }
        }
    }

    private inner class IjkAheadAdapter : HlsAheadPlayerAdapter {
        override val fallbackAvailable: Boolean get() = Configs.videoPlayerRealTimeASR && initialized
        override fun playbackPositionUs(): Long = ijkPlaybackPositionUs(_player?.currentPosition ?: 0L)
        override fun selectionPositionUs(): Long = playbackPositionUs()
        override fun selectedAudioObservation(): HlsAudioTrackObservation? = selectedAudioObservation
        override fun startFallback(generation: SourceGeneration) {
            clearAheadSubtitleState()
            asrUseGatedDisplay = false
            startNativeFallback(generation)
        }
        override fun stopFallback() = stopNativeFallback()
        override fun onAheadState(snapshot: AheadStateSnapshot) {
            latestAheadGeneration = snapshot.generation
            asrUseGatedDisplay = snapshot.state == AheadAsrState.STARTING_AHEAD ||
                snapshot.state == AheadAsrState.AHEAD_ACTIVE
            if (snapshot.state == AheadAsrState.STARTING_AHEAD) clearAheadSubtitleState()
            triggerAheadState(snapshot)
        }
        override fun onAheadResult(
            generation: SourceGeneration,
            result: AsrResult,
        ) {
            if (generation == latestAheadGeneration) triggerASRResult(result)
        }
    }


    private fun createAheadDataSourceFactory(stack: PlayerHttpStack): androidx.media3.datasource.DefaultDataSource.Factory {
        val httpFactory = androidx.media3.datasource.okhttp.OkHttpDataSource.Factory(stack.client).apply {
            setUserAgent(stack.userAgent ?: "")
            setDefaultRequestProperties(stack.inheritedHeaders)
        }
        return androidx.media3.datasource.DefaultDataSource.Factory(context, httpFactory)
    }

    private fun createAheadHttpClient(stack: PlayerHttpStack): AheadHttpClient = AheadHttpClient(
        AheadHttpTransport { request -> executeAheadRequest(stack, request) },
    )

    private suspend fun executeAheadRequest(stack: PlayerHttpStack, request: AheadHttpRequest): AheadHttpResponse {
        val builder = Request.Builder().url(request.uri.toString())
        stack.userAgent?.let { builder.header("User-Agent", it) }
        request.inheritedHeaders.forEach { (name, value) -> builder.header(name, value) }
        request.range?.let { range ->
            builder.header("Range", "bytes=${range.offset}-${range.offset + range.length - 1L}")
        }
        return stack.client.newBuilder().followRedirects(false).build().newCall(builder.build()).awaitAheadResponse()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun Call.awaitAheadResponse(): AheadHttpResponse = kotlinx.coroutines.suspendCancellableCoroutine { continuation ->
        enqueue(object : okhttp3.Callback {
            override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)
            override fun onResponse(call: Call, response: Response) {
                continuation.resume(IjkAheadResponse(call, response), onCancellation = { _, value, _ -> value.close() })
            }
        })
        continuation.invokeOnCancellation { cancel() }
    }

    private class IjkAheadResponse(private val call: Call, private val response: Response) : AheadHttpResponse {
        override val status get() = response.code
        override val finalUri get() = URI(response.request.url.toString())
        override val responseHeaders get() = response.headers.toMultimap()
        override val byteStream get() = checkNotNull(response.body).byteStream()
        override fun cancel() = call.cancel()
        override fun close() = response.close()
    }

    override fun prepare(line: ChannelLine) {
        aheadCoordinator.stop()
        stopNativeFallback()
        hlsAheadEnabled = false
        activeAheadDataSourceFactory = null
        selectedAudioIdentity = null
        audioObservationGeneration = 0L
        selectedAudioObservation = null
        super.prepare(line)
        ptsStore.clear()
        translationStore.clear()
        resetASRSentenceState()
        if (!initialized && initJob?.isActive != true) startNativeInitIfNeeded()

        // 取消之前的 prepare 协程，避免切换源时的竞态条件
        prepareJob?.cancel()
        prepareJob = coroutineScope.launch {
            initJob?.join()
            if (!initialized) {
                triggerError(PlaybackException.COMPONENT_NOT_READY)
                return@launch
            }
            // Capture player instance to avoid race condition with release()
            val playerInstance = try {
                player
            } catch (e: IllegalStateException) {
                triggerError(PlaybackException.COMPONENT_NOT_READY)
                return@launch
            }

            if (Configs.videoPlayerStopPreviousMediaItem)
                playerInstance.stop()
            val playData = getPlayableData()
            if (playData == null)
            {
                triggerError(PlaybackException("No playable data found for line: ${line.name}", 10087))
                logger.e("No playable data found for line: ${line.name}")
                return@launch
            }
            val uri = playData.url
            if (uri.isBlank()) {
                triggerError(PlaybackException("Empty URL for line: ${line.name}", 10087))
                logger.e("Empty URL for line: ${line.name}")
                return@launch
            }
            val httpStack = PlayerHttpStackFactory.create(buildPlayerHttpRequestConfig(playData))
            val hlsAheadEligible = shouldDeferIjkNativePipeline(
                Configs.videoPlayerASRMode == Configs.ASRMode.SOURCE_TAP_PREFERRED &&
                    uri.startsWith("http", ignoreCase = true) &&
                    (uri.substringBefore('?').endsWith(".m3u8", ignoreCase = true) || line.manifestType == "hls") &&
                    line.licenseKey == null,
            )
            if (hlsAheadEligible) {
                activeAheadDataSourceFactory = createAheadDataSourceFactory(httpStack)
                hlsAheadEnabled = true
                aheadCoordinator.start(
                    HlsAheadSource(
                        uri = uri,
                        httpClient = createAheadHttpClient(httpStack),
                        hasLicenseOrDrm = false,
                        hlsEvidence = true,
                        inheritedHeaders = httpStack.inheritedHeaders,
                        sensitiveHeaderNames = httpStack.sensitiveHeaderNames,
                    ),
                )
            } else if (Configs.videoPlayerRealTimeASR) {
                startNativeFallback(SourceGeneration(-1L))
            }
            val headers = httpStack.inheritedHeaders
            val userAgent = httpStack.userAgent ?: ""
            logger.i("播放地址: ${AheadLogSanitizer.describe(SourceGeneration(0L), URI(uri))}")
            logger.i("请求头数量: ${headers.size}")
            logger.i("User-Agent已配置: ${userAgent.isNotBlank()}")
            playerInstance.reset()
            playerInstance.setDataSource(
                uri,
                headers
            )

            val effectiveProxy = resolveEffectiveProxy(uri)
            if (!effectiveProxy.isNullOrBlank()) {
                logger.i("应用HTTP代理")
            }

            val av3aModelFile = copyModelBinToCache()
            setOption(userAgent, effectiveProxy, av3aModelFile)
            playerInstance.prepareAsync()
            triggerPrepared()
        }
    }

    override fun play() {
        if (!initialized) return
        cacheSurfaceView?.holder?.let { attachSurfaceHolder(it) }
        player.start()
    }

    override fun pause() {
        if (!initialized) return
        player.pause()
    }

    override fun seekTo(position: Long) {
        if (!initialized) return
        clearAheadSubtitleState()
        if (hlsAheadEnabled) aheadCoordinator.seekTo(position * 1_000L)
        player.seekTo(position)
    }

    override fun setVolume(volume: Float) {
    }

    override fun getVolume(): Float {
        return 1f
    }

    override fun setSpeed(speed: Float) {
        if (!initialized) return
        player.setSpeed(speed)
    }

    override fun getSpeed(): Float {
        if (!initialized) return 1f
        return player.getSpeed()
    }

    override fun stop() {
        aheadCoordinator.stop()
        hlsAheadEnabled = false
        activeAheadDataSourceFactory = null
        stopNativeFallback()
        if (!initialized) { updateJob?.cancel(); return }
        player.stop()
        updateJob?.cancel()
        super.stop()
    }

    override fun selectVideoTrack(track: Metadata.Video?) {
        if (!initialized) return
        if (track?.index == null)
            metadata.video?.index?.let { player.deselectTrack(it) }
        else
            player.selectTrack(track.index)
        updateVideoInfo(player)
        if(track != null) {
            metadata = metadata.copy(
                video = track.copy(
                    decoder = player.mediaInfo.mVideoDecoderImpl,
                ),
            )
        } else {
            metadata = metadata.copy(video = null)
        }
        triggerMetadata(metadata)
    }

    override fun selectAudioTrack(track: Metadata.Audio?) {
        if (!initialized) return
        clearAheadSubtitleState()
        if (hlsAheadEnabled) aheadCoordinator.seekTo(ijkPlaybackPositionUs(player.currentPosition))
        if (track?.index == null)
            metadata.audio?.index?.let { player.deselectTrack(it) }
        else
            player.selectTrack(track.index)
        updateAudioInfo(player)

        if(track != null) {
            metadata = metadata.copy(
                audio = track.copy(
                    decoder = player.mediaInfo.mAudioDecoderImpl,
                ),
            )
        } else {
            metadata = metadata.copy(audio = null)
        }
        triggerMetadata(metadata)
    }

    override fun selectSubtitleTrack(track: Metadata.Subtitle?) {
        if (!initialized) return
        if (track?.index == null)
            metadata.subtitle?.index?.let { player.deselectTrack(it) }
        else
            player.selectTrack(track.index)
        updateSubtitleInfo(player)
        metadata = metadata.copy(
            subtitle = track,
        )
        triggerMetadata(metadata)
    }

    override fun setVideoSurfaceView(surfaceView: SurfaceView) {
        if (cacheSurfaceView === surfaceView) {
            attachSurfaceHolder(surfaceView.holder)
            return
        }

        cacheSurfaceView?.holder?.let { holder ->
            cacheSurfaceHolderCallback?.let { holder.removeCallback(it) }
        }
        cacheSurfaceView = surfaceView
        cacheSurfaceHolderCallback = object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                attachSurfaceHolder(holder)
            }

            override fun surfaceChanged(
                holder: SurfaceHolder,
                format: Int,
                width: Int,
                height: Int
            ) {
                attachSurfaceHolder(holder)
            }

            override fun surfaceDestroyed(holder: SurfaceHolder) {
                detachSurfaceHolder()
            }
        }
        surfaceView.holder.addCallback(cacheSurfaceHolderCallback)
        attachSurfaceHolder(surfaceView.holder)
        cacheSurfaceTexture?.release()
        cacheSurfaceTexture = null
    }

    override fun setSubtitleSurfaceView(surfaceView: SurfaceView) {
    }

    override fun setSubtitleTextureView(textureView: TextureView) {
    }

    override fun setSurfaceFrameRate(frameRate: Float) {
        applySurfaceFrameRate(cacheSurfaceView?.getHolder()?.getSurface(), frameRate)
    }

    override fun setVideoTextureView(textureView: TextureView) {
        cacheSurfaceView?.holder?.let { holder ->
            cacheSurfaceHolderCallback?.let { holder.removeCallback(it) }
        }
        cacheSurfaceView = null
        cacheSurfaceHolderCallback = null
        textureView.surfaceTextureListener = object : SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(
                surfaceTexture: SurfaceTexture,
                width: Int,
                height: Int
            ) {
                cacheSurfaceTexture = Surface(surfaceTexture)
                if (initialized) {
                    player.setSurface(cacheSurfaceTexture)
                }
            }

            override fun onSurfaceTextureSizeChanged(
                surfaceTexture: SurfaceTexture,
                width: Int,
                height: Int
            ) {
            }

            override fun onSurfaceTextureDestroyed(surfaceTexture: SurfaceTexture): Boolean {
                return true
            }

            override fun onSurfaceTextureUpdated(surfaceTexture: SurfaceTexture) {
            }
        }
    }

    override fun reattachSurface() {
        if (!initialized) return
        cacheSurfaceView?.let {
            if (it.holder.surface.isValid) player.setDisplay(it.holder)
        }
        cacheSurfaceTexture?.let { player.setSurface(it) }
    }

    override fun initialize() {
        super.initialize()
        startNativeInitIfNeeded()
    }

    private fun startNativeInitIfNeeded() {
        if (initJob?.isActive == true) return
        initJob = coroutineScope.launch(Dispatchers.IO) {
            if (!NativeLibraryManager.ensureLoaded(NativeComponent.IJK)) {
                triggerError(PlaybackException.COMPONENT_NOT_READY)
                return@launch
            }
            ijkLibLoader = createIjkLibLoader()
            initialized = true
            withContext(Dispatchers.Main) {
                player.setOnPreparedListener(this@IjkVideoPlayer)
                player.setOnVideoSizeChangedListener(this@IjkVideoPlayer)
                player.setOnErrorListener(this@IjkVideoPlayer)
                player.setOnCompletionListener(this@IjkVideoPlayer)
            }
        }
    }

    override fun release() {
        aheadCoordinator.close()
        hlsAheadEnabled = false
        activeAheadDataSourceFactory = null
        stopNativeFallback()
        initJob?.cancel()
        initJob = null
        initialized = false
        prepareJob?.cancel()
        prepareJob = null
        _player?.setOnNativeAudioFrameListener(null)
        _player?.setOnPreparedListener(null)
        _player?.setOnVideoSizeChangedListener(null)
        _player?.setOnErrorListener(null)
        _player?.setOnCompletionListener(null)
        _player?.stop()
        _player?.setDisplay(null)
        _player?.setSurface(null)
        _player?.release()
        _player = null
        cacheSurfaceView?.holder?.let { holder ->
            cacheSurfaceHolderCallback?.let { holder.removeCallback(it) }
        }
        cacheSurfaceHolderCallback = null
        cacheSurfaceView = null
        cacheSurfaceTexture?.release()
        cacheSurfaceTexture = null
        super.release()
    }

    override fun onPrepared(player: IMediaPlayer) {
        cacheSurfaceView?.let { player.setDisplay(it.holder) }
        cacheSurfaceTexture?.let { player.setSurface(it) }

        metadata = metadata.copy(
                videoTracks = emptyList(),
                audioTracks = emptyList(),
                subtitleTracks = emptyList()
            )
        triggerMetadata(metadata)

        updateVideoInfo(player)
        updateAudioInfo(player)
        updateSubtitleInfo(player)

        triggerReady()
        triggerBuffering(false)
        triggerDuration(player.duration)

        updateJob?.cancel()
        updateJob = coroutineScope.launch {
            while (true) {
                triggerIsPlayingChanged(player.isPlaying)
                triggerCurrentPosition(player.currentPosition)
                delay(500)
            }
        }
    }

    private fun IjkMediaMeta.IjkStreamMeta.toVideoMetadata(): Metadata.Video {
        fun ratio(num: Int, den: Int): Float? =
            if (num > 0 && den > 0) num.toFloat() / den.toFloat() else null

        val scanType = when (mFieldOrder) {
            IjkMediaMeta.AV_FIELD_PROGRESSIVE -> Metadata.Video.ScanType.PROGRESSIVE
            IjkMediaMeta.AV_FIELD_TT,
            IjkMediaMeta.AV_FIELD_BB,
            IjkMediaMeta.AV_FIELD_TB,
            IjkMediaMeta.AV_FIELD_BT -> Metadata.Video.ScanType.INTERLACED

            else -> Metadata.Video.ScanType.UNKNOWN
        }
        val frameRate = ratio(mFpsNum, mFpsDen)
        val fieldsPerSecond = when (scanType) {
            Metadata.Video.ScanType.PROGRESSIVE -> frameRate
            Metadata.Video.ScanType.INTERLACED -> frameRate?.let { it * 2 } ?: ratio(mTbrNum, mTbrDen)
            Metadata.Video.ScanType.UNKNOWN -> ratio(mTbrNum, mTbrDen)
        } ?: -1f
        val videoMetadata = Metadata.Video(
            index = mIndex,
            width = mWidth,
            height = mHeight,
            frameRate = frameRate,
            fieldsPerSecond = fieldsPerSecond,
            scanType = scanType,
            bitrate = mBitrate.toInt(),
            mimeType = mCodecName,
            isSelected = false,
            language = mLanguage,
        )
        logger.d(
            "Detected media stream video metadata: " +
                    "width=${videoMetadata.width}, " +
                    "height=${videoMetadata.height}, " +
                    "frameRate=${videoMetadata.frameRate}, " +
                    "fieldsPerSecond=${videoMetadata.fieldsPerSecond}, " +
                    "scanType=${videoMetadata.scanType}, " +
                    "targetRefreshRate=${videoMetadata.targetRefreshRate}, " +
                    "bitrate=${videoMetadata.bitrate}, " +
                    "mimeType=${videoMetadata.mimeType}"
        )
        return videoMetadata
    }

    private fun IjkMediaMeta.IjkStreamMeta.toAudioMetadata(): Metadata.Audio {
        return Metadata.Audio(
            index = mIndex,
            channels = when (mChannelLayout) {
                IjkMediaMeta.AV_CH_LAYOUT_MONO -> 1
                IjkMediaMeta.AV_CH_LAYOUT_STEREO,
                IjkMediaMeta.AV_CH_LAYOUT_2POINT1,
                IjkMediaMeta.AV_CH_LAYOUT_STEREO_DOWNMIX -> 2

                IjkMediaMeta.AV_CH_LAYOUT_2_1,
                IjkMediaMeta.AV_CH_LAYOUT_SURROUND -> 3

                IjkMediaMeta.AV_CH_LAYOUT_3POINT1,
                IjkMediaMeta.AV_CH_LAYOUT_4POINT0,
                IjkMediaMeta.AV_CH_LAYOUT_2_2,
                IjkMediaMeta.AV_CH_LAYOUT_QUAD -> 4

                IjkMediaMeta.AV_CH_LAYOUT_4POINT1,
                IjkMediaMeta.AV_CH_LAYOUT_5POINT0 -> 5

                IjkMediaMeta.AV_CH_LAYOUT_3POINT1POINT2,
                IjkMediaMeta.AV_CH_LAYOUT_HEXAGONAL,
                IjkMediaMeta.AV_CH_LAYOUT_5POINT1,
                IjkMediaMeta.AV_CH_LAYOUT_6POINT0 -> 6

                IjkMediaMeta.AV_CH_LAYOUT_6POINT1,
                IjkMediaMeta.AV_CH_LAYOUT_7POINT0 -> 7

                IjkMediaMeta.AV_CH_LAYOUT_7POINT1,
                IjkMediaMeta.AV_CH_LAYOUT_7POINT1_WIDE,
                IjkMediaMeta.AV_CH_LAYOUT_7POINT1_WIDE_BACK,
                IjkMediaMeta.AV_CH_LAYOUT_7POINT1_TOP_BACK,
                IjkMediaMeta.AV_CH_LAYOUT_CUBE,
                IjkMediaMeta.AV_CH_LAYOUT_5POINT1POINT2_BACK,
                IjkMediaMeta.AV_CH_LAYOUT_OCTAGONAL -> 8

                IjkMediaMeta.AV_CH_LAYOUT_9POINT0 -> 9

                IjkMediaMeta.AV_CH_LAYOUT_5POINT1POINT4_BACK,
                IjkMediaMeta.AV_CH_LAYOUT_7POINT1POINT2 -> 10

                IjkMediaMeta.AV_CH_LAYOUT_7POINT1POINT4_BACK,
                IjkMediaMeta.AV_CH_LAYOUT_10POINT2 -> 12

                IjkMediaMeta.AV_CH_LAYOUT_HEXADECAGONAL -> 16

                IjkMediaMeta.AV_CH_LAYOUT_22POINT2 -> 24
                else -> 0
            },
            channelsLabel = when (mChannelLayout) {
                IjkMediaMeta.AV_CH_LAYOUT_MONO -> "单声道"
                IjkMediaMeta.AV_CH_LAYOUT_STEREO -> "立体声"
                IjkMediaMeta.AV_CH_LAYOUT_2POINT1 -> "2.1 声道"
                IjkMediaMeta.AV_CH_LAYOUT_2_1 -> "立体声"
                IjkMediaMeta.AV_CH_LAYOUT_SURROUND -> "环绕声"
                IjkMediaMeta.AV_CH_LAYOUT_3POINT1 -> "3.1 环绕声"
                IjkMediaMeta.AV_CH_LAYOUT_3POINT1POINT2 -> "3.1.2 环绕声"
                IjkMediaMeta.AV_CH_LAYOUT_4POINT0 -> "4.0 四声道"
                IjkMediaMeta.AV_CH_LAYOUT_4POINT1 -> "4.1 环绕声"
                IjkMediaMeta.AV_CH_LAYOUT_2_2 -> "四声道"
                IjkMediaMeta.AV_CH_LAYOUT_QUAD -> "四声道"
                IjkMediaMeta.AV_CH_LAYOUT_CUBE -> "立方声"
                IjkMediaMeta.AV_CH_LAYOUT_5POINT0 -> "5.0 环绕声"
                IjkMediaMeta.AV_CH_LAYOUT_5POINT1 -> "5.1 环绕声"
                IjkMediaMeta.AV_CH_LAYOUT_5POINT1POINT2_BACK -> "5.1.2 环绕声"
                IjkMediaMeta.AV_CH_LAYOUT_5POINT1POINT4_BACK -> "5.1.4 环绕声"
                IjkMediaMeta.AV_CH_LAYOUT_6POINT0 -> "6.0 环绕声"
                IjkMediaMeta.AV_CH_LAYOUT_6POINT1 -> "6.1 环绕声"
                IjkMediaMeta.AV_CH_LAYOUT_7POINT0 -> "7.0 环绕声"
                IjkMediaMeta.AV_CH_LAYOUT_7POINT1 -> "7.1 环绕声"
                IjkMediaMeta.AV_CH_LAYOUT_7POINT1POINT2 -> "7.1.2 环绕声"
                IjkMediaMeta.AV_CH_LAYOUT_7POINT1POINT4_BACK -> "后置 7.1.4 环绕声"
                IjkMediaMeta.AV_CH_LAYOUT_7POINT1_WIDE -> "宽域 7.1 环绕声"
                IjkMediaMeta.AV_CH_LAYOUT_7POINT1_WIDE_BACK -> "后置 7.1 环绕声"
                IjkMediaMeta.AV_CH_LAYOUT_7POINT1_TOP_BACK -> "上置 7.1 环绕声"
                IjkMediaMeta.AV_CH_LAYOUT_HEXADECAGONAL -> "十六角环绕声"
                IjkMediaMeta.AV_CH_LAYOUT_HEXAGONAL -> "六角环绕声"
                IjkMediaMeta.AV_CH_LAYOUT_OCTAGONAL -> "八角环绕声"
                IjkMediaMeta.AV_CH_LAYOUT_STEREO_DOWNMIX -> "立体声下混音"
                IjkMediaMeta.AV_CH_LAYOUT_9POINT0 -> "9.0 环绕声"
                IjkMediaMeta.AV_CH_LAYOUT_10POINT2 -> "10.2 环绕声"
                IjkMediaMeta.AV_CH_LAYOUT_22POINT2 -> "22.2 环绕声"
                else -> null
            },
            sampleRate = mSampleRate,
            bitrate = mBitrate?.toInt(),
            mimeType = mCodecName,
            language = mLanguage,
        )
    }

    private fun IjkMediaMeta.IjkStreamMeta.toSubtitleMetadata(): Metadata.Subtitle {
        return Metadata.Subtitle(
            index = mIndex,
            language = mLanguage ?: "Unknown",
            mimeType = mCodecName,
            bitrate = mBitrate?.toInt(),
            isSelected = false,
        )
    }

    override fun onError(player: IMediaPlayer, what: Int, extra: Int): Boolean {
        triggerError(PlaybackException("IJK_ERROR_WHAT_$what", extra))
        return true
    }

    override fun onTimedText(player: IMediaPlayer, text: IjkTimedText) {
        val bitmap = text.getBitmap()
        val textContent = text.getText()
        val rect = text.getBounds()
        if(bitmap == null && textContent == null) {
            return
        }
        val cue =  Cue.Builder().apply{
            if(bitmap != null){
                setBitmap(bitmap)
                setBitmapHeight(text.getBitmapHeight())
            }else if(textContent != null){
                setText(textContent)
            }
        }
        .build()
        triggerCues(ImmutableList.of(cue))
    }

    override fun onSeekComplete(player: IMediaPlayer) {
        updateVideoInfo(player)
        updateAudioInfo(player)
        updateSubtitleInfo(player)
        triggerDuration(player.duration)
        triggerCurrentPosition(player.currentPosition)
    }

    override fun onCompletion(player: IMediaPlayer) {
        triggerIsPlayingChanged(false)
        triggerPlaybackEnded()
    }

    private fun updateVideoInfo(player: IMediaPlayer) {

        val tracks = this.player.getTrackInfo()
        val videoSelectedTrack = this.player.getSelectedTrack(
            IjkTrackInfo.MEDIA_TRACK_TYPE_VIDEO
        )
        val videoFormats = tracks
            .filter { it.getTrackType() == IjkTrackInfo.MEDIA_TRACK_TYPE_VIDEO }
            .map {
                val metadata = it.getStreamMeta().toVideoMetadata()
                metadata.copy(
                    isSelected = metadata.index == videoSelectedTrack,
                )

            }

        val info = player.mediaInfo
        metadata = metadata.copy(
            videoTracks = videoFormats,
            video = info.mMeta.mVideoStream?.toVideoMetadata()?.copy(
                decoder = info.mVideoDecoderImpl,
            ),
        )
        triggerMetadata(metadata)
    }

    private fun updateAudioInfo(player: IMediaPlayer) {
        val tracks = this.player.getTrackInfo()
        val audioSelectedTrack = this.player.getSelectedTrack(
            IjkTrackInfo.MEDIA_TRACK_TYPE_AUDIO
        )
        val audioFormats = tracks
            .filter { it.getTrackType() == IjkTrackInfo.MEDIA_TRACK_TYPE_AUDIO }
            .map {
                val metadata = it.getStreamMeta().toAudioMetadata()
                metadata.copy(
                    isSelected = metadata.index == audioSelectedTrack,
                )
            }
        val info = player.mediaInfo
        metadata = metadata.copy(
            audioTracks = audioFormats,
            audio = info.mMeta.mAudioStream?.toAudioMetadata()?.copy(
                decoder = info.mAudioDecoderImpl,
            ),
        )
        triggerMetadata(metadata)
    }

    private fun updateSubtitleInfo(player: IMediaPlayer) {
        val tracks = this.player.getTrackInfo()
        val subtitleSelectedTrack = this.player.getSelectedTrack(
            IjkTrackInfo.MEDIA_TRACK_TYPE_TIMEDTEXT
        )
        val subtitleFormats = tracks
            .filter { it.getTrackType() == IjkTrackInfo.MEDIA_TRACK_TYPE_TIMEDTEXT }
            .map {
                val metadata = it.getStreamMeta().toSubtitleMetadata()
                metadata.copy(
                    isSelected = metadata.index == subtitleSelectedTrack,
                )
            }
            .mapNotNull { it }

        metadata = metadata.copy(
            subtitleTracks = subtitleFormats,
            subtitle = subtitleFormats.firstOrNull { it.isSelected == true },
        )
        triggerMetadata(metadata)
    }

    override fun onVideoSizeChanged(
        player: IMediaPlayer,
        width: Int,
        height: Int,
        sarNum: Int,
        sarDen: Int
    ) {
        triggerResolution(width, height)
    }
}
