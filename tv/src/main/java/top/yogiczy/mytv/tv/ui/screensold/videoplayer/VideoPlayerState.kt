package top.yogiczy.mytv.tv.ui.screensold.videoplayer

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.core.net.toUri
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.TextureView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import top.yogiczy.mytv.core.data.entities.channel.ChannelLine
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.IjkVideoPlayer
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.Media3VideoPlayer
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.VLCVideoPlayer
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.NativeComponent
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.NeuralVideoVodPreprocessor
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.VideoPlayer
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.WebViewVideoPlayer
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.WindowDisplayModeRequester
import top.yogiczy.mytv.tv.ui.utils.Configs

@Stable
class VideoPlayerState(
    val instance: VideoPlayer,
    private var defaultDisplayModeProvider: () -> VideoPlayerDisplayMode = { VideoPlayerDisplayMode.ORIGINAL },
    private val preparationScope: CoroutineScope = CoroutineScope(Dispatchers.Main.immediate),
) {
    /** 显示模式 */
    var displayMode by mutableStateOf(defaultDisplayModeProvider())

    /** 视频宽高比 */
    var aspectRatio by mutableFloatStateOf(16f / 9f)

    /** 错误 */
    var error by mutableStateOf<String?>(null)

    /** 未就绪的原生组件 */
    var componentNotReady by mutableStateOf<NativeComponent?>(null)

    /** 正在缓冲 */
    var isBuffering by mutableStateOf(false)

    /** 正在播放 */
    var isPlaying by mutableStateOf(false)

    /** 用户是否主动暂停；仅显式播放或换源时清除。 */
    var userPaused by mutableStateOf(false)
        private set

    /** 总时长 */
    var duration by mutableLongStateOf(0L)

    /** 当前播放位置 */
    var currentPosition by mutableLongStateOf(0L)

    /** 当前音量 */
    private var _volume by mutableFloatStateOf(1f)
    var volume: Float
        get() = _volume
        set(value) {
            _volume = value
            instance.setVolume(value)
        }
    
    var currentSpeed by mutableFloatStateOf(1f)
    /** 元数据 */
    var metadata by mutableStateOf(VideoPlayer.Metadata())

    /** 当前线路的轨道记忆 key（线路 URL）；null 表示不记忆 */
    private var trackMemoryKey: String? = null

    /** prepare 时载入的待召回记忆 */
    private var pendingTrackRecall: TrackSelectionMemoryStore.Entry? = null

    /** 各轨道类型本轮是否已尝试召回，避免重复下发 */
    private var recallVideoDone = false
    private var recallAudioDone = false
    private var recallSubtitleDone = false
    private var neuralVodPreparationJob: Job? = null
    private var preparationGeneration = 0L

    fun prepare(line: ChannelLine, isReplay: Boolean = false, replayWindowMs: Long = 0L) {
        neuralVodPreparationJob?.cancel()
        neuralVodPreparationJob = null
        val currentGeneration = ++preparationGeneration
        userPaused = false
        (instance as? IjkVideoPlayer)?.setReplayPlayback(isReplay, replayWindowMs)
        error = null
        componentNotReady = null
        metadata = VideoPlayer.Metadata()
        trackMemoryKey = line.url.takeIf { it.isNotBlank() }
        pendingTrackRecall = trackMemoryKey?.let { TrackSelectionMemoryStore.get(it) }
        recallVideoDone = false
        recallAudioDone = false
        recallSubtitleDone = false

        val selectedSuperResolution = Configs.videoPlayerSuperResolutionMode
        val selectedFrameInterpolation = Configs.videoPlayerFrameInterpolationMode
        val source = if (
            selectedSuperResolution == Configs.VideoPlayerSuperResolutionMode.REAL_ESRGAN ||
            selectedFrameInterpolation == Configs.VideoPlayerFrameInterpolationMode.RIFE
        ) {
            NeuralVideoVodPreprocessor.directVodSource(line, isReplay)
        } else {
            null
        }
        if (source == null) {
            instance.prepare(line)
            return
        }

        // Neural models are deliberately a VOD path. Live HLS/DASH and lines carrying request
        // headers are rejected by directVodSource, so ordinary channel switching remains instant.
        isBuffering = true
        neuralVodPreparationJob = preparationScope.launch {
            val cachedOutput = NeuralVideoVodPreprocessor.cacheFile(
                source,
                selectedSuperResolution,
                selectedFrameInterpolation,
            )
            val processedOutput = if (cachedOutput.isFile && cachedOutput.length() > 0L) {
                cachedOutput
            } else {
                NeuralVideoVodPreprocessor.preprocess(
                    context = top.yogiczy.mytv.core.data.utils.Globals.context,
                    source = source,
                    output = cachedOutput,
                    superResolution = selectedSuperResolution,
                    frameInterpolation = selectedFrameInterpolation,
                )
            }
            if (!isActive || currentGeneration != preparationGeneration) return@launch
            instance.prepare(
                processedOutput?.let { output ->
                    line.copy(url = output.toUri().toString(), proceedUrl = null)
                } ?: line,
            )
        }
    }

    fun play() {
        userPaused = false
        instance.play()
    }

    fun pause() {
        userPaused = true
        instance.pause()
    }

    internal fun pauseForLifecycle() {
        instance.pause()
    }

    fun seekTo(position: Long) {
        instance.seekTo(position)
    }

    fun stop() {
        instance.stop()
    }

    fun selectVideoTrack(track: VideoPlayer.Metadata.Video?) {
        instance.selectVideoTrack(track)
        trackMemoryKey?.let { TrackSelectionMemoryStore.putVideo(it, track) }
    }

    fun selectAudioTrack(track: VideoPlayer.Metadata.Audio?) {
        instance.selectAudioTrack(track)
        trackMemoryKey?.let { TrackSelectionMemoryStore.putAudio(it, track) }
    }

    fun selectSubtitleTrack(track: VideoPlayer.Metadata.Subtitle?) {
        instance.selectSubtitleTrack(track)
        trackMemoryKey?.let { TrackSelectionMemoryStore.putSubtitle(it, track) }
    }

    fun setVideoView(surfaceView: SurfaceView) {
        clearVideoEnhancementView()
        // 清理旧callback
        surfaceHolderCallback?.let { cb ->
            cachedSurfaceView?.holder?.removeCallback(cb)
        }
        cachedSurfaceView = surfaceView
        instance.setVideoSurfaceView(surfaceView)

        // 注册SurfaceHolder.Callback，Surface重建时自动重新绑定播放器
        val cb = object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                instance.reattachSurface()
            }
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}
            override fun surfaceDestroyed(holder: SurfaceHolder) {}
        }
        surfaceView.holder.addCallback(cb)
        surfaceHolderCallback = cb
    }

    fun setVideoView(textureView: TextureView) {
        clearVideoEnhancementView()
        surfaceHolderCallback?.let { cb ->
            cachedSurfaceView?.holder?.removeCallback(cb)
        }
        cachedSurfaceView = null
        surfaceHolderCallback = null
        instance.setVideoTextureView(textureView)
    }

    fun setVideoEnhancementView(view: VideoEnhancementSurfaceView) {
        if (cachedEnhancementView !== view) {
            clearVideoEnhancementView()
            cachedEnhancementView = view
            view.setInputSurfaceListener { surface ->
                view.post {
                    if (cachedEnhancementView === view) {
                        instance.setVideoSurface(surface)
                    }
                }
            }
            view.setOutputSizeListener { width, height ->
                view.post {
                    if (cachedEnhancementView === view) {
                        instance.setVideoSurfaceSize(width, height)
                    }
                }
            }
        }
        view.setEnhancementModes(
            superResolution = Configs.videoPlayerSuperResolutionMode,
            frameInterpolation = Configs.videoPlayerFrameInterpolationMode,
        )
        view.setVideoSize(videoWidth, videoHeight)
    }

    fun setSubtitleView(surfaceView: SurfaceView) {
        subtitleHolderCallback?.let { cb ->
            cachedSubtitleSurfaceView?.holder?.removeCallback(cb)
        }
        cachedSubtitleSurfaceView = surfaceView
        instance.setSubtitleSurfaceView(surfaceView)

        val cb = object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                instance.reattachSurface()
            }
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}
            override fun surfaceDestroyed(holder: SurfaceHolder) {}
        }
        surfaceView.holder.addCallback(cb)
        subtitleHolderCallback = cb
    }

    fun setSubtitleView(textureView: TextureView) {
        cachedSubtitleSurfaceView = null
        subtitleHolderCallback = null
        instance.setSubtitleTextureView(textureView)
    }

    fun reattachSurface() {
        instance.reattachSurface()
    }

    fun setSpeed(speed: Float) {
        instance.setSpeed(speed)
        currentSpeed = getSpeed()
    }

    fun getSpeed(): Float {
        return instance.getSpeed()
    }
    var isInitialized = false
        private set

    private var cachedSurfaceView: SurfaceView? = null
    private var surfaceHolderCallback: SurfaceHolder.Callback? = null
    private var cachedEnhancementView: VideoEnhancementSurfaceView? = null
    private var cachedSubtitleSurfaceView: SurfaceView? = null
    private var subtitleHolderCallback: SurfaceHolder.Callback? = null
    private var videoWidth = 0
    private var videoHeight = 0

    private val onInitedListeners = mutableListOf<(VideoPlayerState) -> Unit>()
    private val onReadyListeners = mutableListOf<() -> Unit>()
    private val onErrorListeners = mutableListOf<() -> Unit>()
    private val onInterruptListeners = mutableListOf<() -> Unit>()
    private val onPlaybackEndedListeners = mutableListOf<() -> Unit>()
    private val onIsBufferingListeners = mutableListOf<(Boolean) -> Unit>()
    private val onFallbackToWebViewListeners = mutableListOf<(String) -> Unit>()

    fun onInited(listener: (VideoPlayerState) -> Unit) {
        onInitedListeners.add(listener)
        if (isInitialized) {
            listener.invoke(this)
        }
    }

    fun onReady(listener: () -> Unit) {
        onReadyListeners.add(listener)
    }

    fun onError(listener: () -> Unit) {
        onErrorListeners.add(listener)
    }

    fun onInterrupt(listener: () -> Unit) {
        onInterruptListeners.add(listener)
    }

    fun onPlaybackEnded(listener: () -> Unit) {
        onPlaybackEndedListeners.add(listener)
    }

    fun onFallbackToWebView(listener: (url: String) -> Unit) {
        onFallbackToWebViewListeners.add(listener)
    }

    fun onIsBuffering(listener: (Boolean) -> Unit) {
        onIsBufferingListeners.add(listener)
    }

    fun triggerError(error: String) {
        this.error = error
        this.componentNotReady = null
        onErrorListeners.forEach { it.invoke() }
    }

    fun triggerComponentNotReady(component: NativeComponent) {
        this.error = "${VideoPlayer.PlaybackException.COMPONENT_NOT_READY.errorCodeName}(${VideoPlayer.PlaybackException.COMPONENT_NOT_READY.errorCode})"
        this.componentNotReady = component
    }

    fun triggerInit(){
        this.error = null
    }

    fun initialize() {
        instance.initialize()
        instance.onResolution { width, height ->
            if (width > 0 && height > 0) {
                videoWidth = width
                videoHeight = height
                aspectRatio = width.toFloat() / height
                cachedEnhancementView?.setVideoSize(width, height)
            }
        }
        instance.onError { ex ->
            if (ex?.errorCode == VideoPlayer.PlaybackException.COMPONENT_NOT_READY.errorCode) {
                val component = when (instance) {
                    is VLCVideoPlayer -> NativeComponent.VLC
                    is IjkVideoPlayer -> NativeComponent.IJK
                    else -> null
                }
                if (component != null) {
                    error = "${ex.errorCodeName}(${ex.errorCode})"
                    componentNotReady = component
                }
            } else {
                error = ex?.let { "${it.errorCodeName}(${it.errorCode})" }
                    ?.apply { onErrorListeners.forEach { it.invoke() } }
                componentNotReady = null
            }
        }
        instance.onReady {
            onReadyListeners.forEach { it.invoke() }
            error = null
            componentNotReady = null
            displayMode = defaultDisplayModeProvider()
        }
        instance.onBuffering {
            isBuffering = it
            if (it) error = null
            onIsBufferingListeners.forEach { cb -> cb(isBuffering) }
        }
        instance.onPrepared { }
        instance.onIsPlayingChanged { isPlaying = it }
        instance.onDurationChanged { duration = it }
        instance.onCurrentPositionChanged { currentPosition = it }
        instance.onMetadata {
            metadata = it
            applyTrackRecall(it)
        }
        instance.onInterrupt { onInterruptListeners.forEach { it.invoke() } }
        instance.onPlaybackEnded { onPlaybackEndedListeners.forEach { it.invoke() } }
        instance.onFallbackToWebView { url -> onFallbackToWebViewListeners.forEach { it.invoke(url) } }
        setSpeed(1f)
        isInitialized = true
        onInitedListeners.forEach { it.invoke(this) }
    }

    /**
     * 轨道召回：在轨道列表就绪后，按稳定描述字段匹配出用户上次手动选择的轨道并下发。
     * 每个轨道类型每次 prepare 只尝试一次；直接调用 [instance] 的选择接口（绕过 state
     * 包装）以免把召回当作新的手动设置再次写入记忆。
     */
    private fun applyTrackRecall(md: VideoPlayer.Metadata) {
        val recall = pendingTrackRecall ?: return
        if (!recallVideoDone && recall.video != null && md.videoTracks.isNotEmpty()) {
            val want = recall.video.toMetadata()
            md.videoTracks.firstOrNull { it == want }?.takeIf { it.isSelected != true }
                ?.let { instance.selectVideoTrack(it) }
            recallVideoDone = true
        }
        if (!recallAudioDone && recall.audio != null && md.audioTracks.isNotEmpty()) {
            val want = recall.audio.toMetadata()
            md.audioTracks.firstOrNull { it == want }?.takeIf { it.isSelected != true }
                ?.let { instance.selectAudioTrack(it) }
            recallAudioDone = true
        }
        if (!recallSubtitleDone && recall.subtitle != null && md.subtitleTracks.isNotEmpty()) {
            val want = recall.subtitle.toMetadata()
            md.subtitleTracks.firstOrNull { it == want }?.takeIf { it.isSelected != true }
                ?.let { instance.selectSubtitleTrack(it) }
            recallSubtitleDone = true
        }
    }

    fun release() {
        neuralVodPreparationJob?.cancel()
        neuralVodPreparationJob = null
        clearVideoEnhancementView()
        surfaceHolderCallback?.let { cachedSurfaceView?.holder?.removeCallback(it) }
        subtitleHolderCallback?.let { cachedSubtitleSurfaceView?.holder?.removeCallback(it) }
        cachedSurfaceView = null
        surfaceHolderCallback = null
        videoWidth = 0
        videoHeight = 0
        cachedSubtitleSurfaceView = null
        subtitleHolderCallback = null

        isInitialized = false
        onInitedListeners.clear()
        onReadyListeners.clear()
        onErrorListeners.clear()
        onInterruptListeners.clear()
        onPlaybackEndedListeners.clear()
        onIsBufferingListeners.clear()
        onFallbackToWebViewListeners.clear()
        instance.release()
    }

    private fun clearVideoEnhancementView() {
        val view = cachedEnhancementView ?: return
        view.setInputSurfaceListener(null)
        view.setOutputSizeListener(null)
        cachedEnhancementView = null
        instance.setVideoSurface(null)
    }
}

