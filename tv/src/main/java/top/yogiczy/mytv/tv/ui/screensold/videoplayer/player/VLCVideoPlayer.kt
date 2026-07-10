package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player

import android.graphics.PixelFormat
import android.graphics.SurfaceTexture
import android.content.Context
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.view.Surface
import android.view.SurfaceView
import android.view.SurfaceHolder
import android.view.TextureView
import androidx.annotation.MainThread
import androidx.core.net.toUri
import androidx.lifecycle.MutableLiveData
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.actor
import org.videolan.BuildConfig
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.RendererItem
import org.videolan.libvlc.interfaces.IMedia
import org.videolan.libvlc.interfaces.IMediaList
import org.videolan.libvlc.interfaces.IVLCVout
import org.videolan.libvlc.util.VLCUtil
import top.yogiczy.mytv.core.data.entities.channel.ChannelLine
import top.yogiczy.mytv.core.data.utils.Logger
import top.yogiczy.mytv.core.util.utils.toHeaders
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr.AsrPipeline
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr.VlcAudioOutputTap
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr.VadDetector
import top.yogiczy.mytv.tv.ui.utils.Configs
import kotlin.math.roundToInt
import kotlin.math.absoluteValue
import kotlin.math.floor
import java.util.Locale

class VLCVideoPlayer(
    private val context: Context,
    private val coroutineScope: CoroutineScope,
) : VideoPlayer(coroutineScope),
    MediaPlayer.EventListener,
    IVLCVout.OnNewVideoLayoutListener,
    IVLCVout.Callback {
    
    private val logger = Logger.create("VLCVideoPlayer")
    
    private val isVLC4 = false
    private var currentSurfaceView: SurfaceView? = null
    private var currentTextureView: TextureView? = null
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

    private var asrPipeline: AsrPipeline? = null
    private var vlcAudioTap: VlcAudioOutputTap? = null
    private var asrSubtitleCollectJob: Job? = null
    private var asrTapCollectJob: Job? = null

    /** VLC native libs 加载完成后才创建 LibVLC，此 Job 完成表示初始化就绪 */
    private var initJob: Job? = null
    private var initialized = false

    override fun initialize() {
        super.initialize()
        startNativeInitIfNeeded()
    }

    private fun startNativeInitIfNeeded() {
        if (initJob?.isActive == true) return
        initJob = coroutineScope.launch(Dispatchers.IO) {
            if (!NativeLibraryManager.ensureLoaded(NativeComponent.VLC)) {
                triggerError(PlaybackException.COMPONENT_NOT_READY)
                return@launch
            }
            withContext(Dispatchers.Main) {
                createLibVLC()
            }
            initialized = true
        }
    }

    private fun createLibVLC() {
        isMediaParsed = false
        subtitleTrack = null
        audioTrack = null
        videoTrackDisabledID = null
        audioTrackDisabledID = null
        subtitleTrackDisabledID = null

        val cfg = Configs.uiVideoPlayerSubtitle
        val s = cfg.style
        val deblocking = getDeblocking(-1)

        // ARGB int → VLC RGB (0xRRGGBB) + opacity (0–255)
        fun rgb(c: Int) = c and 0xFFFFFF
        fun alpha(c: Int) = (c ushr 24) and 0xFF

        val options = ArrayList<String>().apply {
            // add("--http-reconnect")
            add("--preparse-timeout=${Configs.videoPlayerLoadTimeout}") // 网络超时
            add("--network-caching=${Configs.videoPlayerBufferTime}") // 网络缓存
            add("--live-caching=${Configs.videoPlayerBufferTime}") // 直播缓存
            add("--prefetch-buffer-size=${getAvailableMemory(context) / 1024}") // 网络缓存大小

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

            // 字幕字号：设置中 70dp 视为 VLC 100%，等比换算
            val vlcScale = ((cfg.textSize / 70f) * 100f).coerceIn(10f, 500f).roundToInt()
            if (isVLC4) {
                add("--sub-text-scale=$vlcScale")
            } else {
                // VLC 3 freetype-rel-fontsize 枚举: 10/12/14/16/18/20/24/28/32
                val vlc3Sizes = listOf(10, 12, 14, 16, 18, 20, 24, 28, 32)
                val target = (vlcScale / 100f * 16f).roundToInt()
                val picked = vlc3Sizes.minBy { kotlin.math.abs(it - target) }
                add("--freetype-rel-fontsize=$picked")
            }

            // 前景色
            add("--freetype-color=${rgb(s.foregroundColor)}")
            add("--freetype-opacity=${alpha(s.foregroundColor)}")

            // 背景色
            add("--freetype-background-color=${rgb(s.backgroundColor)}")
            add("--freetype-background-opacity=${alpha(s.backgroundColor)}")

            // 描边
            add("--freetype-outline-color=${rgb(s.edgeColor)}")
            add("--freetype-outline-opacity=${alpha(s.edgeColor)}")

            // 阴影关闭
            add("--freetype-shadow-opacity=0")

            // 字幕垂直位置：从底部偏移（按 1080p 估算像素）
            val marginPx = (cfg.bottomPaddingFraction * 1080).roundToInt()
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
        libVLC = LibVLC(context, options)
        mediaPlayer = MediaPlayer(libVLC)
        mediaPlayer?.setEventListener(this@VLCVideoPlayer)
        mediaPlayer?.setVideoScale(MediaPlayer.ScaleType.SURFACE_FILL)
        trackIDStringList = mutableListOf()

        // Surface views may have been set before mediaPlayer was created;
        // retry attachment now that mediaPlayer is available.
        if ((currentSurfaceView?.holder?.surface?.isValid == true) || currentTextureView != null) {
            setVideoView()
        }

        setupAsrPipelineIfNeeded()
    }

    private fun resolveASRModelForPlayback(preferredModelId: String): ASRModel? {
        val selected = ASRModels.findById(preferredModelId) ?: return null
        if (!Configs.videoPlayerASRAutoStreamingFallback || selected.isStreaming) return selected
        return ASRModelManager.findDownloadedStreamingModel(selected.language) ?: selected
    }

    private suspend fun buildASRPipelineForModel(model: ASRModel): AsrPipeline? {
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

    private fun setupAsrPipelineIfNeeded() {
        if (!Configs.videoPlayerRealTimeASR) return
        if (asrPipeline != null) return
        val preferredModelId = Configs.videoPlayerASRModel
        val selectedModel = ASRModels.findById(preferredModelId)
        val model = resolveASRModelForPlayback(preferredModelId) ?: return
        coroutineScope.launch(Dispatchers.IO) {
            if (!SherpaNativeLoader.ensureLoaded()) return@launch
            var pipeline = buildASRPipelineForModel(model)
            if (pipeline == null && model.isStreaming && selectedModel != null && model.id != selectedModel.id) {
                logger.i("ASR fallback: reason=streaming-model-init-failed model=${model.id}")
                pipeline = buildASRPipelineForModel(selectedModel)
            }
            val readyPipeline = pipeline ?: return@launch
            readyPipeline.start()
            val tap = VlcAudioOutputTap()
            tap.start()
            asrPipeline = readyPipeline
            vlcAudioTap = tap
            asrTapCollectJob = launch {
                tap.frames.collect { frame -> readyPipeline.feed(frame) }
            }
            asrSubtitleCollectJob = launch {
                readyPipeline.subtitleFlow.collect { result -> triggerASRResult(result) }
            }
        }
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


    private fun updateMetadata() {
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
                        bitrate = track.bitrate / 1000,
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
        isMediaParsed = false
        super.prepare(line)
        ptsStore.clear()
        translationStore.clear()
        sentenceBuffer?.clear()
        if(mediaPlayer == null && initJob?.isActive != true) startNativeInitIfNeeded()

        coroutineScope.launch {
            // 等待 native libs 加载和 LibVLC 创建完成
            initJob?.join()
            if (mediaPlayer == null) {
                logger.e("LibVLC unavailable after init, skip prepare")
                return@launch
            }

            if (Configs.videoPlayerStopPreviousMediaItem) {
                withContext(Dispatchers.IO) {
                    mediaPlayer?.let {
                        if (!it.isReleased) it.stop()
                    }
                }
            }
            val playData = getPlayableData()
            if (playData == null) {
                triggerError(PlaybackException("No playable data found for line: ${line}", 10087))
                logger.e("No playable data found for line: ${line}")
                return@launch
            }
            playData?.let{ playData ->
                // 处理URL：本地文件需要添加file://协议头，网络URL处理rtp/udp协议
                val processedUrl = playData.url.let { url ->
                    if (url.startsWith("/") || url.startsWith("data/user") || !url.contains("://")) {
                        // 本地文件路径，添加file://协议头
                        "file://$url"
                    } else {
                        // 网络URL，处理rtp/udp协议
                        url.replace("rtp://","rtp://@").replace("udp://","udp://@")
                    }
                }
                val uri = Uri.parse(processedUrl)
                val media = Media(libVLC, uri)
                var headers: Map<String, String> = playData.headers ?: emptyMap()
                
                val userAgent = headers["User-Agent"] ?: headers["user-agent"] ?: ""
                val referer = headers["Referer"] ?: headers["referer"] ?: ""
                headers = headers - "User-Agent" - "user-agent" - "Referer" - "referer"
                // 使用应用内日志系统
                logger.i("播放地址: ${uri.toString()}")
                logger.i("请求头: UA = $userAgent, Referer = $referer")
                
                // 动态m3u8是本地文件，需要指定HTTP访问方式来加载切片
                if (playData.isDynamicM3u8) {
                    // 使用input-slave选项指定HTTP访问，VLC会使用HTTP来加载切片
                    // 参考: https://wiki.videolan.org/VLC_command_line_help/
                    media.addOption(":input-slave=http")
                }
                
                if (userAgent.isNotEmpty()) {
                    media.addOption(":http-user-agent=$userAgent")
                }
                if(!isVLC4){
                    logger.i("当前字幕轨道：${subtitleTrack}, 音频轨道：${audioTrack}")
                    subtitleTrack?.let{
                        media.addOption(":sub-track-id=${it}")
                    }
                    audioTrack?.let{
                        media.addOption(":audio-track-id=${it}")
                    }
                }
                if (referer != null && referer.isNotEmpty()) {
                    media.addOption(":http-referrer=$referer")
                }
                // 设置其他选项
                if (uri.toString().startsWith("rtsp://") || uri.toString().startsWith("rtp://")) {
                    if (Configs.videoPlayerRtspTransport == Configs.RtspTransport.TCP) {
                        media.addOption(":rtsp-tcp")
                    }
                }

                // 代理配置
                val effectiveProxy = resolveEffectiveProxy(playData.url)
                if (!effectiveProxy.isNullOrBlank()) {
                    try {
                        val proxyUri = android.net.Uri.parse(effectiveProxy)
                        val scheme = proxyUri.scheme?.lowercase()
                        when (scheme) {
                            "socks", "socks5", "socks4" -> {
                                // VLC使用专门的socks选项
                                val proxyHost = proxyUri.host
                                val proxyPort = proxyUri.port.takeIf { it > 0 } ?: 1080
                                media.addOption(":socks=$proxyHost:$proxyPort")
                                logger.i("应用SOCKS5代理: $effectiveProxy")
                            }
                            else -> {
                                // HTTP/HTTPS代理使用http-proxy选项
                                media.addOption(":http-proxy=$effectiveProxy")
                                logger.i("应用HTTP代理: $effectiveProxy")
                            }
                        }
                    } catch (e: Exception) {
                        // 解析失败，尝试按HTTP代理处理
                        media.addOption(":http-proxy=$effectiveProxy")
                        logger.i("应用代理: $effectiveProxy")
                    }
                }

                if (Configs.videoPlayerForceSoftDecode) {
                    media.setHWDecoderEnabled(false, false)
                } else {
                    media.setHWDecoderEnabled(true, true)
                }
                media.addOption(":sub-language=${Locale.getDefault().language}")
                try {
                    withContext(Dispatchers.IO) {
                        if (mediaPlayer?.isReleased == false) {
                            mediaPlayer?.setMedia(media)
                        }
                    }
                } finally {
                    media.release()
                }
                if (mediaPlayer?.isReleased == false) {
                    mediaPlayer?.setVideoTitleDisplay(MediaPlayer.Position.Disable, 0)
                    setPlay()
                }
            }
        }
    }
    private fun setPlay(){
        mediaPlayer?.let {
            if (!it.isReleased && !it.isPlaying() && it.getVLCVout().areViewsAttached()){
                triggerPrepared()
                coroutineScope.launch(Dispatchers.IO) {
                    if (!it.isReleased && !it.isPlaying()) {
                        it.play()
                    }
                }
            }
        }
    }
    override fun play() {
        if (!initialized) return
        setPlay()
    }
    
    override fun pause() {
        if (!initialized) return
        val player = mediaPlayer
        coroutineScope.launch(Dispatchers.IO) {
            player?.let {
                if (!it.isReleased)
                    it.pause()
            }
        }
    }
    
    override fun stop() {
        if (!initialized) return
        val player = mediaPlayer
        coroutineScope.launch(Dispatchers.IO) {
            player?.let {
                if (!it.isReleased)
                    it.stop()
            }
        }
    }
    
    override fun seekTo(position: Long) {
        if (!initialized) return
        mediaPlayer?.let {
            if (!it.isReleased)
                it.setTime(position)
        }
    }
    
    override fun setVolume(volume: Float) {
        if (!initialized) return
        mediaPlayer?.let {
            if (!it.isReleased)
                it.setVolume((volume.coerceIn(0f, 1f) * 100).roundToInt())
        }
    }
    
    override fun getVolume(): Float {
        if (!initialized) return 0f
        mediaPlayer?.let {
            return if (!it.isReleased)
                it.volume.toFloat() / 100f else 1f
        }
        return 0f
    }

    override fun setSpeed(speed: Float) {
        if (!initialized) return
        mediaPlayer?.let {
            if (!it.isReleased)
                it.setRate(speed)
        }
    }

    override fun getSpeed(): Float {
        if (!initialized) return 1f
        mediaPlayer?.let {
            return if (!it.isReleased)
                it.rate else 1f
        }
        return 1f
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
        mediaPlayer?.let {
            if (isVLC4) {
                // it.unselectTrackType(IMedia.Track.Type.Audio)
                // if (track?.index != null && track.index >= 0 && track.index < trackIDStringList.size) {
                //     it.selectTrack(trackIDStringList[track.index])
                // }
            }else{
                it.setAudioTrack(track?.index ?: audioTrackDisabledID ?: -1)
                // if (track?.index != null)
                //     audioTrack = track.index
                // else
                //     audioTrack = audioTrackDisabledID
                // line?.let { line ->
                //     prepare(line)
                // }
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
        val subSurfaceView = subtitleSurfaceView
        val subTextureView = subtitleTextureView

        // 视频Surface必须有效
        val hasVideoSurface = when {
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
                if (surfaceView != null) {
                    player.getVLCVout().setVideoView(surfaceView)
                } else {
                    player.getVLCVout().setVideoView(textureView)
                }
                player.getVLCVout().let { vlcVout ->
                    vlcVout.removeCallback(this@VLCVideoPlayer)
                    vlcVout.addCallback(this@VLCVideoPlayer)
                    vlcVout.attachViews(this@VLCVideoPlayer)
                }
            }
            return true
        }
        return false
    }

    override fun onSurfacesCreated(vlcVout: IVLCVout) {
        // 设置视频输出表面创建完成
        val view: View = (currentSurfaceView ?: currentTextureView)!!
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
        currentSurfaceView = surfaceView
        currentTextureView = null
        processSurfaceView(surfaceView)
    }
    
    override fun setVideoTextureView(textureView: TextureView) {
        currentTextureView = textureView
        currentSurfaceView = null
        processTextureView(textureView)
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
        applySurfaceFrameRate(currentSurfaceView?.getHolder()?.getSurface(), frameRate)
    }

    override fun reattachSurface() {
        setVideoView()
    }

    fun setViewSize(width: Int, height: Int) {
        val applyWidth = if (width <= 0) ViewGroup.LayoutParams.MATCH_PARENT else width
        val applyHeight = if (height <= 0) ViewGroup.LayoutParams.MATCH_PARENT else height
        if(width > 0 && height > 0){
            mediaPlayer?.let {
                it.setAspectRatio("${applyWidth}:${applyHeight}")
                it.getVLCVout().setWindowSize(applyWidth, applyHeight)
            }
        }
        currentSurfaceView?.layoutParams = currentSurfaceView?.layoutParams?.apply {
            this.width = applyWidth
            this.height = applyHeight
        }
        currentTextureView?.layoutParams = currentTextureView?.layoutParams?.apply {
            this.width = applyWidth
            this.height = applyHeight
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
        initJob?.cancel()
        initJob = null
        initialized = false
        asrTapCollectJob?.cancel()
        asrTapCollectJob = null
        asrSubtitleCollectJob?.cancel()
        asrSubtitleCollectJob = null
        vlcAudioTap?.close()
        vlcAudioTap = null
        asrPipeline?.stop()
        asrPipeline = null
        super.release()
        val player = mediaPlayer
        val vlc = libVLC
        mediaPlayer = null
        libVLC = null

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

    override fun onEvent(event: MediaPlayer.Event?) {
        if (event == null) return
        when (event.type) {
            MediaPlayer.Event.MediaChanged -> {
                updateMetadata()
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
                triggerBuffering(false)
                triggerIsPlayingChanged(false)
                triggerPlaybackEnded()
            }
            MediaPlayer.Event.EncounteredError -> {
                triggerBuffering(false)
                triggerError(PlaybackException("Play Failed", event.type))
            }
            MediaPlayer.Event.TimeChanged -> {
                triggerCurrentPosition(event.getTimeChanged())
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
                updateMetadata()
            }
            MediaPlayer.Event.ESDeleted -> {
                updateMetadata()
            }
            MediaPlayer.Event.ESSelected -> {
                updateMetadata()
            }
            MediaPlayer.Event.RecordChanged -> {
                
            }
        }
    }
}
