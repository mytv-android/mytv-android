package com.github.mytv.android.ui.screensold.videoplayer.player

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Request
import okhttp3.Response
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Dialog
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.interfaces.IVLCVout
import org.videolan.libvlc.util.VLCUtil
import com.github.mytv.core.data.entities.channel.ChannelLine
import com.github.mytv.core.data.utils.Logger
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AheadAsrState
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AheadHttpClient
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AheadHttpRequest
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AheadHttpResponse
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AheadHttpTransport
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AheadPipelineFactory
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AheadPipelineSession
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AheadStateSnapshot
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AsrOfflineScheduling
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AsrPipeline
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AsrResult
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.HlsAheadCoordinator
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.HlsAheadDecoderFactory
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.HlsAheadPlayerAdapter
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.HlsAheadSource
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.HlsAudioTrackObservation
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.Media3AudioSidecar
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.PlayerHttpStack
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.PlayerHttpStackFactory
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.SourceGeneration
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.VadDetector
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.createSidecarDataSourceFactory
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.SpStateRegistry
import java.io.IOException
import java.net.URI
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resumeWithException
import kotlin.math.floor
import kotlin.math.roundToInt

internal data class VlcAudioTrackIdentity(
    val nativeTrackId: String?,
    val label: String?,
    val language: String? = null,
) {
    fun toObservation(generation: Long) = HlsAudioTrackObservation(
        language = language,
        label = label,
        nativeTrackId = nativeTrackId,
        generation = generation,
    )
}

internal data class VlcAudioTrackMetadata(
    val id: Int,
    val name: String?,
    val language: String? = null,
)

internal fun selectedVlcAudioTrackIdentity(
    tracks: List<VlcAudioTrackMetadata>,
    selectedTrackId: Int,
): VlcAudioTrackIdentity? = tracks.firstOrNull { it.id == selectedTrackId }?.let { track ->
    // LibVLC 3.x TrackDescription exposes only id/name. Preserve language only if a caller obtains it.
    VlcAudioTrackIdentity(track.id.toString(), track.name, track.language)
}

internal fun vlcPlaybackPositionUs(timeMs: Long): Long = timeMs.coerceAtLeast(0L) * 1_000L

/** 字号 100% 对应的配置值（dp，与设置页一致） */
private const val SubtitleTextSizeBase = 70f

/** 字幕样式改完到重新起播的防抖时长：拖动滑块会连续写入配置 */
private const val SUBTITLE_STYLE_REBUILD_DEBOUNCE_MS = 800L

internal fun vlcFallbackAvailable(): Boolean = false

internal fun shouldStartVlcAheadOnPrepare(
    sourceAheadEligible: Boolean,
    audioSelectionExplicitlyDisabled: Boolean,
): Boolean = sourceAheadEligible && !audioSelectionExplicitlyDisabled

/** Actions returned by [reconcileVlcAudioSelection] for the VLC ahead pipeline. */
internal enum class VlcAudioReconcileAction {
    /** Active identity is unchanged (or source is not eligible); do nothing. */
    KEEP,
    /** Real track identity changed while ahead is running; update current generation. */
    UPDATE_CURRENT_GENERATION,
    /** Explicit disabled audio selected while ahead is running; stop pipeline, clear app cues. */
    STOP_FOR_DISABLED_AUDIO,
    /** Real track re-enabled after a disabled state (or ahead was stopped); start a new generation. */
    START_FOR_REENABLED_AUDIO,
}

/**
 * Decides what to do with the ahead pipeline when the VLC audio selection changes.
 *
 * Separates source eligibility ([sourceAheadEligible]) from the current running state
 * ([aheadRunning]) so that pausing the pipeline does not lose the fact that the source
 * is still eligible for ahead.
 *
 * - Explicit disabled audio → STOP_FOR_DISABLED_AUDIO while running, otherwise KEEP.
 * - Unknown selection (newIdentity == null without explicit disable) → KEEP.
 * - Real track on ineligible source → KEEP.
 * - Real track on eligible source, ahead not running → START_FOR_REENABLED_AUDIO.
 * - Real track on eligible source, ahead running, identity changed → UPDATE_CURRENT_GENERATION.
 * - Real track on eligible source, ahead running, identity unchanged → KEEP.
 */
internal fun reconcileVlcAudioSelection(
    aheadRunning: Boolean,
    sourceAheadEligible: Boolean,
    audioSelectionExplicitlyDisabled: Boolean,
    previousIdentity: VlcAudioTrackIdentity?,
    newIdentity: VlcAudioTrackIdentity?,
): VlcAudioReconcileAction = when {
    audioSelectionExplicitlyDisabled -> {
        if (aheadRunning) VlcAudioReconcileAction.STOP_FOR_DISABLED_AUDIO
        else VlcAudioReconcileAction.KEEP
    }
    newIdentity == null -> VlcAudioReconcileAction.KEEP
    !sourceAheadEligible -> VlcAudioReconcileAction.KEEP
    !aheadRunning -> VlcAudioReconcileAction.START_FOR_REENABLED_AUDIO
    previousIdentity != newIdentity -> VlcAudioReconcileAction.UPDATE_CURRENT_GENERATION
    else -> VlcAudioReconcileAction.KEEP
}

internal enum class VlcTerminalPlaybackEvent {
    END_REACHED,
    ENCOUNTERED_ERROR,
}

internal data class VlcTerminalPlaybackPolicy(
    val stopAhead: Boolean,
    val notifyPlaybackEnded: Boolean,
    val notifyPlaybackError: Boolean,
)

internal fun vlcTerminalPlaybackPolicy(event: VlcTerminalPlaybackEvent): VlcTerminalPlaybackPolicy =
    VlcTerminalPlaybackPolicy(
        stopAhead = true,
        notifyPlaybackEnded = event == VlcTerminalPlaybackEvent.END_REACHED,
        notifyPlaybackError = event == VlcTerminalPlaybackEvent.ENCOUNTERED_ERROR,
    )

internal fun acceptsVlcSourceEvent(activeSourceToken: Long, currentSourceToken: Long): Boolean =
    activeSourceToken != Long.MIN_VALUE && activeSourceToken == currentSourceToken

internal fun isVlcSidecarEligible(
    sourceTapPreferred: Boolean,
    isHttp: Boolean,
    media3SourceEvidence: Boolean,
    hasLicenseOrDrm: Boolean,
): Boolean = sourceTapPreferred && isHttp && media3SourceEvidence && !hasLicenseOrDrm

/**
 * VLC 把真实失败原因放在错误对话框（Dialog.ErrorMessage）里，而 Dialog.sCallbacks 是进程级单槽，
 * 派发时才读取（null 则静默丢弃）。多画面同时播放时每个 LibVLC 实例都要注册，
 * 某个实例退出后需把槽位重新指向仍存活的实例。
 */
private object VlcErrorDialogRegistry : Dialog.Callbacks {
    private val owners = LinkedHashSet<LibVLC>()

    /** 只经主线程访问：对话框由 Dialog.sHandler 派发，读取方 handleTerminalPlayback 也会 repost 到主线程 */
    var title: String? = null
        private set
    var text: String? = null
        private set

    fun acquire(libVLC: LibVLC) {
        owners.add(libVLC)
        Dialog.setCallbacks(libVLC, this)
    }

    fun release(libVLC: LibVLC) {
        owners.remove(libVLC)
        Dialog.setCallbacks(libVLC, null)
        owners.lastOrNull()?.let { Dialog.setCallbacks(it, this) }
    }

    /** 换源时丢弃上一条源残留的报错文本 */
    fun clear() {
        title = null
        text = null
    }

    override fun onDisplay(errorMessage: Dialog.ErrorMessage) {
        title = errorMessage.title
        text = errorMessage.text
    }

    override fun onDisplay(loginDialog: Dialog.LoginDialog) = Unit

    override fun onDisplay(questionDialog: Dialog.QuestionDialog) = Unit

    override fun onDisplay(progressDialog: Dialog.ProgressDialog) = Unit

    override fun onCanceled(dialog: Dialog) = Unit

    override fun onProgressUpdate(progressDialog: Dialog.ProgressDialog) = Unit
}

/** 合并 VLC 错误对话框的 title/text，两者相同时只保留一个 */
internal fun vlcErrorDetail(title: String?, text: String?): String? =
    listOfNotNull(title?.trim(), text?.trim())
        .filter { it.isNotEmpty() }
        .distinct()
        .takeIf { it.isNotEmpty() }
        ?.joinToString("\n")