@Composable
fun rememberVideoPlayerState(
    hybridTypeProvider: () -> ChannelLine.HybridType = { ChannelLine.HybridType.None },
): VideoPlayerState {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()

    val hybridType = hybridTypeProvider()
    val videoPlayerCore = Configs.videoPlayerCore
    val globalVideoPlayerCore = Configs.globalVideoPlayerCore
    val forceSoftDecode = Configs.videoPlayerForceSoftDecode
    val superResolutionMode = Configs.videoPlayerSuperResolutionMode
    val frameInterpolationMode = Configs.videoPlayerFrameInterpolationMode
    val defaultDisplayMode by rememberUpdatedState(Configs.videoPlayerDisplayMode)
    val state = remember(
        videoPlayerCore,
        globalVideoPlayerCore,
        forceSoftDecode,
        superResolutionMode,
        frameInterpolationMode,
        hybridType,
    ) {
        val player = if (hybridType == ChannelLine.HybridType.WebView) {
            WebViewVideoPlayer(coroutineScope)
        } else {
            when (videoPlayerCore) {
                Configs.VideoPlayerCore.MEDIA3 -> Media3VideoPlayer(context, coroutineScope)
                Configs.VideoPlayerCore.IJK -> IjkVideoPlayer(context, coroutineScope)
                Configs.VideoPlayerCore.VLC -> VLCVideoPlayer(context, coroutineScope)
            }
        }
        player.setDisplayModeRequester(
            WindowDisplayModeRequester { context.findActivity()?.window }
        )

        VideoPlayerState(
            player,
            { defaultDisplayMode },
            preparationScope = coroutineScope,
        )
    }

    DisposableEffect(
        videoPlayerCore,
        globalVideoPlayerCore,
        forceSoftDecode,
        superResolutionMode,
        frameInterpolationMode,
        hybridType,
    ) {
        state.initialize()
        onDispose { state.release() }
    }

    DisposableEffect(
        lifecycleOwner,
        videoPlayerCore,
        globalVideoPlayerCore,
        forceSoftDecode,
        superResolutionMode,
        frameInterpolationMode,
        hybridType,
    ) {
        // 后台播放期间被关掉的视频轨，回前台时原样恢复；null 表示未关轨
        var suspendedVideoTrack: VideoPlayer.Metadata.Video? = null

        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                state.reattachSurface()
                suspendedVideoTrack?.let { track ->
                    suspendedVideoTrack = null
                    // 直接走 instance，避免把轨道变更写进 TrackSelectionMemoryStore
                    state.instance.selectVideoTrack(track)
                }
                if (shouldResumeAfterLifecycle(state.userPaused)) state.instance.play()
            }
            else if (event == Lifecycle.Event.ON_STOP) {
                if (Configs.appBackgroundPlayEnable && state.isPlaying) {
                    // 仅 Media3 需要显式关轨；IJK/VLC 在 Surface 销毁时由各自内核自动停止视频解码
                    // （IJK 硬解换 dummy codec，libVLC 自行 setVideoTrackEnabled(false)），
                    // 且 IJK 恢复视频轨会触发 seek，直播源上必然重缓冲，故不碰。
                    // 只在拿得到视频轨（可原样恢复）时才关，避免回前台后画面恢复不了。
                    val videoTrack = state.metadata.video
                    if (state.instance is Media3VideoPlayer && videoTrack?.index != null) {
                        suspendedVideoTrack = videoTrack
                        state.instance.selectVideoTrack(null)
                    }
                } else if (!Configs.appPipEnable) {
                    state.pauseForLifecycle()
                }
            }
        }

        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    return state
}

