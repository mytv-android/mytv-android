package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player

import android.content.Context
import android.net.Uri
import android.util.Base64
import android.util.Log
import android.view.Surface
import android.view.SurfaceView
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.DrmInitData
import androidx.media3.common.DrmInitData.SchemeData
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.Timeline
import androidx.media3.common.VideoSize
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.common.util.XmlPullParserUtil
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.rtmp.RtmpDataSource
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.dash.manifest.DashManifestParser
import androidx.media3.exoplayer.drm.DefaultDrmSessionManager
import androidx.media3.exoplayer.drm.FrameworkMediaDrm
import androidx.media3.exoplayer.drm.LocalMediaDrmCallback
import androidx.media3.exoplayer.drm.HttpMediaDrmCallback
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.hls.HlsManifest
import androidx.media3.exoplayer.hls.DefaultHlsExtractorFactory
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import androidx.media3.exoplayer.smoothstreaming.SsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.util.EventLogger
import okhttp3.ConnectionPool
import okhttp3.Dns
import okhttp3.OkHttpClient
import top.yogiczy.mytv.core.data.utils.Globals
import top.yogiczy.mytv.core.data.utils.LruMutableCache
import java.net.InetAddress
import java.util.concurrent.TimeUnit
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS
import androidx.media3.extractor.mp4.PsshAtomUtil
import com.google.common.base.Ascii
import com.google.common.collect.ImmutableList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.text.Regex
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import java.io.IOException
import java.util.UUID
import java.util.Locale
import top.yogiczy.mytv.core.data.entities.channel.ChannelLine
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.core.data.utils.Logger
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr.AsrOfflineScheduling
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr.AsrPipeline
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr.HlsAheadMediaDecoder
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr.Media3SourceTapAudioTap
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr.MediaAheadDecoder
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr.VadDetector

