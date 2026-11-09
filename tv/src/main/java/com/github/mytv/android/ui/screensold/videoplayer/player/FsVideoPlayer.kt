package com.github.mytv.android.ui.screensold.videoplayer.player

import android.content.Context
import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.TextureView
import androidx.media3.common.text.Cue
import com.debugly.fsplayer.player.FSLibLoader
import com.debugly.fsplayer.player.FSMeta
import com.debugly.fsplayer.player.FSPlayer
import com.debugly.fsplayer.player.FSSubtitlePreference
import com.debugly.fsplayer.player.FSTimedText
import com.debugly.fsplayer.player.IMediaPlayer
import com.debugly.fsplayer.player.misc.ITrackInfo
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AheadPipelineSession
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AsrOfflineScheduling
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AsrPipeline
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.FsAudioTap
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.VadDetector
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
import kotlinx.coroutines.isActive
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
    private var subtitleTickJob: Job? = null
    private var componentReadyRetryJob: Job? = null
    @Volatile private var initialized = false

    /** 内核回传的文本字幕 cue（解码时提前到达，按播放位置调度显示）。 */
    private data class TextCue(val beginMs: Long, val endMs: Long, val text: String)
    private val textCues = CopyOnWriteArrayList<TextCue>()

    private var asrJob: Job? = null
    private var asrTapJob: Job? = null
    private var asrSubtitleJob: Job? = null
    private var asrTap: FsAudioTap? = null
    private var asrPipeline: AsrPipeline? = null
    private var failedPlaybackStreamingFallbackModelId: String? = null

    /** MediaCodec 实际选中的解码器名（如 c2.goldfish.h264.decoder），供播放器信息展示。 */
    @Volatile private var selectedVideoCodecName: String? = null

    override val rendersTextSubtitlesNatively: Boolean = true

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
        if (NativeLibraryManager.currentState(NativeComponent.FSPLAYER) is ComponentState.Ready) return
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
        stopAsr()
        failedPlaybackStreamingFallbackModelId = null
        stopSubtitleTick()
        prepareJob?.cancel()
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

            val target = withContext(Dispatchers.Main) {
                runCatching { player }.getOrNull()
            } ?: return@launch

            kernelMutex.withLock {
                if (_player !== target) return@withLock
                try {
                    target.reset()
                    metadata = Metadata()
                    triggerMetadata(metadata)
                    installMediaCodecSelectListener(target)
                    applyOptions(target, playData.headers, playData.url)
                    target.setDataSource(playData.url)
                    withContext(Dispatchers.Main) { target.prepareAsync() }
                    triggerPrepared()
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logger.e("FSPlayer 起播失败: ${e.message}", e)
                    triggerError(PlaybackException("FS_ERROR_PREPARE", ERROR_PREPARE, e.message))
                }
            }
        }
    }

    private fun applyOptions(
        player: FSPlayer,
        headers: Map<String, String>,
        url: String,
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
        player.setOption(
            FSPlayer.OPT_CATEGORY_FORMAT,
            "fflags",
            if (betterDetection) "+discardcorrupt+genpts+nobuffer" else "+fastseek+nobuffer",
        )
        player.setOption(FSPlayer.OPT_CATEGORY_FORMAT, "analyzeduration", analyzeDurationUs)
        player.setOption(
            FSPlayer.OPT_CATEGORY_FORMAT,
            "probesize",
            if (betterDetection) 5_000_000L else 102_400L,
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

        val rtspTransport =
            if (Configs.videoPlayerRtspTransport == Configs.RtspTransport.TCP) "tcp" else "udp"
        player.setOption(FSPlayer.OPT_CATEGORY_FORMAT, "rtsp_transport", rtspTransport)
        player.setOption(FSPlayer.OPT_CATEGORY_FORMAT, "flush_packets", 1L)
        player.setOption(
            FSPlayer.OPT_CATEGORY_PLAYER,
            "min-frames",
            max(25L, (Configs.videoPlayerBufferTime.toLong() * 0.03).toLong()),
        )
        player.setOption(FSPlayer.OPT_CATEGORY_FORMAT, "reconnect", 1L)
        player.setOption(FSPlayer.OPT_CATEGORY_FORMAT, "multiple_requests", 1L)
        player.setOption(FSPlayer.OPT_CATEGORY_FORMAT, "icy", 0L)
        player.setOption(
            FSPlayer.OPT_CATEGORY_FORMAT,
            "protocol_whitelist",
            "async,cache,crypto,file,http,https,ijkhttphook,ijkinject,ijklivehook,ijklongurl," +
                "ijksegment,ijktcphook,pipe,rtp,tcp,tls,udp,ijkurlhook,data,rtmp,rtsp,socks,socks5",
        )

        val userAgent = Configs.videoPlayerUserAgent
        if (userAgent.isNotBlank()) {
            player.setOption(FSPlayer.OPT_CATEGORY_FORMAT, "user_agent", userAgent)
        }
        resolveEffectiveProxy(url)?.takeIf { it.isNotBlank() }?.let { proxy ->
            player.setOption(FSPlayer.OPT_CATEGORY_FORMAT, "http_proxy", proxy)
        }
        if (headers.isNotEmpty()) {
            player.setOption(FSPlayer.OPT_CATEGORY_FORMAT, "headers", formatHeaders(headers))
        }
    }

    /**
     * FSPlayer 的 setDataSource(path, headers) 会在内部覆盖 protocol_whitelist 且不含 socks，
     * 所以请求头通过 option 直接下发，地址走 setDataSource(path)。
     */
    private fun formatHeaders(headers: Map<String, String>): String = buildString {
        headers.forEach { (key, value) ->
            if (value.isNotBlank()) append(key).append(':').append(value).append("\r\n")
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
            Scale = (cfg.textSize / 70f).coerceIn(0.4f, 3f)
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

    override fun play() {
        val target = _player ?: return
        coroutineScope.launch(Dispatchers.IO) {
            kernelMutex.withLock { runCatching { target.start() } }
        }
    }

    override fun pause() {
        val target = _player ?: return
        coroutineScope.launch(Dispatchers.IO) {
            kernelMutex.withLock { runCatching { target.pause() } }
        }
    }

    override fun seekTo(position: Long) {
        val target = _player ?: return
        coroutineScope.launch(Dispatchers.IO) {
            kernelMutex.withLock { runCatching { target.seekTo(position) } }
        }
    }

    override fun setVolume(volume: Float) {
        cachedVolume = volume.coerceIn(0f, 1f)
        _player?.let { p -> runCatching { p.setVolume(cachedVolume, cachedVolume) } }
    }

    override fun getVolume(): Float = cachedVolume

    override fun setSpeed(speed: Float) {
        appliedSpeed = speed
        _player?.let { p -> runCatching { p.setSpeed(speed) } }
    }

    override fun getSpeed(): Float = appliedSpeed

    override fun stop() {
        super.stop()
        stopPositionPoll()
        val target = _player ?: return
        coroutineScope.launch(Dispatchers.IO) {
            kernelMutex.withLock { runCatching { target.stop() } }
        }
    }

    override fun resumeLive() {
        line?.let { prepare(it) }
    }

    override fun selectVideoTrack(track: Metadata.Video?) {
        selectTrackOfType(ITrackInfo.MEDIA_TRACK_TYPE_VIDEO, track?.index)
    }

    override fun selectAudioTrack(track: Metadata.Audio?) {
        selectTrackOfType(ITrackInfo.MEDIA_TRACK_TYPE_AUDIO, track?.index)
    }

    override fun selectSubtitleTrack(track: Metadata.Subtitle?) {
        selectTrackOfType(ITrackInfo.MEDIA_TRACK_TYPE_TIMEDTEXT, track?.index)
    }

    private fun selectTrackOfType(trackType: Int, targetIndex: Int?) {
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
                _player?.let { runCatching { it.setSurface(surface) } }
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
            _player?.let { runCatching { it.setSurface(surface) } }
        }
    }

    override fun setVideoSurface(surface: Surface?) {
        detachSurfaceHolder()
        cacheSurfaceView = null
        cacheSurfaceTexture?.release()
        cacheSurfaceTexture = null
        rawVideoSurface = surface
        _player?.let { runCatching { it.setSurface(surface) } }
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
        rawVideoSurface?.let { _player?.setSurface(it) }
            ?: cacheSurfaceTexture?.let { _player?.setSurface(it) }
    }

    /** 外挂字幕：本地路径或 http(s) URL 均可，交给内核原生渲染。 */
    fun loadExternalSubtitle(path: String): Boolean =
        _player?.let { runCatching { it.loadThenActiveSubtitle(path) }.getOrDefault(false) } ?: false

    private fun attachSurfaceHolder(holder: SurfaceHolder) {
        if (!initialized || !holder.surface.isValid) return
        _player?.let { runCatching { it.setDisplay(holder) } }
    }

    private fun detachSurfaceHolder() {
        cacheSurfaceHolderCallback?.let { callback ->
            cacheSurfaceView?.holder?.removeCallback(callback)
        }
        cacheSurfaceHolderCallback = null
        _player?.let { runCatching { it.setDisplay(null) } }
    }

    override fun onPrepared(mp: IMediaPlayer?) {
        val target = mp as? FSPlayer ?: return
        if (target !== _player) return

        cacheSurfaceView?.holder?.let { holder ->
            if (holder.surface.isValid) attachSurfaceHolder(holder)
        }
        rawVideoSurface?.let { target.setSurface(it) }
            ?: cacheSurfaceTexture?.let { target.setSurface(it) }

        target.setVolume(cachedVolume, cachedVolume)
        if (appliedSpeed != 1f) runCatching { target.setSpeed(appliedSpeed) }

        refreshMetadata(target)
        triggerReady()
        triggerBuffering(false)
        triggerDuration(target.duration)
        target.start()
        startPositionPoll(target)
        startSubtitleTick(target)
        startAsrIfNeeded(target)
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
            IMediaPlayer.MEDIA_INFO_VIDEO_DECODER_OPEN,
            -> triggerReady()

            IMediaPlayer.MEDIA_INFO_METADATA_UPDATE -> refreshMetadata(mp as FSPlayer)
            IMediaPlayer.MEDIA_INFO_PLAYBACK_STATE_CHANGED -> {
                val playing = extra == FSPlayer.MP_STATE_STARTED
                triggerIsPlayingChanged(playing)
                if (playing) triggerBuffering(false)
            }
        }
        return false
    }

    override fun onError(mp: IMediaPlayer?, what: Int, extra: Int): Boolean {
        if (mp !== _player) return false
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
        stopSubtitleTick()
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
                triggerCurrentPosition(position)
            }
        }
    }

    private fun stopPositionPoll() {
        positionJob?.cancel()
        positionJob = null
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
                val key = active.joinToString("\u0000") { it.text }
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

    private fun startAsrIfNeeded(target: FSPlayer) {
        if (!asrEnabledForCurrentSource) return
        if (asrJob?.isActive == true) return
        asrJob = coroutineScope.launch(Dispatchers.IO) {
            val session = createAsrSessionWithFallback() ?: return@launch
            if (_player !== target || !asrEnabledForCurrentSource) {
                session.pipeline.stop()
                return@launch
            }
            session.pipeline.start()
            asrUseStreaming = session.isStreaming
            asrUseVad = session.usesVad
            // 回调不带 PTS，用「播放位置 + 解码领先量」近似媒体时间，开启门控显示。
            asrUseGatedDisplay = true
            val tap = FsAudioTap().also { it.start() }
            asrTap = tap
            asrPipeline = session.pipeline
            asrTapJob = coroutineScope.launch(Dispatchers.IO) {
                // 领先字幕提前量：解码位置超出「播放位置 + 提前量」时先不喂识别，
                // 避免直播源把 ASR 推得太远、白白烧云端额度。
                val leadUs = Configs.videoPlayerASRLeadTimeMs.coerceAtLeast(0) * 1_000L
                tap.frames.collect { frame ->
                    while (currentCoroutineContext().isActive) {
                        val positionMs = runCatching { target.currentPosition }.getOrNull() ?: break
                        if (frame.ptsUs <= positionMs * 1_000L + leadUs) break
                        delay(50L)
                    }
                    if (currentCoroutineContext().isActive) session.pipeline.feed(frame)
                }
            }
            asrSubtitleJob = coroutineScope.launch {
                session.pipeline.subtitleFlow.collect { triggerASRResult(it) }
            }
            withContext(Dispatchers.Main) {
                if (_player !== target || !asrEnabledForCurrentSource) {
                    stopAsr()
                    return@withContext
                }
                target.setOnAudioSamplesListener { samples, sampleRate, channels ->
                    val positionMs = runCatching { target.currentPosition }.getOrDefault(0L)
                    val aheadMs = runCatching { target.audioCachedDuration }.getOrDefault(0L)
                    tap.onFrame(samples, sampleRate, channels, (positionMs + aheadMs) * 1000L)
                }
                logger.i("FSPlayer ASR 已启动")
            }
        }
    }

    private fun resolveAsrModelForPlayback(): ASRModel? {
        val selected = ASRModels.findById(Configs.videoPlayerASRModel) ?: return null
        if (!Configs.videoPlayerASRAutoStreamingFallback || selected.isStreaming) return selected
        val streaming = ASRModelManager.findDownloadedStreamingModel(selected.language)
            ?.takeIf { it.id != failedPlaybackStreamingFallbackModelId }
        return streaming ?: selected
    }

    private suspend fun createAsrSessionWithFallback(): AheadPipelineSession? {
        val configuredModelId = Configs.videoPlayerASRModel
        var model = resolveAsrModelForPlayback() ?: return null
        while (true) {
            createAsrSession(model)?.let { return it }
            val retryModelId = fallbackModelAfterInitFailure(model.id, configuredModelId) ?: return null
            failedPlaybackStreamingFallbackModelId = model.id
            model = ASRModels.findById(retryModelId) ?: return null
        }
    }

    private suspend fun createAsrSession(model: ASRModel): AheadPipelineSession? =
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
                    AsrOfflineScheduling.CHASE_LATEST,
                ),
                isStreaming = false,
                usesVad = usesVad,
            )
        }

    private fun stopAsr() {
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
        _player?.let { target -> runCatching { target.setOnAudioSamplesListener(null) } }
    }

    override fun onSubtitleTrackAvailable() {
        stopAsr()
    }

    /**
     * 原生层不上报解码器实现，这里挂到 MediaCodec 选择回调上，记下实际选中的硬解编码器名。
     * 必须放在 reset() 之后设置，reset 会清空监听器。
     */
    private fun installMediaCodecSelectListener(target: FSPlayer) {
        selectedVideoCodecName = null
        target.setOnMediaCodecSelectListener { mp, mimeType, profile, level ->
            val name = runCatching {
                FSPlayer.DefaultMediaCodecSelector.sInstance
                    .onMediaCodecSelect(mp, mimeType, profile, level)
            }.getOrNull()
            selectedVideoCodecName = name
            name
        }
    }

    private fun refreshMetadata(target: FSPlayer) {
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
        val hardwareDecode = runCatching { target.videoDecoder }.getOrDefault(-1) ==
            FSPlayer.FFP_PROPV_DECODER_MEDIACODEC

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
                        decoder = if (hardwareDecode) {
                            selectedVideoCodecName ?: "MediaCodec"
                        } else {
                            "FFmpeg"
                        },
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
                        decoder = "FFmpeg",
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

        metadata = Metadata(
            video = videoTracks.firstOrNull { it.isSelected == true } ?: videoTracks.firstOrNull(),
            audio = audioTracks.firstOrNull { it.isSelected == true } ?: audioTracks.firstOrNull(),
            subtitle = subtitleTracks.firstOrNull { it.isSelected == true },
            videoTracks = videoTracks,
            audioTracks = audioTracks,
            subtitleTracks = subtitleTracks,
        )
        triggerMetadata(metadata)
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
        stopSubtitleTick()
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

        /** 原生字幕 cue 载荷里 beginMs/endMs/text 的分隔符。 */
        private const val TIMED_TEXT_SEPARATOR = '\u0001'
        private const val SUBTITLE_TICK_INTERVAL_MS = 200L
        private const val CUE_KEEP_WINDOW_MS = 30_000L

        private const val ERROR_PLAY_DATA = 10100
        private const val ERROR_PREPARE = 10101
        private const val ERROR_UNKNOWN = 10102
        private const val ERROR_IO = 10103
        private const val ERROR_MALFORMED = 10104
    }
}
