package com.github.mytv.android.ui.screensold.videoplayer

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.SystemClock
import android.os.PowerManager
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.TextureView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import com.github.mytv.core.data.entities.channel.ChannelLine
import com.github.mytv.android.ui.screensold.videoplayer.player.FsVideoPlayer
import com.github.mytv.android.ui.screensold.videoplayer.player.IjkVideoPlayer
import com.github.mytv.android.ui.screensold.videoplayer.player.Media3VideoPlayer
import com.github.mytv.android.ui.screensold.videoplayer.player.MpvVideoPlayer
import com.github.mytv.android.ui.screensold.videoplayer.player.VLCVideoPlayer
import com.github.mytv.android.ui.screensold.videoplayer.player.NativeComponent
import com.github.mytv.android.ui.screensold.videoplayer.player.VideoPlayer
import com.github.mytv.android.ui.screensold.videoplayer.player.WebViewVideoPlayer
import com.github.mytv.android.ui.screensold.videoplayer.player.WindowDisplayModeRequester
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.core.data.utils.Constants
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Stable
class VideoPlayerState(
    val instance: VideoPlayer,
    private val coroutineScope: CoroutineScope,
    private var defaultDisplayModeProvider: () -> VideoPlayerDisplayMode = { VideoPlayerDisplayMode.ORIGINAL },
) {
    /** 显示模式 */
    var displayMode by mutableStateOf(defaultDisplayModeProvider())

    /** 视频宽高比 */
    var aspectRatio by mutableFloatStateOf(16f / 9f)

    /** 错误码，形如 NAME(code) */
    var error by mutableStateOf<String?>(null)
        private set

    /** 播放器给出的原始报错文本（如 VLC 错误对话框内容），与 [error] 同时失效 */
    var errorDetail by mutableStateOf<String?>(null)
        private set

    /** 未就绪的原生组件 */
    var componentNotReady by mutableStateOf<NativeComponent?>(null)

    /** 正在缓冲；短于 [Constants.UI_BUFFERING_INDICATOR_DELAY] 的缓冲不上屏 */
    var isBuffering by mutableStateOf(false)

    private var bufferingIndicatorJob: Job? = null

    /** 正在播放 */
    var isPlaying by mutableStateOf(false)

    /** 用户是否主动暂停；仅显式播放或换源时清除。 */
    var userPaused by mutableStateOf(false)
        private set

    /** 生命周期暂停（ON_STOP/息屏）发生时刻；恢复时据此判断落后是否过久需追回直播 */
    private var lifecyclePausedAtRealtimeMs: Long? = null

    /** 当前播放是否为回看（prepare 时传入）；回看恢复不追直播边缘 */
    private var replayPlayback = false

    /** 当前播放线路是否为网络流；本地文件恢复不追直播边缘 */
    private var networkStreamPlayback = false

    @Volatile private var foregroundPlaybackAllowed = true
    private data class PlaybackRequest(val line: ChannelLine, val isReplay: Boolean, val replayWindowMs: Long)
    private var latestPlaybackRequest: PlaybackRequest? = null
    private var prepareOnResume = false

    init {
        instance.playbackAllowed = { foregroundPlaybackAllowed }
    }

    /** 预览隐藏时停止加载并保留最新目标；重新可见后才重新准备。 */
    internal fun setForegroundPlaybackAllowed(allowed: Boolean) {
        if (foregroundPlaybackAllowed == allowed) return
        foregroundPlaybackAllowed = allowed
        if (!allowed) {
            pauseForLifecycle()
            prepareOnResume = latestPlaybackRequest != null
            instance.stop()
        }
        notifySync(SyncEvent.SUSPEND_CHANGED)
    }

    /** 融合频道两路同步要的播放事件，见 [onSyncEvent] */
    enum class SyncEvent {
        /** 开始从新的位置加载：换源起播（含同线路重试、重连），或生命周期暂停过久后追回直播边缘 */
        RESTARTED,

        /** 内核就绪（不论前台闸门是否放行） */
        READY,

        /** 缓冲开始 / 结束，不去抖（界面指示走 [onIsBuffering]，有 200ms 去抖） */
        BUFFERING_START,
        BUFFERING_END,

        /** 播放出错（同线路重试已用完） */
        ERROR,

        /** [isPlaybackSuspended] 可能变了：用户暂停 / 继续、生命周期暂停 / 恢复、回前台重新起播 */
        SUSPEND_CHANGED,
    }

    private val onSyncEventListeners = mutableListOf<(SyncEvent) -> Unit>()

    /** 融合频道两路同步：订阅播放事件（不去抖、不过滤）。监听方可能在回调里注销，分发时用副本 */
    fun onSyncEvent(listener: (SyncEvent) -> Unit) {
        onSyncEventListeners.add(listener)
    }

    fun removeOnSyncEventListener(listener: (SyncEvent) -> Unit) {
        onSyncEventListeners.remove(listener)
    }

    private fun notifySync(event: SyncEvent) {
        if (onSyncEventListeners.isEmpty()) return
        onSyncEventListeners.toList().forEach { it(event) }
    }

    /** 融合频道两路同步：被用户暂停、生命周期停住或等着回前台再起播（声音一路跟着停） */
    internal val isPlaybackSuspended: Boolean
        get() = userPaused || !foregroundPlaybackAllowed || prepareOnResume

    /** 融合频道两路同步：协调器的停走只动内核，不改用户暂停与生命周期状态；被停住时不放行 */
    internal fun syncPlay() {
        if (isPlaybackSuspended) return
        instance.play()
    }

    internal fun syncPause() {
        instance.pause()
    }

    /** 总时长 */
    var duration by mutableLongStateOf(0L)

    /** 当前播放位置 */
    var currentPosition by mutableLongStateOf(0L)

    /** 当前音量 */
    private var _volume by mutableFloatStateOf(configuredVolumeFraction())

    /** 设置里的播放器音量折算成 0~1；越界值（面板写坏）夹回区间，ExoPlayer 对负音量会直接抛异常 */
    private fun configuredVolumeFraction(): Float =
        Configs.videoPlayerVolume.coerceIn(0, 100) / 100f

    var volume: Float
        get() = _volume
        set(value) {
            _volume = value
            instance.setVolume(value)
        }

    /** 多视图静音：静音时压到 0，取消后回到设置里的播放器音量 */
    var muted: Boolean = false
        set(value) {
            field = value
            applyConfiguredVolume()
        }

    /**
     * 融合频道的画面一路：压成 0，设置里改音量也不打开（声音来自声音一路）；声音一路彻底播不出时
     * 置回 false，改用画面源原声。画面一路的内核同时关掉音频直通（直通不受音量控制，见各内核 prepare）。
     */
    var fusionMuted: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            applyConfiguredVolume()
        }

    /** 不接受 seek：融合频道一期不做时移，画面一路自己跳会和声音一路错开 */
    internal var seekLocked: Boolean = false

    /** 按设置里的播放器音量重新下发；多视图静音、融合频道画面一路期间保持 0 */
    fun applyConfiguredVolume() {
        volume = if (muted || fusionMuted) 0f else configuredVolumeFraction()
    }
    
    var currentSpeed by mutableFloatStateOf(1f)
    /** 元数据 */
    var metadata by mutableStateOf(VideoPlayer.Metadata())

    /**
     * 实测视频流码率（bps）：内核按视频轨自己的数据算（IJK/FS 取视频包队列字节/时长比，
     * Media3 取送进解码器的视频样本字节/时间戳跨度），不是网络下载速率。
     * 拿不到按轨数据（如 VLC）或未起播时为 null。
     */
    var realtimeBitrate by mutableStateOf<Int?>(null)

    /** 实测实时帧率；声明帧率缺失时回退用，未起播时为 null */
    var realtimeFrameRate by mutableStateOf<Float?>(null)

    /** 领先字幕实际领先量（毫秒）；未走领先识别时为 null */
    var asrAheadLeadMs by mutableStateOf<Long?>(null)

    /** 当前线路的轨道记忆 key（线路 URL）；null 表示不记忆 */
    private var trackMemoryKey: String? = null

    /** prepare 时载入的待召回记忆 */
    private var pendingTrackRecall: TrackSelectionMemoryStore.Entry? = null

    /** 各轨道类型本轮是否已尝试召回，避免重复下发 */
    private var recallVideoDone = false
    private var recallAudioDone = false
    private var recallSubtitleDone = false

    fun prepare(line: ChannelLine, isReplay: Boolean = false, replayWindowMs: Long = 0L) {
        latestPlaybackRequest = PlaybackRequest(line, isReplay, replayWindowMs)
        val wasSuspended = isPlaybackSuspended
        userPaused = false
        if (!foregroundPlaybackAllowed) {
            prepareOnResume = true
            return
        }
        prepareOnResume = false
        replayPlayback = isReplay
        networkStreamPlayback = line.url.isNetworkStreamUrl()
        lifecyclePausedAtRealtimeMs = null
        (instance as? IjkVideoPlayer)?.setReplayPlayback(isReplay, replayWindowMs)
        clearError()
        componentNotReady = null
        metadata = VideoPlayer.Metadata()
        realtimeBitrate = null
        realtimeFrameRate = null
        asrAheadLeadMs = null
        trackMemoryKey = line.url.takeIf { it.isNotBlank() }
        pendingTrackRecall = trackMemoryKey?.let { TrackSelectionMemoryStore.get(it) }
        recallVideoDone = false
        recallAudioDone = false
        recallSubtitleDone = false
        // 新的播放目标（换台/换线/换回看）：重置同线路重试计数
        instance.resetSameLineRetryCount()
        instance.prepare(line)
        // 融合频道：用户暂停、等回前台起播在这里解除。放在开始加载之后，协调器先看到新加载，
        // 不会把还停在旧线路（或已停掉）的内核放开
        if (wasSuspended) notifySync(SyncEvent.SUSPEND_CHANGED)
    }

    fun play() {
        userPaused = false
        if (!foregroundPlaybackAllowed) return
        if (prepareOnResume) {
            resumeAfterLifecycle()
        } else {
            instance.play()
        }
        notifySync(SyncEvent.SUSPEND_CHANGED)
    }

    fun pause() {
        userPaused = true
        instance.pause()
        notifySync(SyncEvent.SUSPEND_CHANGED)
    }

    internal fun pauseForLifecycle() {
        lifecyclePausedAtRealtimeMs = SystemClock.elapsedRealtime()
        // IJK 内核在 ASYNC_PREPARING 状态会直接丢弃 pause 请求（ijkmp 的状态检查），
        // 而 start-on-prepared=1 让它就绪后必然自动起播：只调一次 pause()，在起播/换台
        // 途中按主页键时声音会留在后台一直响。关掉前台播放闸门，让 onReady / onPrepared /
        // onIsPlayingChanged 在就绪时补一次暂停；回到前台由 syncForegroundPolicy 重新打开。
        foregroundPlaybackAllowed = false
        instance.pause()
        notifySync(SyncEvent.SUSPEND_CHANGED)
    }

    /**
     * 生命周期暂停后的自动续播：网络直播源被生命周期暂停（ON_STOP/息屏）超过
     * [LIVE_RESUME_BEHIND_THRESHOLD_MS] 后，恢复时追回直播边缘（见 [VideoPlayer.resumeLive]），
     * 而不是从暂停时的旧缓冲位置慢慢追赶；回看与本地文件不受影响，短暂息屏仍无缝续播。
     */
    internal fun resumeAfterLifecycle() {
        if (!foregroundPlaybackAllowed || userPaused) return
        if (prepareOnResume) {
            latestPlaybackRequest?.let { prepare(it.line, it.isReplay, it.replayWindowMs) }
            return
        }
        val pausedAt = lifecyclePausedAtRealtimeMs
        lifecyclePausedAtRealtimeMs = null
        val pausedMs = pausedAt?.let { SystemClock.elapsedRealtime() - it } ?: 0L
        if (pausedMs >= LIVE_RESUME_BEHIND_THRESHOLD_MS && !replayPlayback && networkStreamPlayback) {
            instance.resumeLive()
            // 追回直播边缘等于从新位置起播（Media3 直播窗口是 seek，不走 prepare，不报开始加载）
            notifySync(SyncEvent.RESTARTED)
        } else {
            instance.play()
            // 融合频道：上面直接放开了内核，协调器可能正让这一路停着等另一路，要重新下发
            notifySync(SyncEvent.SUSPEND_CHANGED)
        }
    }

    fun seekTo(position: Long) {
        if (seekLocked) return
        instance.seekTo(position)
    }

    fun stop() {
        latestPlaybackRequest = null
        prepareOnResume = false
        lifecyclePausedAtRealtimeMs = null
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

    /**
     * 音频屏保关视频轨：只作用于当前播放，不写入轨道记忆，
     * 避免切回带画面的频道时被当成用户主动关掉了视频轨。
     */
    fun setVideoTrackEnabled(enabled: Boolean) {
        if (enabled) {
            metadata.videoTracks.firstOrNull { it.isSelected == true }
                ?.let { instance.selectVideoTrack(it) }
        } else {
            instance.selectVideoTrack(null)
        }
    }

    fun selectSubtitleTrack(track: VideoPlayer.Metadata.Subtitle?) {
        instance.selectSubtitleTrack(track)
        trackMemoryKey?.let { TrackSelectionMemoryStore.putSubtitle(it, track) }
    }

    fun setVideoView(surfaceView: SurfaceView) {
        // AndroidView 的 update 在每次重组时都会调用本方法。同一个 view 重复设置会让 ExoPlayer
        // 重建视频输出：SurfaceHolder.getSurface() 每次返回一个新的 Surface（按契约由调用方
        // release，而 media3 在 SurfaceView 路径上不负责释放），解码器的 output surface 也会被
        // 反复切换，旧的一整套图形缓冲留在进程里不回收——换台/重进播放页即线性泄漏。
        if (cachedSurfaceView === surfaceView && cachedEnhancementView == null) return
        clearVideoEnhancementView()
        // 清理旧callback
        surfaceHolderCallback?.let { cb ->
            cachedSurfaceView?.holder?.removeCallback(cb)
        }
        cachedSurfaceView = surfaceView
        cachedTextureView = null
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
        // 同 setVideoView(SurfaceView)：重组时重复设置会让 ExoPlayer 重建输出 Surface 并泄漏图形缓冲
        if (cachedTextureView === textureView) return
        clearVideoEnhancementView()
        surfaceHolderCallback?.let { cb ->
            cachedSurfaceView?.holder?.removeCallback(cb)
        }
        cachedSurfaceView = null
        cachedTextureView = textureView
        surfaceHolderCallback = null
        instance.setVideoTextureView(textureView)
    }

    /** 摘掉视频输出（融合频道声音一路关掉校准页对照窗时用） */
    internal fun clearVideoView() {
        clearVideoEnhancementView()
        surfaceHolderCallback?.let { cb ->
            cachedSurfaceView?.holder?.removeCallback(cb)
        }
        cachedSurfaceView = null
        cachedTextureView = null
        surfaceHolderCallback = null
        instance.setVideoSurface(null)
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
            interpolationTargetFps = Configs.videoPlayerInterpolationTargetFps,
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
    private var cachedTextureView: TextureView? = null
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

    fun removeOnReadyListener(listener: () -> Unit) {
        onReadyListeners.remove(listener)
    }

    fun removeOnErrorListener(listener: () -> Unit) {
        onErrorListeners.remove(listener)
    }

    fun removeOnIsBufferingListener(listener: (Boolean) -> Unit) {
        onIsBufferingListeners.remove(listener)
    }

    /** 缓冲指示去抖：短于 [Constants.UI_BUFFERING_INDICATOR_DELAY] 的缓冲不上屏，避免抖动期指示灯长亮 */
    private fun publishBuffering(buffering: Boolean) {
        if (!buffering) {
            bufferingIndicatorJob?.cancel()
            bufferingIndicatorJob = null
            applyBuffering(false)
            return
        }
        // 缓冲期间会重复收到 true（如 VLC 的 Buffering 事件），已在计时或已上屏时不重开计时
        if (isBuffering || bufferingIndicatorJob?.isActive == true) return
        bufferingIndicatorJob = coroutineScope.launch {
            delay(Constants.UI_BUFFERING_INDICATOR_DELAY)
            applyBuffering(true)
        }
    }

    private fun applyBuffering(buffering: Boolean) {
        if (isBuffering == buffering) return
        isBuffering = buffering
        onIsBufferingListeners.forEach { cb -> cb(buffering) }
    }

    private fun clearError() {
        error = null
        errorDetail = null
    }

    fun triggerError(error: String) {
        this.error = error
        this.errorDetail = null
        this.componentNotReady = null
        onErrorListeners.forEach { it.invoke() }
    }

    fun triggerComponentNotReady(component: NativeComponent) {
        this.error = "${VideoPlayer.PlaybackException.COMPONENT_NOT_READY.errorCodeName}(${VideoPlayer.PlaybackException.COMPONENT_NOT_READY.errorCode})"
        this.errorDetail = null
        this.componentNotReady = component
    }

    fun triggerInit(){
        clearError()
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
            errorDetail = ex?.detail
            if (ex?.errorCode == VideoPlayer.PlaybackException.COMPONENT_NOT_READY.errorCode) {
                val component = when (instance) {
                    is VLCVideoPlayer -> NativeComponent.VLC
                    is IjkVideoPlayer -> NativeComponent.IJK
                    is FsVideoPlayer -> NativeComponent.FSPLAYER
                    is MpvVideoPlayer -> NativeComponent.MPV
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
            if (ex != null) notifySync(SyncEvent.ERROR)
        }
        instance.onReady {
            notifySync(SyncEvent.READY)
            if (!foregroundPlaybackAllowed) {
                instance.pause()
                return@onReady
            }
            onReadyListeners.forEach { it.invoke() }
            clearError()
            componentNotReady = null
            displayMode = defaultDisplayModeProvider()
        }
        instance.onBuffering {
            if (it) clearError()
            notifySync(if (it) SyncEvent.BUFFERING_START else SyncEvent.BUFFERING_END)
            publishBuffering(it)
        }
        instance.onPrepared {
            if (!foregroundPlaybackAllowed) instance.pause()
        }
        instance.onLoadStarted { notifySync(SyncEvent.RESTARTED) }
        instance.onIsPlayingChanged {
            if (it && !foregroundPlaybackAllowed) {
                instance.pause()
                isPlaying = false
            } else {
                isPlaying = it
            }
        }
        instance.onDurationChanged { duration = it }
        instance.onCurrentPositionChanged { currentPosition = it }
        instance.onMetadata {
            metadata = it
            applyTrackRecall(it)
        }
        instance.onRealtimeBitrate { realtimeBitrate = it }
        instance.onRealtimeFrameRate { realtimeFrameRate = it }
        instance.onAsrAheadLead { asrAheadLeadMs = it }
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
        val recall = pendingTrackRecall
        if (!recallVideoDone && recall?.video != null && md.videoTracks.isNotEmpty()) {
            val want = recall.video.toMetadata()
            md.videoTracks.firstOrNull { it == want }?.takeIf { it.isSelected != true }
                ?.let { instance.selectVideoTrack(it) }
            recallVideoDone = true
        }
        if (!recallAudioDone && md.audioTracks.isNotEmpty()) {
            val want = recall?.audio?.toMetadata()
            val remembered = want?.let { target ->
                md.audioTracks.firstOrNull { it == target }?.takeIf { it.isSelected != true }
            }
            // 用户手动选过音轨的频道以记忆为准；没有记忆且开启 AAC 优先时，才选第一条 AAC。
            val preferred = remembered
                ?: md.audioTracks.preferredAacTrack()
                    ?.takeIf { Configs.videoPlayerAacPrefer && it.isSelected != true }
            preferred?.let { instance.selectAudioTrack(it) }
            recallAudioDone = true
        }
        if (!recallSubtitleDone && recall?.subtitle != null && md.subtitleTracks.isNotEmpty()) {
            val want = recall.subtitle.toMetadata()
            md.subtitleTracks.firstOrNull { it == want }?.takeIf { it.isSelected != true }
                ?.let { instance.selectSubtitleTrack(it) }
            recallSubtitleDone = true
        }
    }

    fun release() {
        foregroundPlaybackAllowed = false
        latestPlaybackRequest = null
        prepareOnResume = false
        bufferingIndicatorJob?.cancel()
        bufferingIndicatorJob = null
        clearVideoEnhancementView()
        surfaceHolderCallback?.let { cachedSurfaceView?.holder?.removeCallback(it) }
        subtitleHolderCallback?.let { cachedSubtitleSurfaceView?.holder?.removeCallback(it) }
        cachedSurfaceView = null
        cachedTextureView = null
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
        onSyncEventListeners.clear()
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
    allowBackgroundPlayback: Boolean = true,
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
    // 播放器音量是 Compose 状态：设置页 / 网页面板改完后（本进程写入或其他进程经
    // SPContentProvider 写入再刷新）会重组，这里重新下发给内核
    val playerVolume = Configs.videoPlayerVolume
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
                Configs.VideoPlayerCore.FS -> FsVideoPlayer(context, coroutineScope)
                Configs.VideoPlayerCore.MPV -> MpvVideoPlayer(context, coroutineScope)
            }
        }
        player.setDisplayModeRequester(
            WindowDisplayModeRequester { context.findActivity()?.window }
        )

        VideoPlayerState(
            player,
            coroutineScope,
            { defaultDisplayMode },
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

    LaunchedEffect(state, playerVolume) { state.applyConfiguredVolume() }

    DisposableEffect(lifecycleOwner, state, allowBackgroundPlayback) {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        var screenOn = powerManager?.isInteractive != false
        fun syncForegroundPolicy() {
            state.setForegroundPlaybackAllowed(
                allowBackgroundPlayback || (screenOn &&
                    lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)),
            )
        }
        syncForegroundPolicy()
        // 后台播放期间被关掉的视频轨，回前台时原样恢复；null 表示未关轨
        var suspendedVideoTrack: VideoPlayer.Metadata.Video? = null

        fun dropVideoTrackForBackgroundPlay() {
            // 仅 Media3 需要显式关轨；IJK/VLC 在 Surface 销毁时由各自内核自动停止视频解码
            // （IJK 硬解换 dummy codec，libVLC 自行 setVideoTrackEnabled(false)），
            // 且 IJK 恢复视频轨会触发 seek，直播源上必然重缓冲，故不碰。
            // 只在拿得到视频轨（可原样恢复）时才关，避免回前台后画面恢复不了。
            val videoTrack = state.metadata.video
            if (state.instance is Media3VideoPlayer && videoTrack?.index != null) {
                suspendedVideoTrack = videoTrack
                state.instance.selectVideoTrack(null)
            }
        }

        fun resumeFromBackground() {
            screenOn = powerManager?.isInteractive != false
            syncForegroundPolicy()
            if (!allowBackgroundPlayback && !screenOn) return
            state.reattachSurface()
            suspendedVideoTrack?.let { track ->
                suspendedVideoTrack = null
                // 直接走 instance，避免把轨道变更写进 TrackSelectionMemoryStore
                state.instance.selectVideoTrack(track)
            }
            if (shouldResumeAfterLifecycle(state.userPaused)) state.resumeAfterLifecycle()
        }

        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                resumeFromBackground()
            }
            else if (event == Lifecycle.Event.ON_STOP) {
                if (!allowBackgroundPlayback) {
                    state.setForegroundPlaybackAllowed(false)
                } else if (Configs.appBackgroundPlayEnable && state.isPlaying) {
                    dropVideoTrackForBackgroundPlay()
                } else if (!context.isInPictureInPicture()) {
                    // 画中画开关只是「允许」：电视等不支持 PiP 的设备上 enterPictureInPictureMode
                    // 会直接失败，此时按开关跳过暂停会让声音一直留在后台。
                    state.pauseForLifecycle()
                }
            }
        }

        lifecycleOwner.lifecycle.addObserver(observer)

        // 电视盒子按电源键 sleep 只关显示：不触发 ON_STOP，Activity 保持 RESUMED，
        // 播放会继续拉流跑流量。用系统息屏/亮屏广播补齐与 ON_STOP/ON_RESUME 一致的暂停与恢复；
        // 与 ON_STOP 的差异：不做画中画豁免——息屏后画面完全不可见，继续播放没有意义。
        val screenStateReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                // 只处理当前前台界面，避免亮屏时把压在底下的其它 Activity 播放器误拉起
                if (!lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
                when (intent.action) {
                    Intent.ACTION_SCREEN_OFF -> {
                        screenOn = false
                        if (!allowBackgroundPlayback) {
                            state.setForegroundPlaybackAllowed(false)
                        } else if (Configs.appBackgroundPlayEnable && state.isPlaying) {
                            dropVideoTrackForBackgroundPlay()
                        } else {
                            state.pauseForLifecycle()
                        }
                    }
                    Intent.ACTION_SCREEN_ON -> resumeFromBackground()
                }
            }
        }
        val screenStateFilter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(screenStateReceiver, screenStateFilter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            context.registerReceiver(screenStateReceiver, screenStateFilter)
        }

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            context.unregisterReceiver(screenStateReceiver)
        }
    }
    return state
}

internal fun shouldResumeAfterLifecycle(userPaused: Boolean): Boolean = !userPaused

/** 生命周期暂停超过该时长后恢复直播时追回直播边缘，短于此仍无缝续播 */
private const val LIVE_RESUME_BEHIND_THRESHOLD_MS = 30_000L

/** 直播恢复追边仅适用于网络流；本地文件（file 路径/无 scheme）恢复仍从暂停处继续 */
private fun String.isNetworkStreamUrl(): Boolean =
    substringBefore(':').lowercase() in
        setOf("http", "https", "rtp", "udp", "rtsp", "rtsps", "rtmp", "mms")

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

private fun Context.isInPictureInPicture(): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return false
    return findActivity()?.isInPictureInPictureMode == true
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