@OptIn(UnstableApi::class)
class Media3VideoPlayer(
    private val context: Context,
    private val coroutineScope: CoroutineScope,
) : VideoPlayer(coroutineScope) {

    companion object {
        // Shared connection pool across player instances to reuse TCP/TLS connections
        private val sharedConnectionPool = ConnectionPool(15, 5, TimeUnit.MINUTES)
        // Regex cache to avoid recompilation on every DNS lookup
        private val regexCache = LruMutableCache<String, Regex>(64)
    }

    private val logger = Logger.create("Media3VideoPlayer")
    private var loudnessBalanceAudioProcessor: LoudnessBalanceAudioProcessor? = null
    private var realTimeASRProcessor: RealTimeASRProcessor? = null
    private var asrPipeline: AsrPipeline? = null
    private var asrPipelineInitJob: Job? = null
    private var asrPipelineSubtitleJob: Job? = null
    private var asrPipelineModelId: String? = null
    private var asrPipelineTargetModelId: String? = null
    private var asrPipelineGeneration: Long = 0L
    private var resolvedASRModelIsStreaming: Boolean = false
    private var failedPlaybackStreamingFallbackModelId: String? = null
    private var sourceTap: Media3SourceTapAudioTap? = null
    private var sourceTapCollectJob: Job? = null
    private var aheadDecoder: MediaAheadDecoder? = null
    private var aheadDecoderCollectJob: Job? = null
    private var aheadDecoderMonitorJob: Job? = null
    private var pendingAheadConfig: AheadDecoderConfig? = null

    private data class AheadDecoderConfig(
        val playlistUrl: String,
        val dataSourceFactory: DefaultDataSource.Factory,
    )

    // 主线程播放/ASR 时间轴快照：startUpdatePositionJob 每 500ms 在主线程更新，
    // 供 Ahead 在 IO 线程原子读取同一轮的两个坐标，避免跨线程访问 ExoPlayer。
    @Volatile
    private var lastMainPlaybackPositionsMs = Media3PlaybackPositions(0L, 0L)

    @Volatile
    private var currentAheadEligible: Boolean? = null

    private var softDecode: Boolean? = null
    private var videoPlayer = getPlayer()
    private var surfaceView: SurfaceView? = null
    private var textureView: TextureView? = null

    private val contentTypeAttempts = mutableMapOf<Int, Boolean>()
    private var updatePositionJob: Job? = null

    private fun getPlayer(): ExoPlayer {
        val audioBalanceLevel = Configs.videoPlayerVolumeBalanceLevel
        loudnessBalanceAudioProcessor = LoudnessBalanceAudioProcessor(audioBalanceLevel)

        val renderersFactory =
            object : DefaultRenderersFactory(context) {
                override fun buildAudioSink(
                    context: Context,
                    enableFloatOutput: Boolean,
                    enableAudioOutputPlaybackParams: Boolean,
                ): AudioSink {
                    val audioProcessors = buildList {
                        if (Configs.videoPlayerRealTimeASR) {
                            val processor = RealTimeASRProcessor(
                                coroutineScope,
                                NoOpASREngine(),
                            )
                            realTimeASRProcessor = processor
                            ensureASRPipelineForCurrentPlayback()
                            add(processor)
                        }
                        loudnessBalanceAudioProcessor?.let { add(it) }
                    }.toTypedArray()

                    return DefaultAudioSink.Builder(context)
                        .setEnableFloatOutput(
                            enableFloatOutput && audioBalanceLevel == Configs.AudioBalanceLevel.Off,
                        )
                        .setEnableAudioOutputPlaybackParameters(enableAudioOutputPlaybackParams)
                        .setAudioProcessors(audioProcessors)
                        .build()
                }
            }
                .setExtensionRendererMode(
                    if (Configs.videoPlayerForceSoftDecode || softDecode ?: false)
                        DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
                    else DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
                )
                .setEnableDecoderFallback(true)
                .setMediaCodecSelector(
                    if (Configs.videoPlayerForceSoftDecode || softDecode ?: false)
                        MediaCodecSelector.PREFER_SOFTWARE
                    else MediaCodecSelector.DEFAULT
                )
                // .experimentalSetEnableMediaCodecBufferDecodeOnlyFlag(Configs.videoPlayerApplyBetterDetection != true)

        val trackSelector = DefaultTrackSelector(context).apply {
            parameters = buildUponParameters()
                .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, false)
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .setMaxVideoSize(Integer.MAX_VALUE, Integer.MAX_VALUE)
                .setForceHighestSupportedBitrate(true)
                .setSelectUndeterminedTextLanguage(true)
                .setPreferredVideoLanguage(Locale.getDefault().language)
                .setPreferredAudioLanguage(Locale.getDefault().language)
                .setPreferredTextLanguage(Locale.getDefault().language)
                .build()
        }

        // MediaCodecVideoRenderer.skipMultipleFramesOnSameVsync =
        //     Configs.videoPlayerSkipMultipleFramesOnSameVSync
        // Ensure minimum buffer thresholds to handle host-switching latency in multi-CDN HLS
        val minBufferMs = Configs.videoPlayerBufferTime.toInt()
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                minBufferMs, // minBufferMs - at least 2s for multi-host HLS
                max(minBufferMs * 5, 60 * 1000), // maxBufferMs
                minBufferMs, // bufferForPlaybackMs
                minBufferMs, // bufferForPlaybackAfterRebufferMs
            )
            .setPrioritizeTimeOverSizeThresholds(true) // 优先大小而非时间
            .setTargetBufferBytes(getAvailableMemory(context)) // 限制目标缓冲字节数
            .setBackBuffer(minBufferMs, true)
            .build()

        return ExoPlayer.Builder(context)
            .setRenderersFactory(renderersFactory)
            .setTrackSelector(trackSelector)
            .setLoadControl(loadControl)
            .build()
            .apply { playWhenReady = true }
    }

    private fun resolveASRModelForPlayback(
        preferredModelId: String,
        allowStreamingFallback: Boolean,
        aIsActiveOrExpected: Boolean,
    ): ASRModel? {
        val selected = ASRModels.findById(preferredModelId) ?: return null
        if (aIsActiveOrExpected || !allowStreamingFallback || selected.isStreaming) return selected
        val streaming = ASRModelManager.findDownloadedStreamingModel(selected.language)
            ?.takeIf { it.id != failedPlaybackStreamingFallbackModelId }
        return if (streaming != null) {
            logger.i("ASR fallback: reason=a-not-active model=${streaming.id}")
            streaming
        } else {
            logger.i("ASR fallback: reason=no-downloaded-streaming-model model=${selected.id}")
            selected
        }
    }

    private fun currentPlaybackAIsExpected(): Boolean? {
        val leadingRequested = Configs.videoPlayerASRMode == Configs.ASRMode.SOURCE_TAP_PREFERRED
        return if (leadingRequested) currentAheadEligible else false
    }

    private fun ensureASRPipelineForCurrentPlayback() {
        if (!Configs.videoPlayerRealTimeASR) return
        val processor = realTimeASRProcessor ?: return
        val aIsActiveOrExpected = currentPlaybackAIsExpected() ?: return
        val model = resolveASRModelForPlayback(
            preferredModelId = Configs.videoPlayerASRModel,
            allowStreamingFallback = Configs.videoPlayerASRAutoStreamingFallback,
            aIsActiveOrExpected = aIsActiveOrExpected,
        ) ?: return
        resolvedASRModelIsStreaming = model.isStreaming

        if (asrPipeline != null && asrPipelineModelId == model.id) {
            if (pendingAheadConfig == null && sourceTap == null && aheadDecoder == null) {
                realTimeASRProcessor?.onAudioFrame = { frame ->
                    asrPipeline?.feed(frame)
                }
                logger.i("ASR input mode=${if (resolvedASRModelIsStreaming) "RENDERER_STREAMING" else "RENDERER_OFFLINE"}")
            }
            startPendingAheadDecoderIfReady()
            return
        }
        if (asrPipelineTargetModelId == model.id && asrPipelineInitJob?.isActive == true) return

        asrPipelineInitJob?.cancel()
        asrPipelineTargetModelId = model.id
        asrPipelineInitJob = coroutineScope.launch(Dispatchers.IO) {
            if (!SherpaNativeLoader.ensureLoaded()) {
                if (asrPipelineTargetModelId == model.id) {
                    asrPipelineTargetModelId = null
                    asrPipelineInitJob = null
                    recoverFromPipelineInitFailure(model)
                }
                return@launch
            }
            var initializedOfflineEngine: SherpaOnnxASREngine? = null
            var initializedUsesVad = false
            val pipeline = if (model.isStreaming) {
                val streamEng = SherpaOnnxStreamingASREngine(model)
                if (!streamEng.initialize()) {
                    if (asrPipelineTargetModelId == model.id) {
                        asrPipelineTargetModelId = null
                        asrPipelineInitJob = null
                        recoverFromPipelineInitFailure(model)
                    }
                    return@launch
                }
                AsrPipeline(streamEng, coroutineScope)
            } else {
                val engine = SherpaOnnxASREngine(model)
                if (!engine.initialize()) {
                    if (asrPipelineTargetModelId == model.id) {
                        asrPipelineTargetModelId = null
                        asrPipelineInitJob = null
                    }
                    return@launch
                }
                initializedOfflineEngine = engine
                val silenceThresholdSec = Configs.videoPlayerASRSilenceThresholdMs / 1000f
                val vad = VadDetector(minSilenceDuration = silenceThresholdSec, vadType = Configs.videoPlayerASRVadType)
                val vadOk = vad.initialize()
                if (!vadOk) vad.release()
                initializedUsesVad = vadOk
                AsrPipeline(
                    engine = engine,
                    scope = coroutineScope,
                    vadDetector = if (vadOk) vad else null,
                    offlineScheduling = if (aIsActiveOrExpected) {
                        AsrOfflineScheduling.FIFO_BACKPRESSURED
                    } else {
                        AsrOfflineScheduling.CHASE_LATEST
                    },
                )
            }

            if (asrPipelineTargetModelId != model.id) {
                pipeline.stop()
                return@launch
            }
            val previousPipeline = asrPipeline
            val previousSubtitleJob = asrPipelineSubtitleJob
            previousSubtitleJob?.cancel()
            asrPipelineSubtitleJob = null
            resetASRSentenceState()
            pipeline.start()
            asrPipeline = pipeline
            asrPipelineModelId = model.id
            asrPipelineTargetModelId = null
            asrPipelineInitJob = null
            asrPipelineGeneration++
            asrUseStreaming = model.isStreaming
            asrUseVad = initializedUsesVad
            initializedOfflineEngine?.let { processor.asrEngine = it }
            previousPipeline?.stop()
            if (pendingAheadConfig == null && sourceTap == null && aheadDecoder == null) {
                realTimeASRProcessor?.onAudioFrame = { frame ->
                    asrPipeline?.feed(frame)
                }
                logger.i("ASR input mode=${if (resolvedASRModelIsStreaming) "RENDERER_STREAMING" else "RENDERER_OFFLINE"}")
            }
            val generation = asrPipelineGeneration
            asrPipelineSubtitleJob = coroutineScope.launch(start = CoroutineStart.UNDISPATCHED) {
                pipeline.subtitleFlow.collect { result ->
                    if (asrPipelineGeneration == generation) {
                        triggerASRResult(result)
                    }
                }
            }
            startPendingAheadDecoderIfReady()
        }
    }

    private fun recoverFromPipelineInitFailure(model: ASRModel) {
        if (model.isStreaming && model.id != Configs.videoPlayerASRModel) {
            logger.i("ASR fallback: reason=streaming-model-init-failed model=${model.id}")
            failedPlaybackStreamingFallbackModelId = model.id
            ensureASRPipelineForCurrentPlayback()
        }
    }

    private fun stopASRPipeline(reason: String) {
        asrPipelineInitJob?.cancel()
        asrPipelineInitJob = null
        stopASRPipelineInternal(reason)
    }

    private fun detachCurrentASRPipeline(reason: String) {
        asrPipelineInitJob?.cancel()
        asrPipelineInitJob = null
        asrPipelineSubtitleJob?.cancel()
        asrPipelineSubtitleJob = null
        asrPipeline?.stop()
        asrPipeline = null
        asrPipelineModelId = null
        asrPipelineTargetModelId = null
        asrPipelineGeneration++
        resolvedASRModelIsStreaming = false
        resetASRSentenceState()
        realTimeASRProcessor?.onAudioFrame = null
        logger.i("ASR pipeline detached: reason=$reason")
    }

    private fun stopASRPipelineInternal(reason: String) {
        asrPipelineSubtitleJob?.cancel()
        asrPipelineSubtitleJob = null
        asrPipeline?.stop()
        asrPipeline = null
        asrPipelineModelId = null
        asrPipelineTargetModelId = null
        asrPipelineGeneration++
        resolvedASRModelIsStreaming = false
        resetASRSentenceState()
        asrUseStreaming = false
        asrUseVad = false
        realTimeASRProcessor?.onAudioFrame = null
        logger.i("ASR pipeline stopped: reason=$reason")
    }

    private fun stopSourceTap() {
        sourceTapCollectJob?.cancel()
        sourceTapCollectJob = null
        sourceTap?.close()
        sourceTap = null
    }

    private fun stopAheadDecoder(reason: String, clearPendingConfig: Boolean = true) {
        aheadDecoderMonitorJob?.cancel()
        aheadDecoderMonitorJob = null
        aheadDecoderCollectJob?.cancel()
        aheadDecoderCollectJob = null
        aheadDecoder?.close()
        aheadDecoder = null
        if (clearPendingConfig) pendingAheadConfig = null
        logger.i("ASR ahead decoder stopped: reason=$reason")
    }

    private fun startPendingAheadDecoderIfReady() {
        val pipeline = asrPipeline ?: return
        val config = pendingAheadConfig ?: return
        if (aheadDecoder != null) return

        stopSourceTap()
        // Keep the processor out of its legacy direct-ASR path while A feeds the pipeline.
        realTimeASRProcessor?.onAudioFrame = { }
        ptsStore.clear()
        translationStore.clear()
        resetASRSentenceState()
        lastASRText = null
        asrUseGatedDisplay = true
        triggerCues(lastCues)

        val decoder = HlsAheadMediaDecoder(
            playlistUrl = config.playlistUrl,
            dataSourceFactory = config.dataSourceFactory,
            scope = coroutineScope,
            playbackPositionsUsProvider = {
                lastMainPlaybackPositionsMs.let { positions ->
                    positions.asrPositionMs * 1000L to positions.playerPositionMs * 1000L
                }
            },
            leadTimeUsProvider = { Configs.videoPlayerASRLeadTimeMs.coerceAtLeast(0) * 1000L },
        )
        aheadDecoder = decoder
        logger.i("ASR input mode=AHEAD_HLS")
        aheadDecoderCollectJob?.cancel()
        aheadDecoderCollectJob = if (resolvedASRModelIsStreaming) {
            coroutineScope.launch(Dispatchers.IO) {
                decoder.frames.collect { frame ->
                    pipeline.feed(frame)
                }
            }
        } else {
            null
        }
        aheadDecoderMonitorJob?.cancel()
        aheadDecoderMonitorJob = coroutineScope.launch {
            while (aheadDecoder === decoder && decoder.unsupportedReason == null) {
                delay(1_000L)
            }
            val reason = decoder.unsupportedReason ?: return@launch
            if (aheadDecoder === decoder) {
                logger.i("ASR fallback: reason=$reason model=${Configs.videoPlayerASRModel}")
                currentAheadEligible = false
                stopAheadDecoder(reason)
                detachCurrentASRPipeline("aheadFallback")
                ptsStore.clear()
                translationStore.clear()
                resetASRSentenceState()
                lastASRText = null
                asrUseGatedDisplay = false
                asrUseStreaming = false
                asrUseVad = false
                triggerCues(lastCues)
                ensureASRPipelineForCurrentPlayback()
                if (asrPipeline != null) {
                    realTimeASRProcessor?.onAudioFrame = { frame -> asrPipeline?.feed(frame) }
                }
            }
        }
        if (resolvedASRModelIsStreaming) {
            decoder.start()
        } else {
            decoder.start { frame -> pipeline.feedAhead(frame) }
        }
    }

    private fun reInitPlayer() {
        stopAheadDecoder("reInitPlayer")
        currentAheadEligible = null
        failedPlaybackStreamingFallbackModelId = null
        stopSourceTap()
        stopASRPipeline("reInitPlayer")
        onCuesListeners.clear()
        videoPlayer.removeListener(playerListener)
        videoPlayer.removeAnalyticsListener(metadataListener)
        videoPlayer.removeAnalyticsListener(eventLogger)
        videoPlayer.stop()
        videoPlayer.release()

        videoPlayer = getPlayer()

        videoPlayer.addListener(playerListener)
        videoPlayer.addAnalyticsListener(metadataListener)
        videoPlayer.addAnalyticsListener(eventLogger)

        surfaceView?.let { setVideoSurfaceView(it) }
        textureView?.let { setVideoTextureView(it) }
        prepare()
    }

    private fun getDataSourceFactory(url: String, header: Map<String, String>, hosts: Map<String, String>): DefaultDataSource.Factory {
        val dns = Dns { hostname ->
            var matchedIps: String? = null
            // 查找匹配的规则（使用缓存的 Regex 对象）
            for ((pattern, ips) in hosts) {
                val regex = regexCache.getOrPut(pattern) { Regex(pattern) }
                if (regex.matches(hostname)) {
                    matchedIps = ips
                    logger.i("应用Hosts规则: $hostname -> $pattern -> $ips")
                    break
                }
            }
            if (matchedIps != null) {
                try {
                    val addresses = matchedIps.split(",").map { ip ->
                        InetAddress.getAllByName(ip.trim()).toList()
                    }.flatten()
                    if (addresses.isNotEmpty()) {
                        return@Dns addresses
                    }
                } catch (e: Exception) {
                    logger.e("Hosts规则解析异常: $hostname,", e)
                }
            }
            val customDns = Configs.videoPlayerDns
            if (!customDns.isNullOrBlank()) {
                try {
                    // Fast path: check DNS cache first (no coroutine/blocking needed)
                    val cached = top.yogiczy.mytv.tv.ui.utils.DnsUtils.lookupCached(hostname, customDns)
                    if (cached != null && cached.isNotEmpty()) {
                        return@Dns cached
                    }
                    // Cache miss: blocking resolve (will populate cache for next time)
                    val customAddresses = kotlinx.coroutines.runBlocking {
                        top.yogiczy.mytv.tv.ui.utils.DnsUtils.resolve(hostname, customDns)
                    }
                    if (customAddresses.isNotEmpty()) {
                        logger.i("应用自定义DNS($customDns): $hostname -> $customAddresses")
                        return@Dns customAddresses
                    }
                } catch (e: Exception) {
                    logger.e("自定义DNS解析异常: $hostname", e)
                }
            }
            return@Dns Dns.SYSTEM.lookup(hostname)
        }
        logger.i("iptvDataSourceHosts: $hosts")
        val builder = OkHttpClient.Builder()
            .connectionPool(sharedConnectionPool)
            .dns(dns)
            .cookieJar(okhttp3.JavaNetCookieJar(java.net.CookieManager()))
            .connectTimeout(Configs.videoPlayerLoadTimeout, TimeUnit.MILLISECONDS)
            .readTimeout(Configs.videoPlayerLoadTimeout, TimeUnit.MILLISECONDS)
        
        val effectiveProxy = resolveEffectiveProxy(url)
        if (!effectiveProxy.isNullOrBlank()) {
            try {
                val proxyUri = Uri.parse(effectiveProxy)
                val proxyHost = proxyUri.host
                val (proxyType, defaultPort) = parseProxyTypeAndPort(proxyUri.scheme)
                val proxyPort = proxyUri.port.takeIf { it > 0 } ?: defaultPort
                if (proxyHost != null) {
                    builder.proxy(java.net.Proxy(proxyType, java.net.InetSocketAddress(proxyHost, proxyPort)))
                    val proxyTypeName = if (proxyType == java.net.Proxy.Type.SOCKS) "SOCKS5" else "HTTP"
                    logger.i("应用${proxyTypeName}代理: $effectiveProxy")
                }
            } catch (e: Exception) {
                logger.e("代理地址解析失败: $effectiveProxy", e)
            }
        }
        
        val okHttpClient = builder.build()
        val okHttpDataSourceFactory = OkHttpDataSource.Factory(okHttpClient)

        line?.let {currentChannelLine ->
            // 合并默认请求头和当前频道的请求头
            var headers = header
            // 使用应用内日志系统
            val userAgent = headers["User-Agent"] ?: headers["user-agent"] ?: ""
            headers = headers - "User-Agent" - "user-agent" 
            logger.i("请求头: $headers")
            logger.i("User-Agent: $userAgent")

            return DefaultDataSource.Factory(
                context,
                okHttpDataSourceFactory.apply {
                    setUserAgent(userAgent)
                    setDefaultRequestProperties(headers)
                    // OkHttpDataSource does not support setConnectTimeoutMs/setReadTimeoutMs directly on Factory
                    // They are configured on the OkHttpClient
                },
            )
        }
        return DefaultDataSource.Factory(
            context,
            okHttpDataSourceFactory.apply {
                setUserAgent(Configs.videoPlayerUserAgent)
            },
        )
    }


    private fun getMediaSource(playData: ExtractedPlayData, contentType: Int? = null): MediaSource? {
        line?.let { currentChannelLine ->
            // 处理URL：本地文件需要添加file://协议头
            val processedUrl = playData.url.let { url ->
                if (url.startsWith("/") || url.startsWith("data/user") || !url.contains("://")) {
                    "file://$url"
                } else {
                    url
                }
            }
            var uri = Uri.parse(processedUrl)
            var headers: Map<String, String> = playData.headers

            logger.i("播放地址: ${uri}")
            
            val mediaItem = MediaItem.Builder().apply {
                    setUri(uri)
                    if (playData.isDynamicM3u8){
                        setMimeType(MimeTypes.APPLICATION_M3U8)
                    }
                }.build()
            val dataSourceFactory = getDataSourceFactory(playData.url, headers, currentChannelLine.hosts)

            // Determine if active/passive leading ASR paths should be used for this URL.
            val sourceTapAllowed = Configs.videoPlayerASRMode == Configs.ASRMode.SOURCE_TAP_PREFERRED
            val isHttp = uri.scheme?.lowercase() in listOf("http", "https")
            val isHls = isHttp && (
                uri.path?.lowercase()?.contains(".m3u8") == true ||
                    currentChannelLine.manifestType == "hls"
            )
            val aheadEligible = sourceTapAllowed && isHls && currentChannelLine.licenseKey == null
            currentAheadEligible = aheadEligible
            pendingAheadConfig = if (aheadEligible) {
                AheadDecoderConfig(uri.toString(), dataSourceFactory)
            } else null
            ensureASRPipelineForCurrentPlayback()

            val effectiveFactory = dataSourceFactory
            if (!aheadEligible) {
                stopSourceTap()
                asrUseGatedDisplay = false
                logger.i("ASR input mode=${if (resolvedASRModelIsStreaming) "RENDERER_STREAMING" else "RENDERER_OFFLINE"}")
            }

            if (!uri.toString().startsWith("rtmp://") && currentChannelLine.licenseKey == null) {
                var mimeType = if (uri.toString().startsWith("rtp://") || uri.toString().startsWith("rtsp://")) {
                    MimeTypes.APPLICATION_RTSP
                } else if (currentChannelLine.manifestType == "mpd" || currentChannelLine.manifestType == "dash") {
                    MimeTypes.APPLICATION_MPD
                } else if (currentChannelLine.manifestType == "hls") {
                    MimeTypes.APPLICATION_M3U8
                } else if (currentChannelLine.manifestType == "ism") {
                    MimeTypes.APPLICATION_SS
                } else {
                    null
                }
                if(mimeType == null){
                    mimeType = when(Util.inferContentType(uri)){
                        C.CONTENT_TYPE_DASH -> MimeTypes.APPLICATION_MPD
                        C.CONTENT_TYPE_HLS -> MimeTypes.APPLICATION_M3U8
                        C.CONTENT_TYPE_SS -> MimeTypes.APPLICATION_SS
                        C.CONTENT_TYPE_RTSP -> MimeTypes.APPLICATION_RTSP
                        else -> null
                    }
                }
                if (mimeType != null) {
                    logger.i("使用默认媒体源工厂: $mimeType")
                    val mediaItem = MediaItem.Builder().setUri(uri)
                                            .setMimeType(mimeType)
                                            .build()
                    val extractorsFactory = DefaultExtractorsFactory().apply {
                        if (Configs.videoPlayerApplyBetterDetection) {
                            setTsExtractorFlags(
                                FLAG_DETECT_ACCESS_UNITS or
                                FLAG_ALLOW_NON_IDR_KEYFRAMES
                            )
                        }
                    }
                    return DefaultMediaSourceFactory(context, extractorsFactory)
                        .setDataSourceFactory(effectiveFactory)
                        .createMediaSource(mediaItem)
                }
            }
            
            var contentTypeForce = contentType

            if (contentTypeForce == null){
                if (uri.toString().startsWith("rtp://") || uri.toString().startsWith("rtsp://")) {
                    contentTypeForce = C.CONTENT_TYPE_RTSP
                }

                if (currentChannelLine.manifestType == "mpd" || currentChannelLine.manifestType == "dash") {
                    contentTypeForce = C.CONTENT_TYPE_DASH
                }

                if (currentChannelLine.manifestType == "hls") {
                    contentTypeForce = C.CONTENT_TYPE_HLS
                }

                if (uri.toString().startsWith("rtmp://")){
                    contentTypeForce = C.CONTENT_TYPE_OTHER
                }
            }

            val contentTypeInfer = contentTypeForce ?: Util.inferContentType(uri)
            logger.i("使用自定义媒体源工厂: $contentTypeInfer")
            var drmSessionManager: DefaultDrmSessionManager? = null

            if (currentChannelLine.licenseType != null && currentChannelLine.licenseKey != null) {
                logger.i("使用DRM保护: ${currentChannelLine.licenseType}")
                runCatching {
                    val uuid = when {
                        currentChannelLine.licenseType?.contains("clearkey", true) == true -> C.CLEARKEY_UUID
                        currentChannelLine.licenseType?.contains("widevine", true) == true -> C.WIDEVINE_UUID
                        currentChannelLine.licenseType?.contains("playready", true) == true -> C.PLAYREADY_UUID
                        else -> C.UUID_NIL
                    }
                    if (uuid == C.UUID_NIL ||( ! FrameworkMediaDrm.isCryptoSchemeSupported(uuid))) {
                        triggerError(
                            PlaybackException(
                                "MEDIA3_ERROR_UNSUPPORTED_DRM_TYPE: ${currentChannelLine.licenseType}",
                                11086
                            )
                        )
                        return null
                    }
                    var licenseKey = currentChannelLine.licenseKey
                    if (licenseKey == null || licenseKey.isEmpty()) {
                        triggerError(
                            PlaybackException(
                                "MEDIA3_ERROR_DRM_LICENSE_KEY_EMPTY",
                                12306
                            )
                        )
                        return null
                    }
                    var multiSession = uuid != C.CLEARKEY_UUID
                    val licenseDataSourceFactory = DefaultHttpDataSource.Factory()
                    val drmCallback = if ((uuid == C.CLEARKEY_UUID) && !licenseKey.startsWith("http")) {
                        if (!(licenseKey.startsWith("{") && licenseKey.endsWith("}"))) {
                            val (drmKeyId, drmKey) = licenseKey!!.split(":")
                            val encodedDrmKey = Base64.encodeToString(
                                drmKey.chunked(2).map { it.toInt(16).toByte() }.toByteArray(),
                                    Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP
                                )
                                val encodedDrmKeyId = Base64.encodeToString(
                                    drmKeyId.chunked(2).map { it.toInt(16).toByte() }.toByteArray(),
                                    Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP
                                )
                                multiSession = true
                                licenseKey =
                                    "{\"keys\":[{\"kty\":\"oct\",\"k\":\"${encodedDrmKey}\",\"kid\":\"${encodedDrmKeyId}\"}],\"type\":\"temporary\"}"
                        }
                        LocalMediaDrmCallback(licenseKey.toByteArray())
                    }
                    else {
                        HttpMediaDrmCallback(licenseKey, true, licenseDataSourceFactory).apply {
                            val userAgent = headers["User-Agent"] ?: headers["user-agent"] ?: currentChannelLine.httpUserAgent
                            if (userAgent != null && userAgent.isNotEmpty()) {
                                setKeyRequestProperty("User-Agent", userAgent)
                            }
                        }
                    }
                    logger.i("DRM license key: ${licenseKey}")
                    drmSessionManager = DefaultDrmSessionManager.Builder()
                        .setPlayClearSamplesWithoutKeys(true)
                        .setUuidAndExoMediaDrmProvider(uuid, FrameworkMediaDrm.DEFAULT_PROVIDER)
                        .setMultiSession(
                            multiSession
                        )
                        .build(drmCallback)
                }.onFailure {
                    logger.e("DRM初始化失败: ${it}")
                    triggerError(
                        PlaybackException(
                            "MEDIA3_ERROR_DRM_LICENSE_EXPIRED",
                            androidx.media3.common.PlaybackException.ERROR_CODE_DRM_LICENSE_EXPIRED
                        )
                    )
                    return null
                }
            }
            return when (contentTypeInfer) {
                C.CONTENT_TYPE_HLS -> {
                    HlsMediaSource.Factory(effectiveFactory)
                        .apply {
                            setAllowChunklessPreparation(Configs.videoPlayerApplyBetterDetection != true)
                            if (Configs.videoPlayerApplyBetterDetection) {
                                setExtractorFactory(
                                    DefaultHlsExtractorFactory(
                                        FLAG_DETECT_ACCESS_UNITS or FLAG_ALLOW_NON_IDR_KEYFRAMES,
                                        true
                                    )
                                )
                            }
                            // Retry IO errors at segment level (handles DNS/connection timeouts on host switches)
                            setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(3))
                            if (drmSessionManager != null) {
                                setDrmSessionManagerProvider { drmSessionManager }
                            }
                        }
                        .createMediaSource(mediaItem)
                }

                C.CONTENT_TYPE_DASH -> {
                    DashMediaSource.Factory(effectiveFactory)
                        .apply {
                            if (drmSessionManager != null) {
                                setDrmSessionManagerProvider { drmSessionManager }
                                setManifestParser(FixedDashManifestParser())
                            }
                        }
                        .createMediaSource(mediaItem)
                }

                C.CONTENT_TYPE_RTSP -> {
                    val factory = RtspMediaSource.Factory()
                        .setForceUseRtpTcp(Configs.videoPlayerRtspTransport == Configs.RtspTransport.TCP)
                    factory.createMediaSource(mediaItem)
                }

                C.CONTENT_TYPE_OTHER -> {
                    val extractorsFactory = DefaultExtractorsFactory().apply {
                        if (Configs.videoPlayerApplyBetterDetection) {
                            setTsExtractorFlags(
                                FLAG_DETECT_ACCESS_UNITS or
                                FLAG_ALLOW_NON_IDR_KEYFRAMES
                            )
                        }
                    }
                    if (uri.toString().startsWith("rtmp://")) {
                        ProgressiveMediaSource.Factory(RtmpDataSource.Factory(), extractorsFactory).createMediaSource(mediaItem)
                    } else {
                        ProgressiveMediaSource.Factory(effectiveFactory, extractorsFactory)
                            .apply {
                                if (drmSessionManager != null) {
                                    setDrmSessionManagerProvider { drmSessionManager }
                                }
                            }.createMediaSource(mediaItem)
                    }
                }

                C.CONTENT_TYPE_SS -> {
                    SsMediaSource.Factory(effectiveFactory).createMediaSource(mediaItem)
                }
                else -> {
                    triggerError(PlaybackException.UNSUPPORTED_TYPE)
                    null
                }
            }
        }
        return null
    }

    private fun prepare(contentType: Int? = null) {
        coroutineScope.launch {
            val playData = getPlayableData()
            if (playData == null)
                return@launch
            val mediaSource = getMediaSource(playData, contentType)
            if (mediaSource != null) {
                contentTypeAttempts[contentType ?: Util.inferContentType(Uri.parse(playData.url))] = true
                videoPlayer.setMediaSource(mediaSource)
                videoPlayer.prepare()
                videoPlayer.play()
                triggerPrepared()
            }
            updatePositionJob?.cancel()
            updatePositionJob = null
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onVideoSizeChanged(videoSize: VideoSize) {
            triggerResolution(videoSize.width, videoSize.height)
        }

        override fun onPlayerError(ex: androidx.media3.common.PlaybackException) {
            when (ex.errorCode) {
                // 如果是直播加载位置错误，尝试重新播放
                androidx.media3.common.PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW,
                androidx.media3.common.PlaybackException.ERROR_CODE_DECODING_FAILED,
                androidx.media3.common.PlaybackException.ERROR_CODE_IO_UNSPECIFIED -> {
                    videoPlayer.seekToDefaultPosition()
                    videoPlayer.prepare()
                }

                // 当解析容器不支持时，尝试使用其他解析容器
                androidx.media3.common.PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED -> {
                    videoPlayer.currentMediaItem?.localConfiguration?.uri?.let {
                        if (contentTypeAttempts[C.CONTENT_TYPE_HLS] != true) {
                            prepare(C.CONTENT_TYPE_HLS)
                        } else if (contentTypeAttempts[C.CONTENT_TYPE_DASH] != true) {
                            prepare(C.CONTENT_TYPE_DASH)
                        } else if (contentTypeAttempts[C.CONTENT_TYPE_RTSP] != true) {
                            prepare(C.CONTENT_TYPE_RTSP)
                        } else if (contentTypeAttempts[C.CONTENT_TYPE_OTHER] != true) {
                            prepare(C.CONTENT_TYPE_OTHER)
                        } else if(contentTypeAttempts[C.CONTENT_TYPE_SS] != true){
                            prepare(C.CONTENT_TYPE_SS)
                        }else {
                            triggerError(PlaybackException.UNSUPPORTED_TYPE)
                        }
                    }
                }

                androidx.media3.common.PlaybackException.ERROR_CODE_DECODER_INIT_FAILED -> {
                    if (softDecode == true) {
                        triggerError(
                            PlaybackException(
                                ex.errorCodeName.replace("ERROR_CODE", "MEDIA3_ERROR"),
                                ex.errorCode
                            )
                        )
                    } else {
                        softDecode = true
                        reInitPlayer()
                    }
                }

                else -> {
                    triggerError(
                        PlaybackException(
                            ex.errorCodeName.replace("ERROR_CODE", "MEDIA3_ERROR"),
                            ex.errorCode
                        )
                    )
                }
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_BUFFERING) {
                triggerError(null)
                triggerBuffering(true)
            } else if (playbackState == Player.STATE_READY) {
                triggerReady()
                triggerDuration(videoPlayer.duration)
                startUpdatePositionJob()
            }

            if (playbackState != Player.STATE_BUFFERING) {
                triggerBuffering(false)
            }

            if (playbackState == Player.STATE_ENDED) {
                triggerPlaybackEnded()
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            triggerIsPlayingChanged(isPlaying)
            // 暂停时停止推进 currentPosition，避免直播时移/回看暂停后滑块漂移到直播边缘
            // 触发自动重载（播放失败/跳回起播位置）。恢复播放后继续推进。
            if (isPlaying) {
                if (videoPlayer.playbackState == Player.STATE_READY) startUpdatePositionJob()
            } else {
                updatePositionJob?.cancel()
            }
        }

        override fun onTracksChanged(tracks: Tracks) {
            metadata = metadata.copy(
                videoTracks = emptyList(),
                audioTracks = emptyList(),
                subtitleTracks = emptyList()
            )
            triggerMetadata(metadata)

            val videoFormats = videoPlayer.currentTracks.groups
                .filter { it.mediaTrackGroup.type == C.TRACK_TYPE_VIDEO }
                .flatMap { group ->
                    List(group.mediaTrackGroup.length) { trackIndex ->
                        group.mediaTrackGroup
                            .getFormat(trackIndex)
                            .toVideoMetadata()
                            .copy(isSelected = group.isTrackSelected(trackIndex))
                    }
                }
                .mapIndexed { index, metadata ->
                    metadata.copy(index = index)
                }

            metadata = metadata.copy(videoTracks = videoFormats)

            val audioFormats = videoPlayer.currentTracks.groups
                .filter { it.mediaTrackGroup.type == C.TRACK_TYPE_AUDIO }
                .flatMap { group ->
                    List(group.mediaTrackGroup.length) { trackIndex ->
                        group.mediaTrackGroup
                            .getFormat(trackIndex)
                            .toAudioMetadata()
                            .copy(isSelected = group.isTrackSelected(trackIndex))
                    }
                }
                .mapIndexed { index, metadata ->
                    metadata.copy(index = index)
                }

            metadata = metadata.copy(audioTracks = audioFormats)

            val subtitleFormats = videoPlayer.currentTracks.groups
                .filter { it.mediaTrackGroup.type == C.TRACK_TYPE_TEXT }
                .flatMap { group ->
                    List(group.mediaTrackGroup.length) { trackIndex ->
                        group.mediaTrackGroup
                            .getFormat(trackIndex)
                            ?.toSubtitleMetadata()
                            ?.copy(isSelected = group.isTrackSelected(trackIndex))
                    }
                }
                .mapNotNull { it }
                .mapIndexed { index, metadata ->
                    metadata.copy(index = index, language = metadata.language ?: "Unknown$index")
                }

            metadata = metadata.copy(
                subtitleTracks = subtitleFormats,
                subtitle = subtitleFormats.firstOrNull { it.isSelected == true },
            )
            

            triggerMetadata(metadata)
        }

        override fun onCues(cueGroup: CueGroup) {
            triggerCues(cueGroup.cues)
        }
    }

    private fun Int.fromIndexFindTrack(type: @C.TrackType Int): Pair<TrackGroup, Int> {
        val groups = videoPlayer.currentTracks.groups
            .filter { group -> group.mediaTrackGroup.type == type }
            .map { it.mediaTrackGroup }

        var trackCount = 0
        val group = groups.first { group ->
            trackCount += group.length
            this < trackCount
        }

        val trackIndex = this - (trackCount - group.length)

        return Pair(group, trackIndex)
    }

    private fun Format.toVideoMetadata(video: Metadata.Video? = null): Metadata.Video {
        val videoMetadata = (video ?: Metadata.Video()).copy(
            width = width,
            height = height,
            color = colorInfo?.toLogString(),
            frameRate = frameRate,
            fieldsPerSecond = -1f,
            scanType = Metadata.Video.ScanType.UNKNOWN,
            // TODO 帧率、比特率目前是从tag中获取，有的返回空，后续需要实时计算
            bitrate = bitrate,
            mimeType = sampleMimeType,
            language = language,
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

    private fun Format.toAudioMetadata(audio: Metadata.Audio? = null): Metadata.Audio {
        return (audio ?: Metadata.Audio()).copy(
            channels = channelCount,
            channelsLabel = if (sampleMimeType == "audio/av3a") "菁彩声" else null,
            sampleRate = sampleRate,
            bitrate = bitrate,
            mimeType = sampleMimeType,
            language = language,
        )
    }

    private fun Format.toSubtitleMetadata(subtitle: Metadata.Subtitle? = null): Metadata.Subtitle {
        return (subtitle ?: Metadata.Subtitle()).copy(
            bitrate = bitrate,
            mimeType = sampleMimeType,
            language = language,
        )
    }

    private val metadataListener = object : AnalyticsListener {
        override fun onVideoInputFormatChanged(
            eventTime: AnalyticsListener.EventTime,
            format: Format,
            decoderReuseEvaluation: DecoderReuseEvaluation?,
        ) {
            metadata = metadata.copy(video = format.toVideoMetadata(metadata.video))
            triggerMetadata(metadata)
        }

        override fun onVideoDecoderInitialized(
            eventTime: AnalyticsListener.EventTime,
            decoderName: String,
            initializedTimestampMs: Long,
            initializationDurationMs: Long,
        ) {
            metadata = metadata.copy(
                video = (metadata.video ?: Metadata.Video()).copy(decoder = decoderName)
            )

            triggerMetadata(metadata)
        }

        override fun onAudioInputFormatChanged(
            eventTime: AnalyticsListener.EventTime,
            format: Format,
            decoderReuseEvaluation: DecoderReuseEvaluation?,
        ) {
            metadata = metadata.copy(audio = format.toAudioMetadata(metadata.audio))
            triggerMetadata(metadata)
        }

        override fun onAudioDecoderInitialized(
            eventTime: AnalyticsListener.EventTime,
            decoderName: String,
            initializedTimestampMs: Long,
            initializationDurationMs: Long,
        ) {
            metadata = metadata.copy(
                audio = (metadata.audio ?: Metadata.Audio()).copy(decoder = decoderName)
            )

            triggerMetadata(metadata)
        }
    }

    private val eventLogger = EventLogger()

    override fun initialize() {
        super.initialize()
        videoPlayer.addListener(playerListener)
        videoPlayer.addAnalyticsListener(metadataListener)
        videoPlayer.addAnalyticsListener(eventLogger)
    }

    override fun release() {
        stopAheadDecoder("release")
        currentAheadEligible = null
        failedPlaybackStreamingFallbackModelId = null
        stopSourceTap()
        stopASRPipeline("release")
        onCuesListeners.clear()
        videoPlayer.removeListener(playerListener)
        videoPlayer.removeAnalyticsListener(metadataListener)
        videoPlayer.removeAnalyticsListener(eventLogger)
        videoPlayer.stop()
        videoPlayer.release()
        super.release()
    }

    override fun prepare(line: ChannelLine) {
        stopAheadDecoder("prepare")
        stopSourceTap()
        detachCurrentASRPipeline("prepare")
        currentAheadEligible = null
        failedPlaybackStreamingFallbackModelId = null
        super.prepare(line)
        ptsStore.clear()
        translationStore.clear()
        resetASRSentenceState()
        lastASRText = null
        triggerCues(lastCues)
        // 重置门控；若 SourceTap / ahead decoder 在本次 getMediaSource 中重新启用会再置为 true
        asrUseGatedDisplay = false
        // Re-attach renderer tap for new stream after getMediaSource resolves non-A eligibility.
        realTimeASRProcessor?.onAudioFrame = null
        loudnessBalanceAudioProcessor?.setLevel(Configs.videoPlayerVolumeBalanceLevel)
        if (Configs.videoPlayerStopPreviousMediaItem)
            videoPlayer.stop()

        contentTypeAttempts.clear()
        prepare(null)
    }

    private fun readAsrPlaybackPositionState(): Media3AsrPlaybackPositionState {
        val timeline = videoPlayer.currentTimeline
        val mediaItemIndex = videoPlayer.currentMediaItemIndex
        val window = if (!timeline.isEmpty && mediaItemIndex in 0 until timeline.windowCount) {
            timeline.getWindow(mediaItemIndex, Timeline.Window())
        } else {
            null
        }
        return Media3AsrPlaybackPositionState(
            currentPositionMs = videoPlayer.currentPosition,
            currentLiveOffsetMs = videoPlayer.currentLiveOffset,
            isLive = window?.isLive == true,
            isHls = window?.manifest is HlsManifest,
            positionInFirstPeriodMs = window?.getPositionInFirstPeriodMs()
                ?.takeUnless { it == C.TIME_UNSET },
        )
    }

    private fun startUpdatePositionJob() {
        if (updatePositionJob?.isActive == true) return
        updatePositionJob?.cancel()
        updatePositionJob = coroutineScope.launch {
            while (true) {
                val positions = Media3AsrPlaybackPosition.resolve(
                    state = readAsrPlaybackPositionState(),
                    nowMs = System.currentTimeMillis(),
                )
                lastMainPlaybackPositionsMs = positions
                triggerCurrentPosition(
                    position = positions.playerPositionMs,
                    asrPosition = positions.asrPositionMs,
                )
                delay(500)
            }
        }
    }

    override fun play() {
        videoPlayer.play()
    }

    override fun pause() {
        videoPlayer.pause()
    }

    override fun seekTo(position: Long) {
        val restartAheadAsr = aheadDecoder != null && pendingAheadConfig != null
        val asrPosition = Media3AsrPlaybackPosition.resolveAsrSeekPositionMs(
            requestedPlayerPositionMs = position,
            state = readAsrPlaybackPositionState(),
        )
        ptsStore.clear()
        translationStore.clear()
        resetASRSentenceState()
        lastASRText = null
        lastMainPlaybackPositionsMs = Media3PlaybackPositions(
            playerPositionMs = position,
            asrPositionMs = asrPosition,
        )
        triggerCues(lastCues)
        if (restartAheadAsr) {
            stopAheadDecoder("seek", clearPendingConfig = false)
            detachCurrentASRPipeline("seek")
        } else {
            aheadDecoder?.seekTo(asrPosition * 1000L)
        }
        videoPlayer.seekTo(position)
        if (restartAheadAsr) ensureASRPipelineForCurrentPlayback()
    }

    override fun setVolume(volume: Float) {
        videoPlayer.volume = volume
    }

    override fun getVolume(): Float {
        return videoPlayer.volume
    }

    override fun setSpeed(speed: Float) {
        videoPlayer.setPlaybackSpeed(speed)
    }
    
    override fun getSpeed(): Float {
        return videoPlayer.playbackParameters.speed
    }

    override fun stop() {
        stopAheadDecoder("stop")
        currentAheadEligible = null
        failedPlaybackStreamingFallbackModelId = null
        stopSourceTap()
        videoPlayer.stop()
        updatePositionJob?.cancel()
        super.stop()
    }

    override fun selectVideoTrack(track: Metadata.Video?) {
        if (track?.index == null) {
            videoPlayer.trackSelectionParameters = videoPlayer.trackSelectionParameters
                .buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)
                .build()

            return
        }

        val (group, trackIndex) = track.index.fromIndexFindTrack(C.TRACK_TYPE_VIDEO)

        videoPlayer.trackSelectionParameters = videoPlayer.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, false)
            .setOverrideForType(TrackSelectionOverride(group, trackIndex))
            .build()
    }

    override fun selectAudioTrack(track: Metadata.Audio?) {
        if (track?.index == null) {
            videoPlayer.trackSelectionParameters = videoPlayer.trackSelectionParameters
                .buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                .build()

            return
        }

        val (group, trackIndex) = track.index.fromIndexFindTrack(C.TRACK_TYPE_AUDIO)

        videoPlayer.trackSelectionParameters = videoPlayer.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
            .setOverrideForType(TrackSelectionOverride(group, trackIndex))
            .build()
    }
    
    override fun selectSubtitleTrack(track: Metadata.Subtitle?) {
        if (track?.index == null) {
            logger.i("关闭字幕")
            videoPlayer.trackSelectionParameters = videoPlayer.trackSelectionParameters
                .buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .build()
            return
        }
        logger.i("选择字幕: ${track.language}")
        val (group, trackIndex) = track.index.fromIndexFindTrack(C.TRACK_TYPE_TEXT)
        videoPlayer.trackSelectionParameters = videoPlayer.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .setOverrideForType(TrackSelectionOverride(group, trackIndex))
            // .setPreferredTextLanguage(track.language)
            .build()
    }

    override fun setVideoSurfaceView(surfaceView: SurfaceView) {
        this.surfaceView = surfaceView
        videoPlayer.setVideoSurfaceView(surfaceView)
    }

    override fun setSurfaceFrameRate(frameRate: Float) {
        applySurfaceFrameRate(this.surfaceView?.getHolder()?.getSurface(), frameRate)
    }

    override fun setVideoTextureView(textureView: TextureView) {
        this.textureView = textureView
        videoPlayer.setVideoTextureView(textureView)
    }

    override fun setSubtitleSurfaceView(surfaceView: SurfaceView) {
    }

    override fun setSubtitleTextureView(textureView: TextureView) {
    }

    override fun reattachSurface() {
        surfaceView?.let { videoPlayer.setVideoSurfaceView(it) }
        textureView?.let { videoPlayer.setVideoTextureView(it) }
    }
}


class FixedDashManifestParser : DashManifestParser() {

    @Throws(XmlPullParserException::class, IOException::class)
    override fun parseContentProtection(
        xpp: XmlPullParser
    ): android.util.Pair<String?, SchemeData?> {
        var schemeType: String? = null
        var licenseServerUrl: String? = null
        var data: ByteArray? = null
        var uuid: UUID? = null

        val schemeIdUri = xpp.getAttributeValue(null, "schemeIdUri")
        if (schemeIdUri != null) {
            when (Ascii.toLowerCase(schemeIdUri)) {
                "urn:mpeg:dash:mp4protection:2011" -> {
                    schemeType = xpp.getAttributeValue(null, "value")
                    var defaultKid =
                        XmlPullParserUtil.getAttributeValueIgnorePrefix(xpp, "default_KID")
                    if (defaultKid.isNullOrEmpty() || defaultKid.length < 36) {
                        defaultKid = UUID.randomUUID().toString()
                    }
                    if (!defaultKid.isNullOrEmpty() &&
                        defaultKid != "00000000-0000-0000-0000-000000000000"
                    ) {
                        val defaultKidStrings = defaultKid.trim().split("\\s+".toRegex())
                        val defaultKids = Array(defaultKidStrings.size) { index ->
                            UUID.fromString(defaultKidStrings[index])
                        }
                        data = PsshAtomUtil.buildPsshAtom(C.COMMON_PSSH_UUID, defaultKids, null)
                        uuid = C.COMMON_PSSH_UUID
                    } else {
                        Log.w(
                            TAG,
                            "Ignoring <ContentProtection> with schemeIdUri=\"urn:mpeg:dash:mp4protection:2011\"" +
                                " (ClearKey) due to missing required default_KID attribute."
                        )
                    }
                }

                "urn:uuid:9a04f079-9840-4286-ab92-e65be0885f95" -> uuid = C.PLAYREADY_UUID
                "urn:uuid:edef8ba9-79d6-4ace-a3c8-27dcd51d21ed" -> uuid = C.WIDEVINE_UUID
                "urn:uuid:e2719d58-a985-b3c9-781a-b030af78d30e" -> uuid = C.CLEARKEY_UUID
            }
        }

        do {
            xpp.next()
            when {
                (XmlPullParserUtil.isStartTag(xpp, "clearkey:Laurl") ||
                    XmlPullParserUtil.isStartTag(xpp, "dashif:Laurl")) &&
                    xpp.next() == XmlPullParser.TEXT -> {
                    licenseServerUrl = xpp.text
                }

                XmlPullParserUtil.isStartTag(xpp, "ms:laurl") -> {
                    licenseServerUrl = xpp.getAttributeValue(null, "licenseUrl")
                }

                data == null &&
                    XmlPullParserUtil.isStartTagIgnorePrefix(xpp, "pssh") &&
                    xpp.next() == XmlPullParser.TEXT -> {
                    data = try {
                        Base64.decode(xpp.text, Base64.DEFAULT)
                    } catch (e: IllegalArgumentException) {
                        Log.w(TAG, "Skipping malformed cenc:pssh data", e)
                        null
                    }
                    uuid = data?.let { PsshAtomUtil.parseUuid(it) }
                    if (uuid == null) {
                        Log.w(TAG, "Skipping malformed cenc:pssh data")
                        data = null
                    }
                }

                data == null &&
                    C.PLAYREADY_UUID == uuid &&
                    XmlPullParserUtil.isStartTag(xpp, "mspr:pro") &&
                    xpp.next() == XmlPullParser.TEXT -> {
                    data = PsshAtomUtil.buildPsshAtom(
                        C.PLAYREADY_UUID,
                        Base64.decode(xpp.text, Base64.DEFAULT)
                    )
                }

                else -> maybeSkipTag(xpp)
            }
        } while (!XmlPullParserUtil.isEndTag(xpp, "ContentProtection"))

        val schemeData = uuid?.let {
            SchemeData(it, licenseServerUrl, MimeTypes.VIDEO_MP4, data)
        }

        return android.util.Pair(schemeType, schemeData)
    }

    private companion object {
        const val TAG = "FixedDashManifestParser"
    }
}
