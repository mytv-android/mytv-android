package com.github.mytv.android.ui.screensold.videoplayer.player

import android.content.Context
import android.graphics.SurfaceTexture
import android.media.AudioFormat
import android.media.AudioTrack
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import com.debugly.fsplayer.player.FSLibLoader
import com.debugly.fsplayer.player.FSMeta
import com.debugly.fsplayer.player.FSPlayer
import com.debugly.fsplayer.player.FSSubtitlePreference
import com.debugly.fsplayer.player.FSTimedText
import com.debugly.fsplayer.player.IMediaPlayer
import com.debugly.fsplayer.player.misc.ITrackInfo
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AheadAsrState
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AheadPipelineFactory
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AheadPipelineSession
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AheadStateSnapshot
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AsrOfflineScheduling
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AsrPipeline
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AsrResult
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.FsAudioTap
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.HlsAheadCoordinator
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.HlsAheadDecoderFactory
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.HlsAheadPlayerAdapter
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.HlsAheadSource
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.HlsAudioTrackObservation
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.Media3AudioSidecar
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.PlayerHttpStackFactory
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.SourceGeneration
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.VadDetector
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.createPlayerAheadHttpClient
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.createSidecarDataSourceFactory
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.core.data.entities.channel.ChannelLine
import com.github.mytv.core.data.utils.Logger
import com.google.common.collect.ImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.max

/**
 * FSPlayer 内核：ijkplayer 的继任者（FFmpeg 8，Vulkan / GLES3 渲染）。
 *
 * 与 IJK/VLC 的内核约定保持一致：起播、控制、停止、释放全部下工作线程并串行化。
 * 字幕由内核原生渲染（Vulkan/GLES 直接合成进视频画面），原文不再推给 SubtitleView；
 * 内核另外把文本字幕 cue 回传（subtitle-text-callback），供字幕翻译使用。
 * 外挂字幕通过 [loadExternalSubtitle] 直接交给内核。
 */
