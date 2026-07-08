package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player

import android.content.Context
import android.graphics.SurfaceTexture
import android.os.Build
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.TextureView
import android.view.TextureView.SurfaceTextureListener
import androidx.media3.common.text.Cue
import com.google.common.collect.ImmutableList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yogiczy.mytv.core.data.entities.channel.ChannelLine
import top.yogiczy.mytv.core.data.utils.Globals
import top.yogiczy.mytv.core.data.utils.Logger
import top.yogiczy.mytv.core.data.utils.Loggable
import top.yogiczy.mytv.core.util.utils.toHeaders
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr.AsrPipeline
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr.IjkNativePcmTap
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr.VadDetector
import top.yogiczy.mytv.tv.ui.utils.Configs
import tv.danmaku.ijk.media.player.misc.IjkTrackInfo
import tv.danmaku.ijk.media.player.IMediaPlayer
import tv.danmaku.ijk.media.player.IjkLibLoader
import tv.danmaku.ijk.media.player.IjkMediaMeta
import tv.danmaku.ijk.media.player.IjkMediaPlayer
import tv.danmaku.ijk.media.player.IjkTimedText
import kotlinx.coroutines.Dispatchers
import kotlin.math.max
import kotlin.text.Regex
import java.io.File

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
            // setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "http-detect-range-support", 0)
            setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "reconnect", 1)
            // HTTP连接相关优化，解决CDN重定向导致的连接复用失败
            setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "reconnect_streamed", 1)  // 流媒体重连
            setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "auto_reconnect", 1)  // 自动重连
            setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "multiple_requests", 1)  // 允许多次请求
            // 禁用HTTP Range检测，避免某些服务器返回错误响应
            setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "http-detect-range-support", 0)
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

    private fun buildASRPipelineForModel(model: ASRModel): AsrPipeline? {
        return if (model.isStreaming) {
            val streamEng = SherpaOnnxStreamingASREngine(model)
            if (!streamEng.initialize()) return null
            asrUseStreaming = true
            asrUseVad = false
            AsrPipeline(streamEng, coroutineScope)
        } else {
            val engine = SherpaOnnxASREngine(model)
            if (!engine.initialize()) return null
            val silenceThresholdSec = Configs.videoPlayerASRSilenceThresholdMs / 1000f
            val vad = VadDetector(minSilenceDuration = silenceThresholdSec, vadType = Configs.videoPlayerASRVadType)
            val vadOk = vad.initialize()
            asrUseVad = vadOk
            asrUseStreaming = false
            AsrPipeline(engine, coroutineScope, if (vadOk) vad else null)
        }
    }

    /**
     * Build (or rebuild) the ASR pipeline + native PCM tap and wire the tap
     * onto the current `player` instance. Called from `prepare()`.
     *
     * The native side is expected to invoke
     * `IjkMediaPlayer.OnNativeAudioFrameListener.onAudioFrame(pcm, ptsUs)`
     * roughly every 50 ms once `asr-pcm-callback` is enabled. When the
     * patched .so is not yet deployed the listener is simply never called
     * and the rest of the pipeline stays idle (no leakage, no error).
     */
    private fun setupAsrPipelineIfNeeded() {
        // Tear down any previous instance — prepare() may be called for a new stream.
        asrTapCollectJob?.cancel()
        asrTapCollectJob = null
        asrSubtitleCollectJob?.cancel()
        asrSubtitleCollectJob = null
        ijkAudioTap?.close()
        ijkAudioTap = null
        asrPipeline?.stop()
        asrPipeline = null
        asrUseGatedDisplay = false
        // Detach any prior listener on the native player to avoid stale weak refs.
        _player?.setOnNativeAudioFrameListener(null)

        if (!initialized || !Configs.videoPlayerRealTimeASR) return
        val preferredModelId = Configs.videoPlayerASRModel
        val selectedModel = ASRModels.findById(preferredModelId)
        val model = resolveASRModelForPlayback(preferredModelId) ?: return

        // Touch `player` here so the IjkMediaPlayer instance exists synchronously
        // before the IO coroutine below attempts to attach the native listener.
        val targetPlayer: IjkMediaPlayer = player

        coroutineScope.launch(Dispatchers.IO) {
            if (!SherpaNativeLoader.ensureLoaded()) return@launch
            var pipeline = buildASRPipelineForModel(model)
            if (pipeline == null && model.isStreaming && selectedModel != null && model.id != selectedModel.id) {
                logger.i("ASR fallback: reason=streaming-model-init-failed model=${model.id}")
                pipeline = buildASRPipelineForModel(selectedModel)
            }
            val readyPipeline = pipeline ?: return@launch
            readyPipeline.start()
            val tap = IjkNativePcmTap()
            tap.start()
            asrPipeline = readyPipeline
            ijkAudioTap = tap
            asrUseGatedDisplay = true
            asrTapCollectJob = launch {
                tap.frames.collect { frame ->
                    while (currentCoroutineContext().isActive &&
                        frame.ptsUs > targetPlayer.currentPosition * 1000L + Configs.videoPlayerASRLeadTimeMs.coerceAtLeast(0) * 1000L
                    ) {
                        delay(50)
                    }
                    readyPipeline.feed(frame)
                }
            }
            asrSubtitleCollectJob = launch {
                readyPipeline.subtitleFlow.collect { result -> triggerASRResult(result) }
            }
            // Wire the listener last — only after the pipeline is ready to receive.
            // Bind to the captured `targetPlayer`, not `_player`, so we don't race
            // with a release() that nulled the field while the model was loading.
            if (_player === targetPlayer) {
                targetPlayer.setOnNativeAudioFrameListener { pcm, ptsUs ->
                    tap.onFrame(pcm, ptsUs)
                }
            }
        }
    }

    override fun prepare(line: ChannelLine) {
        super.prepare(line)
        ptsStore.clear()
        translationStore.clear()
        sentenceBuffer?.clear()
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

            setupAsrPipelineIfNeeded()
            if (Configs.videoPlayerStopPreviousMediaItem)
                playerInstance.stop()
            val playData = getPlayableData()
            if (playData == null)
            {
                triggerError(PlaybackException("No playable data found for line: ${line.name}", 10087))
                logger.e("No playable data found for line: ${line.name}")
                return@launch
            }
            var uri = playData.url
            if (uri.isBlank()) {
                triggerError(PlaybackException("Empty URL for line: ${line.name}", 10087))
                logger.e("Empty URL for line: ${line.name}")
                return@launch
            }
            var headers: Map<String, String> = playData.headers ?: emptyMap()

            val userAgent = headers["User-Agent"] ?: headers["user-agent"] ?: ""
            headers = headers - "User-Agent" - "user-agent"
            // 使用应用内日志系统
            logger.i("播放地址: $uri")
            logger.i("请求头: $headers")
            logger.i("User-Agent: $userAgent")
            playerInstance.reset()
            playerInstance.setDataSource(
                uri,
                headers
            )

            val effectiveProxy = resolveEffectiveProxy(uri)
            if (!effectiveProxy.isNullOrBlank()) {
                logger.i("应用HTTP代理: $effectiveProxy")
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
        initJob?.cancel()
        initJob = null
        initialized = false
        prepareJob?.cancel()
        prepareJob = null
        asrTapCollectJob?.cancel()
        asrTapCollectJob = null
        asrSubtitleCollectJob?.cancel()
        asrSubtitleCollectJob = null
        ijkAudioTap?.close()
        ijkAudioTap = null
        asrPipeline?.stop()
        asrPipeline = null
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
