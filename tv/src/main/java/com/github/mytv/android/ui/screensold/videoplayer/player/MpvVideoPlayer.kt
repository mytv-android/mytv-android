package com.github.mytv.android.ui.screensold.videoplayer.player

import android.app.ActivityManager
import android.content.Context
import android.graphics.SurfaceTexture
import android.os.Build
import android.os.SystemClock
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.TextureView
import android.view.WindowManager
import androidx.media3.ui.CaptionStyleCompat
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
import com.github.mytv.core.data.entities.channel.ChannelLine
import com.github.mytv.core.data.utils.Logger
import `is`.xyz.mpv.MPVLib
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.net.URI
import java.util.Locale
import kotlin.coroutines.resumeWithException
import kotlin.math.roundToInt

/**
 * MPV 内核（libmpv + libplayer），原生库按需下载。
 *
 * 原生字幕由内核渲染；ASR/领先 ASR 走与 VLC 相同的 Media3 旁路解码（mpv 没有 PCM tap）。
 * 所有 mpv 调用下 IO 线程并串行化，事件回调按当前源 generation 过滤，
 * 避免旧源的 END_FILE/轨道事件串到新源。
 */
class MpvVideoPlayer(
    private val context: Context,
    private val coroutineScope: CoroutineScope,
) : VideoPlayer(coroutineScope), MPVLib.EventObserver {

    private val logger = Logger.create("MpvVideoPlayer")
    private val kernelMutex = Mutex()
    private val nativeLock = Any()
    private val surfaceEpoch = java.util.concurrent.atomic.AtomicLong(0)

    @Volatile private var initialized = false
    /** MPVLib.create 是否已执行（init 前被取消时也要销毁句柄）。 */
    @Volatile private var createdNative = false
    @Volatile private var destroyed = false
    private var initRetryCount = 0
    @Volatile private var playbackGeneration = 0L
    @Volatile private var stopping = false
    @Volatile private var stoppingSince = 0L
    @Volatile private var userPaused = false
    @Volatile private var pausedForCache = false
    @Volatile private var seeking = false
    @Volatile private var lastPause = false
    @Volatile private var readyTriggeredForGeneration = -1L
    @Volatile private var attachedSurface: Surface? = null

    private var initJob: Job? = null
    private var prepareJob: Job? = null
    private var positionJob: Job? = null
    private var metadataJob: Job? = null
    private var componentReadyRetryJob: Job? = null

    private var cacheSurfaceView: SurfaceView? = null
    private var surfaceHolderCallback: SurfaceHolder.Callback? = null
    private var cacheSurfaceTexture: Surface? = null
    private var rawVideoSurface: Surface? = null

    private var cachedVolume = 1f
    private var appliedSpeed = 1f
    private var cachedDurationMs = 0L
    private var requestedFrameRate = -1f

    /**
     * 零拷贝 mediacodec 直通在本机是否已被证实不可用（取不到帧）。
     * 厂商 OMX 解码器上这条 AImageReader 路径会出画面后冻结甚至黑屏，
     * 命中一次后本进程内不再尝试，直接走 mediacodec-copy。
     */
    @Volatile private var zeroCopyHwdecBroken = false
    /** 当前实际生效的 hwdec（mpv 的 hwdec-current 属性推送），用于判定零拷贝是否在用。 */
    @Volatile private var activeHwdec = ""

    // ---- ASR / 领先 ASR：复用 VLC 的旁路方案（MPV 没有原生 PCM tap）----
    private var sourceAheadEligible = false
    private var aheadRunning = false
    private var resumeAheadSource: HlsAheadSource? = null
    private var resumeAheadOnPlay = false
    private var activeAheadSource: HlsAheadSource? = null
    private var selectedAudioIdentity: VlcAudioTrackIdentity? = null
    private var audioSelectionExplicitlyDisabled = false
    private var latestAheadGeneration = SourceGeneration(0L)
    @Volatile private var lastPlaybackPositionMs = 0L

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
        adapter = MpvAheadAdapter(),
    )

    override val rendersTextSubtitlesNatively: Boolean = true
    override val supportsColdStartLoadTimeoutRetry: Boolean = true

    override fun initialize() {
        super.initialize()
        MPVLib.addObserver(this)
        startNativeInitIfNeeded()
    }

    private fun startNativeInitIfNeeded() {
        if (initialized || initJob?.isActive == true) return
        initJob = coroutineScope.launch(Dispatchers.IO) {
            if (!NativeLibraryManager.ensureLoaded(NativeComponent.MPV)) {
                triggerError(PlaybackException.COMPONENT_NOT_READY)
                watchComponentReadyForRetry()
                return@launch
            }
            // 上一个实例的 destroy 在别处异步进行，且它自己也要拿 nativeLifecycleMutex。
            // 必须先在锁外等它让出全局句柄，否则新实例持锁空等，旧实例反而永远拿不到锁。
            var waitedForPrevious = 0L
            while (!destroyed) {
                val other = synchronized(instanceLock) { activeInstance }
                if (other == null || other === this@MpvVideoPlayer) break
                if (waitedForPrevious >= PREVIOUS_INSTANCE_WAIT_MS) {
                    logger.e("MPV 内核只支持同时运行一个实例，等待旧实例销毁超时，稍后重试")
                    scheduleInitRetry()
                    return@launch
                }
                delay(20)
                waitedForPrevious += 20
            }
            // 同样限时等锁：旧实例的 destroy 可能卡在 native（不响应取消），会永久占着
            // 这把锁；无限等下去这个实例就再也起不来。
            var lockWaited = 0L
            while (!nativeLifecycleMutex.tryLock()) {
                if (destroyed) return@launch
                if (lockWaited >= DESTROY_LOCK_WAIT_MS) {
                    logger.e("MPV 初始化等生命周期锁超时，稍后重试")
                    scheduleInitRetry()
                    return@launch
                }
                delay(20)
                lockWaited += 20
            }
            try {
                if (destroyed) return@launch
                synchronized(instanceLock) { activeInstance = this@MpvVideoPlayer }
                try {
                    MPVLib.create(context.applicationContext)
                    createdNative = true
                    applyPreInitOptions()
                    MPVLib.init()
                    applyPostInitOptions()
                    synchronized(nativeLock) {
                        if (destroyed) {
                            runCatching { MPVLib.destroy() }
                            createdNative = false
                            releaseInstance()
                            return@launch
                        }
                        initialized = true
                    }
                    initRetryCount = 0
                    logger.i("MPV 内核初始化完成")
                    withContext(Dispatchers.Main) { reattachSurface() }
                } catch (e: CancellationException) {
                    // 实例被 release（换内核/退出播放页）取消，不是初始化故障；
                    // 必须让出全局句柄，否则下一个实例会一直等它。
                    // 与 release() 的销毁串行化，避免并发 destroy 同一个句柄。
                    logger.i("MPV 初始化被取消")
                    synchronized(nativeLock) {
                        // create 之后才会走到 init；只有真正建过句柄才能 destroy，
                        // 否则会作用到别的实例或空句柄上
                        if (initialized || createdNative) {
                            runCatching { MPVLib.destroy() }
                        }
                        createdNative = false
                        initialized = false
                    }
                    releaseInstance()
                    throw e
                } catch (t: Throwable) {
                    logger.e("MPV 初始化失败: ${t.message}", t)
                    runCatching { MPVLib.destroy() }
                    synchronized(nativeLock) {
                        initialized = false
                        createdNative = false
                    }
                    releaseInstance()
                    triggerError(PlaybackException("MPV_ERROR_INIT", ERROR_PREPARE, t.message))
                }
            } finally {
                nativeLifecycleMutex.unlock()
            }
        }
    }

    /** 旧实例迟迟不让出全局句柄时，隔一会儿再试；不能只报错一次就永久卡住。 */
    private fun scheduleInitRetry() {
        if (destroyed || initRetryCount >= MAX_INIT_RETRIES) {
            if (!destroyed) {
                // 重试耗尽说明旧实例永远让不出句柄了（native 调用卡死，连带把锁也占住）。
                // 换台解决不了，只能重启播放进程：系统会重建 Activity，播放页重新起播。
                logger.e("MPV 等待旧实例让出句柄重试 $initRetryCount 次仍失败，重启播放进程")
                restartPlayerProcess()
            }
            return
        }
        initRetryCount++
        coroutineScope.launch {
            delay(INIT_RETRY_DELAY_MS)
            if (destroyed || initialized) return@launch
            startNativeInitIfNeeded()
            initJob?.join()
            // 重试期间用户可能已经换台/停止，只有仍在播同一条线路才补一次起播
            if (initialized) line?.let { prepare(it) }
        }
    }

    private fun watchComponentReadyForRetry() {
        if (componentReadyRetryJob?.isActive == true) return
        if (NativeLibraryManager.currentState(NativeComponent.MPV) is ComponentState.Ready) return
        componentReadyRetryJob = coroutineScope.launch {
            NativeLibraryManager.state(NativeComponent.MPV).first { it is ComponentState.Ready }
            if (initialized) return@launch
            logger.i("MPV 组件就绪，自动重试起播")
            startNativeInitIfNeeded()
            initJob?.join()
            line?.let { prepare(it) }
        }
    }

    override fun prepare(line: ChannelLine) {
        super.prepare(line)
        aheadCoordinator.stop()
        stopAheadPipeline()
        sourceAheadEligible = false
        aheadRunning = false
        resumeAheadOnPlay = false
        resumeAheadSource = null
        activeAheadSource = null
        selectedAudioIdentity = null
        // 换源时音频选择回到“未显式关闭”，等新源的轨道信息再判定
        audioSelectionExplicitlyDisabled = false
        lastPlaybackPositionMs = 0L
        clearAheadSubtitleState()
        val generation = ++playbackGeneration
        readyTriggeredForGeneration = -1L
        stopping = false
        pausedForCache = false
        seeking = false
        lastPause = false
        cachedDurationMs = 0L
        stopPositionPoll()
        prepareJob?.cancel()
        prepareJob = coroutineScope.launch(Dispatchers.IO) {
            initJob?.join()
            if (!initialized) {
                // initJob 结束但没初始化成功：可能是等旧实例超时被推迟（组件其实已就绪），
                // 也可能组件真的没装。前者不能当成 COMPONENT_NOT_READY——那样既误报，
                // watchComponentReadyForRetry 又因为状态已是 Ready 而直接返回，只能换台恢复。
                if (NativeLibraryManager.currentState(NativeComponent.MPV) is ComponentState.Ready) {
                    // 组件在盘上：交给初始化重试链，成功后由它重新 prepare 起播。
                    // 不在这里 join，避免换台时主流程被 3 秒等待卡住。
                    logger.i("MPV 内核尚未就绪，安排初始化重试")
                    scheduleInitRetry()
                    return@launch
                }
                triggerError(PlaybackException.COMPONENT_NOT_READY)
                watchComponentReadyForRetry()
                return@launch
            }
            val playData = try {
                getPlayableData()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.e("获取播放地址失败: ${e.message}", e)
                triggerError(PlaybackException("MPV_ERROR_PLAY_DATA", ERROR_PLAY_DATA, e.message))
                return@launch
            } ?: return@launch
            if (generation != playbackGeneration || destroyed) return@launch
            startAheadSidecarIfEligible(playData)
            val url = normalizeUrl(playData.url)
            kernelMutex.withLock {
                if (generation != playbackGeneration || destroyed || !initialized) return@withLock
                try {
                    stopping = true
                    stoppingSince = SystemClock.elapsedRealtime()
                    withContext(Dispatchers.Main) {
                        if (generation == playbackGeneration) triggerPrepared()
                    }
                    // 降级后这里要保证新起播不再落到零拷贝（属性可能随 loadfile 回到默认）
                    MPVLib.setPropertyString("hwdec", hwdecOption())
                    applyAv3aOptions()
                    applySubtitleStyleOptions()
                    applyVideoFilterOptions()
                    applyHeaderAndProxyOptions(playData)
                    applyLavfProbeOptions(playData)
                    MPVLib.setPropertyString("vid", "auto")
                    MPVLib.setPropertyString("aid", "auto")
                    MPVLib.setPropertyString("keepaspect", "no")
                    MPVLib.command(arrayOf("loadfile", url, "replace"))
                    MPVLib.setPropertyString("pause", if (userPaused) "yes" else "no")
                } catch (e: CancellationException) {
                    // 换台/停止取消了本次 prepare，不是播放故障
                    throw e
                } catch (t: Throwable) {
                    logger.e("MPV 起播失败: ${t.message}", t)
                    triggerError(PlaybackException("MPV_ERROR_PREPARE", ERROR_PREPARE, t.message))
                }
            }
        }
    }

    private fun normalizeUrl(url: String): String {
        return if (url.startsWith("/") || url.startsWith("data/user") || !url.contains("://")) {
            "file://$url"
        } else {
            url.replace("rtp://", "rtp://@").replace("udp://", "udp://@")
        }
    }

    private fun hwdecOption(): String {
        if (Configs.videoPlayerForceSoftDecode) return "no"
        return if (zeroCopyHwdecBroken) "mediacodec-copy" else "mediacodec,mediacodec-copy"
    }

    /**
     * 零拷贝直通（AImageReader）在厂商 OMX 解码器上会出画面后冻结：音频时间照常
     * 前进，但渲染链拿不到新帧。命中一次后本进程内改用 mediacodec-copy。
     */
    private fun degradeFromZeroCopy(reason: String) {
        if (zeroCopyHwdecBroken || destroyed) return
        zeroCopyHwdecBroken = true
        val generation = playbackGeneration
        logger.e("MPV 零拷贝直通异常（$reason），降级 mediacodec-copy 并重新起播")
        coroutineScope.launch(Dispatchers.IO) {
            kernelMutex.withLock {
                if (destroyed || generation != playbackGeneration) return@withLock
                runCatching { MPVLib.setPropertyString("hwdec", "mediacodec-copy") }
            }
            // 降级期间用户已换台就不再打断新源；新源起播时 prepare 会用降级后的选项
            if (destroyed || generation != playbackGeneration) return@launch
            withContext(Dispatchers.Main) {
                if (!destroyed && generation == playbackGeneration) line?.let { prepare(it) }
            }
        }
    }

    /** 在 create 之后、init 之前下发：mpv 只接受初始化前的选项。 */
    private fun applyPreInitOptions() {
        val mpvDir = File(context.cacheDir, "mpv").also { it.mkdirs() }.absolutePath
        MPVLib.setOptionString("config", "yes")
        MPVLib.setOptionString("config-dir", mpvDir)
        MPVLib.setOptionString("gpu-shader-cache-dir", mpvDir)
        MPVLib.setOptionString("icc-cache-dir", mpvDir)
        MPVLib.setOptionString("profile", "fast")
        // mpv 的 auto 属于 auto-safe：不在 hwdec 白名单里的方法会被直接跳过。v0.41.0 的
        // mediacodec 没有白名单标志，只写 auto 会退到 mediacodec-copy——没有 Surface，
        // 每帧都要拷回内存。显式列出两者，让 mediacodec 直通优先。
        MPVLib.setOptionString("hwdec", hwdecOption())
        MPVLib.setOptionString("hwdec-codecs", "all")
        MPVLib.setOptionString("vd-lavc-fast", "yes")
        MPVLib.setOptionString("vd-lavc-skiploopfilter", "nonkey")
        MPVLib.setOptionString("vd-lavc-film-grain", "auto")
        MPVLib.setOptionString("vo", "gpu")
        MPVLib.setOptionString("gpu-context", "android")
        MPVLib.setOptionString("opengl-es", "yes")
        displayRefreshRate()?.let { MPVLib.setOptionString("display-fps-override", it.toString()) }
        MPVLib.setOptionString("ao", "audiotrack,opensles")
        MPVLib.setOptionString("video-sync", "audio")
        MPVLib.setOptionString("tone-mapping", "auto")
        MPVLib.setOptionString("hdr-compute-peak", "yes")
        MPVLib.setOptionString("target-colorspace-hint", "yes")

        // 解码线程上限：TV 盒子核数多，libavcodec 默认线程数会把内存吃爆。
        val decodeThreads = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
        MPVLib.setOptionString("vd-lavc-threads", decodeThreads.toString())

        // 探测策略与 IJK/FS 对齐：开启「更好的视频探测」时给足分析时间，否则偏向快速起播。
        val betterDetection = Configs.videoPlayerApplyBetterDetection
        MPVLib.setOptionString(
            "demuxer-lavf-probesize",
            if (betterDetection) "5000000" else "102400",
        )
        MPVLib.setOptionString(
            "demuxer-lavf-analyzeduration",
            if (betterDetection) "2.5" else "0.1",
        )

        // 前向缓存保持参考实现的保守档，不按缓存秒数无限放大；读取窗口按设置值限制在 1..30 秒。
        val lowRam = runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            am.isLowRamDevice || am.memoryClass <= 128
        }.getOrDefault(false)
        val forwardCacheMb = if (lowRam || Build.VERSION.SDK_INT < Build.VERSION_CODES.N) 32 else 64
        val backCacheMb = 8
        val readaheadSecs = (Configs.videoPlayerBufferTime / 1000.0).coerceIn(1.0, 30.0)
        MPVLib.setOptionString("demuxer-max-bytes", (forwardCacheMb * 1024 * 1024).toString())
        MPVLib.setOptionString("demuxer-max-back-bytes", (backCacheMb * 1024 * 1024).toString())
        MPVLib.setOptionString("demuxer-readahead-secs", readaheadSecs.toString())
        logger.i(
            "MPV 缓冲: forward=${forwardCacheMb}MB back=${backCacheMb}MB " +
                "readahead=${readaheadSecs}s bufferTime=${Configs.videoPlayerBufferTime}ms lowRam=$lowRam",
        )
        MPVLib.setOptionString("tls-verify", "no")
        MPVLib.setOptionString("ytdl", "no")
        MPVLib.setOptionString("keep-open", "always")
        MPVLib.setOptionString("force-window", "no")
        // init 之后设置 idle 无效：必须让 mpv 在空播放列表时也保持存活，换源才不销毁实例
        MPVLib.setOptionString("idle", "yes")
        MPVLib.setOptionString("input-default-bindings", "no")
        MPVLib.setOptionString("save-position-on-quit", "no")
        MPVLib.setOptionString("alang", "en,eng,zh,chi,chs,sc,zh-hans")
        MPVLib.setOptionString("slang", "zh,chi,chs,sc,zh-hans,en,eng")
        MPVLib.setOptionString(
            "rtsp-transport",
            if (Configs.videoPlayerRtspTransport == Configs.RtspTransport.TCP) "tcp" else "udp",
        )
        val timeoutMs = Configs.videoPlayerLoadTimeout.coerceAtLeast(1_000)
        MPVLib.setOptionString("demuxer-lavf-o", lavfOptionsString(earlyExit = false))
        MPVLib.setOptionString(
            "network-timeout",
            (timeoutMs / 1000.0).coerceAtLeast(1.0).toString(),
        )
    }

    /** init 之后订阅事件属性（选项必须走属性接口才会即时生效）。 */
    private fun applyPostInitOptions() {
        MPVLib.observeProperty("pause", MPVLib.MpvFormat.MPV_FORMAT_FLAG)
        MPVLib.observeProperty("hwdec-current", MPVLib.MpvFormat.MPV_FORMAT_STRING)
        MPVLib.observeProperty("paused-for-cache", MPVLib.MpvFormat.MPV_FORMAT_FLAG)
        MPVLib.observeProperty("track-list", MPVLib.MpvFormat.MPV_FORMAT_NONE)
        MPVLib.observeProperty("seeking", MPVLib.MpvFormat.MPV_FORMAT_FLAG)
        MPVLib.observeProperty("video-params", MPVLib.MpvFormat.MPV_FORMAT_NONE)
    }

    private fun displayRefreshRate(): Float? {
        return runCatching {
            val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
                ?: return null
            @Suppress("DEPRECATION")
            val display = windowManager.defaultDisplay ?: return null
            val rate = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                display.mode?.refreshRate ?: display.refreshRate
            } else {
                display.refreshRate
            }
            rate.takeIf { it > 0f }
        }.getOrNull()
    }

    private fun applySubtitleStyleOptions() {
        val cfg = Configs.uiVideoPlayerSubtitle
        if (cfg.useSystemDefault) {
            runCatching { MPVLib.setPropertyString("sub-ass-override", "yes") }
            return
        }
        val style = cfg.style
        val values = mapOf(
            "sub-font-size" to (cfg.textSize / 70f * 38f).coerceIn(4f, 120f).roundToInt().toString(),
            "sub-color" to argbHex(style.foregroundColor),
            "sub-back-color" to argbHex(style.backgroundColor),
            "sub-shadow-color" to argbHex(style.backgroundColor),
            "sub-border-color" to argbHex(style.edgeColor),
            "sub-border-size" to (if (style.edgeType == CaptionStyleCompat.EDGE_TYPE_NONE) 0f else 1.5f)
                .toString(),
            "sub-margin-y" to (cfg.bottomPaddingFraction.coerceIn(0f, 0.5f) * 1080f)
                .roundToInt().toString(),
            "sub-ass-override" to if (cfg.isApplyEmbeddedStyles) "no" else "force",
        )
        values.forEach { (name, value) ->
            runCatching { MPVLib.setPropertyString(name, value) }
                .onFailure { logger.w("设置 $name=$value 失败: ${it.message}") }
        }
    }

    /**
     * 画面滤镜：预设翻译成 mpv 的 vf 链（lavfi 调 libavfilter），自定义则原样使用用户表达式。
     * 解析失败的滤镜链 mpv 会在打开文件时丢弃，不会影响播放。
     */
    private fun applyVideoFilterOptions() {
        val vf = when (Configs.videoPlayerMpvFilterPreset) {
            Configs.MpvFilterPreset.OFF -> ""
            Configs.MpvFilterPreset.SHARPEN -> {
                val amount = when (Configs.videoPlayerMpvFilterStrength) {
                    Configs.MpvFilterStrength.LOW -> 0.5f
                    Configs.MpvFilterStrength.MEDIUM -> 0.85f
                    Configs.MpvFilterStrength.HIGH -> 1.2f
                }
                "lavfi=[unsharp=5:5:$amount:3:3:${amount / 2}]"
            }

            Configs.MpvFilterPreset.DENOISE -> when (Configs.videoPlayerMpvFilterStrength) {
                Configs.MpvFilterStrength.LOW -> "lavfi=[hqdn3d=2:1:3:2]"
                Configs.MpvFilterStrength.MEDIUM -> "lavfi=[hqdn3d=4:3:6:4]"
                Configs.MpvFilterStrength.HIGH -> "lavfi=[hqdn3d=6:4:9:6]"
            }

            Configs.MpvFilterPreset.COLOR -> when (Configs.videoPlayerMpvFilterStrength) {
                Configs.MpvFilterStrength.LOW -> "lavfi=[eq=saturation=1.05:contrast=1.02]"
                Configs.MpvFilterStrength.MEDIUM -> "lavfi=[eq=saturation=1.1:contrast=1.05]"
                Configs.MpvFilterStrength.HIGH -> "lavfi=[eq=saturation=1.2:contrast=1.08]"
            }

            Configs.MpvFilterPreset.DEINTERLACE -> "lavfi=[bwdif]"
            Configs.MpvFilterPreset.CUSTOM -> Configs.videoPlayerMpvFilterCustom.trim()
        }
        runCatching { MPVLib.setPropertyString("vf", vf) }
            .onFailure { logger.w("设置 vf 失败: ${it.message}") }
        if (vf.isNotEmpty()) logger.i("MPV 画面滤镜: $vf")
    }

    /** Android ARGB → mpv 的 #RRGGBBAA（mpv 把最后两位当透明度）。 */
    private fun argbHex(color: Int): String = String.format(
        Locale.US,
        "#%02X%02X%02X%02X",
        (color shr 16) and 0xFF,
        (color shr 8) and 0xFF,
        color and 0xFF,
        (color ushr 24) and 0xFF,
    )

    private var av3aModelFile: File? = null
    private var av3aModelChecked = false
    private var appliedAudioChannelsLayout: String? = null

    private fun applyAv3aOptions() {
        if (!av3aModelChecked) {
            av3aModelChecked = true
            av3aModelFile = copyAv3aModelToCache()
        }
        av3aModelFile?.let { file ->
            runCatching {
                MPVLib.setPropertyString("ad-lavc-o", "av3a_model_path=${file.absolutePath}")
            }.onFailure { logger.w("设置 AV3A 模型失败: ${it.message}") }
        }
        // 新源先回到系统默认布局；确认选中的是 AV3A 后再按设备能力钳制。
        appliedAudioChannelsLayout = null
        applyAudioChannelsLayout(isAv3a = false)
    }

    /**
     * mpv 的 Android 音频输出最高 7.1，且仅对 AV3A 按设备上报能力钳制
     * （与 IJK/FS 的 max-audio-output-channels 口径一致），其它编码不动全局布局。
     */
    private fun applyAudioChannelsLayout(isAv3a: Boolean) {
        val layout = if (isAv3a) {
            val bufferMax = MultichannelOutputProbe.maxBufferSizeChannels()
            val sinkMax = MultichannelOutputProbe.sinkReportedMaxChannels(context)
            val maxChannels = sinkMax?.coerceAtMost(bufferMax) ?: bufferMax
            when {
                maxChannels >= 8 -> "7.1"
                maxChannels >= 6 -> "5.1"
                maxChannels >= 2 -> "stereo"
                else -> "mono"
            }.also {
                logger.i("AV3A 输出声道: sink=$sinkMax buffer=$bufferMax -> $it")
            }
        } else {
            "auto-safe"
        }
        if (layout == appliedAudioChannelsLayout) return
        appliedAudioChannelsLayout = layout
        runCatching { MPVLib.setPropertyString("audio-channels", layout) }
            .onFailure { logger.w("设置 audio-channels=$layout 失败: ${it.message}") }
    }

    private fun copyAv3aModelToCache(): File? = runCatching {
        val file = File(context.cacheDir, "mpv_av3a_model.bin")
        if (!file.exists() || file.length() == 0L) {
            context.assets.open("model.bin").use { input ->
                file.outputStream().use(input::copyTo)
            }
        }
        file
    }.onFailure { logger.e("复制av3a模型文件失败: ${it.message}") }.getOrNull()

    private fun applyHeaderAndProxyOptions(playData: ExtractedPlayData) {
        val headers = playData.headers ?: emptyMap()
        val userAgent = headers.entries
            .firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }
            ?.value
            ?.takeIf { it.isNotBlank() }
            ?: Configs.videoPlayerUserAgent
        if (userAgent.isNotBlank()) {
            MPVLib.setPropertyString("user-agent", userAgent)
        }
        val extraHeaders = headers
            .filterKeys { !it.equals("User-Agent", ignoreCase = true) }
            .filterValues { it.isNotBlank() }
        // 属性会跨源保留，没有新头时显式清空，避免沿用上一个频道的请求头。
        MPVLib.setPropertyString(
            "http-header-fields",
            extraHeaders.entries.joinToString(",") { "${it.key}: ${it.value}" },
        )

        val proxy = resolveEffectiveProxy(playData.url)?.takeIf { it.isNotBlank() }
        if (proxy != null) {
            val scheme = runCatching {
                android.net.Uri.parse(proxy).scheme?.lowercase(Locale.US)
            }.getOrNull()
            if (scheme == "socks" || scheme == "socks5" || scheme == "socks4" || scheme == "socks5h") {
                // mpv 0.41 的 lavf 流层没有 SOCKS 支持（http-proxy 只做 HTTP CONNECT）。
                logger.w("MPV 不支持 SOCKS 代理，已跳过: $proxy")
                MPVLib.setPropertyString("http-proxy", "")
            } else {
                MPVLib.setPropertyString("http-proxy", proxy)
            }
        } else {
            MPVLib.setPropertyString("http-proxy", "")
        }
    }

    private fun lavfOptionsString(earlyExit: Boolean): String {
        val timeoutMs = Configs.videoPlayerLoadTimeout.coerceAtLeast(1_000)
        val base = "tls_verify=0,timeout=${timeoutMs * 1000},reconnect=1,reconnect_delay_max=30"
        return if (earlyExit) "$base,probe_early_exit=1" else base
    }

    /**
     * 直播源：FFmpeg 在首路音视频参数齐全时结束 find_stream_info，
     * TS 这类 NOHEADER 容器不再等满 analyzeduration；点播/文件不开启。
     */
    private fun applyLavfProbeOptions(playData: ExtractedPlayData) {
        val realtimeLive = isIjkRealtimeLiveSource(
            playData.url,
            Media3AudioSidecar.hasMedia3SourceEvidence(
                line?.manifestType,
                playData.url.substringBefore('?'),
            ),
        )
        MPVLib.setPropertyString("demuxer-lavf-o", lavfOptionsString(earlyExit = realtimeLive))
    }

    // ---------------------------------------------------------------- ASR / 领先 ASR

    /**
     * 与 VLC 相同：用同一 URL/请求头/代理起一条 Media3 旁路解码（[Media3AudioSidecar]），
     * 供 ASR 与领先 ASR 使用。MPV 没有原生 PCM tap，所以不走包级旁路。
     */
    private fun startAheadSidecarIfEligible(playData: ExtractedPlayData) {
        val currentLine = line ?: return
        // MPV 没有原生 PCM tap：普通 ASR 与领先 ASR 都靠这条旁路。
        // 不套 VLC 的 HLS 门槛——TS/FLV 也交给 Media3 解析；同步精度可能不如原生 tap，属于已知取舍。
        if (!playData.url.startsWith("http", ignoreCase = true)) return
        if (!Configs.videoPlayerRealTimeASR) return
        if (currentLine.licenseKey != null) {
            logger.i("ASR 旁路跳过：源受 DRM/许可保护")
            return
        }
        val path = playData.url.substringBefore('?')
        val httpStack = PlayerHttpStackFactory.create(buildPlayerHttpRequestConfig(playData))
        val source = HlsAheadSource(
            uri = playData.url,
            httpClient = createAheadHttpClient(httpStack),
            hasLicenseOrDrm = false,
            hlsEvidence = currentLine.manifestType == "hls" || path.endsWith(".m3u8", ignoreCase = true),
            decoderEligible = true,
            inheritedHeaders = httpStack.inheritedHeaders,
            sensitiveHeaderNames = httpStack.sensitiveHeaderNames,
            delegateMediaResolutionToDecoder = true,
            httpStack = httpStack,
        )
        activeAheadSource = source
        sourceAheadEligible = true
        if (shouldStartVlcAheadOnPrepare(sourceAheadEligible, audioSelectionExplicitlyDisabled)) {
            aheadRunning = true
            aheadCoordinator.start(source)
        }
    }

    private suspend fun createAheadPipelineSession(): AheadPipelineSession? {
        if (!asrEnabledForCurrentSource) return null
        val model = ASRModels.findById(Configs.videoPlayerASRModel) ?: return null
        return createPipelineSession(model)
    }

    private suspend fun createPipelineSession(model: ASRModel): AheadPipelineSession? =
        withContext(Dispatchers.IO) {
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

    private inner class MpvAheadAdapter : HlsAheadPlayerAdapter {
        override val fallbackAvailable: Boolean = false

        override fun playbackPositionUs(): Long =
            lastPlaybackPositionMs.coerceAtLeast(0L) * 1_000L

        override fun selectionPositionUs(): Long = playbackPositionUs()

        override fun selectedAudioObservation(): HlsAudioTrackObservation? =
            selectedAudioIdentity?.toObservation(latestAheadGeneration.value)

        override fun startFallback(generation: SourceGeneration) {
            // MPV 没有 PCM 输出回调，兜底只在旁路侧工作。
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

    private fun reconcileAheadWithSelectedAudio(meta: Metadata) {
        // meta.audio 可能是“第一个轨道”而非选中的轨道，判定是否禁音必须看 isSelected。
        val selected = meta.audioTracks.firstOrNull { it.isSelected == true }
        val observed = selected?.let { track ->
            track.index?.let { index ->
                VlcAudioTrackIdentity(index.toString(), null, track.language)
            }
        }
        if (observed != null) {
            audioSelectionExplicitlyDisabled = false
        } else if (meta.audioTracks.isNotEmpty()) {
            audioSelectionExplicitlyDisabled = true
        }
        val action = reconcileVlcAudioSelection(
            aheadRunning = aheadRunning,
            sourceAheadEligible = sourceAheadEligible,
            audioSelectionExplicitlyDisabled = audioSelectionExplicitlyDisabled,
            previousIdentity = selectedAudioIdentity,
            newIdentity = observed,
        )
        applyAudioReconcileAction(action, observed)
    }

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
                resumeAheadOnPlay = false
                resumeAheadSource = null
            }
        }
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
        return stack.client.newBuilder().followRedirects(false).build()
            .newCall(builder.build())
            .awaitAheadResponse()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun Call.awaitAheadResponse(): AheadHttpResponse =
        suspendCancellableCoroutine { continuation ->
            enqueue(object : okhttp3.Callback {
                override fun onFailure(call: Call, e: IOException) =
                    continuation.resumeWithException(e)

                override fun onResponse(call: Call, response: Response) {
                    // 只能调 cancel()：close() 会对未读完的响应体做阻塞 socket 读来回收连接。
                    continuation.resume(
                        MpvAheadResponse(call, response),
                        onCancellation = { _, value, _ -> value.cancel() },
                    )
                }
            })
            continuation.invokeOnCancellation { cancel() }
        }

    private class MpvAheadResponse(
        private val call: Call,
        private val response: Response,
    ) : AheadHttpResponse {
        override val status get() = response.code
        override val finalUri get() = URI(response.request.url.toString())
        override val responseHeaders get() = response.headers.toMultimap()
        override val byteStream get() = checkNotNull(response.body).byteStream()
        override fun cancel() = call.cancel()
        override fun close() = response.close()
    }

    override fun play() {
        userPaused = false
        if (resumeAheadOnPlay) {
            val source = resumeAheadSource
            resumeAheadOnPlay = false
            resumeAheadSource = null
            if (asrEnabledForCurrentSource && source != null && sourceAheadEligible &&
                !audioSelectionExplicitlyDisabled
            ) {
                activeAheadSource = source
                aheadRunning = true
                aheadCoordinator.start(source)
            }
        }
        applyPauseState(false)
    }

    override fun pause() {
        userPaused = true
        if (aheadRunning) {
            resumeAheadSource = activeAheadSource
            resumeAheadOnPlay = true
            aheadCoordinator.stop()
            clearAheadSubtitleState()
            aheadRunning = false
        }
        applyPauseState(true)
    }

    private fun applyPauseState(paused: Boolean) {
        if (!initialized || destroyed) return
        coroutineScope.launch(Dispatchers.IO) {
            kernelMutex.withLock {
                if (!initialized || destroyed) return@withLock
                runCatching { MPVLib.setPropertyString("pause", if (paused) "yes" else "no") }
            }
        }
    }

    override fun seekTo(position: Long) {
        if (!initialized || destroyed) return
        clearAheadSubtitleState()
        lastPlaybackPositionMs = position.coerceAtLeast(0L)
        if (aheadRunning) aheadCoordinator.seekTo(position.coerceAtLeast(0L) * 1_000L)
        coroutineScope.launch(Dispatchers.IO) {
            kernelMutex.withLock {
                if (!initialized || destroyed) return@withLock
                runCatching {
                    MPVLib.setPropertyString("time-pos", (position / 1000.0).toString())
                }
            }
        }
    }

    override fun setVolume(volume: Float) {
        cachedVolume = volume.coerceIn(0f, 1f)
        if (!initialized || destroyed) return
        coroutineScope.launch(Dispatchers.IO) {
            kernelMutex.withLock {
                if (!initialized || destroyed) return@withLock
                runCatching {
                    MPVLib.setPropertyString("volume", (cachedVolume * 100f).toString())
                }
            }
        }
    }

    override fun getVolume(): Float = cachedVolume

    override fun setSpeed(speed: Float) {
        appliedSpeed = speed.coerceAtLeast(0.01f)
        if (!initialized || destroyed) return
        coroutineScope.launch(Dispatchers.IO) {
            kernelMutex.withLock {
                if (!initialized || destroyed) return@withLock
                runCatching { MPVLib.setPropertyString("speed", appliedSpeed.toString()) }
            }
        }
    }

    override fun getSpeed(): Float = appliedSpeed

    override fun stop() {
        aheadCoordinator.stop()
        stopAheadPipeline()
        sourceAheadEligible = false
        aheadRunning = false
        resumeAheadOnPlay = false
        resumeAheadSource = null
        activeAheadSource = null
        selectedAudioIdentity = null
        lastPlaybackPositionMs = 0L
        super.stop()
        stopping = true
        stopPositionPoll()
        if (!initialized || destroyed) return
        coroutineScope.launch(Dispatchers.IO) {
            kernelMutex.withLock {
                if (!initialized || destroyed) return@withLock
                runCatching { MPVLib.command(arrayOf("stop")) }
                runCatching { MPVLib.command(arrayOf("playlist-clear")) }
            }
        }
    }

    override fun selectVideoTrack(track: Metadata.Video?) {
        setTrackProperty("vid", track?.index)
    }

    override fun selectAudioTrack(track: Metadata.Audio?) {
        setTrackProperty("aid", track?.index)
        val selectedIdentity = track?.let { selected ->
            selected.index?.let { index ->
                VlcAudioTrackIdentity(index.toString(), null, selected.language)
            }
        }
        audioSelectionExplicitlyDisabled = track == null
        if (audioSelectionExplicitlyDisabled && resumeAheadOnPlay) {
            resumeAheadOnPlay = false
            resumeAheadSource = null
        }
        val action = reconcileVlcAudioSelection(
            aheadRunning = aheadRunning,
            sourceAheadEligible = sourceAheadEligible,
            audioSelectionExplicitlyDisabled = audioSelectionExplicitlyDisabled,
            previousIdentity = selectedAudioIdentity,
            newIdentity = selectedIdentity,
        )
        applyAudioReconcileAction(action, selectedIdentity)
    }

    override fun selectSubtitleTrack(track: Metadata.Subtitle?) {
        setTrackProperty("sid", track?.index)
    }

    private fun setTrackProperty(property: String, index: Int?) {
        if (!initialized || destroyed) return
        val value = index?.toString() ?: "no"
        coroutineScope.launch(Dispatchers.IO) {
            kernelMutex.withLock {
                if (!initialized || destroyed) return@withLock
                runCatching { MPVLib.setPropertyString(property, value) }
            }
        }
    }

    override fun setVideoSurfaceView(surfaceView: SurfaceView) {
        if (cacheSurfaceView === surfaceView) return
        detachSurfaceHolder()
        releaseTextureSurface()
        rawVideoSurface = null
        cacheSurfaceView = surfaceView
        val callback = object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                attachSurface(holder.surface)
            }

            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                setVideoSurfaceSize(width, height)
            }

            override fun surfaceDestroyed(holder: SurfaceHolder) {
                if (attachedSurface === holder.surface) detachSurface()
            }
        }
        surfaceHolderCallback = callback
        surfaceView.holder.addCallback(callback)
        if (surfaceView.holder.surface.isValid) attachSurface(surfaceView.holder.surface)
    }

    override fun setVideoTextureView(textureView: TextureView) {
        detachSurfaceHolder()
        cacheSurfaceView = null
        releaseTextureSurface()
        rawVideoSurface = null
        textureView.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(
                surfaceTexture: SurfaceTexture,
                width: Int,
                height: Int,
            ) {
                releaseTextureSurface()
                val surface = Surface(surfaceTexture)
                cacheSurfaceTexture = surface
                attachSurface(surface)
            }

            override fun onSurfaceTextureSizeChanged(
                surfaceTexture: SurfaceTexture,
                width: Int,
                height: Int,
            ) {
            }

            override fun onSurfaceTextureDestroyed(surfaceTexture: SurfaceTexture): Boolean {
                if (attachedSurface === cacheSurfaceTexture) detachSurface()
                releaseTextureSurface()
                return true
            }

            override fun onSurfaceTextureUpdated(surfaceTexture: SurfaceTexture) {
            }
        }
        textureView.surfaceTexture?.let { surfaceTexture ->
            releaseTextureSurface()
            val surface = Surface(surfaceTexture)
            cacheSurfaceTexture = surface
            attachSurface(surface)
        }
    }

    override fun setVideoSurface(surface: Surface?) {
        detachSurfaceHolder()
        cacheSurfaceView = null
        releaseTextureSurface()
        rawVideoSurface = surface
        if (surface != null && surface.isValid) {
            attachSurface(surface)
        } else {
            detachSurface()
        }
    }

    override fun setVideoSurfaceSize(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        if (!initialized || destroyed) return
        coroutineScope.launch(Dispatchers.IO) {
            kernelMutex.withLock {
                if (!initialized || destroyed) return@withLock
                runCatching {
                    MPVLib.setPropertyString("android-surface-size", "${width}x$height")
                }
            }
        }
    }

    override fun setSubtitleSurfaceView(surfaceView: SurfaceView) {
        // 字幕由 mpv/libass 原生渲染进视频画面。
    }

    override fun setSubtitleTextureView(textureView: TextureView) {
        // 同上。
    }

    override fun setSurfaceFrameRate(frameRate: Float) {
        requestedFrameRate = frameRate
        if (frameRate >= 0f) {
            applySurfaceFrameRate(attachedSurface, frameRate)
        }
    }

    override fun reattachSurface() {
        val target = rawVideoSurface
            ?.takeIf { it.isValid }
            ?: cacheSurfaceTexture?.takeIf { it.isValid }
            ?: cacheSurfaceView?.holder?.surface?.takeIf { it.isValid }
        if (target != null) {
            attachSurface(target)
        } else {
            detachSurface()
        }
    }

    // 与 IJK 一致：Surface 绑定/解绑也是内核调用，下工作线程并串行化；主线程只记录目标。
    // surfaceEpoch 保证挂/解绑在 IO 池乱序执行时以最后一次请求为准。
    private fun attachSurface(surface: Surface) {
        if (!surface.isValid) return
        val epoch = surfaceEpoch.incrementAndGet()
        coroutineScope.launch(Dispatchers.IO) {
            kernelMutex.withLock {
                synchronized(nativeLock) {
                    if (!initialized || destroyed) return@withLock
                    if (surfaceEpoch.get() != epoch) return@withLock
                    if (attachedSurface === surface) return@withLock
                    if (attachedSurface != null) {
                        runCatching { MPVLib.detachSurface() }
                        attachedSurface = null
                    }
                    runCatching { MPVLib.attachSurface(surface) }
                        .onSuccess {
                            attachedSurface = surface
                            if (requestedFrameRate >= 0f) {
                                applySurfaceFrameRate(surface, requestedFrameRate)
                            }
                        }
                        .onFailure { logger.w("MPV 绑定 Surface 失败: ${it.message}") }
                }
            }
        }
    }

    private fun detachSurface() {
        val epoch = surfaceEpoch.incrementAndGet()
        coroutineScope.launch(Dispatchers.IO) {
            kernelMutex.withLock {
                synchronized(nativeLock) {
                    if (surfaceEpoch.get() != epoch) return@withLock
                    if (initialized && !destroyed) {
                        runCatching { MPVLib.detachSurface() }
                    }
                    attachedSurface = null
                }
            }
        }
    }

    /**
     * 同步解绑当前 Surface（最多等 [DETACH_TIMEOUT_MS]）。
     *
     * release() 里不能再走 launch：那时 destroyed 已经/即将置位，异步任务要么被
     * `!destroyed` 拦掉、要么和新实例抢锁，Surface 往往一次都没解绑就随着实例消失，
     * mpv 的 AImageReader 槽位就此泄漏。调用方可能在主线程，所以丢到 IO 上跑再等结果。
     */
    private fun detachSurfaceSynchronously() {
        if (!initialized) {
            attachedSurface = null
            return
        }
        surfaceEpoch.incrementAndGet()
        val done = java.util.concurrent.CountDownLatch(1)
        CoroutineScope(Dispatchers.IO).launch {
            try {
                kernelMutex.withLock {
                    synchronized(nativeLock) {
                        runCatching { MPVLib.detachSurface() }
                        attachedSurface = null
                    }
                }
            } finally {
                done.countDown()
            }
        }
        runCatching { done.await(DETACH_TIMEOUT_MS, java.util.concurrent.TimeUnit.MILLISECONDS) }
    }

    private fun detachSurfaceHolder() {
        surfaceHolderCallback?.let { callback ->
            cacheSurfaceView?.holder?.removeCallback(callback)
        }
        surfaceHolderCallback = null
        if (cacheSurfaceView != null) detachSurface()
    }

    private fun releaseTextureSurface() {
        val surface = cacheSurfaceTexture
        cacheSurfaceTexture = null
        if (surface == null) return
        if (attachedSurface === surface) {
            surfaceEpoch.incrementAndGet()
            coroutineScope.launch(Dispatchers.IO) {
                kernelMutex.withLock {
                    synchronized(nativeLock) {
                        if (initialized && !destroyed && attachedSurface === surface) {
                            runCatching { MPVLib.detachSurface() }
                            attachedSurface = null
                        }
                    }
                }
                // 解绑完成后再释放 Surface，避免 mpv 渲染到已释放的缓冲区
                surface.release()
            }
        } else {
            surface.release()
        }
    }

    // ---------------------------------------------------------------- 事件

    override fun eventProperty(property: String) {
        if (!initialized || destroyed) return
        when (property) {
            "track-list" -> scheduleMetadataRefresh()
            "video-params" -> {
                val generation = playbackGeneration
                coroutineScope.launch(Dispatchers.IO) { maybeTriggerReady(generation) }
            }
        }
    }

    override fun eventProperty(property: String, value: Long) {
    }

    override fun eventProperty(property: String, value: Boolean) {
        if (!initialized || destroyed) return
        when (property) {
            "pause" -> {
                lastPause = value
                if (!pausedForCache && !seeking) {
                    coroutineScope.launch { triggerIsPlayingChanged(!value) }
                }
            }

            "paused-for-cache" -> {
                pausedForCache = value
                coroutineScope.launch {
                    triggerBuffering(value || seeking)
                    if (!value) triggerIsPlayingChanged(!lastPause)
                }
            }

            "seeking" -> {
                seeking = value
                coroutineScope.launch { triggerBuffering(value || pausedForCache) }
            }
        }
    }

    override fun eventProperty(property: String, value: String) {
        if (property == "hwdec-current") {
            activeHwdec = value.trim()
        }
    }

    override fun eventProperty(property: String, value: Double) {
    }

    override fun event(eventId: Int) {
        if (!initialized || destroyed) return
        when (eventId) {
            MPVLib.MpvEvent.MPV_EVENT_FILE_LOADED -> onFileLoaded()
            MPVLib.MpvEvent.MPV_EVENT_VIDEO_RECONFIG,
            MPVLib.MpvEvent.MPV_EVENT_AUDIO_RECONFIG,
            -> {
                val generation = playbackGeneration
                coroutineScope.launch(Dispatchers.IO) {
                    refreshMetadata(generation)
                    maybeTriggerReady(generation)
                }
            }

            MPVLib.MpvEvent.MPV_EVENT_PLAYBACK_RESTART -> {
                // 内核已真正开始播放。这里必须补 ready：换台时若 VIDEO_RECONFIG 早于
                // 视频参数可用，maybeTriggerReady 会提前返回，之后再无事件驱动它，
                // 加载超时看门狗就会在画面已经在播的情况下误报 ERROR_LOAD_TIMEOUT。
                val generation = playbackGeneration
                coroutineScope.launch(Dispatchers.IO) {
                    // 参数可能比 PLAYBACK_RESTART 晚一拍到位，短暂重试几次
                    var attempt = 0
                    while (attempt < READY_RETRY_COUNT) {
                        if (generation != playbackGeneration || destroyed) break
                        if (readyTriggeredForGeneration == generation) break
                        refreshMetadata(generation)
                        maybeTriggerReady(generation)
                        if (readyTriggeredForGeneration == generation) break
                        delay(READY_RETRY_INTERVAL_MS)
                        attempt++
                    }
                }
                coroutineScope.launch { triggerBuffering(false) }
            }

            MPVLib.MpvEvent.MPV_EVENT_END_FILE -> onEndFile()
        }
    }

    private fun onFileLoaded() {
        stopping = false
        stoppingSince = 0L
        val generation = playbackGeneration
        if (generation <= 0 || destroyed) return
        coroutineScope.launch(Dispatchers.IO) {
            refreshMetadata(generation)
            val durationMs = runCatching {
                ((MPVLib.getPropertyDouble("duration/full") ?: 0.0) * 1000.0).toLong()
            }.getOrDefault(0L)
            cachedDurationMs = durationMs
            withContext(Dispatchers.Main) {
                if (generation != playbackGeneration || destroyed) return@withContext
                applyPlaybackProperties()
                triggerDuration(durationMs)
                triggerBuffering(false)
            }
            if (metadata.videoTracks.isEmpty()) {
                maybeTriggerReady(generation)
            }
            startPositionPoll(generation)
        }
    }

    private fun onEndFile() {
        // 换台时 prepare 会先置 stopping=true 屏蔽旧源的 END_FILE，正常由 FILE_LOADED 复位。
        // 新源加载失败时不会再来 FILE_LOADED，必须超时复位，否则后续 END_FILE 全被吞掉，
        // 播放器永远停在加载中（只能换台或强杀应用恢复）。
        if (stopping) {
            val since = stoppingSince
            if (since == 0L || SystemClock.elapsedRealtime() - since < STOPPING_TIMEOUT_MS) {
                return
            }
            logger.w("MPV 换台后长时间未加载完成，复位 stopping 以恢复错误上报")
            stopping = false
        }
        if (destroyed) return
        val generation = playbackGeneration
        val eof = runCatching { MPVLib.getPropertyBoolean("eof-reached") == true }.getOrDefault(false)
        coroutineScope.launch(Dispatchers.Main) {
            if (generation != playbackGeneration || destroyed) return@launch
            stopPositionPoll()
            if (eof) {
                triggerPlaybackEnded()
            } else {
                triggerError(
                    PlaybackException("MPV_ERROR_END_FILE", ERROR_END_FILE, "playback ended without EOF"),
                )
            }
        }
    }

    private fun applyPlaybackProperties() {
        if (!initialized || destroyed) return
        coroutineScope.launch(Dispatchers.IO) {
            kernelMutex.withLock {
                if (!initialized || destroyed) return@withLock
                if (userPaused) {
                    runCatching { MPVLib.setPropertyString("pause", "yes") }
                }
                runCatching {
                    MPVLib.setPropertyString("volume", (cachedVolume * 100f).toString())
                }
                runCatching { MPVLib.setPropertyString("speed", appliedSpeed.toString()) }
            }
        }
    }

    private fun scheduleMetadataRefresh() {
        val generation = playbackGeneration
        if (generation <= 0 || destroyed) return
        metadataJob?.cancel()
        metadataJob = coroutineScope.launch(Dispatchers.IO) {
            delay(50)
            refreshMetadata(generation)
            maybeTriggerReady(generation)
        }
    }

    private suspend fun refreshMetadata(generation: Long) {
        if (generation != playbackGeneration || destroyed) return
        val count = propInt("track-list/count") ?: 0
        if (count <= 0) return

        val videoWidth = (propInt("video-params/dw") ?: propInt("video-params/w"))?.takeIf { it > 0 }
        val videoHeight = (propInt("video-params/dh") ?: propInt("video-params/h"))?.takeIf { it > 0 }
        val videoRotate = propInt("video-params/rotate") ?: 0
        val pixelFormat = propString("video-params/pixelformat")
        val videoGamma = propString("video-params/gamma")?.lowercase(Locale.US)
        val primaries = propString("video-params/primaries")?.lowercase(Locale.US)
        val sceneMaxR = propDouble("video-params/scene-max-r")
        val videoCodecProp = propString("video-codec")
        val hwdecCurrent = propString("hwdec-current")
        val containerFps = propDouble("container-fps") ?: propDouble("estimated-vf-fps")
        val videoBitrateProp = propInt("video-bitrate")
        val audioChannelCount = propInt("audio-params/channel-count")
        val audioSampleRate = propInt("audio-params/samplerate")
        val audioCodecProp = propString("audio-codec")
        val audioBitrateProp = propInt("audio-bitrate")
        val fileFormat = propString("file-format")
        val cacheTime = propDouble("demuxer-cache-time")
        val cacheSpeed = propDouble("cache-speed") ?: propInt("cache-speed")?.toDouble()

        val videoTracks = mutableListOf<Metadata.Video>()
        val audioTracks = mutableListOf<Metadata.Audio>()
        val subtitleTracks = mutableListOf<Metadata.Subtitle>()
        for (index in 0 until count) {
            if (generation != playbackGeneration || destroyed) return
            val type = propString("track-list/$index/type") ?: continue
            val id = propInt("track-list/$index/id")
            val language = propString("track-list/$index/lang")?.takeIf { it.isNotBlank() }
            val selected = propString("track-list/$index/selected") == "yes"
            val codec = propString("track-list/$index/codec")
            val decoder = propString("track-list/$index/decoder-desc")
            when (type) {
                "video" -> {
                    val demuxWidth = propInt("track-list/$index/demux-w")?.takeIf { it > 0 }
                    val demuxHeight = propInt("track-list/$index/demux-h")?.takeIf { it > 0 }
                    val rotate = if (selected) {
                        videoRotate
                    } else {
                        propInt("track-list/$index/demux-rotation") ?: 0
                    }
                    val rawWidth = if (selected) videoWidth ?: demuxWidth else demuxWidth
                    val rawHeight = if (selected) videoHeight ?: demuxHeight else demuxHeight
                    val swap = rotate % 180 != 0
                    videoTracks.add(
                        Metadata.Video(
                            index = id,
                            isSelected = selected,
                            width = if (swap) rawHeight else rawWidth,
                            height = if (swap) rawWidth else rawHeight,
                            color = hdrColor(
                                dvProfile = propInt("track-list/$index/dolby-vision-profile"),
                                gamma = videoGamma,
                                sceneMaxR = sceneMaxR,
                            ),
                            frameRate = (propDouble("track-list/$index/demux-fps")
                                ?.toFloat()
                                ?.takeIf { it > 0f }
                                ?: if (selected) containerFps?.toFloat()?.takeIf { it > 0f } else null),
                            scanType = Metadata.Video.ScanType.UNKNOWN,
                            bitrate = propInt("track-list/$index/hls-bitrate")?.takeIf { it > 0 }
                                ?: propInt("track-list/$index/demux-bitrate")?.takeIf { it > 0 }
                                ?: if (selected) videoBitrateProp?.takeIf { it > 0 } else null,
                            mimeType = mapVideoMime(codec)
                                ?: if (selected) mapVideoMime(videoCodecProp) else null,
                            decoder = if (selected) {
                                hwdecCurrent
                                    ?.takeUnless { it.equals("no", ignoreCase = true) || it.isBlank() }
                                    ?: decoder
                            } else {
                                decoder
                            },
                            language = language,
                        ),
                    )
                }

                "audio" -> {
                    val audioMime = mapAudioMime(codec)
                        ?: if (selected) mapAudioMime(audioCodecProp) else null
                    audioTracks.add(
                        Metadata.Audio(
                            index = id,
                            isSelected = selected,
                            channels = propInt("track-list/$index/demux-channel-count")
                                ?.takeIf { it > 0 }
                                ?: if (selected) audioChannelCount?.takeIf { it > 0 } else null,
                            channelsLabel = if (audioMime == "audio/av3a") "菁彩声" else null,
                            sampleRate = propInt("track-list/$index/demux-samplerate")
                                ?.takeIf { it > 0 }
                                ?: if (selected) audioSampleRate?.takeIf { it > 0 } else null,
                            bitrate = propInt("track-list/$index/demux-bitrate")?.takeIf { it > 0 }
                                ?: if (selected) audioBitrateProp?.takeIf { it > 0 } else null,
                            mimeType = audioMime,
                            language = language,
                            decoder = decoder,
                        ),
                    )
                }

                "sub" -> subtitleTracks.add(
                    Metadata.Subtitle(
                        index = id,
                        isSelected = selected,
                        mimeType = codec,
                        language = language,
                    ),
                )
            }
        }
        logger.d(
            "MPV 流: format=$fileFormat pixel=$pixelFormat gamma=$videoGamma " +
                "primaries=$primaries cache=${cacheTime}s speed=$cacheSpeed hwdec=$hwdecCurrent",
        )
        val meta = Metadata(
            video = videoTracks.firstOrNull { it.isSelected == true } ?: videoTracks.firstOrNull(),
            audio = audioTracks.firstOrNull { it.isSelected == true } ?: audioTracks.firstOrNull(),
            subtitle = subtitleTracks.firstOrNull { it.isSelected == true },
            videoTracks = videoTracks,
            audioTracks = audioTracks,
            subtitleTracks = subtitleTracks,
        )
        applyAudioChannelsLayout(isAv3a = meta.audio?.mimeType == "audio/av3a")
        withContext(Dispatchers.Main) {
            if (generation != playbackGeneration || destroyed) return@withContext
            metadata = meta
            reconcileAheadWithSelectedAudio(meta)
            triggerMetadata(meta)
        }
    }

    private fun propInt(name: String): Int? =
        runCatching { MPVLib.getPropertyInt(name) }.getOrNull()

    private fun propDouble(name: String): Double? =
        runCatching { MPVLib.getPropertyDouble(name) }.getOrNull()

    private fun propString(name: String): String? =
        runCatching { MPVLib.getPropertyString(name) }.getOrNull()

    private fun mapVideoMime(codec: String?): String? = when (codec?.lowercase(Locale.US)) {
        "avs3", "libuavs3d" -> "video/avs3"
        else -> codec
    }

    private fun mapAudioMime(codec: String?): String? = when (codec?.lowercase(Locale.US)) {
        "av3a", "avs3da" -> "audio/av3a"
        else -> codec
    }

    private fun hdrColor(dvProfile: Int?, gamma: String?, sceneMaxR: Double?): String? = when {
        dvProfile != null && dvProfile > 0 -> "Dolby Vision"
        sceneMaxR != null -> "HDR10+"
        gamma == "pq" -> "HDR10"
        gamma == "hlg" -> "HLG"
        else -> null
    }

    private suspend fun maybeTriggerReady(generation: Long) {
        if (generation != playbackGeneration || destroyed) return
        if (readyTriggeredForGeneration == generation) return
        val trackCount = runCatching { MPVLib.getPropertyInt("track-list/count") }.getOrNull() ?: 0
        // 轨道列表还没建立时不能判断是纯音频源，等 FILE_LOADED / track-list 事件。
        if (trackCount <= 0) return
        val hasVideo = (0 until trackCount).any { index ->
            MPVLib.getPropertyString("track-list/$index/type") == "video"
        }
        val width = runCatching {
            MPVLib.getPropertyInt("video-params/dw") ?: MPVLib.getPropertyInt("video-params/w")
        }.getOrNull() ?: 0
        val height = runCatching {
            MPVLib.getPropertyInt("video-params/dh") ?: MPVLib.getPropertyInt("video-params/h")
        }.getOrNull() ?: 0
        if (hasVideo && (width <= 0 || height <= 0)) return
        val rotate = runCatching { MPVLib.getPropertyInt("video-params/rotate") }.getOrNull() ?: 0
        val swap = rotate % 180 != 0
        val displayWidth = if (swap) height else width
        val displayHeight = if (swap) width else height
        withContext(Dispatchers.Main) {
            if (generation != playbackGeneration || destroyed) return@withContext
            if (readyTriggeredForGeneration == generation) return@withContext
            readyTriggeredForGeneration = generation
            if (displayWidth > 0 && displayHeight > 0) {
                triggerResolution(displayWidth, displayHeight)
            }
            triggerReady()
            triggerBuffering(false)
            triggerDuration(cachedDurationMs)
        }
    }

    private fun startPositionPoll(generation: Long) {
        positionJob?.cancel()
        positionJob = coroutineScope.launch(Dispatchers.IO) {
            var statsTick = 0
            var zeroCopyProbeTicks = 0
            while (generation == playbackGeneration && !destroyed) {
                delay(POSITION_POLL_INTERVAL_MS)
                if (generation != playbackGeneration || destroyed) break
                val positionSec = runCatching { MPVLib.getPropertyDouble("time-pos") }
                    .getOrNull() ?: continue
                val positionMs = (positionSec * 1000.0).toLong()
                if (positionMs < 0) continue
                lastPlaybackPositionMs = positionMs
                triggerCurrentPosition(positionMs)
                val durationMs = runCatching {
                    ((MPVLib.getPropertyDouble("duration/full") ?: 0.0) * 1000.0).toLong()
                }.getOrNull()
                if (durationMs != null && durationMs > 0 && durationMs != cachedDurationMs) {
                    cachedDurationMs = durationMs
                    triggerDuration(durationMs)
                }
                if (++statsTick >= STATS_POLL_TICKS) {
                    statsTick = 0
                    val bitrate = runCatching { MPVLib.getPropertyDouble("video-bitrate") }
                        .getOrNull()
                        ?: runCatching { MPVLib.getPropertyDouble("audio-bitrate") }.getOrNull()
                    if (bitrate != null && bitrate > 0) {
                        triggerRealtimeBitrate(bitrate.toInt())
                    }
                    val fps = runCatching { MPVLib.getPropertyDouble("estimated-vf-fps") }
                        .getOrNull()
                    if (fps != null && fps > 0) {
                        triggerRealtimeFrameRate(fps.toFloat())
                    }
                }
                // 零拷贝直通的冻结特征：音频时间正常走，但渲染链早已不再产出新帧
                // （estimated-vf-fps 是最近 10 帧的平均值，冻结后会掉到接近 0）。
                // 属性读不到时保持计数不动，避免把“查询失败”当成停摆。
                if (!zeroCopyHwdecBroken) {
                    val fps = runCatching { MPVLib.getPropertyDouble("estimated-vf-fps") }
                        .getOrNull()
                    zeroCopyProbeTicks = when {
                        fps == null -> zeroCopyProbeTicks
                        fps in 0.0..ZERO_COPY_MIN_FPS -> zeroCopyProbeTicks + 1
                        else -> 0
                    }
                    if (zeroCopyProbeTicks >= ZERO_COPY_STALL_TICKS && activeHwdec == "mediacodec") {
                        degradeFromZeroCopy(
                            "渲染帧率 ${"%.1f".format(Locale.US, fps ?: 0.0)}fps " +
                                "持续 $zeroCopyProbeTicks 次",
                        )
                        return@launch
                    }
                }
            }
        }
    }

    private fun stopPositionPoll() {
        positionJob?.cancel()
        positionJob = null
    }

    override fun release() {
        // 必须先解绑 Surface 再置 destroyed：detachSurface/releaseTextureSurface 内部有
        // `!destroyed` 前置条件，先置位会让解绑全部变成 no-op。mpv 的 AImageReader 不解绑
        // 就一直占着图像槽位，后续新建的解码器（换编码也一样）acquireLatestImage 拿不到
        // buffer，表现为解码器解不出帧又不报错，只有强杀应用（重建进程）才恢复。
        detachSurfaceSynchronously()
        destroyed = true
        playbackGeneration++
        stopping = true
        aheadCoordinator.close()
        sourceAheadEligible = false
        aheadRunning = false
        resumeAheadOnPlay = false
        resumeAheadSource = null
        activeAheadSource = null
        selectedAudioIdentity = null
        stopAheadPipeline()
        componentReadyRetryJob?.cancel()
        componentReadyRetryJob = null
        prepareJob?.cancel()
        prepareJob = null
        metadataJob?.cancel()
        metadataJob = null
        stopPositionPoll()
        MPVLib.removeObserver(this)
        detachSurfaceHolder()
        releaseTextureSurface()
        rawVideoSurface = null
        val finishingInit = initJob
        initJob = null
        // 销毁异步做：release() 常在主线程调用，不能在这里等 native。
        destroyNative(finishingInit)
        super.release()
    }

    /**
     * 销毁 libmpv 全局句柄，并在此之前一直占着 [activeInstance]。
     *
     * 顺序很关键：新实例只有看到 activeInstance 为空才会去 create，所以让出句柄必须
     * 发生在销毁之后（且在同一把锁里）。若提前让出，新实例会趁旧句柄还在就
     * MPVLib.create()，native 侧 `mpv is already initialized` 直接 exit(1) 杀进程。
     *
     * MPVLib.destroy() 是 native 阻塞调用、不响应协程取消，所以超时只作用于等锁：
     * 拿不到锁就不动句柄，activeInstance 继续占着，宁可让后续实例走重试链。
     */
    private fun destroyNative(finishingInit: Job?) {
        CoroutineScope(Dispatchers.IO).launch {
            // 初始化协程可能正卡在 native 里，cancel 不会立刻让它退出；它退出前一直占着锁。
            finishingInit?.cancel()
            var initWaited = 0L
            while (finishingInit != null && !finishingInit.isCompleted) {
                if (initWaited >= INIT_EXIT_WAIT_MS) break
                delay(20)
                initWaited += 20
            }
            var waited = 0L
            while (!nativeLifecycleMutex.tryLock()) {
                if (waited >= DESTROY_LOCK_WAIT_MS) {
                    logger.e("MPV 旧实例销毁等锁超时，句柄保持占用")
                    return@launch
                }
                delay(20)
                waited += 20
            }
            try {
                synchronized(nativeLock) {
                    // init 途中被取消时 createdNative 仍为 true，也要销毁，避免句柄泄漏
                    if (initialized || createdNative) {
                        runCatching { MPVLib.command(arrayOf("stop")) }
                        runCatching { MPVLib.command(arrayOf("playlist-clear")) }
                        runCatching { MPVLib.detachSurface() }
                        runCatching { MPVLib.destroy() }
                    }
                    initialized = false
                    createdNative = false
                    attachedSurface = null
                    releaseInstance()
                }
            } finally {
                nativeLifecycleMutex.unlock()
            }
        }
    }

    private fun releaseInstance() {
        synchronized(instanceLock) {
            if (activeInstance === this@MpvVideoPlayer) activeInstance = null
        }
    }

    /**
     * 结束本播放进程。播放器跑在独立的 `:player` 进程里，系统会重建它；卡在 native 里
     * 的线程、libmpv 的坏句柄和 AImageReader 槽位全部随之消失，这是唯一能真正恢复的手段。
     */
    private fun restartPlayerProcess() {
        runCatching {
            if (!context.applicationInfo.processName.endsWith(":player")) {
                logger.w("当前不在播放进程，跳过重启")
                return
            }
            android.os.Process.killProcess(android.os.Process.myPid())
        }
    }

    companion object {
        private const val POSITION_POLL_INTERVAL_MS = 250L
        private const val STATS_POLL_TICKS = 4
        /** 渲染帧率低于此值即视为渲染链停摆（正常播放时至少也有十几 fps）。 */
        private const val ZERO_COPY_MIN_FPS = 5.0
        /** 连续这么多次（×250ms）停摆判定零拷贝直通在本机不可用。 */
        private const val ZERO_COPY_STALL_TICKS = 12

        /** 等上一个实例异步 destroy 让出 libmpv 全局句柄的上限。 */
        private const val PREVIOUS_INSTANCE_WAIT_MS = 3_000L
        /** release 时同步解绑 Surface 的最长等待。 */
        private const val DETACH_TIMEOUT_MS = 1_000L
        /** release 的销毁协程等生命周期锁的上限，超时跳过清理。 */
        private const val DESTROY_LOCK_WAIT_MS = 2_000L
        /** 等初始化协程自行退出的一小段时间，剩下的交给抢锁。 */
        private const val INIT_EXIT_WAIT_MS = 300L
        private const val INIT_RETRY_DELAY_MS = 1_500L
        private const val MAX_INIT_RETRIES = 3
        /** 换台后迟迟没有 FILE_LOADED 时，多久之后恢复 END_FILE 的错误上报。 */
        private const val STOPPING_TIMEOUT_MS = 20_000L
        private const val READY_RETRY_COUNT = 10
        private const val READY_RETRY_INTERVAL_MS = 200L

        private const val ERROR_PLAY_DATA = 10120
        private const val ERROR_PREPARE = 10121
        private const val ERROR_END_FILE = 10122

        /** libmpv 的 g_mpv 是进程级单例，同一时刻只能有一个 MPV 播放器。 */
        private val instanceLock = Any()
        private val nativeLifecycleMutex = Mutex()

        @Volatile
        private var activeInstance: MpvVideoPlayer? = null
    }
}