@OptIn(UnstableApi::class)
class VLCVideoPlayer(
    private val context: Context,
    private val coroutineScope: CoroutineScope,
) : VideoPlayer(coroutineScope),
    IVLCVout.OnNewVideoLayoutListener,
    IVLCVout.Callback {
    
    private val logger = Logger.create("VLCVideoPlayer")
    
    private val isVLC4 = false
    private var currentSurfaceView: SurfaceView? = null
    private var currentTextureView: TextureView? = null
    private var rawVideoSurface: Surface? = null
    private var rawVideoSurfaceWidth = 0
    private var rawVideoSurfaceHeight = 0
    private var subtitleSurfaceView: SurfaceView? = null
    private var subtitleTextureView: TextureView? = null
    private var trackIDStringList: MutableList<String> = mutableListOf()
    var libVLC: LibVLC? = null
    var mediaPlayer: MediaPlayer? = null
    var isMediaParsed = false
    var subtitleTrack: Int? = null
    var audioTrack: Int? = null
    var videoTrackDisabledID: Int? = null
    var audioTrackDisabledID: Int? = null
    var subtitleTrackDisabledID: Int? = null

    /** Whether the current source URL is HLS-ahead-eligible. Set in [prepare], cleared in [stop]/[release]. */
    private var sourceAheadEligible = false
    /** Whether the ahead coordinator is actively running. Distinct from [sourceAheadEligible]. */
    private var aheadRunning = false
    /** Source captured at pause time so [play] can restart the same eligible source. */
    private var resumeAheadSource: HlsAheadSource? = null
    /** Set by [pause] when ahead was running; consumed by [play]. Cleared by [prepare]/[stop]/[release]. */
    private var resumeAheadOnPlay = false
    private var activeAheadSource: HlsAheadSource? = null
    private var selectedAudioIdentity: VlcAudioTrackIdentity? = null
    /** Persisted across prepare with [audioTrack]; changed only by explicit selection or reliable VLC metadata. */
    private var audioSelectionExplicitlyDisabled = false
    private var latestAheadGeneration = SourceGeneration(0L)
    private var appCueListener: ((ImmutableList<Cue>) -> Unit)? = null
    @Volatile private var lastPlaybackPositionMs = 0L
    private val sourceOwnershipToken = AtomicLong(0L)
    private val activeNativeSourceToken = AtomicLong(Long.MIN_VALUE)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var prepareJob: Job? = null

    /** 实测码率/帧率计量器；声明值缺失时回退用，按源重建 */
    private var streamStatsMeter: RealtimeStreamStatsMeter? = null

    private val aheadCoordinator = HlsAheadCoordinator(
        scope = coroutineScope,
        pipelineFactory = AheadPipelineFactory { createAheadPipelineSession() },
        decoderFactory = HlsAheadDecoderFactory { source, playlistUri, playbackPositionsUsProvider ->
            val stack = source.httpStack
                ?: throw IllegalStateException("sidecar HTTP stack not configured")
            Media3AudioSidecar(
                context = context,
                dataSourceFactory = createSidecarDataSourceFactory(context, stack),
                mediaUri = playlistUri,
                scope = coroutineScope,
                playbackPositionUsProvider = { playbackPositionsUsProvider().first },
                leadTimeUsProvider = { Configs.videoPlayerASRLeadTimeMs.coerceAtLeast(0) * 1_000L },
                preferredAudioLanguage = selectedAudioIdentity?.language,
            )
        },
        adapter = VlcAheadAdapter(),
        leadTimeUsProvider = { Configs.videoPlayerASRLeadTimeMs.coerceAtLeast(0) * 1_000L },
    )

    /** VLC native libs 加载完成后才创建 LibVLC，此 Job 完成表示初始化就绪 */
    private var initJob: Job? = null
    private var initialized = false
    private var cachedVolume = 1f
    /** 已下发的播放速率，读回不再同步访问内核 */
    private var appliedSpeed = 1f

    override val supportsColdStartLoadTimeoutRetry = true

    /** 组件未就绪报错后挂起的观察者：组件变为 Ready 时自动重试初始化并重新起播 */
    private var componentReadyRetryJob: Job? = null

    /** 字幕样式变化后重新起播的防抖任务；拖动滑块会连续写入，停手后再执行 */
    private var subtitleStyleRebuildJob: Job? = null

    /** 字幕样式监听；initialize() 可能被重复调用，只挂一次 */
    private var subtitleStyleWatchJob: Job? = null

    /** 已下发给原生栈的字幕样式选项；网页面板每次保存都整包下发，值没变就别重新起播 */
    private var appliedSubtitleOptions: List<String>? = null

    override fun initialize() {
        super.initialize()
        startNativeInitIfNeeded()
        watchSubtitleStyleChanges()
    }

    /**
     * 字幕样式改动后重新起播当前源。freetype 的字号 / 颜色 / 背景是模块配置，只在 input 创建时
     * 经对象继承链读取，LibVLC 实例整个生命周期都带着构造时那一套；从播放页进设置改样式时
     * 播放器实例不重建，不重新 prepare 就永远看不到效果。
     */
    private fun watchSubtitleStyleChanges() {
        if (subtitleStyleWatchJob?.isActive == true) return
        subtitleStyleWatchJob = coroutineScope.launch {
            SpStateRegistry.changeFlow.collect { keys ->
                if (Configs.KEY.UI_VIDEO_PLAYER_SUBTITLE.name !in keys) return@collect
                if (!initialized || line == null) return@collect
                if (subtitleStyleOptions() == appliedSubtitleOptions) return@collect
                subtitleStyleRebuildJob?.cancel()
                subtitleStyleRebuildJob = coroutineScope.launch {
                    delay(SUBTITLE_STYLE_REBUILD_DEBOUNCE_MS)
                    val current = line ?: return@launch
                    logger.i("字幕样式变更，重新起播以应用新样式")
                    withContext(Dispatchers.Main) { prepare(current) }
                }
            }
        }
    }

    private fun startNativeInitIfNeeded() {
        if (initJob?.isActive == true) return
        initJob = coroutineScope.launch(Dispatchers.IO) {
            if (!NativeLibraryManager.ensureLoaded(NativeComponent.VLC)) {
                triggerError(PlaybackException.COMPONENT_NOT_READY)
                watchComponentReadyForRetry()
                return@launch
            }
            withContext(Dispatchers.Main) {
                createLibVLC()
            }
            initialized = true
        }
    }

    /**
     * 组件未就绪而中止起播后，等组件状态变为 Ready（如用户在设置里补下好组件）时
     * 自动重试。状态已是 Ready 仍失败说明问题不在组件本身，重试无意义，不再挂起。
     */
    private fun watchComponentReadyForRetry() {
        if (componentReadyRetryJob?.isActive == true) return
        if (NativeLibraryManager.currentState(NativeComponent.VLC) is ComponentState.Ready) return
        componentReadyRetryJob = coroutineScope.launch {
            NativeLibraryManager.state(NativeComponent.VLC).first { it is ComponentState.Ready }
            if (initialized) return@launch
            logger.i("VLC组件就绪，自动重试起播")
            startNativeInitIfNeeded()
            initJob?.join()
            line?.let { prepare(it) }
        }
    }

    private fun createLibVLC() {
        // 防御：确保 LibVLC.sLoaded 已被标记，避免 loadLibraries() 尝试 System.loadLibrary 失败后 exit(1)
        NativeLibraryManager.markLibVlcLoaded()

        isMediaParsed = false
        subtitleTrack = null
        audioTrack = null
        audioSelectionExplicitlyDisabled = false
        videoTrackDisabledID = null
        audioTrackDisabledID = null
        subtitleTrackDisabledID = null

        val deblocking = getDeblocking(-1)

        val options = ArrayList<String>().apply {
            // VLC 3 的 http access 支持 --http-reconnect（VLC 4 已移除该选项），
            // 服务端断开时自动重连
            if (!isVLC4) {
                add("--http-reconnect")
            }

            add("--preparse-timeout=${Configs.videoPlayerLoadTimeout}") // 网络超时
            add("--network-caching=${Configs.videoPlayerBufferTime}") // 网络缓存
            add("--live-caching=${Configs.videoPlayerBufferTime}") // 直播缓存
            // 预读缓冲（--prefetch-buffer-size）用 VLC 默认 16MiB：网络流打开时会一次性 malloc 整块原生内存，
            // 播放缓冲由上面的 network-caching/live-caching 按时长控制，预读只需平滑网络读取

            add("--avcodec-skiploopfilter")
            add("" + deblocking)
            add("--avcodec-skip-frame")
            add("2")
            add("--avcodec-skip-idct")
            add("2")
            add("--subsdec-encoding")
            add("--stats")
            add("--audio-resampler")
            add("soxr")

            // 字幕样式（字号 / 颜色 / 背景）：见 [subtitleStyleOptions]
            takeSubtitleStyleOptions().forEach { add("--$it") }

            // 字幕垂直位置：从底部偏移（按 1080p 估算像素）
            val marginPx = (Configs.uiVideoPlayerSubtitle.bottomPaddingFraction * 1080).roundToInt()
            add("--sub-margin=$marginPx")

            if (Configs.videoPlayerForceSoftDecode) {
                add("--vout=gles2,none")
            } else {
                if(Configs.videoPlayerApplyBetterDetection)
                    add("--vout=android-opaque,android-display")
                else
                    add("--vout=android-display,gles2")
            }
            add("-vv")
            add("--sout-keep")

            add("--no-lua")
            add("--stats")
            add("--preferred-resolution=-1")
        }
        val vlc = LibVLC(context, options)
        libVLC = vlc
        VlcErrorDialogRegistry.acquire(vlc)
        mediaPlayer = MediaPlayer(vlc)
        mediaPlayer?.setVideoScale(MediaPlayer.ScaleType.SURFACE_FILL)
        // 应用初始化前缓存的音量（多屏同播初始静音为 0）
        mediaPlayer?.setVolume((cachedVolume * 100).roundToInt())
        trackIDStringList = mutableListOf()

        // Surface views may have been set before mediaPlayer was created;
        // retry attachment now that mediaPlayer is available.
        if (rawVideoSurface?.isValid == true ||
            (currentSurfaceView?.holder?.surface?.isValid == true) ||
            currentTextureView != null
        ) {
            setVideoView()
        }

        stopAheadPipeline()
    }

    /**
     * 取当前字幕样式选项，并记下已下发的那一份（[watchSubtitleStyleChanges] 据此判断有没有真变）。
     */
    private fun takeSubtitleStyleOptions(): List<String> =
        subtitleStyleOptions().also { appliedSubtitleOptions = it }

    /**
     * freetype 字幕样式选项，返回「名字=值」（调用方按需要加 `--` 前缀）。
     *
     * 这些是模块配置，只在文本渲染过滤器创建时经对象继承链读取一次（VLC 的 Render() 每帧重读，
     * 但值来自 input / LibVLC 对象）：挂在 LibVLC 实例上只有构造时那一次生效，挂到 Media 上则
     * 每个源新建 input 时重新读取——所以换源才会跟着设置变。
     *
     * 字号一项与字号成**反比**：freetype.c 里把选项值换算成
     * `f_font_relsize = 100.0 / rel-fontsize`，而 f_font_relsize 是「视频高度百分比」
     * （vlc_text_style.h），因此值越大字越小；16 是 VLC 默认即设置的 100%，
     * 合法取值 6~20（0 = Auto），按 1600 / 百分比 反算后夹到该区间。
     */
    private fun subtitleStyleOptions(): List<String> {
        val cfg = Configs.uiVideoPlayerSubtitle
        val s = cfg.style

        // ARGB int → VLC RGB (0xRRGGBB) + opacity (0–255)
        fun rgb(c: Int) = c and 0xFFFFFF
        fun alpha(c: Int) = (c ushr 24) and 0xFF

        // 设置中 70dp 视为 VLC 100%，等比换算成百分比
        val percent = (cfg.textSize / SubtitleTextSizeBase * 100f).coerceIn(10f, 500f)

        return buildList {
            if (isVLC4) {
                // VLC 4 的 sub-text-scale 是百分比，100 = 默认
                add("sub-text-scale=${percent.roundToInt()}")
            } else {
                add("freetype-rel-fontsize=${(1600f / percent).roundToInt().coerceIn(6, 20)}")
            }
            add("freetype-color=${rgb(s.foregroundColor)}")
            add("freetype-opacity=${alpha(s.foregroundColor)}")
            add("freetype-background-color=${rgb(s.backgroundColor)}")
            add("freetype-background-opacity=${alpha(s.backgroundColor)}")
            add("freetype-outline-color=${rgb(s.edgeColor)}")
            add("freetype-outline-opacity=${alpha(s.edgeColor)}")
            // 阴影关闭
            add("freetype-shadow-opacity=0")
        }
    }

    override fun onCues(listener: (ImmutableList<Cue>) -> Unit) {
        detachAppCueListener()
        appCueListener = listener
        super.onCues(listener)
    }

    /**
     * Removes only VLC's own app cue listener from the global [onCuesListeners] list.
     * Idempotent: safe to call when no listener is registered.
     * Does not clear the global listener list (other listeners are untouched).
     */
    private fun detachAppCueListener() {
        val current = appCueListener ?: return
        appCueListener = null
        onCuesListeners.remove(current)
    }

    private suspend fun createAheadPipelineSession(): AheadPipelineSession? {
        if (!asrEnabledForCurrentSource) return null
        val model = ASRModels.findById(Configs.videoPlayerASRModel) ?: return null
        return createPipelineSession(model)
    }

    private suspend fun createPipelineSession(model: ASRModel): AheadPipelineSession? = withContext(Dispatchers.IO) {
        // 云端引擎不需要 sherpa native 库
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
            AheadPipelineSession(
                pipeline = AsrPipeline(engine, coroutineScope),
                isStreaming = true,
                usesVad = false,
            )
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
                    AsrOfflineScheduling.FIFO_BACKPRESSURED,
                ),
                isStreaming = false,
                usesVad = usesVad,
            )
        }
    }

    private fun stopAheadPipeline() {
        asrUseStreaming = false
        asrUseVad = false
    }

    override fun onSubtitleTrackAvailable() {
        aheadCoordinator.stop()
        stopAheadPipeline()
        sourceAheadEligible = false
        aheadRunning = false
        resumeAheadOnPlay = false
        resumeAheadSource = null
        activeAheadSource = null
        asrUseGatedDisplay = false
    }

    override fun currentAsrAheadLeadMs(): Long? =
        if (aheadRunning) aheadCoordinator.currentLeadUs()?.div(1000) else null

    private fun clearAheadSubtitleState() {
        ptsStore.clear()
        translationStore.clear()
        resetASRSentenceState()
        lastASRText = null
        triggerCues(lastCues)
    }

    private inner class VlcAheadAdapter : HlsAheadPlayerAdapter {
        override val fallbackAvailable: Boolean = vlcFallbackAvailable()

        override fun playbackPositionUs(): Long = vlcPlaybackPositionUs(lastPlaybackPositionMs)
        override fun selectionPositionUs(): Long = playbackPositionUs()
        override fun selectedAudioObservation(): HlsAudioTrackObservation? =
            selectedAudioIdentity?.toObservation(latestAheadGeneration.value)

        override fun startFallback(generation: SourceGeneration) {
            // libVLC 3.x has no public PCM output callback, so this must never run.
        }

        override fun stopFallback() = Unit

        override fun onAheadState(snapshot: AheadStateSnapshot) {
            latestAheadGeneration = snapshot.generation
            if (!asrEnabledForCurrentSource) {
                asrUseGatedDisplay = false
                stopAheadPipeline()
                triggerAheadState(snapshot)
                return
            }
            when (snapshot.state) {
                AheadAsrState.STARTING_AHEAD -> {
                    clearAheadSubtitleState()
                    asrUseGatedDisplay = true
                }
                AheadAsrState.AHEAD_ACTIVE -> {
                    asrUseGatedDisplay = true
                    logger.i("ASR input mode=AHEAD_HLS generation=${snapshot.generation.value}")
                }
                AheadAsrState.FALLBACK_STARTING,
                AheadAsrState.FALLBACK_ACTIVE,
                AheadAsrState.DISABLED,
                -> {
                    asrUseGatedDisplay = false
                    if (snapshot.state == AheadAsrState.DISABLED) {
                        stopAheadPipeline()
                    }
                }
                AheadAsrState.UNAVAILABLE -> {
                    asrUseGatedDisplay = false
                    // Clear app ASR/translation/sentence/PTS state and publish cue clearing
                    // (triggerCues republishes lastCues which contains only native embedded
                    // subtitles, so native subtitle display is unaffected). Then stop pipeline.
                    clearAheadSubtitleState()
                    stopAheadPipeline()
                    logger.w("ASR input mode=UNAVAILABLE generation=${snapshot.generation.value}")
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

    private fun createAheadHttpClient(stack: PlayerHttpStack): AheadHttpClient = AheadHttpClient(
        AheadHttpTransport { request -> executeAheadRequest(stack, request) },
    )

    /**
     * The sidecar shares the app's DNS, proxy, cookie, timeout, and inherited-header rules.
     * LibVLC's native transport can only accept its public UA/referrer/proxy options below;
     * arbitrary request headers cannot be made semantically identical without native changes.
     */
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
    private suspend fun Call.awaitAheadResponse(): AheadHttpResponse = suspendCancellableCoroutine { continuation ->
        enqueue(object : okhttp3.Callback {
            override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)
            override fun onResponse(call: Call, response: Response) {
                // 只能调 cancel()：close() 会对未读完的响应体做阻塞 socket 读来回收连接，
                // 而 onCancellation 在取消方的线程上同步执行，主线程取消即抛
                // NetworkOnMainThreadException 导致崩溃。
                continuation.resume(VlcAheadResponse(call, response), onCancellation = { _, value, _ -> value.cancel() })
            }
        })
        continuation.invokeOnCancellation { cancel() }
    }

    private class VlcAheadResponse(private val call: Call, private val response: Response) : AheadHttpResponse {
        override val status get() = response.code
        override val finalUri get() = URI(response.request.url.toString())
        override val responseHeaders get() = response.headers.toMultimap()
        override val byteStream get() = checkNotNull(response.body).byteStream()
        override fun cancel() = call.cancel()
        override fun close() = response.close()
    }

    private fun getDeblocking(deblocking: Int): Int {
        var ret = deblocking
        try {
            if (deblocking < 0) {
                /**
                 * Set some reasonable deblocking defaults:
                 *
                 * Skip all (4) for armv6 and MIPS by default
                 * Skip non-ref (1) for all armv7 more than 1.2 Ghz and more than 2 cores
                 * Skip non-key (3) for all devices that don't meet anything above
                 */
                val m = VLCUtil.getMachineSpecs() ?: return ret
                if (m.hasArmV6 && !m.hasArmV7 || m.hasMips)
                    ret = 4
                else if (m.frequency >= 1200 && m.processors > 2)
                    ret = 1
                else if (m.bogoMIPS >= 1200 && m.processors > 2) {
                    ret = 1
                    logger.d("Used bogoMIPS due to lack of frequency info")
                } else
                    ret = 3
            } else if (deblocking > 4) { // sanity check
                ret = 3
            }
        } catch (e: Exception) {
            logger.e("getDeblocking error", e)
        }
        return ret
    }


    private fun updateMetadata(sourceToken: Long) {
        if (!acceptsVlcSourceEvent(sourceToken, sourceOwnershipToken.get()) ||
            sourceToken != activeNativeSourceToken.get()
        ) return
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { updateMetadata(sourceToken) }
            return
        }
        // if(isMediaParsed) return
        // isMediaParsed = true
        trackIDStringList = mutableListOf()
        val videoTracks = mutableListOf<Metadata.Video>()
        val audioTracks = mutableListOf<Metadata.Audio>()
        val subtitleTracks = mutableListOf<Metadata.Subtitle>()
        
        var currentVideo: Metadata.Video? = null
        var currentAudio: Metadata.Audio? = null
        var currentSubtitle: Metadata.Subtitle? = null
        var trackIndex = 0

        if (isVLC4) {
            // VLC 4.0 相关处理
            // mediaPlayer?.let { mp ->
            //     mp.getMedia()?.let { media ->
            //             // 处理视频轨道
            //         media.getTracks(IMedia.Track.Type.Video)?.let { tracks ->
            //             for (track in tracks) {
            //                 val isSelected = track.id == mp.getSelectedTrack(IMedia.Track.Type.Video)?.id
            //                 val videoTrackData = track as IMedia.VideoTrack
            //                 trackIDStringList.add(track.id.toString())
            //                 val videoTrack = Metadata.Video(
            //                     index = trackIndex,
            //                     isSelected = isSelected,
            //                     width = videoTrackData.width,
            //                     height = videoTrackData.height,
            //                     frameRate = videoTrackData.frameRateNum.toFloat() / videoTrackData.frameRateDen.toFloat(),
            //                     bitrate = videoTrackData.bitrate / 1000,
            //                     mimeType = videoTrackData.codec.toString(),
            //                     decoder = videoTrackData.originalCodec.toString(),
            //                     language = listOfNotNull(videoTrackData.name, videoTrackData.language).filter { it.isNotEmpty() }.joinToString("."),
            //                 )
            //                 trackIndex = trackIndex + 1
            //                 videoTracks.add(videoTrack)
            //                 if (isSelected) {
            //                     currentVideo = videoTrack
            //                     if(videoTrack.width != null && videoTrack.height != null && videoTrack.width > 0 && videoTrack.height > 0)
            //                         triggerResolution(videoTrack.width, videoTrack.height)
            //                     triggerSurfaceFrameRate(videoTrack.frameRate ?: -1f)
            //                 }
            //             }
            //         }
            //         // 处理音频轨道
            //         media.getTracks(IMedia.Track.Type.Audio)?.let { tracks ->
            //             for (track in tracks) {
            //                 val isSelected = track.id == mp.getSelectedTrack(IMedia.Track.Type.Audio)?.id
            //                 val audioTrackData = track as IMedia.AudioTrack
            //                 trackIDStringList.add(track.id.toString())
            //                 val audioTrack = Metadata.Audio(
            //                     index = trackIndex,
            //                     isSelected = isSelected,
            //                     channels = audioTrackData.channels,
            //                     sampleRate = audioTrackData.rate,
            //                     bitrate = audioTrackData.bitrate / 1000,
            //                     language = listOfNotNull(audioTrackData.name, audioTrackData.language).filter { it.isNotEmpty() }.joinToString("."),
            //                     mimeType = audioTrackData.codec.toString(),
            //                     decoder = audioTrackData.originalCodec.toString(),
            //                 )
            //                 trackIndex = trackIndex + 1
            //                 audioTracks.add(audioTrack)
            //                 if (isSelected) {
            //                     currentAudio = audioTrack
            //                 }
            //             }
            //         }
            //         // 处理字幕轨道
            //         media.getTracks(IMedia.Track.Type.Text)?.let { tracks ->
            //             for (track in tracks) {
            //                 val isSelected = track.id == mp.getSelectedTrack(IMedia.Track.Type.Text)?.id
            //                 val textTrackData = track as IMedia.SubtitleTrack
            //                 trackIDStringList.add(track.id.toString())
            //                 val subtitleTrack = Metadata.Subtitle(
            //                     index = trackIndex,
            //                     isSelected = isSelected,
            //                     language = listOfNotNull(textTrackData.name, textTrackData.language).filter { it.isNotEmpty() }.joinToString("."),
            //                     mimeType = textTrackData.codec.toString()
            //                 )
            //                 trackIndex = trackIndex + 1
            //                 subtitleTracks.add(subtitleTrack)
            //                 if (isSelected) {
            //                     currentSubtitle = subtitleTrack
            //                 }
            //             }
            //         }
            //     }
            // }
        }else{
            // VLC 3.x 相关处理
            mediaPlayer?.let { mp ->
                mp.videoTracks?.forEach { track ->
                    val isSelected = track.id == mp.getVideoTrack()
                    if(track.name.contains("Disable")) {
                        videoTrackDisabledID = track.id
                    }else{
                        val videoTrack = Metadata.Video(
                            index = track.id,
                            isSelected = isSelected,
                            language = track.name,
                        )
                        videoTracks.add(videoTrack)
                    }
                }
                mp.currentVideoTrack?.let { track ->
                    val frameRate = if (track.frameRateDen != 0) {
                        track.frameRateNum.toFloat() / track.frameRateDen.toFloat()
                    } else {
                        null
                    }
                    val currentTrack = Metadata.Video(
                        index = track.id,
                        isSelected = true,
                        width = track.width,
                        height = track.height,
                        frameRate = frameRate,
                        fieldsPerSecond = -1f,
                        scanType = Metadata.Video.ScanType.UNKNOWN,
                        // IMedia.Track.bitrate 单位就是 bps（libvlc 的 i_bitrate），不能再除 1000：
                        // humanizeBitrate 按 bps 解释，除过会小一千倍（4Mbps 显示成 4Kbps）
                        bitrate = track.bitrate,
                        mimeType = track.codec.toString(),
                        decoder = track.originalCodec.toString(),
                        language = track.language,
                    )
                    logger.d(
                        "Detected media stream video metadata: " +
                                "width=${currentTrack.width}, " +
                                "height=${currentTrack.height}, " +
                                "frameRate=${currentTrack.frameRate}, " +
                                "fieldsPerSecond=${currentTrack.fieldsPerSecond}, " +
                                "scanType=${currentTrack.scanType}, " +
                                "targetRefreshRate=${currentTrack.targetRefreshRate}, " +
                                "bitrate=${currentTrack.bitrate}, " +
                                "mimeType=${currentTrack.mimeType}"
                    )
                    currentVideo = currentTrack
                    if(currentTrack.width != null && currentTrack.height != null && currentTrack.width > 0 && currentTrack.height > 0)
                        triggerResolution(currentTrack.width, currentTrack.height)
                }
                mp.audioTracks?.forEach { track ->
                    val isSelected = track.id == mp.audioTrack
                    if(track.name.contains("Disable")) {
                        audioTrackDisabledID = track.id
                    }else{
                        val audioTrack = Metadata.Audio(
                            index = track.id,
                            isSelected = isSelected,
                            language = track.name,
                        )
                        if(isSelected)
                            currentAudio = audioTrack
                        audioTracks.add(audioTrack)
                    }
                }
                val observedIdentity = selectedVlcAudioTrackIdentity(
                    tracks = audioTracks.mapNotNull { track ->
                        track.index?.let { VlcAudioTrackMetadata(it, track.language) }
                    },
                    selectedTrackId = mp.audioTrack,
                )
                val disabledTrackId = audioTrackDisabledID
                if (observedIdentity != null || disabledTrackId != null && mp.audioTrack == disabledTrackId) {
                    audioSelectionExplicitlyDisabled = observedIdentity == null
                }
                val audioAction = reconcileVlcAudioSelection(
                    aheadRunning = aheadRunning,
                    sourceAheadEligible = sourceAheadEligible,
                    audioSelectionExplicitlyDisabled = audioSelectionExplicitlyDisabled,
                    previousIdentity = selectedAudioIdentity,
                    newIdentity = observedIdentity,
                )
                applyAudioReconcileAction(audioAction, observedIdentity)
                mp.spuTracks?.forEach { track ->
                    val isSelected = track.id == mp.spuTrack
                    if(track.name.contains("Disable")) {
                        subtitleTrackDisabledID = track.id
                    }else{
                        val subtitleTrack = Metadata.Subtitle(
                            index = track.id,
                            isSelected = isSelected,
                            language = track.name,
                        )
                        if(isSelected)
                            currentSubtitle = subtitleTrack
                        subtitleTracks.add(subtitleTrack)
                    }
                }
            }
        }
        metadata = metadata.copy(
            video = currentVideo,
            audio = currentAudio,
            subtitle = currentSubtitle,
            videoTracks = videoTracks,
            audioTracks = audioTracks,
            subtitleTracks = subtitleTracks
        )
        triggerMetadata(metadata)
    }
    
    override fun prepare(line: ChannelLine) {
        if (!playbackAllowed()) return
        aheadCoordinator.stop()
        stopAheadPipeline()
        sourceAheadEligible = false
        aheadRunning = false
        resumeAheadOnPlay = false
        resumeAheadSource = null
        activeAheadSource = null
        selectedAudioIdentity = null
        lastPlaybackPositionMs = 0L
        val prepareToken = sourceOwnershipToken.incrementAndGet()
        // 每个源一个计量器：换台/换线时旧计量器停掉，实测值从新源重新统计
        streamStatsMeter?.stop()
        streamStatsMeter = RealtimeStreamStatsMeter(
            scope = coroutineScope,
            // libvlc 只给整体读入字节（网速），拿不到按视频轨的字节数：不发布码率，
            // 让界面回落到清单/轨道声明的码率，而不是把网速说成码率
            videoBitrateProvider = { null },
            onBitrate = { bps -> triggerRealtimeBitrate(bps) },
            onFrameRate = { fps -> triggerRealtimeFrameRate(fps) },
            decodedFramesProvider = { readVlcDecodedVideoFrames() },
        )
        prepareJob?.cancel()
        isMediaParsed = false
        VlcErrorDialogRegistry.clear()
        super.prepare(line)
        clearAheadSubtitleState()
        if (mediaPlayer == null && initJob?.isActive != true) startNativeInitIfNeeded()

        prepareJob = coroutineScope.launch {
            initJob?.join()
            if (sourceOwnershipToken.get() != prepareToken || mediaPlayer == null) {
                if (mediaPlayer == null) {
                    logger.e("LibVLC unavailable after init, skip prepare")
                    watchComponentReadyForRetry()
                }
                return@launch
            }

            if (Configs.videoPlayerStopPreviousMediaItem) {
                withContext(Dispatchers.IO) {
                    mediaPlayer?.let { if (!it.isReleased) it.stop() }
                }
            }
            val playData = getPlayableData()
            if (sourceOwnershipToken.get() != prepareToken) return@launch
            if (playData == null) {
                triggerError(PlaybackException("No playable data found for line: $line", 10087))
                logger.e("No playable data found for line: $line")
                return@launch
            }
            val processedUrl = playData.url.let { url ->
                if (url.startsWith("/") || url.startsWith("data/user") || !url.contains("://")) {
                    "file://$url"
                } else {
                    url.replace("rtp://", "rtp://@").replace("udp://", "udp://@")
                }
            }
            val uri = Uri.parse(processedUrl)
            val sidecarEligible = isVlcSidecarEligible(
                sourceTapPreferred = Configs.videoPlayerASRMode == Configs.ASRMode.SOURCE_TAP_PREFERRED,
                isHttp = uri.scheme.equals("http", ignoreCase = true) || uri.scheme.equals("https", ignoreCase = true),
                media3SourceEvidence = Media3AudioSidecar.hasMedia3SourceEvidence(line.manifestType, uri.path),
                hasLicenseOrDrm = line.licenseKey != null,
            )
            if (sidecarEligible && sourceOwnershipToken.get() == prepareToken) {
                val httpStack = PlayerHttpStackFactory.create(buildPlayerHttpRequestConfig(playData))
                activeAheadSource = HlsAheadSource(
                    uri = processedUrl,
                    httpClient = createAheadHttpClient(httpStack),
                    hasLicenseOrDrm = false,
                    hlsEvidence = line.manifestType == "hls" ||
                        uri.path?.endsWith(".m3u8", ignoreCase = true) == true,
                    decoderEligible = true,
                    inheritedHeaders = httpStack.inheritedHeaders,
                    sensitiveHeaderNames = httpStack.sensitiveHeaderNames,
                    delegateMediaResolutionToDecoder = true,
                    httpStack = httpStack,
                )
                sourceAheadEligible = true
                if (shouldStartVlcAheadOnPrepare(
                        sourceAheadEligible = sourceAheadEligible,
                        audioSelectionExplicitlyDisabled = audioSelectionExplicitlyDisabled,
                    )
                ) {
                    aheadRunning = true
                    aheadCoordinator.start(checkNotNull(activeAheadSource))
                }
            }

            val media = Media(libVLC, uri)
            var headers: Map<String, String> = playData.headers ?: emptyMap()
            val userAgent = headers["User-Agent"] ?: headers["user-agent"] ?: ""
            val referer = headers["Referer"] ?: headers["referer"] ?: ""
            headers = headers - "User-Agent" - "user-agent" - "Referer" - "referer"

            if (playData.isDynamicM3u8) media.addOption(":input-slave=http")
            if (userAgent.isNotEmpty()) media.addOption(":http-user-agent=$userAgent")
            if (!isVLC4) {
                subtitleTrack?.let { media.addOption(":sub-track-id=$it") }
                audioTrack?.let { media.addOption(":audio-track-id=$it") }
            }
            if (referer.isNotEmpty()) media.addOption(":http-referrer=$referer")
            if (uri.toString().startsWith("rtsp://") || uri.toString().startsWith("rtp://")) {
                if (Configs.videoPlayerRtspTransport == Configs.RtspTransport.TCP) media.addOption(":rtsp-tcp")
            }

            val effectiveProxy = resolveEffectiveProxy(playData.url)
            if (!effectiveProxy.isNullOrBlank()) {
                try {
                    val originalScheme = android.net.Uri.parse(effectiveProxy).scheme?.lowercase()
                    val normalizedUri = effectiveProxy.replaceFirst(
                        Regex("^([a-zA-Z][a-zA-Z0-9+.-]*)://", RegexOption.IGNORE_CASE), "http://"
                    )
                    val proxyUri = android.net.Uri.parse(normalizedUri)
                    val proxyHost = proxyUri.host ?: java.net.URI(normalizedUri).host
                    when (originalScheme) {
                        "socks", "socks5", "socks4" -> {
                            val proxyPort = proxyUri.port.takeIf { it > 0 } ?: 1080
                            if (proxyHost != null) {
                                media.addOption(":socks=$proxyHost:$proxyPort")
                            }
                        }
                        else -> media.addOption(":http-proxy=$effectiveProxy")
                    }
                } catch (_: Exception) {
                    media.addOption(":http-proxy=$effectiveProxy")
                }
            }
            media.setHWDecoderEnabled(!Configs.videoPlayerForceSoftDecode, !Configs.videoPlayerForceSoftDecode)
            // 融合频道的声音一路：不选视频 ES，不建视频解码器和 vout（不挂视图也能起播，见 setPlay）
            if (audioOnly) media.addOption(":no-video")
            media.addOption(":sub-language=${Locale.getDefault().language}")
            // 字幕样式挂到 Media 上（不带前缀是模块配置，var_OptionParse 才会认）：
            // 每个源新建 input 时重新读取，改设置后换源即生效
            takeSubtitleStyleOptions().forEach { media.addOption(it) }
            try {
                // setMedia 进 libvlc_media_player_set_media 会先拿播放器锁停掉上一个 media 的
                // input 线程，直播源连不通时这一步要等 open 结束才返回。libvlc 对它没有主线程要求
                // （JNI 桩是直接调用，无 Looper 检查），放主线程会把整条 UI 消息挂成 APP_SCOUT_HANG。
                // 事件监听和 token 先挂上再 setMedia，保证换源后的事件不丢。
                withContext(Dispatchers.IO) {
                    if (sourceOwnershipToken.get() == prepareToken && mediaPlayer?.isReleased == false) {
                        val listener = MediaPlayer.EventListener { event -> onEvent(prepareToken, event) }
                        mediaPlayer?.setEventListener(listener)
                        activeNativeSourceToken.set(prepareToken)
                        mediaPlayer?.setMedia(media)
                    }
                }
            } finally {
                media.release()
            }
            if (sourceOwnershipToken.get() == prepareToken && mediaPlayer?.isReleased == false) {
                mediaPlayer?.setVideoTitleDisplay(MediaPlayer.Position.Disable, 0)
                setPlay()
            }
        }
    }

    /**
     * 读取 LibVLC 累计解码视频帧数：声明帧率缺失时回退实测用。
     * MediaPlayer.getMedia() 会 retain，必须配对 release；未起播/已释放时返回 null。
     */
    private fun readVlcDecodedVideoFrames(): Long? {
        val player = mediaPlayer ?: return null
        if (player.isReleased) return null
        val media = try {
            player.media
        } catch (e: Exception) {
            null
        } ?: return null
        return try {
            media.stats?.decodedVideo?.toLong()
        } catch (e: Exception) {
            null
        } finally {
            media.release()
        }
    }

    private fun setPlay(){
        if (!playbackAllowed()) return
        val sourceToken = sourceOwnershipToken.get()
        mediaPlayer?.let {
            // 平时等视图挂上（onSurfacesCreated 里再调一次）才放；只放声音时 :no-video 不建 vout，
            // 从没挂过视图的 libvlc MediaPlayer.play() 不等 surface（AWindow 不处于「等待」态），直接放
            if (!it.isReleased && !it.isPlaying() && (audioOnly || it.getVLCVout().areViewsAttached())){
                triggerPrepared()
                coroutineScope.launch(Dispatchers.IO) {
                    if (!it.isReleased && !it.isPlaying() && playbackAllowed() &&
                        sourceOwnershipToken.get() == sourceToken
                    ) {
                        it.play()
                    }
                }
            }
        }
    }

    override fun play() {
        if (!initialized) return
        // Resume ahead only if the same valid eligible source remains (resume intent
        // set by pause, cleared by prepare/stop/release).
        if (resumeAheadOnPlay) {
            val source = resumeAheadSource
            resumeAheadOnPlay = false
            resumeAheadSource = null
            if (asrEnabledForCurrentSource && source != null && sourceAheadEligible && !audioSelectionExplicitlyDisabled) {
                activeAheadSource = source
                aheadRunning = true
                aheadCoordinator.start(source)
            }
        }
        setPlay()
    }

    override fun pause() {
        if (!initialized) return
        // Stop coordinator, clear app ASR state, record resume intent.
        if (aheadRunning) {
            resumeAheadSource = activeAheadSource
            resumeAheadOnPlay = true
            aheadCoordinator.stop()
            clearAheadSubtitleState()
            aheadRunning = false
        }
        val player = mediaPlayer
        coroutineScope.launch(Dispatchers.IO) {
            player?.let {
                if (!it.isReleased)
                    it.pause()
            }
        }
    }
    
    override fun stop() {
        aheadCoordinator.stop()
        stopAheadPipeline()
        streamStatsMeter?.stop()
        streamStatsMeter = null
        sourceAheadEligible = false
        aheadRunning = false
        resumeAheadOnPlay = false
        resumeAheadSource = null
        activeAheadSource = null
        selectedAudioIdentity = null
        lastPlaybackPositionMs = 0L
        sourceOwnershipToken.incrementAndGet()
        activeNativeSourceToken.set(Long.MIN_VALUE)
        prepareJob?.cancel()
        prepareJob = null
        mediaPlayer?.setEventListener(null)
        if (!initialized) {
            super.stop()
            return
        }
        val player = mediaPlayer
        coroutineScope.launch(Dispatchers.IO) {
            player?.let { if (!it.isReleased) it.stop() }
        }
        super.stop()
    }

    override fun seekTo(position: Long) {
        if (!initialized) return
        clearAheadSubtitleState()
        lastPlaybackPositionMs = position.coerceAtLeast(0L)
        if (aheadRunning) aheadCoordinator.seekTo(vlcPlaybackPositionUs(position))
        mediaPlayer?.let { if (!it.isReleased) it.setTime(position) }
    }
    
    override fun setVolume(volume: Float) {
        // 初始化完成前仅缓存，createLibVLC 后统一应用；否则初始静音(0)会被丢弃
        cachedVolume = volume.coerceIn(0f, 1f)
        if (!initialized) return
        mediaPlayer?.let {
            if (!it.isReleased)
                it.setVolume((volume.coerceIn(0f, 1f) * 100).roundToInt())
        }
    }

    override fun getVolume(): Float {
        if (!initialized) return cachedVolume
        mediaPlayer?.let {
            return if (!it.isReleased)
                it.volume.toFloat() / 100f else cachedVolume
        }
        return cachedVolume
    }

    override fun setSpeed(speed: Float) {
        if (!initialized) return
        appliedSpeed = speed
        // 内核调用不占主线程：换台时会根据设置下发 1x，内核卡住时同步调用会把 UI 拖死
        val player = mediaPlayer
        coroutineScope.launch(Dispatchers.IO) {
            player?.let {
                if (!it.isReleased) it.setRate(speed)
            }
        }
    }

    /** 读回本地记录：原实现同步读内核 rate，换台时这一读同样可能卡在主线程上 */
    override fun getSpeed(): Float {
        if (!initialized) return 1f
        return appliedSpeed
    }
    
    override fun selectVideoTrack(track: Metadata.Video?) {
        if (!initialized) return
        mediaPlayer?.let {
            if (isVLC4) {
                // it.unselectTrackType(IMedia.Track.Type.Video)
                // if (track?.index != null && track.index >= 0 && track.index < trackIDStringList.size) {
                //     it.selectTrack(trackIDStringList[track.index])
                // }
            }else{
                it.setVideoTrack(track?.index ?: videoTrackDisabledID ?: -1)
            }
        }
    }
    
    override fun selectAudioTrack(track: Metadata.Audio?) {
        if (!initialized) return
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { selectAudioTrack(track) }
            return
        }
        val selectedId = track?.index ?: audioTrackDisabledID ?: -1
        mediaPlayer?.let {
            if (!isVLC4) it.setAudioTrack(selectedId)
        }
        audioTrack = selectedId
        val selectedIdentity = track?.index?.let { trackId ->
            // A non-null user selection is a reliable real-track observation even if
            // metadata refresh has not populated metadata.audioTracks yet.
            VlcAudioTrackIdentity(trackId.toString(), track.language)
        }
        audioSelectionExplicitlyDisabled = track == null
        val action = reconcileVlcAudioSelection(
            aheadRunning = aheadRunning,
            sourceAheadEligible = sourceAheadEligible,
            audioSelectionExplicitlyDisabled = audioSelectionExplicitlyDisabled,
            previousIdentity = selectedAudioIdentity,
            newIdentity = selectedIdentity,
        )
        if (audioSelectionExplicitlyDisabled && resumeAheadOnPlay) {
            resumeAheadOnPlay = false
            resumeAheadSource = null
        }
        applyAudioReconcileAction(action, selectedIdentity)
    }

    /**
     * Applies the [VlcAudioReconcileAction] returned by [reconcileVlcAudioSelection].
     * Package-internal so it can be unit-tested indirectly through the reconcile helper.
     */
    private fun applyAudioReconcileAction(
        action: VlcAudioReconcileAction,
        newIdentity: VlcAudioTrackIdentity?,
    ) {
        when (action) {
            VlcAudioReconcileAction.KEEP -> {
                if (newIdentity != null) selectedAudioIdentity = newIdentity
            }
            VlcAudioReconcileAction.UPDATE_CURRENT_GENERATION -> {
                selectedAudioIdentity = newIdentity
                clearAheadSubtitleState()
                aheadCoordinator.updateSelectedAudio(
                    newIdentity?.toObservation(latestAheadGeneration.value),
                )
            }
            VlcAudioReconcileAction.STOP_FOR_DISABLED_AUDIO -> {
                // Explicit disabled audio: stop ahead, clear app cues.
                // Do NOT call selector with null (that would pick a default rendition).
                selectedAudioIdentity = null
                aheadCoordinator.stop()
                clearAheadSubtitleState()
                aheadRunning = false
                resumeAheadOnPlay = false
                resumeAheadSource = null
            }
            VlcAudioReconcileAction.START_FOR_REENABLED_AUDIO -> {
                val source = activeAheadSource
                if (source == null) {
                    selectedAudioIdentity = newIdentity
                    return
                }
                selectedAudioIdentity = newIdentity
                clearAheadSubtitleState()
                aheadCoordinator.start(source)
                aheadRunning = true
                // Clear resume intent: pipeline already started directly.
                resumeAheadOnPlay = false
                resumeAheadSource = null
            }
        }
    }
    
    override fun selectSubtitleTrack(track: Metadata.Subtitle?) {
        if (!initialized) return
        mediaPlayer?.let {
            if (isVLC4) {
                // it.unselectTrackType(IMedia.Track.Type.Text)
                // if (track?.index != null && track.index >= 0 && track.index < trackIDStringList.size) {
                //     it.selectTrack(trackIDStringList[track.index])
                // }
            }else{
                it.setSpuTrack(track?.index ?: subtitleTrackDisabledID ?: -1)
                // if (track?.index != null)
                //     subtitleTrack = track.index
                // else
                //     subtitleTrack = subtitleTrackDisabledID
                // line?.let { line ->
                //     prepare(line)
                // }
            }
        }
    }

    private fun setVideoView(): Boolean {
        val surfaceView = currentSurfaceView
        val textureView = currentTextureView
        val rawSurface = rawVideoSurface
        val subSurfaceView = subtitleSurfaceView
        val subTextureView = subtitleTextureView

        // 视频Surface必须有效
        val hasVideoSurface = when {
            rawSurface?.isValid == true -> true
            surfaceView != null && surfaceView.getHolder().getSurface().isValid() -> true
            textureView != null -> true
            else -> false
        }
        if (!hasVideoSurface) return false

        // 字幕Surface可选，不阻止视频绑定
        val hasSubtitlesSurface = when {
            subSurfaceView != null && subSurfaceView.getHolder().getSurface().isValid() -> true
            subTextureView != null -> true
            else -> false
        }

        mediaPlayer?.let { player ->
            coroutineScope.launch(Dispatchers.Main) {
                // detachViews() 会把 AWindow 内部的 surface helper 置空，
                // 后续 attachViews() 若拿不到 video view 会抛 IllegalStateException。
                // 后台/前台切换会显著提高走到这条路径的频率，故整体兜底。
                try {
                    if (player.getVLCVout().areViewsAttached()) {
                        player.getVLCVout().detachViews()
                    }
                    if (hasSubtitlesSurface) {
                        if (subSurfaceView != null) {
                            player.getVLCVout().setSubtitlesView(subSurfaceView)
                        } else {
                            player.getVLCVout().setSubtitlesView(subTextureView)
                        }
                    }
                    if (rawSurface != null) {
                        player.getVLCVout().setVideoSurface(rawSurface, null)
                    } else if (surfaceView != null) {
                        player.getVLCVout().setVideoView(surfaceView)
                    } else {
                        player.getVLCVout().setVideoView(textureView)
                    }
                    player.getVLCVout().let { vlcVout ->
                        vlcVout.removeCallback(this@VLCVideoPlayer)
                        vlcVout.addCallback(this@VLCVideoPlayer)
                        vlcVout.attachViews(this@VLCVideoPlayer)
                    }
                } catch (e: Exception) {
                    logger.e("attachViews error", e)
                }
            }
            return true
        }
        return false
    }

    override fun onSurfacesCreated(vlcVout: IVLCVout) {
        // 设置视频输出表面创建完成
        val view: View? = currentSurfaceView ?: currentTextureView
        if (view == null) {
            mediaPlayer?.let { player ->
                val width = rawVideoSurfaceWidth
                val height = rawVideoSurfaceHeight
                coroutineScope.launch(Dispatchers.IO) {
                    if (width > 0 && height > 0) {
                        player.getVLCVout().setWindowSize(width, height)
                        player.setAspectRatio("$width:$height")
                    }
                    if (!isVLC4) {
                        player.setScale(0f)
                    }
                    player.setVideoTrackEnabled(true)
                    setPlay()
                }
            }
            return
        }
        view.post {
            mediaPlayer?.let { player ->
                val width = view.width
                val height = view.height
                view.addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
                    override fun onLayoutChange(v: View, left: Int, top: Int, right: Int, bottom: Int,
                                                oldLeft: Int, oldTop: Int, oldRight: Int, oldBottom: Int) {
                        val newWidth = right - left
                        val newHeight = bottom - top
                        val oldWidth = oldRight - oldLeft
                        val oldHeight = oldBottom - oldTop
                        if (newWidth == 0 || newHeight == 0) return
                        if (newWidth == oldWidth && newHeight == oldHeight) return

                        // 设置VLC播放器的宽高参数
                        mediaPlayer?.let { player ->
                            coroutineScope.launch(Dispatchers.IO) {
                                player.getVLCVout().setWindowSize(newWidth, newHeight)
                                player.setAspectRatio("$newWidth:$newHeight")
                            }
                        }
                    }
                })
                coroutineScope.launch(Dispatchers.IO) {
                    player.getVLCVout().setWindowSize(width, height)
                    player.setAspectRatio("$width:$height")
                    if (!isVLC4) {
                        player.setScale(0f)
                    }
                    player.setVideoTrackEnabled(true)
                    setPlay()
                }
            }
        }
    }
    override fun onSurfacesDestroyed(vlcVout: IVLCVout) {
        vlcVout.removeCallback(this)
    }
    
    override fun setVideoSurfaceView(surfaceView: SurfaceView) {
        rawVideoSurface = null
        rawVideoSurfaceWidth = 0
        rawVideoSurfaceHeight = 0
        currentSurfaceView = surfaceView
        currentTextureView = null
        processSurfaceView(surfaceView)
    }
    
    override fun setVideoTextureView(textureView: TextureView) {
        rawVideoSurface = null
        rawVideoSurfaceWidth = 0
        rawVideoSurfaceHeight = 0
        currentTextureView = textureView
        currentSurfaceView = null
        processTextureView(textureView)
    }

    override fun setVideoSurface(surface: Surface?) {
        currentSurfaceView = null
        currentTextureView = null
        rawVideoSurface = surface
        if (surface == null) {
            mediaPlayer?.let { player ->
                if (player.getVLCVout().areViewsAttached()) {
                    player.getVLCVout().detachViews()
                }
            }
        } else {
            setVideoView()
        }
    }

    override fun setVideoSurfaceSize(width: Int, height: Int) {
        rawVideoSurfaceWidth = width
        rawVideoSurfaceHeight = height
        if (rawVideoSurface == null || width <= 0 || height <= 0) return
        mediaPlayer?.let { player ->
            coroutineScope.launch(Dispatchers.IO) {
                if (player.getVLCVout().areViewsAttached()) {
                    player.getVLCVout().setWindowSize(width, height)
                    player.setAspectRatio("$width:$height")
                }
            }
        }
    }

    fun processSurfaceView(surfaceView: SurfaceView) {
        surfaceView.getHolder().addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                setVideoView()
            }

            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}

            override fun surfaceDestroyed(holder: SurfaceHolder) {
                mediaPlayer?.let { player ->
                    if (player.getVLCVout().areViewsAttached()) {
                        player.getVLCVout().detachViews()
                    }
                }
            }
        })

        if (surfaceView.getHolder().getSurface().isValid()) {
            setVideoView()
        }
    }

    fun processTextureView(textureView: TextureView) {
        // if(textureView.isAvailable()) {
        //     setVideoView()
        //     return
        // }
        // textureView.setSurfaceTextureListener(object : TextureView.SurfaceTextureListener {
        //     override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        //         setVideoView()
        //     }
        //     override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) { }
        //     override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        //         return true
        //     }
        //     override fun onSurfaceTextureUpdated(surface: SurfaceTexture) { }
        // })
        setVideoView()
    }

    override fun setSubtitleSurfaceView(surfaceView: SurfaceView) {
        subtitleSurfaceView = surfaceView
        subtitleTextureView = null
        processSurfaceView(surfaceView)
    }

    override fun setSubtitleTextureView(textureView: TextureView) {
        subtitleTextureView = textureView
        subtitleSurfaceView = null
        processTextureView(textureView)
    }
    
    override fun setSurfaceFrameRate(frameRate: Float) {
        applySurfaceFrameRate(
            rawVideoSurface ?: currentSurfaceView?.getHolder()?.getSurface(),
            frameRate,
        )
    }

    override fun reattachSurface() {
        setVideoView()
    }

    fun setViewSize(width: Int, height: Int) {
        if(width > 0 && height > 0){
            mediaPlayer?.let {
                it.setAspectRatio("$width:$height")
                it.getVLCVout().setWindowSize(width, height)
            }
        }
    }

    override fun onNewVideoLayout(vlcVout: IVLCVout, width: Int, height: Int, visibleWidth: Int, visibleHeight: Int, sarNum: Int, sarDen: Int) {
        val view: View = (currentSurfaceView ?: currentTextureView)?: return
        view.post {
            val displayW = view.getWidth()
            val displayH = view.getHeight()

            // sanity check
            if (displayW * displayH == 0) {
                logger.w("Invalid display size $displayW x $displayH")
                setViewSize(-1, -1)
                return@post
            }

            if (width == 0 || height == 0) {
                setViewSize(-1, -1)
                return@post
            }

            // compute the aspect ratio
            var dw = displayW.toDouble()
            var dh = displayH.toDouble()
            val ar = if (sarDen == sarNum) {
                /* No indication about the density, assuming 1:1 */
                visibleWidth.toDouble() / visibleHeight.toDouble()
            } else {
                /* Use the specified aspect ratio */
                val vw = visibleWidth * sarNum.toDouble() / sarDen
                vw / visibleHeight
            }

            // compute the display aspect ratio
            val dar = dw / dh
            if (dar < ar)
                dh = dw / ar
            else
                dw = dh * ar

            setViewSize(floor(dw).toInt(), floor(dh).toInt())
        }
    }
    
    override fun release() {
        aheadCoordinator.close()
        streamStatsMeter?.stop()
        streamStatsMeter = null
        sourceOwnershipToken.incrementAndGet()
        activeNativeSourceToken.set(Long.MIN_VALUE)
        prepareJob?.cancel()
        prepareJob = null
        mediaPlayer?.setEventListener(null)
        sourceAheadEligible = false
        aheadRunning = false
        resumeAheadOnPlay = false
        resumeAheadSource = null
        activeAheadSource = null
        selectedAudioIdentity = null
        // Detach VLC's own app cue listener before super.release() so it is removed
        // individually (idempotent). super.release() clears the remaining global listeners.
        detachAppCueListener()
        stopAheadPipeline()
        componentReadyRetryJob?.cancel()
        componentReadyRetryJob = null
        subtitleStyleRebuildJob?.cancel()
        subtitleStyleRebuildJob = null
        subtitleStyleWatchJob?.cancel()
        subtitleStyleWatchJob = null
        initJob?.cancel()
        initJob = null
        initialized = false
        super.release()
        libVLC?.let { VlcErrorDialogRegistry.release(it) }
        val player = mediaPlayer
        val vlc = libVLC
        mediaPlayer = null
        libVLC = null
        rawVideoSurface = null
        rawVideoSurfaceWidth = 0
        rawVideoSurfaceHeight = 0

        try {
            player?.setEventListener(null)
            player?.getVLCVout()?.detachViews()
        } catch (e: Exception) {
            logger.e("detachViews error", e)
        }

        // Use a new scope to ensure release runs even if the parent scope is cancelled
        CoroutineScope(Dispatchers.IO).launch {
            try {
                player?.let {
                    if (!it.isReleased) {
                        it.stop()
                        it.release()
                    }
                }
                vlc?.let {
                    if (!it.isReleased) {
                        it.release()
                    }
                }
            } catch (e: Exception) {
                logger.e("release error", e)
            }
        }
    }

    private fun stopAheadForTerminalPlayback() {
        aheadCoordinator.stop()
        sourceAheadEligible = false
        aheadRunning = false
        activeAheadSource = null
        resumeAheadOnPlay = false
        resumeAheadSource = null
        stopAheadPipeline()
        asrUseGatedDisplay = false
        clearAheadSubtitleState()
    }

    private fun handleTerminalPlayback(
        sourceToken: Long,
        terminalEvent: VlcTerminalPlaybackEvent,
        errorCode: Int? = null,
    ) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { handleTerminalPlayback(sourceToken, terminalEvent, errorCode) }
            return
        }
        if (!acceptsVlcSourceEvent(sourceToken, sourceOwnershipToken.get()) ||
            sourceToken != activeNativeSourceToken.get()
        ) return

        val policy = vlcTerminalPlaybackPolicy(terminalEvent)
        if (policy.stopAhead) stopAheadForTerminalPlayback()
        triggerBuffering(false)
        triggerIsPlayingChanged(false)
        if (policy.notifyPlaybackEnded) {
            triggerPlaybackEnded()
        }
        if (policy.notifyPlaybackError) {
            triggerError(
                PlaybackException(
                    "VLC_ERROR_ENCOUNTERED_ERROR",
                    checkNotNull(errorCode),
                    sanitizePlaybackErrorDetail(
                        vlcErrorDetail(VlcErrorDialogRegistry.title, VlcErrorDialogRegistry.text),
                    ),
                )
            )
        }
    }

    private fun onEvent(sourceToken: Long, event: MediaPlayer.Event?) {
        if (event == null || !acceptsVlcSourceEvent(sourceToken, sourceOwnershipToken.get()) ||
            sourceToken != activeNativeSourceToken.get()
        ) return
        val activeToken = sourceToken
        when (event.type) {
            MediaPlayer.Event.MediaChanged -> {
                updateMetadata(activeToken)
            }
            MediaPlayer.Event.Opening -> {
                triggerBuffering(true)
            }
            MediaPlayer.Event.Buffering -> {
                if (event.getBuffering() < 100f) {
                    triggerBuffering(true)
                } else {
                    triggerBuffering(false)
                }
            }
            MediaPlayer.Event.Playing -> {
                triggerReady()
                triggerIsPlayingChanged(true)
                triggerBuffering(false)
            }
            MediaPlayer.Event.Paused -> {
                triggerBuffering(false)
                triggerIsPlayingChanged(false)
            }
            MediaPlayer.Event.Stopped -> {
                triggerBuffering(false)
                triggerIsPlayingChanged(false)
            }
            MediaPlayer.Event.EndReached -> {
                handleTerminalPlayback(activeToken, VlcTerminalPlaybackEvent.END_REACHED)
            }
            MediaPlayer.Event.EncounteredError -> {
                handleTerminalPlayback(
                    sourceToken = activeToken,
                    terminalEvent = VlcTerminalPlaybackEvent.ENCOUNTERED_ERROR,
                    errorCode = event.type,
                )
            }
            MediaPlayer.Event.TimeChanged -> {
                lastPlaybackPositionMs = event.getTimeChanged().coerceAtLeast(0L)
                triggerCurrentPosition(lastPlaybackPositionMs)
            }
            MediaPlayer.Event.PositionChanged -> {

            }
            MediaPlayer.Event.SeekableChanged -> {
                
            }
            MediaPlayer.Event.PausableChanged -> {
                
            }
            MediaPlayer.Event.LengthChanged -> {
                triggerDuration(event.getLengthChanged())
            }
            MediaPlayer.Event.Vout -> {
            }
            MediaPlayer.Event.ESAdded -> {
                updateMetadata(activeToken)
            }
            MediaPlayer.Event.ESDeleted -> {
                updateMetadata(activeToken)
            }
            MediaPlayer.Event.ESSelected -> {
                updateMetadata(activeToken)
            }
            MediaPlayer.Event.RecordChanged -> {
                
            }
        }
    }
}