@OptIn(UnstableApi::class)
class FsVideoPlayer(
    private val context: Context,
    private val coroutineScope: CoroutineScope,
) : VideoPlayer(coroutineScope),
    IMediaPlayer.OnPreparedListener,
    IMediaPlayer.OnVideoSizeChangedListener,
    IMediaPlayer.OnErrorListener,
    IMediaPlayer.OnInfoListener,
    IMediaPlayer.OnCompletionListener,
    IMediaPlayer.OnBufferingUpdateListener,
    IMediaPlayer.OnTimedTextListener {

    private val logger = Logger.create("FsVideoPlayer")
    private val kernelMutex = Mutex()

    @Volatile private var _player: FSPlayer? = null
    private var initJob: Job? = null
    private var prepareJob: Job? = null
    private var positionJob: Job? = null
    private var streamStatsMeter: RealtimeStreamStatsMeter? = null
    private var subtitleTickJob: Job? = null
    private var componentReadyRetryJob: Job? = null
    @Volatile private var initialized = false
    /** 上一次播放以原生错误结束：内核进入 MP_STATE_ERROR 后实例不可再起播，须 reset */
    @Volatile private var nativeErrored = false

    /** 内核回传的文本字幕 cue（解码时提前到达，按播放位置调度显示）。 */
    private data class TextCue(val beginMs: Long, val endMs: Long, val text: String)
    private val textCues = CopyOnWriteArrayList<TextCue>()

    private var asrJob: Job? = null
    private var asrTapJob: Job? = null
    private var asrSubtitleJob: Job? = null
    @Volatile private var asrTap: FsAudioTap? = null
    private var asrPipeline: AsrPipeline? = null
    private var failedPlaybackStreamingFallbackModelId: String? = null

    /** 领先识别：原生包级旁路（源旁路优先模式）或 Media3 旁路提前解码同源音频；不可用时退回输出端采样（FsAudioTap）作为兜底 */
    private var hlsAheadEnabled = false
    private var activeAheadSource: HlsAheadSource? = null
    private var resumeAheadOnPlay = false
    private var pendingFallbackGeneration: SourceGeneration? = null
    private var latestAheadGeneration = SourceGeneration(0L)
    /** 当前旁路，输出端采样回调把可见侧 PCM 推给它做直播对时 */
    @Volatile private var aheadSidecar: Media3AudioSidecar? = null
    /** 轮询得到的播放位置（毫秒），供领先识别换算领先量与过期判断 */
    @Volatile private var lastPlaybackPositionMs = 0L
    /** [lastPlaybackPositionMs] 的取样时刻（System.nanoTime），音频线程据此外推当前位置 */
    @Volatile private var lastPlaybackPositionAtNanos = 0L
    /** 已回调 onPrepared 的内核实例；兜底识别要等它就绪才能装采样 */
    private var preparedPlayer: FSPlayer? = null
    /** 当前源的包级旁路领先识别（主线程读写）；不在该模式、或已改用其他来源时为 null */
    private var packetTap: PacketTapAhead? = null
    /** 原生包级旁路帧写入的缓冲：内核 reset 完（旧源的回调不会再来）才挂上，原生旁路线程读取 */
    @Volatile private var packetTapReceiver: IjkPacketTapFrameBuffer? = null
    /** 内核播放状态（MEDIA_INFO_PLAYBACK_STATE_CHANGED）；包级旁路只按播放时间判断是否出声 */
    @Volatile private var playbackIsPlaying = false
    /** 解码后 PCM 的订阅（融合频道对齐），和字幕共用输出端采样监听 */
    @Volatile private var pcmTap: PcmTap? = null

    private val aheadCoordinator = HlsAheadCoordinator(
        scope = coroutineScope,
        pipelineFactory = AheadPipelineFactory {
            if (asrEnabledForCurrentSource) createAsrSessionWithFallback(ahead = true) else null
        },
        decoderFactory = HlsAheadDecoderFactory { source, playlistUri, playbackPositionsUsProvider ->
            packetTap?.takeIf { it.source === source }?.let { tap ->
                return@HlsAheadDecoderFactory IjkPacketTapAheadDecoder(
                    buffer = tap.buffer,
                    scope = coroutineScope,
                    playbackPositionUsProvider = { playbackPositionsUsProvider().first },
                    leadTimeUsProvider = { Configs.videoPlayerASRLeadTimeMs.coerceAtLeast(0) * 1_000L },
                    isPlayingProvider = { playbackIsPlaying },
                    onSilent = { onPacketTapSilent(source) },
                )
            }
            val stack = source.httpStack
                ?: throw IllegalStateException("sidecar HTTP stack not configured")
            Media3AudioSidecar(
                context = context,
                dataSourceFactory = createSidecarDataSourceFactory(context, stack),
                mediaUri = playlistUri,
                scope = coroutineScope,
                playbackPositionUsProvider = { playbackPositionsUsProvider().first },
                leadTimeUsProvider = { Configs.videoPlayerASRLeadTimeMs.coerceAtLeast(0) * 1_000L },
                visiblePcmAvailable = true,
            ).also { aheadSidecar = it }
        },
        adapter = FsAheadAdapter(),
        leadTimeUsProvider = { Configs.videoPlayerASRLeadTimeMs.coerceAtLeast(0) * 1_000L },
    )

    /**
     * 硬解直出应用 Surface 时画面不经内核渲染器，内核字幕画不上去，原文改由 SubtitleView 显示；
     * 软解仍由内核渲染。由 MEDIA_INFO_VIDEO_DECODER_OPEN 的解码器类型决定。
     */
    @Volatile
    private var videoDirectOutput = false

    override val rendersTextSubtitlesNatively: Boolean
        get() = !videoDirectOutput

    override val supportsColdStartLoadTimeoutRetry = true

    private var cacheSurfaceView: SurfaceView? = null
    private var cacheSurfaceHolderCallback: SurfaceHolder.Callback? = null
    private var cacheSurfaceTexture: Surface? = null
    private var rawVideoSurface: Surface? = null

    private var cachedVolume = 1f
    private var appliedSpeed = 1f

    /** 内核已就绪过一次后，组件被删除时不再重试 */
    private val fsLibLoader = FSLibLoader { _ ->
        // .so 已由 NativeLibraryManager 用 System.load 预加载，这里什么都不做。
    }

    private val player: FSPlayer
        get() = _player ?: run {
            check(initialized) { "FSPlayer not initialized" }
            FSPlayer(fsLibLoader).also { created ->
                created.setOnPreparedListener(this)
                created.setOnVideoSizeChangedListener(this)
                created.setOnErrorListener(this)
                created.setOnInfoListener(this)
                created.setOnCompletionListener(this)
                created.setOnBufferingUpdateListener(this)
                created.setOnTimedTextListener(this)
                _player = created
            }
        }

    override fun initialize() {
        super.initialize()
        startNativeInitIfNeeded()
    }

    private fun startNativeInitIfNeeded() {
        if (initJob?.isActive == true) return
        initJob = coroutineScope.launch(Dispatchers.IO) {
            if (!NativeLibraryManager.ensureLoaded(NativeComponent.FSPLAYER)) {
                triggerError(PlaybackException.COMPONENT_NOT_READY)
                watchComponentReadyForRetry()
                return@launch
            }
            initialized = true
            withContext(Dispatchers.Main) {
                // 构造必须发生在主线程：EventHandler 绑定构造线程的 Looper。
                runCatching { player }
                    .onFailure { logger.e("FSPlayer 初始化失败: ${it.message}", it) }
            }
        }
    }

    private fun watchComponentReadyForRetry() {
        if (componentReadyRetryJob?.isActive == true) return
        if (initialized) return
        componentReadyRetryJob = coroutineScope.launch {
            NativeLibraryManager.state(NativeComponent.FSPLAYER).first { it is ComponentState.Ready }
            if (initialized) return@launch
            logger.i("FSPlayer 组件就绪，自动重试起播")
            startNativeInitIfNeeded()
            initJob?.join()
            line?.let { prepare(it) }
        }
    }

    override fun prepare(line: ChannelLine) {
        super.prepare(line)
        stopAhead()
        stopAsr()
        preparedPlayer = null
        lastPlaybackPositionAtNanos = System.nanoTime()
        lastPlaybackPositionMs = 0L
        playbackIsPlaying = false
        failedPlaybackStreamingFallbackModelId = null
        videoDirectOutput = false
        stopSubtitleTick()
        prepareJob?.cancel()
        // 首次起播可能在 initialize() 之前到达（MainContentState.init 先于
        // rememberVideoPlayerState 的 DisposableEffect）：initJob 还没创建时 join
        // 立即返回，会把「组件还没开始加载」误报成 COMPONENT_NOT_READY。
        if (!initialized && initJob?.isActive != true) startNativeInitIfNeeded()
        prepareJob = coroutineScope.launch(Dispatchers.IO) {
            // 首次起播可能与组件加载并发；等初始化有结论后再判断，避免把“正在加载”报成错误。
            initJob?.join()
            if (!initialized) {
                triggerError(PlaybackException.COMPONENT_NOT_READY)
                watchComponentReadyForRetry()
                return@launch
            }

            val playData = try {
                getPlayableData()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.e("获取播放地址失败: ${e.message}", e)
                triggerError(PlaybackException("FS_ERROR_PLAY_DATA", ERROR_PLAY_DATA, e.message))
                return@launch
            } ?: return@launch

            val sidecarSource = if (asrEnabledForCurrentSource) {
                runCatching { buildAheadSource(playData) }
                    .onFailure { logger.w("领先识别源构建失败: ${it.message}") }
                    .getOrNull()
            } else {
                null
            }
            // 源旁路优先：所有协议先走原生包级旁路（与画面同一时钟、不多花流量），不出声再退回 Media3 旁路 / 输出端兜底
            val sourceTapPreferred = Configs.videoPlayerASRMode == Configs.ASRMode.SOURCE_TAP_PREFERRED
            val tap = if (isIjkPacketTapPreferred(sourceTapPreferred, asrEnabledForCurrentSource)) {
                runCatching { buildPacketTapAhead(playData, sidecarSource) }
                    .onFailure { logger.w("包级旁路源构建失败: ${it.message}") }
                    .getOrNull()
            } else {
                null
            }
            val realtimeLiveSource = isIjkRealtimeLiveSource(
                playData.url,
                Media3AudioSidecar.hasMedia3SourceEvidence(
                    line?.manifestType,
                    playData.url.substringBefore('?'),
                ),
            )
            val packetTapBufferOptions = tap?.let {
                ijkPacketTapBufferOptions(
                    leadMs = Configs.videoPlayerASRLeadTimeMs.coerceAtLeast(0).toLong(),
                    realtimeLive = realtimeLiveSource,
                ).also { options -> logger.i("领先识别走包级旁路: $options") }
            }
            val aheadSource = tap?.source ?: sidecarSource
            if (aheadSource != null) {
                withContext(Dispatchers.Main) {
                    packetTap = tap
                    hlsAheadEnabled = true
                    activeAheadSource = aheadSource
                    aheadCoordinator.start(aheadSource)
                }
            }

            val target = withContext(Dispatchers.Main) {
                runCatching { player }.getOrNull()
            } ?: return@launch

            kernelMutex.withLock {
                if (_player !== target) return@withLock
                try {
                    if (nativeErrored) {
                        // 原生错误后内核停在 MP_STATE_ERROR，stop/setDataSource/prepareAsync
                        // 全部被拒绝：不 reset 的话之后每次换台都只会停在加载中。
                        nativeErrored = false
                        logger.w("FSPlayer 上次播放以错误结束，重置原生会话后再起播")
                        target.reset()
                    } else {
                        // 换台走 stop() 而不是 reset()：reset() 会销毁整个播放器和渲染器，
                        // Surface 随之重建，FFmpeg 侧的 MediaCodec 复用池永远命不中。
                        target.stop()
                    }
                    // 旧源的原生旁路已随 stop 停掉，此后的包级旁路帧都属于新源
                    packetTapReceiver = tap?.buffer
                    metadata = Metadata()
                    triggerMetadata(metadata)
                    // 包级旁路帧经采样回调送出：prepare 前就装上监听，起播缓冲期间的帧也收得到（onPrepared 会再装一次）
                    if (tap != null) installAudioSamplesListener(target)
                    applyOptions(
                        target,
                        playData.headers,
                        playData.url,
                        packetTapBufferOptions,
                        realtimeLiveSource,
                    )
                    // 硬解直出到 Surface，解码器在 prepare 里打开时就要拿到窗口；
                    // 首次起播时 Surface 可能还没挂上（onPrepared 才挂），这里先挂一次。
                    attachCachedSurface(target)
                    target.setDataSource(playData.url)
                    target.prepareAsync()
                    triggerPrepared()
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logger.e("FSPlayer 起播失败: ${e.message}", e)
                    // 起播失败的原生会话可能已进入 ERROR 状态，下一次 prepare 先 reset
                    nativeErrored = true
                    triggerError(PlaybackException("FS_ERROR_PREPARE", ERROR_PREPARE, e.message))
                }
            }
        }
    }

    /**
     * 与 IJK 相同的领先识别准入：实验性领先模式、HTTP、Media3 认得的源、无 DRM。
     * 旁路自己解析清单（delegateMediaResolutionToDecoder），HTTP 栈与可见播放器共用。
     */
    private fun buildAheadSource(playData: ExtractedPlayData): HlsAheadSource? {
        val currentLine = line ?: return null
        val uri = playData.url
        val path = uri.substringBefore('?')
        val eligible = isIjkSidecarEligible(
            sourceTapPreferred = Configs.videoPlayerASRMode == Configs.ASRMode.SOURCE_TAP_PREFERRED,
            isHttp = uri.startsWith("http", ignoreCase = true),
            media3SourceEvidence = Media3AudioSidecar.hasMedia3SourceEvidence(currentLine.manifestType, path),
            hasLicenseOrDrm = currentLine.licenseKey != null,
        )
        if (!eligible) return null
        val httpStack = PlayerHttpStackFactory.create(buildPlayerHttpRequestConfig(playData))
        return HlsAheadSource(
            uri = uri,
            httpClient = createPlayerAheadHttpClient(httpStack),
            hasLicenseOrDrm = false,
            hlsEvidence = currentLine.manifestType == "hls" || path.endsWith(".m3u8", ignoreCase = true),
            decoderEligible = true,
            inheritedHeaders = httpStack.inheritedHeaders,
            sensitiveHeaderNames = httpStack.sensitiveHeaderNames,
            delegateMediaResolutionToDecoder = true,
            httpStack = httpStack,
        )
    }

    /**
     * 包级旁路领先识别的源（与 IJK 同一套约定）：协调器按 source 的身份选用旁路解码器，地址只作标识；
     * [fallbackSource] 是旁路不出声时改用的 Media3 旁路来源（源不适合时为 null，改用输出端兜底）。
     */
    private fun buildPacketTapAhead(playData: ExtractedPlayData, fallbackSource: HlsAheadSource?): PacketTapAhead =
        PacketTapAhead(
            source = HlsAheadSource(
                uri = playData.url,
                httpClient = createPlayerAheadHttpClient(
                    PlayerHttpStackFactory.create(buildPlayerHttpRequestConfig(playData)),
                ),
                hasLicenseOrDrm = false,
                hlsEvidence = false,
                decoderEligible = true,
                delegateMediaResolutionToDecoder = true,
            ),
            buffer = IjkPacketTapFrameBuffer(),
            fallbackSource = fallbackSource,
        )

    private fun applyOptions(
        player: FSPlayer,
        headers: Map<String, String>,
        url: String,
        packetTapBufferOptions: IjkPacketTapBufferOptions?,
        realtimeLive: Boolean,
    ) {
        player.setOption(FSPlayer.OPT_CATEGORY_PLAYER, "video-renderer", "auto")
        // 文本字幕 cue 回传，供应用层字幕翻译；原文仍由内核渲染。
        player.setOption(FSPlayer.OPT_CATEGORY_PLAYER, "subtitle-text-callback", 1L)
        applySubtitlePreference(player)
        copyAv3aModelToCache()?.let { file ->
            player.setOption(FSPlayer.OPT_CATEGORY_CODEC, "av3a_model_path", file.absolutePath)
        }
        // AV3A 输出声道按 sink 实际上报能力钳制（native 仅对 av3a 生效；0 = 不限制）
        player.setOption(
            FSPlayer.OPT_CATEGORY_PLAYER,
            "max-audio-output-channels",
            (MultichannelOutputProbe.sinkReportedMaxChannels(context) ?: 0).toLong(),
        )

        // 加载超时：与 IJK 一致，配置值按毫秒存，FFmpeg 的 timeout 选项按微秒。
        player.setOption(
            FSPlayer.OPT_CATEGORY_FORMAT,
            "timeout",
            Configs.videoPlayerLoadTimeout * 1000L,
        )

        // 「更好的视频探测」开关：与 IJK 相同的探测/容错策略，未开启时偏向快速起播。
        val betterDetection = Configs.videoPlayerApplyBetterDetection
        val analyzeDurationUs = line?.ijkAnalyzeDurationUs
            ?: if (betterDetection) 2_500_000L else 1L
        // nobuffer 会丢掉探测期间读到的包。直播换台时首个关键帧（连同 SPS/PPS）常常就在这些包里，
        // 丢了解码器只能等下一个关键帧，直播源不带它。
        player.setOption(
            FSPlayer.OPT_CATEGORY_FORMAT,
            "fflags",
            (if (betterDetection) "+discardcorrupt+genpts" else "+fastseek") +
                if (realtimeLive) "" else "+nobuffer",
        )
        player.setOption(FSPlayer.OPT_CATEGORY_FORMAT, "analyzeduration", analyzeDurationUs)
        player.setOption(
            FSPlayer.OPT_CATEGORY_FORMAT,
            "probesize",
            if (betterDetection) 5_000_000L else 102_400L,
        )
        if (audioOnly) {
            // 融合频道的声音一路：只开音频流（ff_ffplay 的 video_disable），不建视频解码器，也不等 Surface
            player.setOption(FSPlayer.OPT_CATEGORY_PLAYER, "vn", 1L)
        }
        if (realtimeLive) {
            // 直播源：首路音视频参数齐就结束探测，不被迟到的副轨/图文流拖到探测上限
            player.setOption(FSPlayer.OPT_CATEGORY_PLAYER, "probe-early-exit", 1L)
            // 下面两项都是「先出画、音频后补」，只放声音时不能开：probe-streaming 看到视频参数齐就停探测，
            // 音频参数没齐的推迟补开，而视频被 vn 关了，开流时一路都没开成直接报打不开；
            // video-first 让推迟的音频等首帧上屏才补开，没有视频只能等满内核的上限
            if (!audioOnly) {
                // 视频参数一齐就开播，音频参数留到后台接着探：TS 里的 AAC 要解出首包才知道采样率和声道，
                // 等它会把视频首帧一起拖住
                player.setOption(FSPlayer.OPT_CATEGORY_PLAYER, "probe-streaming", 1L)
                // 换台先出画：只开视频轨，音频等首帧上屏后再补开。音频那条要建
                // AudioTrack、开音频解码器，排在视频前面时整段都算进换台时间。
                player.setOption(FSPlayer.OPT_CATEGORY_PLAYER, "video-first", 1L)
            }
        }
        // 与 IJK 相同的探测/定位开关
        player.setOption(FSPlayer.OPT_CATEGORY_FORMAT, "seek2any", if (betterDetection) 1L else 0L)
        player.setOption(
            FSPlayer.OPT_CATEGORY_PLAYER,
            "enable-accurate-seek",
            if (betterDetection) 1L else 0L,
        )

        val softDecode = Configs.videoPlayerForceSoftDecode
        if (softDecode) {
            player.setOption(FSPlayer.OPT_CATEGORY_PLAYER, "mediacodec", 0L)
        } else {
            player.setOption(FSPlayer.OPT_CATEGORY_PLAYER, "mediacodec", 1L)
            player.setOption(FSPlayer.OPT_CATEGORY_PLAYER, "mediacodec-all-videos", 1L)
            player.setOption(FSPlayer.OPT_CATEGORY_PLAYER, "mediacodec-hevc", 1L)
            player.setOption(FSPlayer.OPT_CATEGORY_PLAYER, "mediacodec-handle-resolution-change", 1L)
        }
        player.setOption(FSPlayer.OPT_CATEGORY_PLAYER, "framedrop", 5L)
        player.setOption(FSPlayer.OPT_CATEGORY_PLAYER, "packet-buffering", 0L)
        player.setOption(FSPlayer.OPT_CATEGORY_PLAYER, "start-on-prepared", 1L)
        player.setOption(FSPlayer.OPT_CATEGORY_PLAYER, "soundtouch", 1L)
        player.setOption(FSPlayer.OPT_CATEGORY_PLAYER, "opensles", 0L)
        // 与 IJK 一致：非标准优化（跳帧/快速定位），起播和换台更快
        player.setOption(FSPlayer.OPT_CATEGORY_PLAYER, "fast", 1L)

        val rtspTransport =
            if (Configs.videoPlayerRtspTransport == Configs.RtspTransport.TCP) "tcp" else "udp"
        player.setOption(FSPlayer.OPT_CATEGORY_FORMAT, "rtsp_transport", rtspTransport)
        player.setOption(FSPlayer.OPT_CATEGORY_FORMAT, "flush_packets", 1L)
        player.setOption(
            FSPlayer.OPT_CATEGORY_PLAYER,
            "min-frames",
            max(25L, (Configs.videoPlayerBufferTime.toLong() * 0.03).toLong()),
        )
        // 包级旁路领先识别（只在该模式下）：覆盖上面的 min-frames，读线程要读在播放位置之前够提前量；
        // 实时直播源再打开 packet-buffering，起播 / 卡顿后都缓冲到「提前量 + 500 ms」才放行（R4）。
        // 包队列总量仍按内核自己的 max-buffer-size 自动决策（约 10 s 码率，5–50 MB），不另设
        packetTapBufferOptions?.let { options ->
            player.setOption(FSPlayer.OPT_CATEGORY_PLAYER, "asr-packet-tap", 1L)
            player.setOption(
                FSPlayer.OPT_CATEGORY_PLAYER,
                "min-frames",
                max(options.minFrames, (Configs.videoPlayerBufferTime.toLong() * 0.03).toLong()),
            )
            options.highWaterMarkMs?.let { hwmMs ->
                player.setOption(FSPlayer.OPT_CATEGORY_PLAYER, "packet-buffering", 1L)
                player.setOption(FSPlayer.OPT_CATEGORY_PLAYER, "first-high-water-mark-ms", hwmMs)
                player.setOption(FSPlayer.OPT_CATEGORY_PLAYER, "next-high-water-mark-ms", hwmMs)
                player.setOption(FSPlayer.OPT_CATEGORY_PLAYER, "last-high-water-mark-ms", hwmMs)
            }
        }
        player.setOption(FSPlayer.OPT_CATEGORY_FORMAT, "reconnect", 1L)
        player.setOption(FSPlayer.OPT_CATEGORY_FORMAT, "reconnect_streamed", 0L)
        // 回看/点播 TS：允许用 HTTP Range 从断点透明重连
        player.setOption(FSPlayer.OPT_CATEGORY_FORMAT, "seekable", 1L)
        player.setOption(FSPlayer.OPT_CATEGORY_FORMAT, "multiple_requests", 1L)
        player.setOption(FSPlayer.OPT_CATEGORY_FORMAT, "icy", 0L)
        player.setOption(FSPlayer.OPT_CATEGORY_FORMAT, "allowed_extensions", "ALL")
        // FS 的 HLS 解复用器（ijkhls.c test_segment）对分片 URL 还有一道扩展名白名单，
        // 由 extension_picky 门控且默认开着：没有扩展名的代理地址会被判成
        // "not in allowed_segment_extensions" 直接 -1094995529。上面的 allowed_extensions
        // 只作用于 file 协议，管不到这里。IJK 的 FFmpeg 8（libavformat 63）同一开关默认也是开着的，
        // 见 IjkVideoPlayer 里的同名设置。
        player.setOption(FSPlayer.OPT_CATEGORY_FORMAT, "extension_picky", 0L)
        // 组件内 OpenSSL 的默认 CA 目录被编译成构建机路径，设备上没有根证书；
        // 与 IJK 一样关掉校验，否则 HTTPS 源会 certificate verify failed
        player.setOption(FSPlayer.OPT_CATEGORY_FORMAT, "verify", 0L)
        player.setOption(
            FSPlayer.OPT_CATEGORY_FORMAT,
            "protocol_whitelist",
            "async,cache,crypto,file,http,https,ijkhttphook,ijkinject,ijklivehook,ijklongurl," +
                "ijksegment,ijktcphook,pipe,rtp,tcp,tls,udp,ijkurlhook,data,rtmp,rtsp,socks,socks5",
        )

        // 请求头：与 IJK 一致，UA 走 user_agent 选项（线路级优先），其余头走 headers，
        // 且 headers 里不再重复带 UA
        val userAgent = headers.entries
            .firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }
            ?.value
            ?: Configs.videoPlayerUserAgent
        player.setOption(FSPlayer.OPT_CATEGORY_FORMAT, "user_agent", userAgent)
        resolveEffectiveProxy(url)?.takeIf { it.isNotBlank() }?.let { proxy ->
            if (isSocksProxy(proxy)) {
                // FFmpeg 的 http_proxy 只认 http://，socks:// 会被静默忽略
                logger.w("FSPlayer 基于 FFmpeg，不支持 SOCKS 代理，将直连目标: $proxy")
            }
            player.setOption(FSPlayer.OPT_CATEGORY_FORMAT, "http_proxy", proxy)
        }
        val extraHeaders = headers.filterKeys { !it.equals("User-Agent", ignoreCase = true) }
        if (extraHeaders.isNotEmpty()) {
            player.setOption(FSPlayer.OPT_CATEGORY_FORMAT, "headers", formatHeaders(extraHeaders))
        }
    }

    /**
     * FSPlayer 的 setDataSource(path, headers) 会在内部覆盖 protocol_whitelist 且不含 socks，
     * 所以请求头通过 option 直接下发，地址走 setDataSource(path)。
     */
    private fun formatHeaders(headers: Map<String, String>): String = buildString {
        headers.forEach { (key, value) ->
            if (value.isNotBlank()) append(key).append(": ").append(value).append("\r\n")
        }
    }

    private fun copyAv3aModelToCache(): File? = runCatching {
        File(context.cacheDir, "model.bin").also { file ->
            context.assets.open("model.bin").use { input ->
                file.outputStream().use(input::copyTo)
            }
        }
    }.onFailure { logger.e("复制av3a模型文件失败: ${it.message}") }.getOrNull()

    /**
     * 把应用的字幕样式映射到内核原生渲染：字号按 70dp = 100% 换算，
     * 底部留白直接用比例；关闭「应用内嵌样式」时强制使用下面的配色。
     */
    private fun applySubtitlePreference(player: FSPlayer) {
        val cfg = Configs.uiVideoPlayerSubtitle
        if (cfg.useSystemDefault) {
            player.setSubtitlePreference(null)
            return
        }
        val style = cfg.style
        val preference = FSSubtitlePreference().apply {
            Scale = (cfg.textSize / 70f).coerceIn(0.1f, 3f)
            BottomMargin = cfg.bottomPaddingFraction.coerceIn(0f, 0.5f)
            ForceOverride = if (cfg.isApplyEmbeddedStyles) 0 else 1
            PrimaryColour = assColor(style.foregroundColor)
            SecondaryColour = assColor(style.foregroundColor)
            BackColour = assColor(style.backgroundColor)
            OutlineColour = assColor(style.edgeColor)
            Outline = 1.0f
        }
        player.setSubtitlePreference(preference)
    }

    /** Android ARGB → ASS 0xAABBGGRR（ASS 的 alpha 0 为不透明）。 */
    private fun assColor(argb: Int): Int {
        val alpha = (argb ushr 24) and 0xFF
        val red = (argb ushr 16) and 0xFF
        val green = (argb ushr 8) and 0xFF
        val blue = argb and 0xFF
        return ((255 - alpha) shl 24) or (blue shl 16) or (green shl 8) or red
    }

    /** 与 IJK 一致：内核调用全部下工作线程并串行化，内核卡住时不会占住主线程。 */
    private fun withKernelThread(block: (FSPlayer) -> Unit) {
        val target = _player ?: return
        coroutineScope.launch(Dispatchers.IO) {
            kernelMutex.withLock {
                if (_player !== target) return@withLock
                runCatching { block(target) }
                    .onFailure { logger.e("FSPlayer 内核调用失败: ${it.message}", it) }
            }
        }
    }

    override fun play() {
        withKernelThread { it.start() }
        if (resumeAheadOnPlay) {
            resumeAheadOnPlay = false
            val source = activeAheadSource
            // 暂停期间包级旁路改用了输出端兜底（没有旁路来源）：按兜底重启
            if (source != null) aheadCoordinator.start(source) else aheadCoordinator.startFallbackOnly()
        }
    }

    override fun pause() {
        withKernelThread { it.pause() }
        // 与 IJK 一致：暂停时旁路不能独自往前跑，恢复播放再从当前位置重新起领先识别
        if (hlsAheadEnabled && activeAheadSource != null) {
            resumeAheadOnPlay = true
            aheadCoordinator.stop()
        }
    }

    override fun seekTo(position: Long) {
        if (_player == null) return
        if (hlsAheadEnabled) {
            // 位置轮询有间隔，先记下目标位置，免得旁路按旧位置定提前量
            lastPlaybackPositionAtNanos = System.nanoTime()
            lastPlaybackPositionMs = position
            clearAheadSubtitleState()
            // 包级旁路的时间轴跟着内核走：旧位置读到的帧作废
            packetTap?.buffer?.clear(seekTargetUs = position * 1_000L)
            aheadCoordinator.seekTo(position * 1_000L)
        }
        withKernelThread { it.seekTo(position) }
    }

    override fun setVolume(volume: Float) {
        cachedVolume = volume.coerceIn(0f, 1f)
        withKernelThread { it.setVolume(cachedVolume, cachedVolume) }
    }

    override fun getVolume(): Float = cachedVolume

    override fun setSpeed(speed: Float) {
        appliedSpeed = speed
        withKernelThread { it.setSpeed(speed) }
    }

    override fun getSpeed(): Float = appliedSpeed

    override fun stop() {
        super.stop()
        stopPositionPoll()
        stopStreamStats()
        stopAhead()
        withKernelThread { it.stop() }
    }

    override fun resumeLive() {
        line?.let { prepare(it) }
    }

    override fun selectVideoTrack(track: Metadata.Video?) {
        selectTrackOfType(ITrackInfo.MEDIA_TRACK_TYPE_VIDEO, track?.index)
    }

    override fun selectAudioTrack(track: Metadata.Audio?) {
        selectTrackOfType(ITrackInfo.MEDIA_TRACK_TYPE_AUDIO, track?.index) {
            // 选轨返回时原生旧音轨的旁路已停：攒的旧音轨帧作废，新一代重新等新音轨出声（AV3A 不出旁路）
            if (hlsAheadEnabled) {
                packetTap?.let { tap ->
                    tap.buffer.clear(resetLiveness = true)
                    aheadCoordinator.updateSelectedAudio(null)
                }
            }
        }
    }

    override fun selectSubtitleTrack(track: Metadata.Subtitle?) {
        selectTrackOfType(ITrackInfo.MEDIA_TRACK_TYPE_TIMEDTEXT, track?.index)
    }

    /** [onSelected] 在内核选轨返回后于主线程调用（内核已换掉时不调） */
    private fun selectTrackOfType(trackType: Int, targetIndex: Int?, onSelected: (() -> Unit)? = null) {
        val target = _player ?: return
        coroutineScope.launch(Dispatchers.IO) {
            kernelMutex.withLock {
                val current = runCatching { target.getSelectedTrack(trackType) }.getOrDefault(-1)
                if (current >= 0 && current != targetIndex) {
                    runCatching { target.deselectTrack(current) }
                }
                if (targetIndex != null && targetIndex >= 0) {
                    runCatching { target.selectTrack(targetIndex) }
                }
            }
            if (onSelected != null) {
                withContext(Dispatchers.Main) {
                    if (_player === target) onSelected()
                }
            }
        }
    }

    override fun setVideoSurfaceView(surfaceView: SurfaceView) {
        if (cacheSurfaceView === surfaceView) return
        detachSurfaceHolder()
        cacheSurfaceTexture?.release()
        cacheSurfaceTexture = null
        rawVideoSurface = null
        cacheSurfaceView = surfaceView
        val callback = object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                attachSurfaceHolder(holder)
            }

            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            }

            override fun surfaceDestroyed(holder: SurfaceHolder) {
                detachSurfaceHolder()
            }
        }
        cacheSurfaceHolderCallback = callback
        surfaceView.holder.addCallback(callback)
        attachSurfaceHolder(surfaceView.holder)
    }

    override fun setVideoTextureView(textureView: TextureView) {
        detachSurfaceHolder()
        cacheSurfaceView = null
        cacheSurfaceTexture?.release()
        cacheSurfaceTexture = null
        rawVideoSurface = null
        textureView.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(
                surfaceTexture: SurfaceTexture,
                width: Int,
                height: Int,
            ) {
                val surface = Surface(surfaceTexture)
                cacheSurfaceTexture?.release()
                cacheSurfaceTexture = surface
                withKernelThread { it.setSurface(surface) }
            }

            override fun onSurfaceTextureSizeChanged(
                surfaceTexture: SurfaceTexture,
                width: Int,
                height: Int,
            ) {
            }

            override fun onSurfaceTextureDestroyed(surfaceTexture: SurfaceTexture): Boolean = true

            override fun onSurfaceTextureUpdated(surfaceTexture: SurfaceTexture) {
            }
        }
        textureView.surfaceTexture?.let { surfaceTexture ->
            val surface = Surface(surfaceTexture)
            cacheSurfaceTexture?.release()
            cacheSurfaceTexture = surface
            withKernelThread { it.setSurface(surface) }
        }
    }

    override fun setVideoSurface(surface: Surface?) {
        detachSurfaceHolder()
        cacheSurfaceView = null
        cacheSurfaceTexture?.release()
        cacheSurfaceTexture = null
        rawVideoSurface = surface
        withKernelThread { it.setSurface(surface) }
    }

    override fun setSubtitleSurfaceView(surfaceView: SurfaceView) {
        // 字幕由内核原生渲染，不需要独立字幕 Surface。
    }

    override fun setSubtitleTextureView(textureView: TextureView) {
        // 同上。
    }

    override fun setSurfaceFrameRate(frameRate: Float) {
        applySurfaceFrameRate(rawVideoSurface ?: cacheSurfaceView?.holder?.surface, frameRate)
    }

    override fun reattachSurface() {
        cacheSurfaceView?.holder?.let { holder ->
            if (holder.surface.isValid) attachSurfaceHolder(holder)
        }
        (rawVideoSurface ?: cacheSurfaceTexture)?.let { surface ->
            withKernelThread { it.setSurface(surface) }
        }
    }

    /** 外挂字幕：本地路径或 http(s) URL 均可，交给内核原生渲染。 */
    fun loadExternalSubtitle(path: String): Boolean =
        _player?.let { runCatching { it.loadThenActiveSubtitle(path) }.getOrDefault(false) } ?: false

    /** 把当前视频 Surface 挂给内核；须在内核线程调用。 */
    private fun attachCachedSurface(p: FSPlayer) {
        cacheSurfaceView?.holder?.let { holder ->
            if (holder.surface.isValid) p.setDisplay(holder)
        }
        rawVideoSurface?.let { p.setSurface(it) }
            ?: cacheSurfaceTexture?.let { p.setSurface(it) }
    }

    private fun attachSurfaceHolder(holder: SurfaceHolder) {
        if (!initialized || !holder.surface.isValid) return
        withKernelThread { it.setDisplay(holder) }
    }

    private fun detachSurfaceHolder() {
        cacheSurfaceHolderCallback?.let { callback ->
            cacheSurfaceView?.holder?.removeCallback(callback)
        }
        cacheSurfaceHolderCallback = null
        withKernelThread { it.setDisplay(null) }
    }

    override fun onPrepared(mp: IMediaPlayer?) {
        val target = mp as? FSPlayer ?: return
        if (target !== _player) return

        // 挂 Surface / 音量 / 倍速 / start / duration 全部在内核线程序列化执行：
        // 这些 JNI 调用在 reset/stop 期间会长时间不返回，放主线程就是整个 UI 卡死。
        withKernelThread { p ->
            if (p !== target) return@withKernelThread
            attachCachedSurface(p)
            p.setVolume(cachedVolume, cachedVolume)
            if (appliedSpeed != 1f) runCatching { p.setSpeed(appliedSpeed) }
            p.start()
            triggerDuration(p.duration)
        }

        refreshMetadata(target)
        triggerReady()
        triggerBuffering(false)
        startPositionPoll(target)
        startStreamStats(target)
        startSubtitleTick(target)
        preparedPlayer = target
        if (asrEnabledForCurrentSource || pcmTap != null) installAudioSamplesListener(target)
        if (hlsAheadEnabled) {
            // 领先识别失败后才轮到兜底；兜底若已在等内核就绪，这里补上
            pendingFallbackGeneration?.let { startAsrIfNeeded(target, it) }
        } else {
            startAsrIfNeeded(target)
        }
    }

    override fun onVideoSizeChanged(
        mp: IMediaPlayer?,
        width: Int,
        height: Int,
        sarNum: Int,
        sarDen: Int,
    ) {
        if (mp !== _player) return
        if (width > 0 && height > 0) triggerResolution(width, height)
    }

    override fun onBufferingUpdate(mp: IMediaPlayer?, percent: Int) {
        // 直播进度百分比无意义；缓冲态以 onInfo 的 START/END 为准。
    }

    override fun onInfo(mp: IMediaPlayer?, what: Int, extra: Int): Boolean {
        if (mp !== _player) return false
        when (what) {
            IMediaPlayer.MEDIA_INFO_BUFFERING_START -> triggerBuffering(true)
            IMediaPlayer.MEDIA_INFO_BUFFERING_END -> triggerBuffering(false)
            IMediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START,
            IMediaPlayer.MEDIA_INFO_AUDIO_RENDERING_START,
            -> triggerReady()

            IMediaPlayer.MEDIA_INFO_VIDEO_DECODER_OPEN -> {
                videoDirectOutput = extra == VIDEO_DECODER_MEDIACODEC_DIRECT
                triggerReady()
            }

            IMediaPlayer.MEDIA_INFO_METADATA_UPDATE -> refreshMetadata(mp as FSPlayer)
            IMediaPlayer.MEDIA_INFO_PLAYBACK_STATE_CHANGED -> {
                val playing = extra == FSPlayer.MP_STATE_STARTED
                playbackIsPlaying = playing
                triggerIsPlayingChanged(playing)
                if (playing) triggerBuffering(false)
            }
        }
        return false
    }

    override fun onError(mp: IMediaPlayer?, what: Int, extra: Int): Boolean {
        if (mp !== _player) return false
        // 原生错误消息会把内核状态置为 MP_STATE_ERROR，本实例从此拒绝起播调用
        nativeErrored = true
        val error = when (what) {
            IMediaPlayer.MEDIA_ERROR_UNSUPPORTED -> PlaybackException.UNSUPPORTED_TYPE
            IMediaPlayer.MEDIA_ERROR_TIMED_OUT -> PlaybackException.LOAD_TIMEOUT
            IMediaPlayer.MEDIA_ERROR_IO ->
                PlaybackException("FS_ERROR_IO", ERROR_IO, "what=$what extra=$extra")
            IMediaPlayer.MEDIA_ERROR_MALFORMED ->
                PlaybackException("FS_ERROR_MALFORMED", ERROR_MALFORMED, "what=$what extra=$extra")
            else -> PlaybackException("FS_ERROR_UNKNOWN", ERROR_UNKNOWN, "what=$what extra=$extra")
        }
        logger.e("FSPlayer 播放错误: what=$what extra=$extra")
        triggerError(error)
        return true
    }

    override fun onCompletion(mp: IMediaPlayer?) {
        if (mp !== _player) return
        stopPositionPoll()
        stopStreamStats()
        stopSubtitleTick()
        stopAhead()
        stopAsr()
        triggerPlaybackEnded()
    }

    private fun startPositionPoll(target: FSPlayer) {
        positionJob?.cancel()
        positionJob = coroutineScope.launch(Dispatchers.IO) {
            while (_player === target) {
                delay(POSITION_POLL_INTERVAL_MS)
                val position = runCatching { target.currentPosition }.getOrNull() ?: break
                if (_player !== target) break
                lastPlaybackPositionAtNanos = System.nanoTime()
                lastPlaybackPositionMs = position
                triggerCurrentPosition(position)
            }
        }
    }

    private fun stopPositionPoll() {
        positionJob?.cancel()
        positionJob = null
    }

    /**
     * 实测视频码率与帧率：码率取视频包队列的字节/时长比（视频轨本身的码率，不是网速），
     * 帧率取内核算好的解码 fps。两者都是原生调用，统一下沉到 IO 线程，内核卡住时不拖住 UI。
     *
     * 注意 FS 的 cachedDuration 还含已解码进帧队列的那几帧时长，而字节只算包队列：
     * 帧队列通常只有几帧（几十到一百多毫秒），比出来的码率偏低几个百分点。
     */
    private fun startStreamStats(target: FSPlayer) {
        streamStatsMeter?.stop()
        streamStatsMeter = RealtimeStreamStatsMeter(
            scope = coroutineScope,
            videoBitrateProvider = {
                RealtimeStreamStatsMeter.cachedVideoBitrateBps(
                    cachedBytes = target.getVideoCachedBytes(),
                    cachedDurationMs = target.getVideoCachedDuration(),
                )
            },
            onBitrate = { bps -> triggerRealtimeBitrate(bps) },
            onFrameRate = { fps -> triggerRealtimeFrameRate(fps) },
            frameRateProvider = { target.getVideoDecodeFramesPerSecond() },
        )
    }

    private fun stopStreamStats() {
        streamStatsMeter?.stop()
        streamStatsMeter = null
    }

    /**
     * 内核字幕文本回调。原生把时间轴编码进字符串：
     * `<beginMs>\u0001<endMs>\u0001<text>`（Java 侧的 MEDIA_TIMED_TEXT 只透传字符串）。
     */
    override fun onTimedText(mp: IMediaPlayer?, text: FSTimedText?) {
        if (mp !== _player) return
        val payload = text?.text ?: return
        val parts = payload.split(TIMED_TEXT_SEPARATOR, limit = 3)
        if (parts.size != 3) return
        val beginMs = parts[0].toLongOrNull() ?: return
        val endMs = parts[1].toLongOrNull() ?: return
        val cueText = parts[2].trim()
        if (cueText.isEmpty()) return
        logger.d("字幕 cue: $beginMs-$endMs $cueText")
        textCues.add(TextCue(beginMs, endMs.coerceAtLeast(beginMs + 1), cueText))
        // 只保留最近一段时间的 cue，避免长节目无限增长。
        val keepFrom = beginMs - CUE_KEEP_WINDOW_MS
        textCues.removeAll { it.endMs < keepFrom }
    }

    /**
     * 字幕 cue 是解码时提前到达的，不能收到就显示；按播放位置挑选当前生效的 cue，
     * 变化时才推给 SubtitleView（原文由内核渲染，这里只承载译文与 ASR 文本）。
     */
    private fun startSubtitleTick(target: FSPlayer) {
        subtitleTickJob?.cancel()
        subtitleTickJob = coroutineScope.launch(Dispatchers.IO) {
            var lastKey: String? = null
            while (_player === target) {
                val position = runCatching { target.currentPosition }.getOrNull() ?: break
                val active = textCues.filter { position >= it.beginMs && position < it.endMs }
                // 直出状态也算进 key：切换后同一条字幕要按新的原文显示方式重推
                val key = "$videoDirectOutput\u0000" + active.joinToString("\u0000") { it.text }
                if (key != lastKey) {
                    lastKey = key
                    val cues = active.map { cue ->
                        Cue.Builder().setText(cue.text).build()
                    }
                    withContext(Dispatchers.Main) {
                        if (_player === target) {
                            triggerCues(ImmutableList.copyOf(cues))
                        }
                    }
                }
                delay(SUBTITLE_TICK_INTERVAL_MS)
            }
        }
    }

    private fun stopSubtitleTick() {
        subtitleTickJob?.cancel()
        subtitleTickJob = null
        textCues.clear()
    }

    /**
     * 输出端 PCM 一份给识别（FsAudioTap），一份给领先旁路做直播对时；两边都没有时什么也不做。
     * 回调发生在音频输出阶段（sdl_audio_callback 把 PCM 交给 AudioTrack 时），不在解码阶段；
     * audioCachedDuration 是包队列 + 帧队列的深度，再加上去会把 PTS 整体推到未来一个缓冲深度。
     * 识别和对时直接用当前播放位置标注；融合频道的 PCM 订阅另按呈现时间标注（加回输出延迟，见
     * [fsPcmTapPresentationUs]），和 [pcmTapPositionUs] 同一时间轴。
     *
     * 包级旁路（asr-packet-tap）也走这个回调，声道数是标记值 [FS_PACKET_TAP_CHANNELS]、自带 PTS，
     * 在原生旁路线程上回调：先分流出来只入队，不碰内核（读位置要拿内核锁，而销毁、换音轨时正持着这把锁等旁路线程退出）。
     */
    /** 不碰内核的当前位置估计：轮询值 + 自取样以来的流逝时间（暂停时不外推） */
    private fun estimatedPlaybackPositionMs(): Long {
        val baseMs = lastPlaybackPositionMs
        if (!playbackIsPlaying) return baseMs
        val elapsedMs = (System.nanoTime() - lastPlaybackPositionAtNanos) / 1_000_000L
        return baseMs + elapsedMs.coerceIn(0L, POSITION_POLL_INTERVAL_MS * 2)
    }

    private fun installAudioSamplesListener(target: FSPlayer) {
        target.setOnAudioSamplesListener { samples, sampleRate, channels ->
            // samples 为 null 表示内核刷掉了缓冲
            if (samples == null) return@setOnAudioSamplesListener
            if (dispatchFsPacketTapSamples(samples, sampleRate, channels, packetTapReceiver)) {
                return@setOnAudioSamplesListener
            }
            val tap = asrTap
            val sidecar = aheadSidecar
            val pcmTap = pcmTap
            if (tap == null && sidecar == null && pcmTap == null) return@setOnAudioSamplesListener
            // 不在音频线程读 currentPosition：读位置要拿内核锁，换音轨、销毁时内核正持着锁等这条线程退出，
            // 会死锁。改用轮询到的位置按流逝时间外推（外推最多两个轮询间隔）
            val positionUs = estimatedPlaybackPositionMs() * 1000L
            tap?.onFrame(samples, sampleRate, channels, positionUs)
            sidecar?.pushVisiblePcm(samples, sampleRate, channels, positionUs)
            pcmTap?.onPcm(
                samples,
                sampleRate,
                channels,
                fsPcmTapPresentationUs(
                    positionUs = positionUs,
                    latencyUs = pcmTapOutputLatencyUs(sampleRate, channels),
                    sampleCount = samples.size,
                    sampleRate = sampleRate,
                    channels = channels,
                ),
            )
        }
    }

    /** 某个（采样率, 声道）下 FS 音频时钟扣掉的输出延迟；[latencyUs] 为 [PCM_TAP_LATENCY_PENDING] 表示还在算 */
    private class PcmTapLatency(val format: Long, val latencyUs: Long)

    @Volatile private var pcmTapLatency: PcmTapLatency? = null

    /**
     * 融合频道 PCM 订阅要加回的输出延迟（微秒），口径见 [fsAoutLatencyUs]。在音频线程上调用：换了格式先给 0，
     * getMinBufferSize 可能要问一次音频服务，放到后台算，算好之后的样本才补偿。
     */
    private fun pcmTapOutputLatencyUs(sampleRate: Int, channels: Int): Long {
        val format = (sampleRate.toLong() shl 16) or (channels.toLong() and 0xFFFF)
        val cached = pcmTapLatency
        if (cached != null && cached.format == format) return cached.latencyUs.coerceAtLeast(0L)
        val pending = PcmTapLatency(format, PCM_TAP_LATENCY_PENDING)
        pcmTapLatency = pending
        coroutineScope.launch(Dispatchers.IO) {
            val latencyUs = fsAudioTrackLatencyUs(sampleRate, channels)
            logger.i("FSPlayer 输出延迟（音频时钟口径）: ${latencyUs / 1000}ms（${sampleRate}Hz/${channels}ch）")
            if (pcmTapLatency === pending) pcmTapLatency = PcmTapLatency(format, latencyUs)
        }
        return 0L
    }

    /**
     * 按 FS 建 AudioTrack 的参数复算最小缓冲（android_audiotrack.c：16 位，声道按它的映射表），换成它音频时钟的延迟。
     * 多于 8 声道的布局要 API 32 的声道掩码，按立体声算最小帧数（最小帧数与声道数无关，延迟一样）。
     */
    private fun fsAudioTrackLatencyUs(sampleRate: Int, channels: Int): Long {
        val (mask, maskChannels) = when (channels) {
            1 -> AudioFormat.CHANNEL_OUT_MONO to 1
            6 -> AudioFormat.CHANNEL_OUT_5POINT1 to 6
            8 -> AudioFormat.CHANNEL_OUT_7POINT1_SURROUND to 8
            else -> AudioFormat.CHANNEL_OUT_STEREO to 2
        }
        val minBufferBytes = runCatching {
            AudioTrack.getMinBufferSize(sampleRate, mask, AudioFormat.ENCODING_PCM_16BIT)
        }.getOrDefault(0)
        return fsAoutLatencyUs(minBufferBytes, sampleRate, maskChannels)
    }

    /** [generation] 非空表示作为领先识别的兜底启动，结果回报给协调器 */
    private fun startAsrIfNeeded(target: FSPlayer, generation: SourceGeneration? = null) {
        if (!asrEnabledForCurrentSource) {
            generation?.let(aheadCoordinator::notifyFallbackUnavailable)
            return
        }
        if (asrJob?.isActive == true) return
        asrJob = coroutineScope.launch(Dispatchers.IO) {
            val session = createAsrSessionWithFallback(ahead = false) ?: run {
                generation?.let(aheadCoordinator::notifyFallbackUnavailable)
                return@launch
            }
            if (_player !== target || !asrEnabledForCurrentSource) {
                session.pipeline.stop()
                return@launch
            }
            session.pipeline.start()
            asrUseStreaming = session.isStreaming
            asrUseVad = session.usesVad
            // 回调不带 PTS，用播放位置近似媒体时间，开启门控显示。
            asrUseGatedDisplay = true
            val tap = FsAudioTap().also { it.start() }
            asrTap = tap
            asrPipeline = session.pipeline
            asrTapJob = coroutineScope.launch(Dispatchers.IO) {
                // 采样回调在输出端，送进来的就是正在播的音频，不会领先播放位置，直接喂识别
                tap.frames.collect { frame -> session.pipeline.feed(frame) }
            }
            asrSubtitleJob = coroutineScope.launch {
                session.pipeline.subtitleFlow.collect { triggerASRResult(it) }
            }
            withContext(Dispatchers.Main) {
                if (_player !== target || !asrEnabledForCurrentSource) {
                    // 采样监听归 onPrepared/prepare 管（领先旁路也在用），这里只停识别
                    stopAsrPipeline()
                    return@withContext
                }
                // 输出端采样监听已在 onPrepared 装好，装上 tap 后音频一到就开始识别
                generation?.let(aheadCoordinator::notifyFallbackFrame)
                logger.i("FSPlayer ASR 已启动")
            }
        }
    }

    private fun resolveAsrModelForPlayback(ahead: Boolean): ASRModel? {
        val selected = ASRModels.findById(Configs.videoPlayerASRModel) ?: return null
        // 领先识别有提前量，不必为了跟上播放换成流式模型
        if (ahead || !Configs.videoPlayerASRAutoStreamingFallback || selected.isStreaming) return selected
        val streaming = ASRModelManager.findDownloadedStreamingModel(selected.language)
            ?.takeIf { it.id != failedPlaybackStreamingFallbackModelId }
        return streaming ?: selected
    }

    private suspend fun createAsrSessionWithFallback(ahead: Boolean): AheadPipelineSession? {
        val configuredModelId = Configs.videoPlayerASRModel
        var model = resolveAsrModelForPlayback(ahead) ?: return null
        while (true) {
            createAsrSession(model, ahead)?.let { return it }
            val retryModelId = fallbackModelAfterInitFailure(model.id, configuredModelId) ?: return null
            failedPlaybackStreamingFallbackModelId = model.id
            model = ASRModels.findById(retryModelId) ?: return null
        }
    }

    private suspend fun createAsrSession(model: ASRModel, ahead: Boolean): AheadPipelineSession? =
        withContext(Dispatchers.IO) {
            if (!model.isCloud && !SherpaNativeLoader.ensureLoaded()) return@withContext null
            currentCoroutineContext().ensureActive()
            if (model.isCloud) {
                val engine = CloudAsrEngineFactory.create(model) ?: return@withContext null
                currentCoroutineContext().ensureActive()
                return@withContext AheadPipelineSession(
                    pipeline = AsrPipeline(engine, coroutineScope),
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
                    pipeline = AsrPipeline(engine, coroutineScope),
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
                minSilenceDuration = Configs.videoPlayerASRSilenceThresholdMs / 1_000f,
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
                    engine,
                    coroutineScope,
                    vad.takeIf { usesVad },
                    // 领先识别由旁路突发喂音，须挂起背压不丢帧；输出端采样只追最新
                    if (ahead) AsrOfflineScheduling.FIFO_BACKPRESSURED else AsrOfflineScheduling.CHASE_LATEST,
                ),
                isStreaming = false,
                usesVad = usesVad,
            )
        }

    /** 只停识别管线，不动输出端采样监听（领先旁路的直播对时也在用） */
    private fun stopAsrPipeline() {
        asrJob?.cancel()
        asrJob = null
        asrTapJob?.cancel()
        asrTapJob = null
        asrSubtitleJob?.cancel()
        asrSubtitleJob = null
        asrTap?.close()
        asrTap = null
        asrPipeline?.stop()
        asrPipeline = null
        asrUseStreaming = false
        asrUseVad = false
        asrUseGatedDisplay = false
    }

    private fun stopAsr() {
        stopAsrPipeline()
        _player?.let { target -> runCatching { target.setOnAudioSamplesListener(null) } }
    }

    /** 停掉领先识别（连同其兜底）。未启用时不碰协调器：它的 stopFallback 会把普通识别也停掉 */
    private fun stopAhead() {
        if (hlsAheadEnabled) aheadCoordinator.stop()
        hlsAheadEnabled = false
        activeAheadSource = null
        resumeAheadOnPlay = false
        pendingFallbackGeneration = null
        aheadSidecar = null
        clearPacketTap()
    }

    /** 包级旁路领先识别的一个源：协调器按 [source] 的身份选用旁路解码器；[fallbackSource] 是旁路不出声时的 Media3 旁路来源 */
    private class PacketTapAhead(
        val source: HlsAheadSource,
        val buffer: IjkPacketTapFrameBuffer,
        val fallbackSource: HlsAheadSource?,
    )

    private fun clearPacketTap() {
        packetTap = null
        packetTapReceiver = null
    }

    /**
     * 包级旁路起播后迟迟不出声（AV3A 不出旁路、旁路解码器打不开、旧组件没有该选项等）：源适合 Media3 旁路就改用它，
     * 否则改用输出端兜底；之后 seek / 换音轨都沿用新来源。由旁路解码器在协程里调用，切换另起协程，免得在它自己的拆除里重入。
     */
    private fun onPacketTapSilent(source: HlsAheadSource) {
        coroutineScope.launch {
            val tap = packetTap
            if (tap == null || tap.source !== source || activeAheadSource !== source) return@launch
            val fallbackSource = tap.fallbackSource
            val fallback = ijkPacketTapSilentFallback(sidecarAvailable = fallbackSource != null)
            logger.w("包级旁路 ${IJK_PACKET_TAP_LIVENESS_TIMEOUT_MS}ms 未出声，改用 $fallback")
            clearPacketTap()
            // 暂停中（协调器已停）只换来源：恢复播放时 play() 按新来源重启
            when (fallback) {
                IjkPacketTapFallback.MEDIA3_SIDECAR -> {
                    activeAheadSource = fallbackSource
                    if (!resumeAheadOnPlay) aheadCoordinator.start(checkNotNull(fallbackSource))
                }
                IjkPacketTapFallback.DECODE_STAGE -> {
                    activeAheadSource = null
                    if (!resumeAheadOnPlay) aheadCoordinator.startFallbackOnly()
                }
            }
        }
    }

    private fun clearAheadSubtitleState() {
        ptsStore.clear()
        translationStore.clear()
        resetASRSentenceState()
        lastASRText = null
        triggerCues(lastCues)
    }

    override fun currentAsrAheadLeadMs(): Long? =
        if (hlsAheadEnabled) aheadCoordinator.currentLeadUs()?.div(1000) else null

    override fun onSubtitleTrackAvailable() {
        stopAhead()
        stopAsr()
        // 字幕停了，PCM 订阅（融合频道对齐）还要：内核已就绪就把采样监听装回去
        reinstallSamplesListenerForPcmTap()
    }

    override val pcmTapSupported: Boolean get() = true

    override fun setPcmTap(tap: PcmTap?) {
        pcmTap = tap
        if (tap != null) {
            reinstallSamplesListenerForPcmTap()
        } else if (!asrEnabledForCurrentSource) {
            // 字幕也不用：摘掉监听，内核不再每块都回调上来
            _player?.let { target -> runCatching { target.setOnAudioSamplesListener(null) } }
        }
    }

    /**
     * 此刻听到的位置：FS 的播放位置已扣掉输出延迟，轮询值按流逝时间外推，不碰内核。
     * PCM 订阅的样本按呈现时间标注（见 [installAudioSamplesListener]），和它同一时间轴。
     */
    override fun pcmTapPositionUs(): Long? {
        val target = preparedPlayer ?: return null
        if (target !== _player) return null
        return estimatedPlaybackPositionMs() * 1000L
    }

    /**
     * 融合频道退回原声：加载时识别被压着，没建领先识别。已就绪就装上输出端采样监听、起输出端识别（不领先），
     * 不重开流；还没就绪的，onPrepared 会按开关装监听、起识别。
     */
    override fun startAsrWithoutReload(): Boolean {
        if (!asrEnabledForCurrentSource) return false
        val target = preparedPlayer?.takeIf { it === _player } ?: return true
        installAudioSamplesListener(target)
        startAsrIfNeeded(target)
        return true
    }

    /**
     * 融合频道：包队列字节上限（没设 max-buffer-size，内核按码率自动定，见 [fsAutoMaxBufferBytes]）按码率折成时长。
     * 已缓冲的要读内核属性，主线程不读，不扣；读线程攒够 min-frames 就先停读，余下的留在连接里，所以这只是上限口径
     */
    override fun fusionHoldBudgetMs(): Long? =
        streamBitrateEstimateBps?.let { fsAutoMaxBufferBytes(it) * 8_000L / it }

    private fun reinstallSamplesListenerForPcmTap() {
        if (pcmTap == null) return
        val target = preparedPlayer ?: return
        if (target === _player) installAudioSamplesListener(target)
    }

    /** 与 IJK 的适配器同一套约定；兜底是输出端采样识别（FsAudioTap） */
    private inner class FsAheadAdapter : HlsAheadPlayerAdapter {
        override val fallbackAvailable: Boolean get() = asrEnabledForCurrentSource && initialized
        override fun playbackPositionUs(): Long = lastPlaybackPositionMs.coerceAtLeast(0L) * 1_000L
        override fun selectionPositionUs(): Long = playbackPositionUs()
        // 内核不报音轨的 HLS 归属，旁路用默认音轨
        override fun selectedAudioObservation(): HlsAudioTrackObservation? = null
        override fun startFallback(generation: SourceGeneration) {
            stopAsrPipeline()
            aheadSidecar = null
            if (!asrEnabledForCurrentSource) {
                pendingFallbackGeneration = null
                aheadCoordinator.notifyFallbackUnavailable(generation)
                return
            }
            clearAheadSubtitleState()
            pendingFallbackGeneration = generation
            preparedPlayer?.takeIf { it === _player }?.let { startAsrIfNeeded(it, generation) }
        }
        override fun stopFallback() {
            pendingFallbackGeneration = null
            aheadSidecar = null
            stopAsrPipeline()
        }
        override fun onAheadState(snapshot: AheadStateSnapshot) {
            latestAheadGeneration = snapshot.generation
            if (!asrEnabledForCurrentSource) {
                asrUseGatedDisplay = false
                asrUseStreaming = false
                asrUseVad = false
                triggerAheadState(snapshot)
                return
            }
            asrUseGatedDisplay = when (snapshot.state) {
                AheadAsrState.STARTING_AHEAD,
                AheadAsrState.AHEAD_ACTIVE,
                AheadAsrState.FALLBACK_STARTING,
                AheadAsrState.FALLBACK_ACTIVE,
                -> true
                AheadAsrState.UNAVAILABLE,
                AheadAsrState.DISABLED,
                -> {
                    asrUseStreaming = false
                    asrUseVad = false
                    false
                }
            }
            if (snapshot.state == AheadAsrState.STARTING_AHEAD) clearAheadSubtitleState()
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

    /**
     * 元数据要读 mediaMeta/trackInfo/mediaInfo 多次内核调用，不能在主线程做：
     * 内核 reset/stop 期间这些调用会等内核锁，主线程会被一起卡住。
     */
    private fun refreshMetadata(target: FSPlayer) {
        coroutineScope.launch(Dispatchers.IO) {
            val snapshot = kernelMutex.withLock {
                if (_player !== target) null else buildMetadata(target)
            } ?: return@launch
            withContext(Dispatchers.Main) {
                if (_player !== target) return@withContext
                metadata = snapshot
                triggerMetadata(snapshot)
            }
        }
    }

    private fun buildMetadata(target: FSPlayer): Metadata {
        val bundle = runCatching { target.mediaMeta }.getOrNull()
        val meta = bundle?.let { FSMeta.parse(it) }
        val tracks = runCatching { target.trackInfo }.getOrNull().orEmpty()
        val streams = meta?.mStreams.orEmpty()

        val videoTracks = mutableListOf<Metadata.Video>()
        val audioTracks = mutableListOf<Metadata.Audio>()
        val subtitleTracks = mutableListOf<Metadata.Subtitle>()
        val selectedVideo = runCatching { target.getSelectedTrack(ITrackInfo.MEDIA_TRACK_TYPE_VIDEO) }
            .getOrDefault(-1)
        val selectedAudio = runCatching { target.getSelectedTrack(ITrackInfo.MEDIA_TRACK_TYPE_AUDIO) }
            .getOrDefault(-1)
        val selectedSubtitle = runCatching { target.getSelectedTrack(ITrackInfo.MEDIA_TRACK_TYPE_TIMEDTEXT) }
            .getOrDefault(-1)
        // 内核上报的真实解码器实现名：硬解是 MediaCodec 实现（c2./OMX.），软解是 FFmpeg 解码器名
        val mediaInfo = runCatching { target.mediaInfo }.getOrNull()
        val videoDecoderImpl = mediaInfo?.mVideoDecoderImpl?.takeIf { it.isNotBlank() }
        val audioDecoderImpl = mediaInfo?.mAudioDecoderImpl?.takeIf { it.isNotBlank() }

        tracks.forEachIndexed { index, track ->
            val stream = streams.getOrNull(index)
            when (track.trackType) {
                ITrackInfo.MEDIA_TRACK_TYPE_VIDEO -> videoTracks.add(
                    Metadata.Video(
                        index = index,
                        isSelected = index == selectedVideo,
                        width = stream?.mWidth?.takeIf { it > 0 },
                        height = stream?.mHeight?.takeIf { it > 0 },
                        color = hdrLabel(stream),
                        frameRate = fps(stream),
                        scanType = Metadata.Video.ScanType.UNKNOWN,
                        bitrate = stream?.mBitrate?.takeIf { it > 0 }?.toInt(),
                        mimeType = stream?.mCodecName,
                        decoder = videoDecoderImpl,
                        language = track.language,
                    ),
                )

                ITrackInfo.MEDIA_TRACK_TYPE_AUDIO -> audioTracks.add(
                    Metadata.Audio(
                        index = index,
                        isSelected = index == selectedAudio,
                        channels = channels(stream?.mChannelLayout ?: 0L),
                        sampleRate = stream?.mSampleRate?.takeIf { it > 0 },
                        bitrate = stream?.mBitrate?.takeIf { it > 0 }?.toInt(),
                        mimeType = stream?.mCodecName,
                        decoder = audioDecoderImpl,
                        language = track.language,
                    ),
                )

                ITrackInfo.MEDIA_TRACK_TYPE_TIMEDTEXT,
                ITrackInfo.MEDIA_TRACK_TYPE_SUBTITLE,
                -> subtitleTracks.add(
                    Metadata.Subtitle(
                        index = index,
                        isSelected = index == selectedSubtitle,
                        bitrate = stream?.mBitrate?.takeIf { it > 0 }?.toInt(),
                        mimeType = stream?.mCodecName,
                        language = track.language,
                    ),
                )
            }
        }

        return Metadata(
            video = videoTracks.firstOrNull { it.isSelected == true } ?: videoTracks.firstOrNull(),
            audio = audioTracks.firstOrNull { it.isSelected == true } ?: audioTracks.firstOrNull(),
            subtitle = subtitleTracks.firstOrNull { it.isSelected == true },
            videoTracks = videoTracks,
            audioTracks = audioTracks,
            subtitleTracks = subtitleTracks,
        )
    }

    private fun fps(stream: FSMeta.FSStreamMeta?): Float? {
        if (stream == null || stream.mFpsNum <= 0 || stream.mFpsDen <= 0) return null
        return stream.mFpsNum.toFloat() / stream.mFpsDen
    }

    private fun channels(layout: Long): Int? =
        if (layout == 0L) null else java.lang.Long.bitCount(layout)

    /** 把 FFmpeg 的 transfer 字符串映射成 VideoPlayer 识别 HDR 的标签。 */
    private fun hdrLabel(stream: FSMeta.FSStreamMeta?): String? {
        val transfer = stream?.mColorTransfer?.lowercase() ?: return null
        return when (transfer) {
            "smpte2084", "smpte-st-2084" -> "HDR10"
            "arib-std-b67" -> "HLG"
            else -> null
        }
    }

    override fun release() {
        componentReadyRetryJob?.cancel()
        componentReadyRetryJob = null
        initJob?.cancel()
        initJob = null
        val inFlightPrepare = prepareJob
        prepareJob = null
        positionJob?.cancel()
        positionJob = null
        stopStreamStats()
        stopSubtitleTick()
        aheadCoordinator.close()
        hlsAheadEnabled = false
        activeAheadSource = null
        resumeAheadOnPlay = false
        pendingFallbackGeneration = null
        aheadSidecar = null
        clearPacketTap()
        playbackIsPlaying = false
        preparedPlayer = null
        pcmTap = null
        stopAsr()
        initialized = false
        val releasedPlayer = _player
        _player = null
        releasedPlayer?.resetListeners()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                inFlightPrepare?.cancelAndJoin()
                kernelMutex.withLock {
                    releasedPlayer?.stop()
                    releasedPlayer?.setDisplay(null)
                    releasedPlayer?.setSurface(null)
                    releasedPlayer?.release()
                }
            } catch (e: Exception) {
                logger.e("FSPlayer 内核释放失败: ${e.message}", e)
            }
        }
        detachSurfaceHolder()
        cacheSurfaceView = null
        cacheSurfaceTexture?.release()
        cacheSurfaceTexture = null
        rawVideoSurface = null
        super.release()
    }

    companion object {
        private const val POSITION_POLL_INTERVAL_MS = 500L

        /** [PcmTapLatency.latencyUs] 还在后台算 */
        private const val PCM_TAP_LATENCY_PENDING = -1L

        /** 原生字幕 cue 载荷里 beginMs/endMs/text 的分隔符。 */
        private const val TIMED_TEXT_SEPARATOR = '\u0001'
        private const val SUBTITLE_TICK_INTERVAL_MS = 200L
        private const val CUE_KEEP_WINDOW_MS = 30_000L

        /** MEDIA_INFO_VIDEO_DECODER_OPEN 的 extra：FFP_PROPV_DECODER_MEDIACODEC，硬解直出 Surface。 */
        private const val VIDEO_DECODER_MEDIACODEC_DIRECT = 2

        private const val ERROR_PLAY_DATA = 10100
        private const val ERROR_PREPARE = 10101
        private const val ERROR_UNKNOWN = 10102
        private const val ERROR_IO = 10103
        private const val ERROR_MALFORMED = 10104
    }
}