internal fun shouldResumeAfterLifecycle(userPaused: Boolean): Boolean = !userPaused

enum class VideoPlayerDisplayMode(val value: Int, val label: String) {
    /** 原始 */
    ORIGINAL(0, "原始"),

    /** 填充 */
    FILL(1, "填充"),

    /** 裁剪 */
    CROP(2, "裁剪"),

    /** 4:3 */
    FOUR_THREE(3, "4:3"),

    /** 16:9 */
    SIXTEEN_NINE(4, "16:9"),

    /** 2.35:1 */
    WIDE(5, "2.35:1");

    companion object {
        fun fromValue(value: Int): VideoPlayerDisplayMode {
            return entries.firstOrNull { it.value == value } ?: ORIGINAL
        }
    }
}

private fun Context.findActivity(): Activity? {
    var ctx: Context? = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

enum class VideoPlayerSeekToMode(val value: Int, val label: String) {
    /** 重载URL跳转 */
    RELOAD_URL(0, "重载URL跳转"),

    /** 播放器seekTo跳转 */
    SEEK_TO(1, "播放器seekTo跳转");

    companion object {
        fun fromValue(value: Int): VideoPlayerSeekToMode {
            return entries.firstOrNull { it.value == value } ?: RELOAD_URL
        }
    }
}
