package com.github.mytv.android.ui.screensold.videoplayer.player

import android.content.Context
import android.net.Uri
import android.os.Handler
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
import androidx.media3.decoder.ffmpeg.FfmpegLibrary
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.DefaultLivePlaybackSpeedControl
import androidx.media3.exoplayer.LivePlaybackSpeedControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.dash.manifest.DashManifestParser
import androidx.media3.exoplayer.drm.DefaultDrmSessionManager
import androidx.media3.exoplayer.drm.FrameworkMediaDrm
import androidx.media3.exoplayer.drm.LocalMediaDrmCallback
import androidx.media3.exoplayer.drm.HttpMediaDrmCallback
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.hls.HlsManifest
import androidx.media3.exoplayer.hls.HlsTrackMetadataEntry
import androidx.media3.exoplayer.hls.DefaultHlsExtractorFactory
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import androidx.media3.exoplayer.smoothstreaming.SsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.util.EventLogger
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener
import com.github.mytv.core.data.utils.Globals
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS
import androidx.media3.extractor.mp4.PsshAtomUtil
import com.google.common.base.Ascii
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
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.util.UUID
import java.util.Locale
import javax.net.SocketFactory
import com.github.mytv.core.data.entities.channel.ChannelLine
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.core.data.network.DownloadProxy
import com.github.mytv.core.data.utils.Logger
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AheadAsrState
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AheadHttpClient
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AheadHttpRequest
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AheadHttpResponse
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AheadHttpTransport
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AheadLogSanitizer
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AheadPipelineFactory
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AheadPipelineSession
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AheadSegmentCache
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AheadSegmentCacheDataSource
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AheadSegmentCacheWriter
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AheadStateSnapshot
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AsrOfflineScheduling
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AsrPipeline
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AsrResult
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.HlsAheadCoordinator
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.HlsAheadDecoderFactory
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.HlsAheadMediaDecoder
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.HlsAheadPlayerAdapter
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.HlsAheadSource
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.HlsAudioTrackObservation
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.Media3AudioSidecar
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.PlayerHttpStack
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.PlayerHttpStackFactory
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.ProgressiveLiveTee
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.ProgressiveTeeAheadDecoder
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.SourceGeneration
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.TeeDataSource
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.VadDetector
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.createSidecarDataSourceFactory
import java.io.InputStream
import java.net.URI
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resumeWithException
import okhttp3.Call
import okhttp3.Request
import okhttp3.Response

@OptIn(UnstableApi::class)
class Media3VideoPlayer(
    private val context: Context,
    private val coroutineScope: CoroutineScope,
    /** 融合频道的声音一路：只放声音（建播放器时就关视频轨），关掉直播追帧变速 */
    private val fusionAudio: Boolean = false,
) : VideoPlayer(coroutineScope) {

    private val logger = Logger.create("Media3VideoPlayer")
    private var loudnessBalanceAudioProcessor: LoudnessBalanceAudioProcessor? = null
    private var realTimeASRProcessor: RealTimeASRProcessor? = null

    /** 解码后 PCM 的订阅（融合频道对齐）；软解回退重建播放器时带到新的处理器上 */
    @Volatile private var pcmTap: PcmTap? = null
    private var pcmTapProcessor: PcmTapAudioProcessor? = null
    private var av3aMaxOutputChannels = -1
    private var fallbackPipeline: AsrPipeline? = null
    private var fallbackPipelineInitJob: Job? = null
    private var fallbackPipelineSubtitleJob: Job? = null
    private var failedPlaybackStreamingFallbackModelId: String? = null
    private var hlsAheadEnabled = false

    /** 领先识别与可见播放器共用的分片缓存：本源走领先且是 HLS/DASH 时才启用，换源/停止时清空 */
    private val aheadSegmentCache = AheadSegmentCache()
    @Volatile private var aheadSegmentCacheActive = false

    /** 当前领先旁路（DASH / Smooth / 渐进式点播、加密 HLS）；用自解析器或未启用时为 null */
    @Volatile private var aheadSidecar: Media3AudioSidecar? = null

    /** 当前渐进式直播旁路（HTTP-TS / HTTP-FLV 直播，镜像可见播放器自己下载的字节）；未启用时为 null */
    @Volatile private var aheadProgressiveTee: ProgressiveLiveTee? = null

    /** 渐进式直播领先模式的起播缓冲门槛（可见播放器多缓冲一个提前量才起播）；须在 [videoPlayer] 之前初始化 */
    private val aheadStartGate = AheadStartBufferGate(
        onApplied = { leadMs, thresholdUs ->
            logger.i("领先字幕：渐进式直播起播缓冲门槛 ${thresholdUs / 1000}ms（提前量 ${leadMs}ms + 500ms）")
        },
    )

    /** 本播放器媒体时间 → ASR 时钟的偏移（微秒），给对时用的可见侧 PCM 打标；主线程刷新位置时更新 */
    @Volatile private var visibleMediaToAsrOffsetUs = AHEAD_NO_CLOCK_OFFSET

    /** 领先字幕：本源是否已检查过直播边缘距离（每个源就绪后只检查一次） */
    private var aheadLiveOffsetChecked = false
    private var selectedAudioIdentity: Media3AudioTrackIdentity? = null
    private var audioObservationGeneration = 0L
    private var selectedAudioObservation: HlsAudioTrackObservation? = null
    private var latestAheadGeneration = SourceGeneration(0L)
    private val fallbackFrameGeneration = AtomicLong(Long.MIN_VALUE)

    /** 视频轨实测码率（解码器样本字节/时间戳跨度）；挂渲染器上，换源时 reset */
    @Volatile private var videoBitrateTracker: VideoStreamBitrateTracker? = null

    /** 实测帧率计量器（播放线程逐帧回调）；声明帧率缺失时回退用，按源重建 */
    @Volatile private var frameRateMeter: RealtimeFrameRateMeter? = null

    private val aheadCoordinator = HlsAheadCoordinator(
        scope = coroutineScope,
        pipelineFactory = AheadPipelineFactory { createAheadPipelineSession() },
        decoderFactory = HlsAheadDecoderFactory { source, playlistUri, playbackPositionsUsProvider ->
            val stack = source.httpStack
            val progressiveTee = aheadProgressiveTee?.takeIf { it.mainUri == source.uri }
            if (progressiveTee != null) {
                // 渐进式直播：不另开连接，接到可见播放器字节流的旁路上取 PCM
                ProgressiveTeeAheadDecoder(
                    tee = progressiveTee,
                    scope = coroutineScope,
                    playbackPositionUsProvider = { playbackPositionsUsProvider().first },
                    leadTimeUsProvider = { Configs.videoPlayerASRLeadTimeMs.coerceAtLeast(0) * 1_000L },
                    preferredTrackId = selectedAudioIdentity?.nativeTrackId,
                    preferredLanguage = selectedAudioIdentity?.language,
                )
            } else if (source.delegateMediaResolutionToDecoder && stack != null) {
                createAheadSidecar(source, stack, playlistUri) { playbackPositionsUsProvider().first }
            } else {
                HlsAheadMediaDecoder(
                    source = source,
                    playlistUrl = playlistUri,
                    scope = coroutineScope,
                    playbackPositionsUsProvider = playbackPositionsUsProvider,
                    leadTimeUsProvider = {
                        Configs.videoPlayerASRLeadTimeMs.coerceAtLeast(0) * 1_000L
                    },
                    segmentCache = aheadSegmentCache.takeIf { aheadSegmentCacheActive },
                )
            }
        },
        adapter = Media3AheadAdapter(),
        leadTimeUsProvider = { Configs.videoPlayerASRLeadTimeMs.coerceAtLeast(0) * 1_000L },
    )

    // 主线程播放/ASR 时间轴快照：startUpdatePositionJob 每 50ms 在主线程更新，
    // 供 Ahead 在 IO 线程原子读取同一轮的两个坐标，避免跨线程访问 ExoPlayer。
    @Volatile
    private var lastMainPlaybackPositionsMs = Media3PlaybackPositions(0L, 0L)

    /** 自动软解回退已针对的轨道类型。只软解真正初始化失败的那个轨道，
     *  避免音频解码失败把视频也拖入软解（硬件解码器被弃用导致卡顿）。 */
    private var softDecodeAudioFallback = false
    private var softDecodeVideoFallback = false

    /** 每实例一次的 FFmpeg 原生库可用性探测，保证加载失败在日志里一眼可见 */
    private var ffmpegAvailabilityLogged = false

    /**
     * 分组级参数 EXOBM：起播缓冲（毫秒），仅对当前频道生效，不写入全局设置
     */
    private var lineStartBufferMs: Int? = null
    private var loadControl: HeapAwareLoadControl? = null

    /**
     * 当前线路是融合频道的画面一路：音频只出 PCM（直通不受音量控制，静音不了），关掉直播追帧变速
     * （协调器靠停顿对齐两路，变速会把停顿慢慢追回去）。音频输出端和变速控制都在播放线程上实时读这个值，
     * 换线路时改它就行，不重建播放器（销毁放过视频的实例会漏解码缓冲）。
     */
    @Volatile
    private var fusionVideo = false

    /** 只放声音：建播放器时就关视频轨，软解回退重建后也保持；校准页对照窗临时打开。须在 [videoPlayer] 之前初始化 */
    private var audioOnlyOutput = fusionAudio
    private var videoPlayer = getPlayer()
    private var surfaceView: SurfaceView? = null
    private var textureView: TextureView? = null
    private var rawVideoSurface: Surface? = null

    private val contentTypeAttempts = mutableMapOf<Int, Boolean>()
    private var updatePositionJob: Job? = null

    /** 视频码率发布循环 */
    private var videoBitrateJob: Job? = null
    private val preparation = PlaybackPreparation(coroutineScope)
    private var released = false
    private var playRequested = true

    private fun cancelPreparation() = preparation.cancel()

    private fun getPlayer(): ExoPlayer {
        if (!ffmpegAvailabilityLogged) {
            ffmpegAvailabilityLogged = true
            logger.i("FFmpeg 音频解码库: available=${FfmpegLibrary.isAvailable()}, version=${FfmpegLibrary.getVersion()}")
        }
        val audioBalanceLevel = Configs.videoPlayerVolumeBalanceLevel
        loudnessBalanceAudioProcessor = LoudnessBalanceAudioProcessor(audioBalanceLevel)

        // 用户强制软解（可配合「软解仅用于音频」）；自动回退只软解解码器初始化失败的轨道类型
        val userForceSoftDecode = Configs.videoPlayerForceSoftDecode
        val audioOnlySoftDecode =
            Configs.globalVideoPlayerMedia3SoftDecodeAudioOnly && userForceSoftDecode
        val softAudio = userForceSoftDecode || softDecodeAudioFallback
        val softVideo = (userForceSoftDecode && !audioOnlySoftDecode) || softDecodeVideoFallback

        // 视频码率取送进解码器的视频样本字节/时间戳跨度（视频轨自己的码率），不再是数据源的网络字节速率。
        // 渲染器建视频、音频解码器时各调一次 getCodecAdapterFactory，所以跟踪器只建一个。
        var videoTracker: VideoStreamBitrateTracker? = null
        val renderersFactory =
            object : DefaultRenderersFactory(context) {
                @OptIn(UnstableApi::class)
                override fun buildVideoRenderers(
                    context: Context,
                    extensionRendererMode: Int,
                    mediaCodecSelector: MediaCodecSelector,
                    enableDecoderFallback: Boolean,
                    eventHandler: Handler,
                    eventListener: VideoRendererEventListener,
                    allowedVideoJoiningTimeMs: Long,
                    out: ArrayList<Renderer>,
                ) {
                    // 先按父类逻辑建好整套视频渲染器（含 VP9/AV1 扩展），
                    // 只把 MediaCodec 渲染器换成上面的子类，扩展渲染器的顺序不动
                    val built = ArrayList<Renderer>()
                    super.buildVideoRenderers(
                        context,
                        extensionRendererMode,
                        mediaCodecSelector,
                        enableDecoderFallback,
                        eventHandler,
                        eventListener,
                        allowedVideoJoiningTimeMs,
                        built,
                    )
                    val codecRendererIdx = built.indexOfFirst { it is MediaCodecVideoRenderer }
                    if (codecRendererIdx < 0) {
                        out.addAll(built)
                        return
                    }
                    // 构造参数与 DefaultRenderersFactory.createMediaCodecVideoRenderer 一致，
                    // 其余项（隧道外的 DolbyVision 策略、AV1 样本依赖等）保持各自默认值
                    val builder = MediaCodecVideoRenderer.Builder(context)
                        .setCodecAdapterFactory(getCodecAdapterFactory())
                        .setMediaCodecSelector(mediaCodecSelector)
                        .setAllowedJoiningTimeMs(allowedVideoJoiningTimeMs)
                        .setEnableDecoderFallback(enableDecoderFallback)
                        .setEventHandler(eventHandler)
                        .setEventListener(eventListener)
                        .setMaxDroppedFramesToNotify(
                            DefaultRenderersFactory.MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY
                        )
                        .setExpandCodecMaxSizeForSingleFormat(true)
                    built[codecRendererIdx] = SurfaceRecreateVideoRenderer(builder)
                    out.addAll(built)
                }

                override fun getCodecAdapterFactory(): MediaCodecAdapter.Factory =
                    videoTracker ?: VideoStreamBitrateTracker(super.getCodecAdapterFactory())
                        .also {
                            videoTracker = it
                            videoBitrateTracker = it
                        }

                override fun buildAudioSink(
                    context: Context,
                    enableFloatOutput: Boolean,
                    enableAudioOutputPlaybackParams: Boolean,
                ): AudioSink {
                    val audioProcessors = buildList {
                        // 排最前：取的是解码后、响度均衡前的原样 PCM
                        add(PcmTapAudioProcessor().also {
                            it.tap = pcmTap
                            pcmTapProcessor = it
                        })
                        if (Configs.videoPlayerRealTimeASR) {
                            val processor = RealTimeASRProcessor(
                                coroutineScope,
                                NoOpASREngine(),
                            )
                            realTimeASRProcessor = processor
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
                        .let { FusionPcmOnlyAudioSink(it) }
                }
            }
                .setExtensionRendererMode(
                    // 音频软解时让 FFmpeg 音频渲染器优先于 MediaCodec（HLS 清单可能谎报音频编码）
                    if (softAudio)
                        DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
                    else DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
                )
                .setEnableDecoderFallback(true)
                .setMediaCodecSelector(
                    if (!softAudio && !softVideo)
                        MediaCodecSelector.DEFAULT
                    else MediaCodecSelector { mimeType, requiresSecureDecoder, requiresTunnelingDecoder ->
                        if ((MimeTypes.isAudio(mimeType) && softAudio) ||
                            (MimeTypes.isVideo(mimeType) && softVideo)
                        )
                            MediaCodecSelector.PREFER_SOFTWARE.getDecoderInfos(
                                mimeType, requiresSecureDecoder, requiresTunnelingDecoder,
                            )
                        else
                            MediaCodecSelector.DEFAULT.getDecoderInfos(
                                mimeType, requiresSecureDecoder, requiresTunnelingDecoder,
                            )
                    }
                )
                // 直播源只有一路 Format，解码器默认按当前分辨率配置上下限，换到更高的台就必须重建。
                // 抬到解码器支持的下一档标准分辨率，低于该档的换台就能复用同一个解码器实例。
                .setExpandCodecMaxSizeForSingleFormat(true)
                // .experimentalSetEnableMediaCodecBufferDecodeOnlyFlag(Configs.videoPlayerApplyBetterDetection != true)

        val trackSelector = DefaultTrackSelector(context).apply {
            parameters = buildUponParameters()
                .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, audioOnlyOutput)
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .setMaxVideoSize(Integer.MAX_VALUE, Integer.MAX_VALUE)
                .setForceHighestSupportedBitrate(true)
                .setSelectUndeterminedTextLanguage(true)
                .setPreferredVideoLanguage(Locale.getDefault().language)
                .setPreferredAudioLanguage(Locale.getDefault().language)
                .setPreferredTextLanguage(Locale.getDefault().language)
                // 隧道解码：依赖设备解码器支持，不支持时选择器自动忽略
                .setTunnelingEnabled(Configs.videoPlayerMedia3Tunneled)
                .build()
        }

        // MediaCodecVideoRenderer.skipMultipleFramesOnSameVsync =
        //     Configs.videoPlayerSkipMultipleFramesOnSameVSync
        // 分组级参数 EXOBM：起播缓冲（毫秒），仅对当前频道生效，见 [lineStartBufferMs]。
        // 播放器按全局值建一次，每路源的额外门槛在 prepare 时写进 loadControl，换台不重建播放器。
        val bufferForPlaybackMs = Configs.videoPlayerBufferTime
        val loadControl = HeapAwareLoadControl.create(bufferForPlaybackMs, aheadStartGate)
            .apply { sourceStartBufferMs = lineStartBufferMs ?: 0 }
        this.loadControl = loadControl

        return ExoPlayer.Builder(context)
            .setRenderersFactory(renderersFactory)
            .setTrackSelector(trackSelector)
            .setLoadControl(loadControl)
            // 加载已停（到字节上限或堆余量不足）、解码却不消费（如 4K 解码跟不上）时会一直停在 BUFFERING，
            // 停滞重试看门狗在缓冲态不生效；30 秒无加载进展即报 ERROR_CODE_TIMEOUT，走同线路重试/换线
            .setStuckBufferingDetectionTimeoutMs(30_000)
            .setLivePlaybackSpeedControl(FusionAwareLiveSpeedControl())
            .build()
            .apply { playWhenReady = true }
    }

    private fun resolveASRModelForPlayback(ahead: Boolean): ASRModel? {
        val selected = ASRModels.findById(Configs.videoPlayerASRModel) ?: return null
        if (ahead || !Configs.videoPlayerASRAutoStreamingFallback || selected.isStreaming) return selected
        val streaming = ASRModelManager.findDownloadedStreamingModel(selected.language)
            ?.takeIf { it.id != failedPlaybackStreamingFallbackModelId }
        return streaming ?: selected
    }

    private suspend fun createPipelineSession(ahead: Boolean): AheadPipelineSession? {
        if (!asrEnabledForCurrentSource) return null
        val configuredModelId = Configs.videoPlayerASRModel
        var model = resolveASRModelForPlayback(ahead) ?: return null
        // 云端引擎不需要 sherpa native 库
        if (!model.isCloud && !withContext(Dispatchers.IO) { SherpaNativeLoader.ensureLoaded() }) return null
        while (true) {
            val session = createPipelineSession(model, ahead)
            if (session != null) return session
            val retryModelId = fallbackModelAfterInitFailure(model.id, configuredModelId) ?: return null
            failedPlaybackStreamingFallbackModelId = model.id
            model = ASRModels.findById(retryModelId) ?: return null
        }
    }

    private suspend fun createPipelineSession(
        model: ASRModel,
        ahead: Boolean,
    ): AheadPipelineSession? = withContext(Dispatchers.IO) {
        if (model.isCloud) {
            val engine = CloudAsrEngineFactory.create(model) ?: return@withContext null
            currentCoroutineContext().ensureActive()
            return@withContext AheadPipelineSession(
                AsrPipeline(engine, coroutineScope),
                isStreaming = true,
                usesVad = false,
            )
        }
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
            return@withContext AheadPipelineSession(
                AsrPipeline(engine, coroutineScope),
                isStreaming = true,
                usesVad = false,
            )
        }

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
            pipeline = AsrPipeline(
                engine = engine,
                scope = coroutineScope,
                vadDetector = vad.takeIf { usesVad },
                offlineScheduling = if (ahead) {
                    AsrOfflineScheduling.FIFO_BACKPRESSURED
                } else {
                    AsrOfflineScheduling.CHASE_LATEST
                },
            ),
            isStreaming = false,
            usesVad = usesVad,
        )
    }

    private suspend fun createAheadPipelineSession(): AheadPipelineSession? = createPipelineSession(ahead = true)

    private fun startRendererFallback(generation: SourceGeneration) {
        stopRendererFallback()
        if (!asrEnabledForCurrentSource) {
            aheadCoordinator.notifyFallbackUnavailable(generation)
            return
        }
        fallbackFrameGeneration.set(generation.value)
        fallbackPipelineInitJob = coroutineScope.launch(Dispatchers.IO) {
            val session = createPipelineSession(ahead = false) ?: run {
                aheadCoordinator.notifyFallbackUnavailable(generation)
                return@launch
            }
            if (fallbackFrameGeneration.get() != generation.value) {
                session.pipeline.stop()
                return@launch
            }
            session.pipeline.start()
            fallbackPipeline = session.pipeline
            asrUseStreaming = session.isStreaming
            asrUseVad = session.usesVad
            realTimeASRProcessor?.onAudioFrame = { frame ->
                if (fallbackFrameGeneration.compareAndSet(generation.value, Long.MIN_VALUE)) {
                    aheadCoordinator.notifyFallbackFrame(generation)
                }
                fallbackPipeline?.feed(frame)
            }
            fallbackPipelineSubtitleJob = coroutineScope.launch {
                session.pipeline.subtitleFlow.collect { result ->
                    if (fallbackPipeline === session.pipeline) triggerASRResult(result)
                }
            }
            logger.i("ASR input mode=${if (session.isStreaming) "RENDERER_STREAMING" else "RENDERER_OFFLINE"}")
        }
    }

    private fun stopRendererFallback() {
        fallbackFrameGeneration.set(Long.MIN_VALUE)
        fallbackPipelineInitJob?.cancel()
        fallbackPipelineInitJob = null
        fallbackPipelineSubtitleJob?.cancel()
        fallbackPipelineSubtitleJob = null
        realTimeASRProcessor?.onAudioFrame = null
        fallbackPipeline?.stop()
        fallbackPipeline = null
        asrUseStreaming = false
        asrUseVad = false
    }

    override fun onSubtitleTrackAvailable() {
        aheadCoordinator.stop()
        hlsAheadEnabled = false
        clearAheadSegmentCache()
        releaseProgressiveTee()
        stopRendererFallback()
        asrUseGatedDisplay = false
    }

    private fun clearAheadSubtitleState() {
        ptsStore.clear()
        translationStore.clear()
        resetASRSentenceState()
        lastASRText = null
        triggerCues(lastCues)
    }

    /** 换源、停止时清空共享分片缓存并停用（旧代次的写入随之作废），内存立即还回去 */
    private fun clearAheadSegmentCache() {
        aheadSegmentCacheActive = false
        aheadSegmentCache.clear()
    }

    /**
     * 渐进式直播旁路：可见播放器数据源链镜像主地址的字节，后台用同样配置的解复用器解出音频；
     * 同时打开起播缓冲门槛，让可见播放器多缓冲一个提前量再起播，旁路解出的音频就领先这么多。
     */
    private fun createProgressiveTee(mediaUri: String): ProgressiveLiveTee {
        val tee = ProgressiveLiveTee(
            mainUri = mediaUri,
            extractorsFactory = createProgressiveExtractorsFactory(),
            scope = coroutineScope,
            onTimeBaseReset = { resetTee ->
                coroutineScope.launch(Dispatchers.Main) { onProgressiveTeeTimeBaseReset(resetTee) }
            },
        )
        aheadProgressiveTee = tee
        aheadStartGate.activate(Configs.videoPlayerASRLeadTimeMs.coerceAtLeast(0).toLong())
        // 新源从 0 起算；旧源残留的位置会让首帧时钟检查误判
        lastMainPlaybackPositionsMs = Media3PlaybackPositions(0L, 0L)
        return tee
    }

    /** 停用渐进式直播旁路（回退渲染器取音）：恢复原有起播判断；保留引用，本源不再重复判定 */
    private fun stopProgressiveTee() {
        aheadStartGate.deactivate()
        aheadProgressiveTee?.close()
    }

    /** 换源、停止时彻底丢弃渐进式直播旁路 */
    private fun releaseProgressiveTee() {
        stopProgressiveTee()
        aheadProgressiveTee = null
    }

    /**
     * 可见播放器重建了媒体周期（如出错后同源重新 prepare），时间轴从 0 重新起算，旁路已换新的解复用器：
     * 领先识别从 0 重新开始，免得新旧时间轴混在一起。
     */
    private fun onProgressiveTeeTimeBaseReset(tee: ProgressiveLiveTee) {
        if (released || tee !== aheadProgressiveTee || tee.isClosed || !hlsAheadEnabled) return
        lastMainPlaybackPositionsMs = Media3PlaybackPositions(0L, 0L)
        clearAheadSubtitleState()
        aheadCoordinator.seekTo(0L)
    }

    /** 渐进式媒体的解复用配置；领先旁路解复用同一串字节时必须与可见播放器完全一致，时间戳才对得上 */
    private fun createProgressiveExtractorsFactory(): DefaultExtractorsFactory =
        DefaultExtractorsFactory().apply {
            if (Configs.videoPlayerApplyBetterDetection) {
                setTsExtractorFlags(
                    FLAG_DETECT_ACCESS_UNITS or
                    FLAG_ALLOW_NON_IDR_KEYFRAMES
                )
            }
        }

    /**
     * 领先旁路（DASH / Smooth / 渐进式点播，以及被自解析器以加密为由拒绝的 HLS）：与可见播放器同一 HTTP 栈；
     * HLS/DASH 时旁路下完的媒体分片顺手放进共享缓存，可见播放器不再重复下载。
     */
    private fun createAheadSidecar(
        source: HlsAheadSource,
        stack: PlayerHttpStack,
        mediaUri: String,
        playbackPositionUsProvider: () -> Long,
    ): Media3AudioSidecar {
        val upstream = createSidecarDataSourceFactory(context, stack)
        val sidecar = Media3AudioSidecar(
            context = context,
            dataSourceFactory = aheadSegmentCache.takeIf { aheadSegmentCacheActive }
                ?.let { AheadSegmentCacheWriter.Factory(upstream, it) }
                ?: upstream,
            mediaUri = mediaUri,
            scope = coroutineScope,
            playbackPositionUsProvider = playbackPositionUsProvider,
            leadTimeUsProvider = { Configs.videoPlayerASRLeadTimeMs.coerceAtLeast(0) * 1_000L },
            preferredAudioLanguage = selectedAudioIdentity?.language,
            // Smooth 直播的 ASR 位置是随窗口滑动跳变的窗口位置，对不了时；其余直播靠窗口绝对时间或可见侧 PCM
            visiblePcmAvailable = source.mimeType != MimeTypes.APPLICATION_SS,
            mimeType = source.mimeType,
        )
        setAheadSidecar(sidecar)
        return sidecar
    }

    /** 换领先旁路（null = 不用旁路）：只在用旁路时才把可见侧 PCM 交出去做直播对时，不送识别 */
    private fun setAheadSidecar(sidecar: Media3AudioSidecar?) {
        aheadSidecar = sidecar
        realTimeASRProcessor?.onVisiblePcm = if (sidecar == null) {
            null
        } else {
            { pcm, sampleRate, channelCount, mediaTimeUs ->
                val offsetUs = visibleMediaToAsrOffsetUs
                if (offsetUs != AHEAD_NO_CLOCK_OFFSET) {
                    sidecar.pushVisiblePcm(pcm, sampleRate, channelCount, mediaTimeUs + offsetUs)
                }
            }
        }
    }

    /**
     * 领先旁路对时（主线程，每轮位置刷新）：记下媒体时间到 ASR 时钟的偏移给可见侧 PCM 打标；
     * 有窗口起点绝对时间（DASH / 带 PROGRAM-DATE-TIME 的 HLS）时直接告诉旁路，即刻精确对齐。
     */
    private fun updateAheadSidecarClock(
        state: Media3AsrPlaybackPositionState,
        positions: Media3PlaybackPositions,
    ) {
        val sidecar = aheadSidecar ?: return
        visibleMediaToAsrOffsetUs =
            Media3AsrPlaybackPosition.mediaTimeToAsrOffsetUs(state, positions) ?: AHEAD_NO_CLOCK_OFFSET
        Media3AsrPlaybackPosition.absoluteTimeAtAsrZeroUs(state, positions)?.let { absoluteAtZeroUs ->
            sidecar.onVisibleAbsoluteTime(visiblePtsUs = 0L, absoluteTimeUs = absoluteAtZeroUs)
        }
    }

    private inner class Media3AheadAdapter : HlsAheadPlayerAdapter {
        override val fallbackAvailable: Boolean
            get() = asrEnabledForCurrentSource && realTimeASRProcessor != null

        override fun playbackPositionUs(): Long =
            lastMainPlaybackPositionsMs.asrPositionMs.coerceAtLeast(0L) * 1000L

        override fun selectionPositionUs(): Long =
            lastMainPlaybackPositionsMs.playerPositionMs.coerceAtLeast(0L) * 1000L

        override fun selectedAudioObservation(): HlsAudioTrackObservation? = selectedAudioObservation

        override fun startFallback(generation: SourceGeneration) {
            setAheadSidecar(null)
            stopProgressiveTee()
            if (!asrEnabledForCurrentSource) {
                stopRendererFallback()
                aheadCoordinator.notifyFallbackUnavailable(generation)
                return
            }
            clearAheadSubtitleState()
            asrUseGatedDisplay = false
            startRendererFallback(generation)
        }

        override fun stopFallback() {
            setAheadSidecar(null)
            stopRendererFallback()
        }

        override fun onAheadState(snapshot: AheadStateSnapshot) {
            latestAheadGeneration = snapshot.generation
            // 领先与兜底都不可用：起播门槛不再有意义，停掉渐进式直播旁路
            if (snapshot.state == AheadAsrState.UNAVAILABLE) stopProgressiveTee()
            if (!asrEnabledForCurrentSource) {
                asrUseGatedDisplay = false
                asrUseStreaming = false
                asrUseVad = false
                triggerAheadState(snapshot)
                return
            }
            when (snapshot.state) {
                AheadAsrState.STARTING_AHEAD -> {
                    clearAheadSubtitleState()
                    asrUseGatedDisplay = true
                }
                AheadAsrState.AHEAD_ACTIVE -> {
                    realTimeASRProcessor?.onAudioFrame = null
                    asrUseGatedDisplay = true
                    val mode = when {
                        aheadSidecar != null -> "AHEAD_SIDECAR"
                        aheadProgressiveTee?.isClosed == false -> "AHEAD_PROGRESSIVE_TEE"
                        else -> "AHEAD_HLS"
                    }
                    logger.i("ASR input mode=$mode")
                }
                AheadAsrState.FALLBACK_STARTING,
                AheadAsrState.FALLBACK_ACTIVE,
                -> asrUseGatedDisplay = false
                AheadAsrState.UNAVAILABLE,
                AheadAsrState.DISABLED,
                -> {
                    asrUseGatedDisplay = false
                    asrUseStreaming = false
                    asrUseVad = false
                }
            }
            triggerAheadState(snapshot)
        }

        override fun onAheadResult(generation: SourceGeneration, result: AsrResult) {
            if (generation == latestAheadGeneration) triggerASRResult(result)
        }

        override fun onAheadPipelineConfigured(
            generation: SourceGeneration,
            isStreaming: Boolean,
            usesVad: Boolean,
        ) {
            if (generation != latestAheadGeneration || !asrEnabledForCurrentSource) return
            asrUseStreaming = isStreaming
            asrUseVad = usesVad
        }
    }

    private fun reInitPlayer() {
        if (released || !playbackAllowed()) return
        cancelPreparation()
        aheadCoordinator.stop()
        hlsAheadEnabled = false
        releaseProgressiveTee()
        failedPlaybackStreamingFallbackModelId = null
        selectedAudioIdentity = null
        audioObservationGeneration = 0L
        selectedAudioObservation = null
        onCuesListeners.clear()
        rebuildPlayer()
        prepare()
    }

    private fun rebuildPlayer() {
        cancelPreparation()
        // 新播放器默认音量 1：多视图静音、融合频道画面一路静音都靠这个值，要带过去
        val volume = videoPlayer.volume
        videoPlayer.removeListener(playerListener)
        videoPlayer.removeAnalyticsListener(metadataListener)
        videoPlayer.removeAnalyticsListener(eventLogger)
        videoPlayer.stop()
        videoPlayer.release()

        videoPlayer = getPlayer()
        videoPlayer.volume = volume

        videoPlayer.addListener(playerListener)
        videoPlayer.addAnalyticsListener(metadataListener)
        videoPlayer.addAnalyticsListener(eventLogger)
        videoPlayer.setVideoFrameMetadataListener { presentationTimeUs, _, _, _ ->
            frameRateMeter?.onVideoFrame(presentationTimeUs)
            // 画面停滞看门狗的进展信号：解码器停摆、帧被当迟到帧丢弃时这里就不涨了
            videoFramesRendered += 1
        }

        surfaceView?.let { setVideoSurfaceView(it) }
        textureView?.let { setVideoTextureView(it) }
    }

    /** 在异常链中查找解码器初始化失败异常，用于区分失败的是音频还是视频轨道 */
    private fun findDecoderInitException(throwable: Throwable?): MediaCodecRenderer.DecoderInitializationException? {
        var cause: Throwable? = throwable
        while (cause != null) {
            if (cause is MediaCodecRenderer.DecoderInitializationException) return cause
            cause = cause.cause
        }
        return null
    }

    private fun createDataSourceFactory(
        stack: PlayerHttpStack,
        segmentCache: AheadSegmentCache? = null,
        progressiveTee: ProgressiveLiveTee? = null,
    ): DefaultDataSource.Factory {
        val okHttpDataSourceFactory = OkHttpDataSource.Factory(stack.client)

        okHttpDataSourceFactory.apply {
            setUserAgent(stack.userAgent ?: "")
            setDefaultRequestProperties(stack.inheritedHeaders)
        }
        // 领先识别已下完的完整分片直接从内存读，同一分片不下两遍
        val networkFactory = segmentCache?.let { AheadSegmentCacheDataSource.Factory(okHttpDataSourceFactory, it) }
            ?: okHttpDataSourceFactory
        // 渐进式直播：可见播放器读到的主地址字节原样镜像一份给领先旁路解复用（http(s) 都经这里，DataSpec 不变）
        return DefaultDataSource.Factory(
            context,
            progressiveTee?.let { TeeDataSource.Factory(networkFactory, it) } ?: networkFactory,
        )
    }

    private fun createAheadHttpClient(stack: PlayerHttpStack): AheadHttpClient = AheadHttpClient(
        AheadHttpTransport { request -> executeAheadRequest(stack, request) },
    )

    private suspend fun executeAheadRequest(
        stack: PlayerHttpStack,
        request: AheadHttpRequest,
    ): AheadHttpResponse {
        val builder = Request.Builder().url(request.uri.toString())
        stack.userAgent?.let { builder.header("User-Agent", it) }
        request.inheritedHeaders.forEach { (name, value) -> builder.header(name, value) }
        request.range?.let { range ->
            builder.header("Range", "bytes=${range.offset}-${range.offset + range.length - 1L}")
        }
        val call = stack.client.newBuilder().followRedirects(false).build().newCall(builder.build())
        return call.awaitAheadResponse()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun Call.awaitAheadResponse(): AheadHttpResponse = suspendCancellableCoroutine { continuation ->
        enqueue(object : okhttp3.Callback {
            override fun onFailure(call: Call, e: IOException) {
                continuation.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                // 只能调 cancel()：close() 会对未读完的响应体做阻塞 socket 读来回收连接，
                // 而 onCancellation 在取消方的线程上同步执行，主线程取消即抛
                // NetworkOnMainThreadException 导致崩溃。
                continuation.resume(
                    OkHttpAheadResponse(call, response),
                    onCancellation = { _, value, _ -> value.cancel() },
                )
            }
        })
        continuation.invokeOnCancellation { cancel() }
    }

    private class OkHttpAheadResponse(
        private val call: Call,
        private val response: Response,
    ) : AheadHttpResponse {
        override val status: Int get() = response.code
        override val finalUri: URI get() = URI(response.request.url.toString())
        override val responseHeaders: Map<String, List<String>> get() = response.headers.toMultimap()
        override val byteStream: InputStream get() = checkNotNull(response.body).byteStream()
        override fun cancel() = call.cancel()
        override fun close() = response.close()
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

            logger.i("播放地址: ${AheadLogSanitizer.describe(SourceGeneration(0L), processedUrl)}")
            
            val mediaItem = MediaItem.Builder().apply {
                    setUri(uri)
                    if (playData.isDynamicM3u8){
                        setMimeType(MimeTypes.APPLICATION_M3U8)
                    }
                }.build()
            val httpStack = PlayerHttpStackFactory.create(buildPlayerHttpRequestConfig(playData))

            val sourceTapPreferred = Configs.videoPlayerASRMode == Configs.ASRMode.SOURCE_TAP_PREFERRED
            val isHttp = uri.scheme?.lowercase() in listOf("http", "https")
            val hlsEvidence = uri.path?.lowercase()?.contains(".m3u8") == true ||
                currentChannelLine.manifestType == "hls"
            val aheadMimeType = media3AheadMimeType(
                hlsEvidence = hlsEvidence,
                manifestType = currentChannelLine.manifestType,
                inferredContentType = Util.inferContentType(uri),
            )
            val aheadDecoder = selectMedia3AheadDecoder(
                sourceTapPreferred = sourceTapPreferred,
                isHttp = isHttp,
                hlsEvidence = hlsEvidence,
                // 可见播放器按地址推断出清单类型的（如 .ism/Manifest）也算
                media3SourceEvidence = aheadMimeType != null ||
                    Media3AudioSidecar.hasMedia3SourceEvidence(currentChannelLine.manifestType, uri.path),
                hasLicenseOrDrm = currentChannelLine.licenseKey != null,
                progressiveLiveCandidate = isMedia3ProgressiveTeeCandidate(
                    asrEnabled = asrEnabledForCurrentSource,
                    forcedContentType = contentType,
                    dynamicM3u8 = playData.isDynamicM3u8,
                ),
            )
            hlsAheadEnabled = aheadDecoder != Media3AheadDecoder.NONE
            // 共享分片缓存只服务本源：换源先清空；只在领先识别真会下载 HLS/DASH 分片时装进可见播放器
            clearAheadSegmentCache()
            aheadSegmentCacheActive = hlsAheadEnabled && asrEnabledForCurrentSource &&
                (aheadMimeType == MimeTypes.APPLICATION_M3U8 || aheadMimeType == MimeTypes.APPLICATION_MPD)
            // 渐进式直播旁路同样只服务本源：换源先丢弃旧的（连同起播门槛）
            releaseProgressiveTee()
            val progressiveTee = if (aheadDecoder == Media3AheadDecoder.PROGRESSIVE_TEE) {
                createProgressiveTee(uri.toString())
            } else {
                null
            }
            val dataSourceFactory = createDataSourceFactory(
                httpStack,
                aheadSegmentCache.takeIf { aheadSegmentCacheActive },
                progressiveTee,
            )
            if (hlsAheadEnabled) {
                aheadCoordinator.start(
                    HlsAheadSource(
                        uri = uri.toString(),
                        httpClient = createAheadHttpClient(httpStack),
                        hasLicenseOrDrm = false,
                        hlsEvidence = aheadDecoder == Media3AheadDecoder.HLS_SELF_PARSER,
                        decoderEligible = true,
                        inheritedHeaders = httpStack.inheritedHeaders,
                        sensitiveHeaderNames = httpStack.sensitiveHeaderNames,
                        // 非 HLS 直接用旁路（渐进式直播用可见播放器字节流的旁路）；
                        // 普通 HLS 先用自解析器，因加密被拒时同一代自动改走旁路
                        delegateMediaResolutionToDecoder = aheadDecoder == Media3AheadDecoder.SIDECAR ||
                            aheadDecoder == Media3AheadDecoder.PROGRESSIVE_TEE,
                        httpStack = httpStack,
                        retryEncryptedWithDecoder = true,
                        mimeType = aheadMimeType,
                    ),
                )
            } else if (asrEnabledForCurrentSource) {
                startRendererFallback(latestAheadGeneration)
            }

            val effectiveFactory = dataSourceFactory

            if (contentType == null && !uri.toString().startsWith("rtmp://") && currentChannelLine.licenseKey == null) {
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
                    if (mimeType == MimeTypes.APPLICATION_M3U8) {
                        // 默认媒体源工厂用反射造 HLS 工厂，chunkless 准备恒为 true，开关管不到（#378）：
                        // chunkless 只按清单 CODECS 建轨，IPTV 常见的 CODECS="avc1.640028," 缺音频字段，
                        // 音频组压根不建，有画面无声。这里换成同样默认配置的 HlsMediaSource.Factory，
                        // 与下方自定义分支一样由「更仔细地识别视频格式」关闭 chunkless、打开 TS 容错。
                        // 下面传给默认工厂的 extractorsFactory 只用于渐进式源，到不了 HLS 分片。
                        return HlsMediaSource.Factory(effectiveFactory)
                            .setAllowChunklessPreparation(Configs.videoPlayerApplyBetterDetection != true)
                            .apply {
                                if (Configs.videoPlayerApplyBetterDetection) {
                                    setExtractorFactory(
                                        DefaultHlsExtractorFactory(
                                            FLAG_DETECT_ACCESS_UNITS or FLAG_ALLOW_NON_IDR_KEYFRAMES,
                                            // 不预置 CEA-608 轨，保持默认工厂原有轨道
                                            false
                                        )
                                    )
                                }
                            }
                            .createMediaSource(mediaItem)
                    }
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
                    logger.i("DRM license key configured (value redacted)")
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
                    // rtsp 不经 DataSource，代理只能在 Socket 层做（见 rtspSocksSocketFactory）
                    rtspSocksSocketFactory(playData.url)?.let { factory.setSocketFactory(it) }
                    factory.createMediaSource(mediaItem)
                }

                C.CONTENT_TYPE_OTHER -> {
                    val extractorsFactory = createProgressiveExtractorsFactory()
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

    /**
     * rtsp 走 [RtspMediaSource]，不经 DataSource，所以 [PlayerHttpStackFactory] 里那套代理对它无效，
     * 只能在 Socket 层做。只有 SOCKS 能包任意 TCP，握手（含 user:pass 的 RFC 1929 认证）由
     * libcore SocksSocketImpl 完成；HTTP 代理只能 CONNECT，media3 的 rtsp 不支持。
     * UDP 传输的 rtsp/rtp 仍无法代理，需先把 RTSP 传输方式设成 TCP。
     */
    private fun rtspSocksSocketFactory(url: String): SocketFactory? {
        val proxy = resolveEffectiveProxy(url) ?: return null
        val parsed = DownloadProxy.parseProxyDetailed(proxy)
        if (parsed == null || parsed.proxy.type() != Proxy.Type.SOCKS) {
            logger.i("RTSP 代理仅支持 SOCKS，已跳过: $proxy")
            return null
        }
        DownloadProxy.registerProxyAuth(parsed)
        return SocksSocketFactory(parsed.proxy)
    }

    private fun prepare(contentType: Int? = null) {
        cancelPreparation()
        if (released || !playbackAllowed()) return
        val targetLine = line ?: return
        val targetPlayer = videoPlayer
        preparation.launch { ownsPreparation ->
            fun isCurrent() = !released && ownsPreparation() &&
                line === targetLine && videoPlayer === targetPlayer && playbackAllowed()

            currentCoroutineContext().ensureActive()
            if (!isCurrent()) return@launch
            updateAv3aOutputChannelLimit()
            val model = copyAv3aModelToCache()
            currentCoroutineContext().ensureActive()
            if (!isCurrent()) return@launch
            model?.let { FfmpegLibrary.setAv3aModelPath(it.absolutePath) }
            val playData = getPlayableData()
            currentCoroutineContext().ensureActive()
            if (!isCurrent() || playData == null) return@launch
            val mediaSource = getMediaSource(playData, contentType)
            currentCoroutineContext().ensureActive()
            if (!isCurrent()) return@launch
            if (mediaSource != null) {
                contentTypeAttempts[contentType ?: Util.inferContentType(Uri.parse(playData.url))] = true
                aheadLiveOffsetChecked = false
                targetPlayer.setMediaSource(mediaSource)
                targetPlayer.playWhenReady = playRequested
                targetPlayer.prepare()
                triggerPrepared()
            }
            updatePositionJob?.cancel()
            updatePositionJob = null
        }
    }

    /**
     * 探测设备实际支持的最大多声道布局，交给 FFmpeg 解码层；超出能力的 AV3A 多声道会下混到不超过该值的布局。
     * 每次 prepare 重新探测，以跟上 HDMI 热插拔等输出路由变化。
     */
    private fun updateAv3aOutputChannelLimit() {
        val bufferMax = MultichannelOutputProbe.maxBufferSizeChannels()
        val sinkMax = MultichannelOutputProbe.sinkReportedMaxChannels(context)
        val maxChannels = sinkMax?.coerceAtMost(bufferMax) ?: bufferMax
        if (maxChannels == av3aMaxOutputChannels) return
        av3aMaxOutputChannels = maxChannels
        FfmpegLibrary.setAv3aMaxOutputChannelCount(maxChannels)
        logger.i("AV3A 最大输出声道: $maxChannels (sink上报=$sinkMax, buffer探测=$bufferMax)")
    }

    /** 复用 IJK 播放器同一份 av3a 模型（assets/model.bin），拷到缓存后交给 FFmpeg 解码器。 */
    private suspend fun copyAv3aModelToCache(): File? = withContext(Dispatchers.IO) {
        val file = File(context.cacheDir, "model.bin")
        try {
            context.assets.open("model.bin").use { input ->
                file.outputStream().use { output -> input.copyTo(output) }
            }
            file
        } catch (e: IOException) {
            logger.e("复制av3a模型文件失败: ${e.message}")
            null
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onVideoSizeChanged(videoSize: VideoSize) {
            triggerResolution(videoSize.width, videoSize.height)
        }

        override fun onPlayerError(ex: androidx.media3.common.PlaybackException) {
            // media3 报错时已把 playbackInfo 打成 STATE_IDLE 并挂上 playbackError，播放就此停摆。
            // 后台（去设置页/息屏）这条被守卫整条吞掉，回前台 play() 对 IDLE 是空操作，
            // 表现就是画面冻结/黑屏且不报错。至少留一行日志，否则现场分不清是冻结还是黑屏、
            // 也看不出 play() 里的 IDLE 兜底有没有被触发。
            if (released) return
            if (!playbackAllowed()) {
                logger.w(
                    "后台期间播放器错误被守卫吞掉: ${ex.errorCodeName}," +
                        " state=${videoPlayer.playbackState}, 回前台将按 IDLE 重新起播",
                )
                return
            }
            if (HeapAwareLoadControl.isBufferLimitError(ex)) {
                logger.w("Media3 播放缓冲触发内存保护，停止加载并交给有次数限制的线路重试")
                videoPlayer.stop()
                triggerError(PlaybackException("MEDIA3_ERROR_BUFFER_LIMIT", ex.errorCode, "播放缓冲达到内存保护上限"))
                return
            }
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
                    // 解码器初始化失败：只对失败的那个轨道类型做一次自动软解回退
                    // （音频失败不再把视频拖入软解；同一轨道再次失败则上报，由上层换线）
                    val failedMimeType = findDecoderInitException(ex)?.mimeType
                    val audioFailed = failedMimeType != null && MimeTypes.isAudio(failedMimeType)
                    val videoFailed = failedMimeType != null && MimeTypes.isVideo(failedMimeType)
                    val fallbackConsumed =
                        (audioFailed && softDecodeAudioFallback) || (videoFailed && softDecodeVideoFallback)
                    if ((!audioFailed && !videoFailed) || fallbackConsumed) {
                        triggerError(
                            PlaybackException(
                                ex.errorCodeName.replace("ERROR_CODE", "MEDIA3_ERROR"),
                                ex.errorCode,
                                sanitizePlaybackErrorDetail(ex.message),
                            )
                        )
                    } else {
                        if (audioFailed) softDecodeAudioFallback = true
                        if (videoFailed) softDecodeVideoFallback = true
                        logger.w(
                            "解码器初始化失败（$failedMimeType），自动软解回退" +
                                " audio=$audioFailed video=$videoFailed" +
                                "，FFmpeg 音频解码=${FfmpegLibrary.getVersion() ?: "unavailable"}"
                        )
                        reInitPlayer()
                    }
                }

                else -> {
                    triggerError(
                        PlaybackException(
                            ex.errorCodeName.replace("ERROR_CODE", "MEDIA3_ERROR"),
                            ex.errorCode,
                            sanitizePlaybackErrorDetail(ex.message),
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
                ensureAheadSourceHasFuture()
                ensureAheadLiveOffset()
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

            val selectedIdentity = selectedAudioTrackIdentity(tracks)
            val reduced = reduceSelectedAudioObservation(
                previousIdentity = selectedAudioIdentity,
                selectedIdentity = selectedIdentity,
                generation = audioObservationGeneration,
            )
            if (reduced.changed) {
                selectedAudioIdentity = reduced.identity
                audioObservationGeneration = reduced.generation
                if (hlsAheadEnabled) {
                    selectedAudioObservation = selectedIdentity?.toObservation(latestAheadGeneration.value)
                    clearAheadSubtitleState()
                    aheadCoordinator.updateSelectedAudio(selectedAudioObservation)
                }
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
        videoPlayer.setVideoFrameMetadataListener { presentationTimeUs, _, _, _ ->
            frameRateMeter?.onVideoFrame(presentationTimeUs)
            // 画面停滞看门狗的进展信号：解码器停摆、帧被当迟到帧丢弃时这里就不涨了
            videoFramesRendered += 1
        }
    }

    override fun release() {
        released = true
        setPcmTap(null)
        cancelPreparation()
        updatePositionJob?.cancel()
        updatePositionJob = null
        aheadCoordinator.close()
        hlsAheadEnabled = false
        clearAheadSegmentCache()
        releaseProgressiveTee()
        failedPlaybackStreamingFallbackModelId = null
        selectedAudioIdentity = null
        audioObservationGeneration = 0L
        selectedAudioObservation = null
        onCuesListeners.clear()
        videoPlayer.removeListener(playerListener)
        videoPlayer.removeAnalyticsListener(metadataListener)
        videoPlayer.removeAnalyticsListener(eventLogger)
        videoBitrateJob?.cancel()
        videoBitrateJob = null
        videoBitrateTracker = null
        frameRateMeter?.stop()
        frameRateMeter = null
        videoPlayer.stop()
        videoPlayer.setVideoSurface(null)
        rawVideoSurface = null
        videoPlayer.release()
        super.release()
    }

    override fun prepare(line: ChannelLine) {
        cancelPreparation()
        if (released || !playbackAllowed()) return
        // 融合频道声音一路的实例在复用池里跨会话用，识别处理器只在建播放器时按设置装：建的时候实时字幕关着、
        // 现在开了，就重建一次装上（每次加载都按当前设置起识别）。平时只放声音、没解过视频，重建不漏解码缓冲；
        // 校准页对照窗让它解过视频的，这次重建会漏一份（每打开一次实时字幕最多一次）
        if (fusionAudio && Configs.videoPlayerRealTimeASR && realTimeASRProcessor == null) {
            logger.i("融合频道声音一路：实时字幕已打开，重建播放器装上识别处理器")
            rebuildPlayer()
        }
        // 新线路的轨道选择与解码 / 直通判断都在下面重设媒体源之后发生，这里先定好
        fusionVideo = line.fusionId != null && !fusionAudio
        playRequested = true
        aheadCoordinator.stop()
        hlsAheadEnabled = false
        clearAheadSegmentCache()
        releaseProgressiveTee()
        visibleMediaToAsrOffsetUs = AHEAD_NO_CLOCK_OFFSET
        selectedAudioIdentity = null
        audioObservationGeneration = 0L
        selectedAudioObservation = null
        failedPlaybackStreamingFallbackModelId = null
        super.prepare(line)
        // 分组级参数 EXOBM（起播缓冲）只对当前频道生效：直接改 loadControl 的源门槛，
        // 不重建播放器，否则每次换台都会销毁解码器，前面的复用全白费。
        if (line.exoStartBufferMs != lineStartBufferMs) {
            lineStartBufferMs = line.exoStartBufferMs
            loadControl?.sourceStartBufferMs = line.exoStartBufferMs ?: 0
        }
        ptsStore.clear()
        translationStore.clear()
        resetASRSentenceState()
        lastASRText = null
        triggerCues(lastCues)
        // 每个源一个计量器：换台/换线时旧计量器停掉，帧率从新源重新统计
        frameRateMeter?.stop()
        frameRateMeter = RealtimeFrameRateMeter(coroutineScope) { fps -> triggerRealtimeFrameRate(fps) }
        // 视频码率：解码器可能被复用不重建，换源时必须显式清零，否则会带上一路源的样本
        videoBitrateTracker?.reset()
        startVideoBitratePoll()
        // 重置门控；若 SourceTap / ahead decoder 在本次 getMediaSource 中重新启用会再置为 true
        asrUseGatedDisplay = false
        // Re-attach renderer tap for a normal media source; coordinator state overrides it for HLS.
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
            windowStartTimeMs = window?.windowStartTimeMs ?: C.TIME_UNSET,
        )
    }

    /** 每秒发布一次视频轨实测码率；取不到（还没起播/样本跨度太短）时保持上一次的值 */
    private fun startVideoBitratePoll() {
        videoBitrateJob?.cancel()
        videoBitrateJob = coroutineScope.launch {
            while (isActive) {
                delay(VIDEO_BITRATE_SAMPLE_INTERVAL_MS)
                // 换源瞬间旧跟踪器可能已清空、新的还没建：本轮跳过，保持上一次的值
                videoBitrateTracker?.bitrateBps()?.let { bps ->
                    triggerRealtimeBitrate(bps.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
                }
            }
        }
    }

    private fun startUpdatePositionJob() {
        if (updatePositionJob?.isActive == true) return
        updatePositionJob?.cancel()
        updatePositionJob = coroutineScope.launch {
            while (true) {
                val state = readAsrPlaybackPositionState()
                val positions = Media3AsrPlaybackPosition.resolve(
                    state = state,
                    nowMs = System.currentTimeMillis(),
                )
                lastMainPlaybackPositionsMs = positions
                updateAheadSidecarClock(state, positions)
                triggerCurrentPosition(
                    position = positions.playerPositionMs,
                    asrPosition = positions.asrPositionMs,
                )
                delay(PLAYBACK_POSITION_POLL_INTERVAL_MS)
            }
        }
    }

    override fun play() {
        if (released || !playbackAllowed()) return
        playRequested = true
        // 后台期间 ExoPlayer 可能已经被停掉而我们不知道：SurfaceView 的 surface 在 Activity
        // STOP 时销毁，ExoPlayer 摘掉旧输出 surface 超过 detachSurfaceTimeoutMs（默认 2s）就
        // 自己 stopInternal(ERROR_CODE_TIMEOUT)；那个错误在后台被 onPlayerError 的
        // playbackAllowed 守卫挡掉，上层根本收不到。IDLE 播放器的 play() 是空操作，
        // 于是「从设置页回来画面冻结/黑屏」。此时重新走一遍起播链路，与换台一致。
        if (videoPlayer.playbackState == Player.STATE_IDLE) {
            val currentLine = line
            if (currentLine == null) {
                videoPlayer.play()
                return
            }
            logger.w("播放器在后台已被停止（state=IDLE），重新起播: ${currentLine.name}")
            prepare(currentLine)
            return
        }
        videoPlayer.play()
    }

    override fun resumeLive() {
        if (released || !playbackAllowed()) return
        playRequested = true
        val timeline = videoPlayer.currentTimeline
        val index = videoPlayer.currentMediaItemIndex
        val isLiveWindow = !timeline.isEmpty && index in 0 until timeline.windowCount &&
            timeline.getWindow(index, Timeline.Window()).isLive
        if (isLiveWindow) {
            // 自适应直播（HLS/DASH）：直接 seek 回直播边缘，免去重连
            logger.i("生命周期暂停过久，seek 追回直播边缘")
            // 回到默认直播位置后重新检查领先字幕所需的边缘距离
            aheadLiveOffsetChecked = false
            videoPlayer.seekToDefaultPosition()
        } else {
            // progressive TS 等无直播窗口的源没有可 seek 的边缘，重连追实时
            super.resumeLive()
        }
        // 生命周期暂停后 playWhenReady 为 false，恢复播放
        videoPlayer.play()
    }

    override fun pause() {
        if (released) return
        playRequested = false
        videoPlayer.pause()
    }

    override fun seekTo(position: Long) {
        val asrPosition = Media3AsrPlaybackPosition.resolveAsrSeekPositionMs(
            requestedPlayerPositionMs = position,
            state = readAsrPlaybackPositionState(),
        )
        clearAheadSubtitleState()
        lastMainPlaybackPositionsMs = Media3PlaybackPositions(
            playerPositionMs = position,
            asrPositionMs = asrPosition,
        )
        if (hlsAheadEnabled) aheadCoordinator.seekTo(asrPosition * 1000L)
        videoPlayer.seekTo(position)
    }

    override fun currentAsrAheadLeadMs(): Long? =
        if (hlsAheadEnabled) aheadCoordinator.currentLeadUs()?.div(1000) else null

    /**
     * 领先字幕：另开连接的旁路只能读到与可见播放器同一时刻的数据，渐进式直播（HTTP-TS/FLV/网络电台等，没有清单）
     * 读不到「未来」的音频。可见窗口确认是这类直播时改用渲染器兜底，免得领先识别一直等不到音频。
     * 渐进式直播旁路（[aheadProgressiveTee]）反过来：它的领先来自起播缓冲门槛，只对渐进式直播成立，
     * 窗口确认不是这类直播时改用渲染器兜底。
     */
    private fun ensureAheadSourceHasFuture() {
        if (!hlsAheadEnabled) return
        val timeline = videoPlayer.currentTimeline
        val index = videoPlayer.currentMediaItemIndex
        if (timeline.isEmpty || index !in 0 until timeline.windowCount) return
        val window = timeline.getWindow(index, Timeline.Window())
        if (window.isPlaceholder) return
        val progressiveLive = window.isLive && window.manifest == null
        val progressiveTee = aheadProgressiveTee
        if (progressiveTee != null) {
            // 旁路已停（失败）时领先识别已自行回退
            if (progressiveLive || progressiveTee.isClosed) return
            logger.i("领先字幕：不是渐进式直播，起播缓冲领先不成立，改用渲染器兜底")
        } else {
            if (!progressiveLive) return
            logger.i("领先字幕：渐进式直播读不到未来音频，改用渲染器兜底")
        }
        hlsAheadEnabled = false
        aheadCoordinator.startFallbackOnly()
    }

    /**
     * 领先字幕：直播 HLS 起播时离直播边缘太近，未来分片不够「提前量 + 一个分片」，
     * 领先识别就追不出设定的提前量。每个源就绪后检查一次，不够就往回 seek 拉开距离
     * （允许为此增加直播延迟）。走本类的 [seekTo]，让领先识别同步重定位；
     * 用户 seek 后 Media3 以新位置为目标直播偏移，无需改 LiveConfiguration。
     */
    private fun ensureAheadLiveOffset() {
        if (aheadLiveOffsetChecked || !hlsAheadEnabled || !asrEnabledForCurrentSource) return
        // 融合频道声音一路不为领先量往回拉：协调器按「同时起播」估两路落后量，内核自己往回跳它算不进去，
        // 两路会差出这段距离。领先量不够时字幕晚一点出
        if (fusionAudio) return
        val timeline = videoPlayer.currentTimeline
        val index = videoPlayer.currentMediaItemIndex
        if (timeline.isEmpty || index !in 0 until timeline.windowCount) return
        aheadLiveOffsetChecked = true
        val window = timeline.getWindow(index, Timeline.Window())
        if (!window.isLive) return
        val manifest = videoPlayer.currentManifest as? HlsManifest ?: return
        val leadMs = Configs.videoPlayerASRLeadTimeMs.coerceAtLeast(0).toLong()
        val targetDurationMs = manifest.mediaPlaylist.targetDurationUs / 1000L
        val currentPositionMs = videoPlayer.currentPosition
        val targetMs = media3AheadLiveSeekBackTargetMs(
            leadMs = leadMs,
            targetDurationMs = targetDurationMs,
            windowDurationMs = window.durationMs,
            currentPositionMs = currentPositionMs,
        ) ?: return
        logger.i(
            "领先字幕：离直播边缘 ${window.durationMs - currentPositionMs}ms 不足" +
                "（提前量 ${leadMs}ms + 分片 ${targetDurationMs}ms），回退到 ${targetMs}ms",
        )
        seekTo(targetMs)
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

    /**
     * 融合频道对齐用：当前直播偏移（正在放的比直播边缘晚多少）减去目标直播偏移。流里带真实时间
     * （HLS 的 PDT、DASH 的可用起点）才有；两路都有时协调器直接拿差值算错位，卡顿、重连都量得出来，
     * 重开也能复现。减掉目标偏移是为了和「同时起播」的估算同一个零点（两路都停在各自的默认起播点）。
     */
    fun fusionLiveOffsetMs(): Long? {
        if (released) return null
        val offset = videoPlayer.currentLiveOffset.takeIf { it != C.TIME_UNSET } ?: return null
        val timeline = videoPlayer.currentTimeline
        val index = videoPlayer.currentMediaItemIndex
        if (timeline.isEmpty || index !in 0 until timeline.windowCount) return null
        val target = timeline.getWindow(index, Timeline.Window()).liveConfiguration
            ?.targetOffsetMs?.takeIf { it != C.TIME_UNSET } ?: 0L
        return offset - target
    }

    /** 融合频道对齐用：在已缓冲的范围里往前跳 [ms]，留点余量免得一跳就卡缓冲；缓冲不够返回 false */
    fun fusionSkipAheadInBuffer(ms: Long): Boolean {
        if (released || ms <= 0) return false
        // 领先字幕在用缓冲里的提前量（渐进式直播旁路就是可见播放器多缓冲的那一段）：跳了领先量就没了，
        // 让协调器改停另一路
        if (hlsAheadEnabled && asrEnabledForCurrentSource) return false
        val position = videoPlayer.currentPosition
        if (videoPlayer.bufferedPosition - position < ms + FUSION_SKIP_MARGIN_MS) return false
        seekTo(position + ms)
        return true
    }

    /**
     * 融合频道对齐用：在直播回看窗口里往回退 [ms]。离窗口起点要留至少两个分片，
     * 否则老分片滑出窗口就会掉出直播窗口报错；没有窗口（渐进式直播）或不够退返回 false。
     */
    fun fusionSeekBackInLiveWindow(ms: Long): Boolean {
        if (released || ms <= 0) return false
        if (!videoPlayer.isCurrentMediaItemLive || !videoPlayer.isCurrentMediaItemSeekable) return false
        val segmentMs = (videoPlayer.currentManifest as? HlsManifest)
            ?.mediaPlaylist?.targetDurationUs?.div(1000L) ?: 0L
        val target = videoPlayer.currentPosition - ms
        if (target < maxOf(FUSION_WINDOW_START_MARGIN_MS, segmentMs * 2)) return false
        seekTo(target)
        return true
    }

    /**
     * 融合频道：停着时按 [HeapAwareLoadControl] 的口径还能再缓冲多久——预载上限 30 秒与字节预算
     * （堆的 1/4，4–128 MB）按当前码率折算取小，减去已缓冲的。堆余量不足会更早停，这里不估。
     */
    override fun fusionHoldBudgetMs(): Long? {
        if (released) return null
        val capacityMs = HeapAwareLoadControl.holdCapacityMs(
            bitrateBps = streamBitrateEstimateBps,
            maxHeapBytes = Runtime.getRuntime().maxMemory(),
        )
        return (capacityMs - videoPlayer.totalBufferedDuration.coerceAtLeast(0L)).coerceAtLeast(0L)
    }

    /**
     * 融合频道退回原声：加载时识别被压着，领先识别没起或因建不出识别管线停在不可用。改走渲染器兜底
     * （不领先），不重开流；识别处理器要在建播放器时就装上（实时字幕开着建的才有）。
     */
    override fun startAsrWithoutReload(): Boolean {
        if (released || !asrEnabledForCurrentSource || realTimeASRProcessor == null) return false
        hlsAheadEnabled = false
        aheadCoordinator.startFallbackOnly()
        return true
    }

    override val pcmTapSupported: Boolean get() = true

    override fun setPcmTap(tap: PcmTap?) {
        pcmTap = tap
        pcmTapProcessor?.tap = tap
    }

    /**
     * 和 [PcmTapAudioProcessor] 的时间戳同口径：直播是周期坐标（窗口位置 + 窗口在首个周期里的偏移），
     * 点播是窗口位置。ExoPlayer 的位置已扣掉音频输出的延迟，就是此刻听到的那一点。
     */
    override fun pcmTapPositionUs(): Long? {
        if (released) return null
        val timeline = videoPlayer.currentTimeline
        val index = videoPlayer.currentMediaItemIndex
        if (timeline.isEmpty || index !in 0 until timeline.windowCount) return null
        val window = timeline.getWindow(index, Timeline.Window())
        val periodOffsetMs = if (window.isLive) {
            window.positionInFirstPeriodMs.takeIf { it != C.TIME_UNSET } ?: 0L
        } else {
            0L
        }
        return (videoPlayer.currentPosition + periodOffsetMs) * 1_000L
    }

    /** 融合频道声音一路只放声音；校准页对照窗要看它的画面时临时打开视频轨 */
    fun setAudioOnlyOutput(audioOnly: Boolean) {
        audioOnlyOutput = audioOnly
        if (released) return
        videoPlayer.trackSelectionParameters = videoPlayer.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, audioOnly)
            .build()
    }

    /**
     * 融合频道声音一路交还复用池：关回视频轨，清掉音轨面板选过的音轨 / 关过的轨道类型，
     * 下一个会话按默认轨道起播（轨道选择挂在播放器上，换源不清）
     */
    fun resetFusionAudioTracks() {
        audioOnlyOutput = true
        if (released) return
        videoPlayer.trackSelectionParameters = videoPlayer.trackSelectionParameters
            .buildUpon()
            .clearOverrides()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .build()
    }

    override fun stop() {
        cancelPreparation()
        playRequested = false
        if (released) return
        aheadCoordinator.stop()
        hlsAheadEnabled = false
        clearAheadSegmentCache()
        releaseProgressiveTee()
        selectedAudioIdentity = null
        audioObservationGeneration = 0L
        selectedAudioObservation = null
        failedPlaybackStreamingFallbackModelId = null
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
            if (hlsAheadEnabled) clearAheadSubtitleState()
            return
        }

        val (group, trackIndex) = track.index.fromIndexFindTrack(C.TRACK_TYPE_AUDIO)

        videoPlayer.trackSelectionParameters = videoPlayer.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
            .setOverrideForType(TrackSelectionOverride(group, trackIndex))
            .build()
        if (hlsAheadEnabled) clearAheadSubtitleState()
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
        rawVideoSurface = null
        this.surfaceView = surfaceView
        textureView = null
        videoPlayer.setVideoSurfaceView(surfaceView)
    }

    override fun setSurfaceFrameRate(frameRate: Float) {
        applySurfaceFrameRate(
            rawVideoSurface ?: this.surfaceView?.getHolder()?.getSurface(),
            frameRate,
        )
    }

    override fun setVideoTextureView(textureView: TextureView) {
        rawVideoSurface = null
        surfaceView = null
        this.textureView = textureView
        videoPlayer.setVideoTextureView(textureView)
    }

    override fun setVideoSurface(surface: Surface?) {
        surfaceView = null
        textureView = null
        rawVideoSurface = surface
        videoPlayer.setVideoSurface(surface)
    }

    override fun setSubtitleSurfaceView(surfaceView: SurfaceView) {
    }

    override fun setSubtitleTextureView(textureView: TextureView) {
    }

    override fun reattachSurface() {
        // 三个 elvis 全落空只可能是播放器实例刚重建、VideoScreen 的 AndroidView 还没重组：
        // 这段窗口里视频输出是 null，画面全黑，日志里必须是可见的。
        if (rawVideoSurface == null && surfaceView == null && textureView == null) {
            logger.w("reattachSurface 时还没有任何视频输出（播放器实例可能刚重建），本次不绑定")
            return
        }
        rawVideoSurface?.let { videoPlayer.setVideoSurface(it) }
            ?: surfaceView?.let { videoPlayer.setVideoSurfaceView(it) }
            ?: textureView?.let { videoPlayer.setVideoTextureView(it) }
    }

    /** 融合频道画面一路只认 PCM：直通的编码音频不受音量控制，静音不了，改成先解码 */
    private inner class FusionPcmOnlyAudioSink(sink: AudioSink) : ForwardingAudioSink(sink) {
        override fun supportsFormat(format: Format): Boolean =
            if (fusionVideo && format.sampleMimeType != MimeTypes.AUDIO_RAW) false
            else super.supportsFormat(format)

        override fun getFormatSupport(format: Format): Int =
            if (fusionVideo && format.sampleMimeType != MimeTypes.AUDIO_RAW) AudioSink.SINK_FORMAT_UNSUPPORTED
            else super.getFormatSupport(format)
    }

    /** 融合频道两路固定 1 倍速：协调器靠停顿对齐，直播追帧变速会把停顿出来的差慢慢追回去 */
    private inner class FusionAwareLiveSpeedControl(
        private val delegate: LivePlaybackSpeedControl = DefaultLivePlaybackSpeedControl.Builder().build(),
    ) : LivePlaybackSpeedControl by delegate {
        override fun getAdjustedPlaybackSpeed(liveOffsetUs: Long, bufferedDurationUs: Long): Float =
            if (fusionAudio || fusionVideo) 1f
            else delegate.getAdjustedPlaybackSpeed(liveOffsetUs, bufferedDurationUs)
    }

    private companion object {
        const val VIDEO_BITRATE_SAMPLE_INTERVAL_MS = 1_000L
        const val FUSION_SKIP_MARGIN_MS = 300L
        const val FUSION_WINDOW_START_MARGIN_MS = 3_000L
    }
}

/** Media3 内核领先识别的取音方式 */
internal enum class Media3AheadDecoder {
    /** 不走领先，用渲染器兜底 */
    NONE,

    /** 普通 HLS：自解析器下未来分片自己解（更省）；因加密被拒时同一代自动改走旁路 */
    HLS_SELF_PARSER,

    /** DASH / Smooth / 渐进式点播：隐藏的 Media3 旁路 */
    SIDECAR,

    /**
     * 渐进式直播（HTTP-TS / HTTP-FLV，含 udpxy、rtp2httpd 与扩展名不明的流）：镜像可见播放器自己下载的字节，
     * 领先来自起播缓冲门槛；确认不是渐进式直播（有长度、可 seek）时回退渲染器
     */
    PROGRESSIVE_TEE,
}

/**
 * 只在「源优先」模式、http(s)、没有 DRM 许可证时走领先：有 HLS 证据用自解析器，
 * 其余 Media3 认得的源（[Media3AudioSidecar.hasMedia3SourceEvidence]）用旁路，
 * 都不是而可能是渐进式直播的（[isMedia3ProgressiveTeeCandidate]）用可见播放器字节流的旁路。
 */
internal fun selectMedia3AheadDecoder(
    sourceTapPreferred: Boolean,
    isHttp: Boolean,
    hlsEvidence: Boolean,
    media3SourceEvidence: Boolean,
    hasLicenseOrDrm: Boolean,
    progressiveLiveCandidate: Boolean = false,
): Media3AheadDecoder = when {
    !sourceTapPreferred || !isHttp || hasLicenseOrDrm -> Media3AheadDecoder.NONE
    hlsEvidence -> Media3AheadDecoder.HLS_SELF_PARSER
    media3SourceEvidence -> Media3AheadDecoder.SIDECAR
    progressiveLiveCandidate -> Media3AheadDecoder.PROGRESSIVE_TEE
    else -> Media3AheadDecoder.NONE
}

/**
 * 没有 HLS / Media3 清单证据的 http(s) 源，可见播放器会按渐进式媒体播放（`.ts`、`.flv`、`/udp/`、`/rtp/`
 * 或扩展名不明）：本源开了识别、没被强制按其他类型重试、也不是动态 m3u8 时，才可能走渐进式直播旁路。
 * 是否真是直播（长度未知、不可 seek）由旁路打开主地址和可见窗口就绪时确认，不是就回退。
 */
internal fun isMedia3ProgressiveTeeCandidate(
    asrEnabled: Boolean,
    forcedContentType: Int?,
    dynamicM3u8: Boolean,
): Boolean = asrEnabled && !dynamicM3u8 &&
    (forcedContentType == null || forcedContentType == C.CONTENT_TYPE_OTHER)

/**
 * 交给旁路的 MIME 提示，与可见播放器的判定同序：HLS 证据、线路配置的清单类型、再按地址推断；
 * 渐进式文件返回 null，由 Media3 按扩展名推断。[inferredContentType] 为 Util.inferContentType 的结果。
 */
internal fun media3AheadMimeType(
    hlsEvidence: Boolean,
    manifestType: String?,
    inferredContentType: Int,
): String? = when {
    hlsEvidence -> MimeTypes.APPLICATION_M3U8
    manifestType == "mpd" || manifestType == "dash" -> MimeTypes.APPLICATION_MPD
    manifestType == "ism" -> MimeTypes.APPLICATION_SS
    inferredContentType == C.CONTENT_TYPE_DASH -> MimeTypes.APPLICATION_MPD
    inferredContentType == C.CONTENT_TYPE_SS -> MimeTypes.APPLICATION_SS
    inferredContentType == C.CONTENT_TYPE_HLS -> MimeTypes.APPLICATION_M3U8
    else -> null
}

/**
 * 领先字幕的直播回退目标：离直播边缘的距离不足「提前量 + 目标分片时长 + 500ms 余量」时，
 * 返回需要 seek 到的位置（毫秒，不早于窗口起点）；距离足够或无从回退时返回 null。
 */
internal fun media3AheadLiveSeekBackTargetMs(
    leadMs: Long,
    targetDurationMs: Long,
    windowDurationMs: Long,
    currentPositionMs: Long,
): Long? {
    if (windowDurationMs <= 0L || currentPositionMs < 0L) return null
    val requiredMs = leadMs.coerceAtLeast(0L) + targetDurationMs.coerceAtLeast(0L) +
        AHEAD_LIVE_EDGE_MARGIN_MS
    val distanceToEdgeMs = windowDurationMs - currentPositionMs
    if (distanceToEdgeMs >= requiredMs) return null
    return (currentPositionMs - (requiredMs - distanceToEdgeMs))
        .coerceAtLeast(0L)
        .takeIf { it < currentPositionMs }
}

/** 领先字幕直播回退时，在「提前量 + 分片」之外再留的余量 */
private const val AHEAD_LIVE_EDGE_MARGIN_MS = 500L

/** 媒体时间 → ASR 时钟的偏移尚未算出 */
private const val AHEAD_NO_CLOCK_OFFSET = Long.MIN_VALUE

internal data class Media3AudioTrackIdentity(
    val nativeTrackId: String?,
    val audioGroupId: String?,
    val renditionName: String?,
    val language: String?,
    val label: String?,
    val channelCount: Int?,
    val codec: String?,
    val bitrate: Int?,
) {
    fun toObservation(generation: Long) = HlsAudioTrackObservation(
        playlistUri = null,
        audioGroupId = audioGroupId,
        renditionName = renditionName,
        language = language,
        label = label,
        channelCount = channelCount,
        codec = codec,
        bitrate = bitrate,
        nativeTrackId = nativeTrackId,
        generation = generation,
    )
}

internal data class Media3AudioObservationReduction(
    val identity: Media3AudioTrackIdentity?,
    val generation: Long,
    val changed: Boolean,
)

internal fun reduceSelectedAudioObservation(
    previousIdentity: Media3AudioTrackIdentity?,
    selectedIdentity: Media3AudioTrackIdentity?,
    generation: Long,
): Media3AudioObservationReduction = if (previousIdentity == selectedIdentity) {
    Media3AudioObservationReduction(previousIdentity, generation, changed = false)
} else {
    Media3AudioObservationReduction(selectedIdentity, generation + 1L, changed = true)
}

internal fun fallbackModelAfterInitFailure(
    attemptedModelId: String,
    configuredModelId: String,
): String? = configuredModelId.takeIf { attemptedModelId != configuredModelId }

@OptIn(UnstableApi::class)
internal fun selectedAudioTrackIdentity(tracks: Tracks): Media3AudioTrackIdentity? = tracks.groups
    .asSequence()
    .filter { it.type == C.TRACK_TYPE_AUDIO }
    .flatMap { group ->
        (0 until group.length).asSequence()
            .filter(group::isTrackSelected)
            .map(group::getTrackFormat)
    }
    .firstOrNull()
    ?.toAudioTrackIdentity()

@OptIn(UnstableApi::class)
private fun Format.toAudioTrackIdentity(): Media3AudioTrackIdentity {
    val hlsMetadata = (0 until (metadata?.length() ?: 0))
        .asSequence()
        .mapNotNull { index -> metadata?.get(index) as? HlsTrackMetadataEntry }
        .firstOrNull()
    return Media3AudioTrackIdentity(
        nativeTrackId = id,
        audioGroupId = hlsMetadata?.groupId,
        renditionName = hlsMetadata?.name,
        language = language,
        label = label,
        channelCount = channelCount.takeIf { it != Format.NO_VALUE },
        codec = codecs ?: sampleMimeType,
        bitrate = bitrate.takeIf { it != Format.NO_VALUE },
    )
}

@OptIn(UnstableApi::class)
internal fun selectedAudioTrackObservation(
    tracks: Tracks,
    generation: Long,
): HlsAudioTrackObservation? = selectedAudioTrackIdentity(tracks)?.toObservation(generation)

@OptIn(UnstableApi::class)
internal fun selectedAudioTrackObservation(
    format: Format,
    generation: Long,
): HlsAudioTrackObservation = format.toAudioTrackIdentity().toObservation(generation)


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

/**
 * 把连接交给 SOCKS 代理的 [SocketFactory]，供 [RtspMediaSource.Factory.setSocketFactory] 用。
 * RtspClient 只调 createSocket(host, port)，其余重载保持一致语义。
 */
private class SocksSocketFactory(private val proxy: Proxy) : SocketFactory() {
    override fun createSocket(): Socket = Socket(proxy)

    override fun createSocket(host: String, port: Int): Socket =
        Socket(proxy).apply { connect(InetSocketAddress(host, port)) }

    override fun createSocket(host: InetAddress, port: Int): Socket =
        createSocket(host.hostAddress, port)

    override fun createSocket(host: String, port: Int, localAddr: InetAddress?, localPort: Int): Socket =
        Socket(proxy).apply {
            localAddr?.let { bind(InetSocketAddress(it, localPort)) }
            connect(InetSocketAddress(host, port))
        }

    override fun createSocket(host: InetAddress, port: Int, localAddr: InetAddress?, localPort: Int): Socket =
        createSocket(host.hostAddress, port, localAddr, localPort)
}

/**
 * Surface 变化时释放并重建解码器的视频渲染器。
 *
 * 部分 SoC（Amlogic/NVT/TPV）不支持运行期给在役解码器换输出面，
 * 默认值判定见 [deviceDefaultsToSurfaceRecreateCompat]。
 */
@OptIn(UnstableApi::class)
private class SurfaceRecreateVideoRenderer(
    builder: MediaCodecVideoRenderer.Builder,
) : MediaCodecVideoRenderer(builder) {
    override fun codecNeedsSetOutputSurfaceWorkaround(name: String): Boolean =
        Configs.videoPlayerSurfaceRecreateCompat ||
            super.codecNeedsSetOutputSurfaceWorkaround(name)
}
