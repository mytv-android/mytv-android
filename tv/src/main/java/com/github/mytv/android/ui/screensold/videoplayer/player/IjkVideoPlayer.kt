package com.github.mytv.android.ui.screensold.videoplayer.player

import android.content.Context
import android.graphics.SurfaceTexture
import android.os.Build
import android.os.SystemClock
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.TextureView
import android.view.TextureView.SurfaceTextureListener
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import androidx.media3.common.Format
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import com.google.common.collect.ImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
import com.github.mytv.core.data.entities.channel.ChannelLine
import com.github.mytv.core.data.utils.Globals
import com.github.mytv.core.data.utils.Logger
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AheadAsrState
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AheadHttpClient
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AheadHttpRequest
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AheadHttpResponse
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AheadHttpTransport
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AheadLogSanitizer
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
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.IjkNativePcmTap
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.Media3AudioSidecar
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.PlayerHttpStack
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.PlayerHttpStackFactory
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.SourceGeneration
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.VadDetector
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.createSidecarDataSourceFactory
import com.github.mytv.android.ui.utils.Configs
import tv.danmaku.ijk.media.player.misc.IjkTrackInfo
import tv.danmaku.ijk.media.player.misc.ITrackInfo
import tv.danmaku.ijk.media.player.IMediaPlayer
import tv.danmaku.ijk.media.player.IjkLibLoader
import tv.danmaku.ijk.media.player.IjkMediaMeta
import tv.danmaku.ijk.media.player.IjkMediaPlayer
import tv.danmaku.ijk.media.player.IjkTimedText
import tv.danmaku.ijk.media.player.MediaInfo
import java.io.File
import java.io.IOException
import java.net.URI
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resumeWithException
import kotlin.math.max
import okhttp3.Call
import okhttp3.Request
import okhttp3.Response

private val IJK_ERROR_NAMES = mapOf(
    IMediaPlayer.MEDIA_ERROR_SERVER_DIED to "SERVER_DIED",
    IMediaPlayer.MEDIA_ERROR_NOT_VALID_FOR_PROGRESSIVE_PLAYBACK to "NOT_VALID_FOR_PROGRESSIVE_PLAYBACK",
    IMediaPlayer.MEDIA_ERROR_IO to "IO",
    IMediaPlayer.MEDIA_ERROR_MALFORMED to "MALFORMED",
    IMediaPlayer.MEDIA_ERROR_UNSUPPORTED to "UNSUPPORTED",
    IMediaPlayer.MEDIA_ERROR_TIMED_OUT to "TIMED_OUT",
    IMediaPlayer.MEDIA_ERROR_UNKNOWN to "UNKNOWN",
)

/**
 * onError 的 what 是 MEDIA_ERROR_* 分类，extra 在不同内核版本里可能是具体错误码。
 * 取能识别出符号名的那个值作为主错误，避免 UI 上只出现笼统的 WHAT_<n>。
 */
internal fun ijkPlaybackException(what: Int, extra: Int): VideoPlayer.PlaybackException {
    val code = when {
        what != IMediaPlayer.MEDIA_ERROR_UNKNOWN && what in IJK_ERROR_NAMES -> what
        extra in IJK_ERROR_NAMES -> extra
        else -> what
    }
    // 两个值都无法识别时，extra 是唯一可能携带真实原因的数字
    val detail = extra.takeIf { code == what && extra != what && extra != 0 }?.let { "extra=$it" }
    return VideoPlayer.PlaybackException(
        errorCodeName = IJK_ERROR_NAMES[code]?.let { "IJK_ERROR_$it" } ?: "IJK_ERROR_WHAT_$code",
        errorCode = code,
        detail = detail,
    )
}

internal data class IjkAudioTrackIdentity(
    val nativeTrackId: String?,
    val language: String?,
    val label: String?,
    val codec: String?,
    val channelCount: Int?,
    val bitrate: Int?,
) {
    fun toObservation(generation: Long) = HlsAudioTrackObservation(
        language = language,
        label = label,
        channelCount = channelCount,
        codec = codec,
        bitrate = bitrate,
        nativeTrackId = nativeTrackId,
        generation = generation,
    )
}

internal data class IjkObservationReduction(
    val identity: IjkAudioTrackIdentity?,
    val changed: Boolean,
)

internal fun reduceIjkSelectedAudioObservation(
    previousIdentity: IjkAudioTrackIdentity?,
    selectedIdentity: IjkAudioTrackIdentity?,
): IjkObservationReduction = IjkObservationReduction(
    identity = selectedIdentity,
    changed = previousIdentity != selectedIdentity,
)

internal data class IjkAudioTrackMetadata(
    val index: Int,
    val language: String?,
    val title: String?,
    val codec: String?,
    val channelCount: Int?,
    val bitrate: Int?,
)

internal fun selectedIjkAudioTrackIdentity(
    tracks: List<IjkAudioTrackMetadata>,
    selectedIndex: Int,
): IjkAudioTrackIdentity? = tracks.firstOrNull { it.index == selectedIndex }?.let { track ->
    IjkAudioTrackIdentity(
        nativeTrackId = track.index.toString(),
        language = track.language?.takeUnless { it == "und" },
        label = track.title,
        codec = track.codec,
        channelCount = track.channelCount,
        bitrate = track.bitrate,
    )
}

internal fun ijkPlaybackPositionUs(currentPositionMs: Long): Long =
    currentPositionMs.coerceAtLeast(0L) * 1_000L

/**
 * 原生 PCM 回调的 PTS 是否已与 getCurrentPosition 同一时钟：IJK 组件 0.9.4 起原生侧已减 start_time
 *（no_time_adjust 时不减，与位置一致），包级旁路回调同样如此；组件版本由 NativeComponent.IJK 锁定
 */
internal const val IJK_NATIVE_PCM_PTS_ON_POSITION_CLOCK = true

/**
 * 原生 PCM 回调的 PTS 是码流原始 PTS（ffp_asr_emit_frame），getCurrentPosition 却是主时钟减去
 * ic->start_time；TS/HLS 的起始 PTS 常有几小时，不换算会让兜底喂音一直等、对时包络也对不上。
 * 起始时间未知（≤ 0）或 PTS 缺失时原样返回；[nativeReportsPositionClock] 为 true 时原生已换算，不再重复减。
 */
internal fun ijkNativePcmPtsToPositionUs(
    nativePtsUs: Long,
    streamStartUs: Long,
    nativeReportsPositionClock: Boolean = IJK_NATIVE_PCM_PTS_ON_POSITION_CLOCK,
): Long = if (nativeReportsPositionClock || nativePtsUs == Long.MIN_VALUE || streamStartUs <= 0L) {
    nativePtsUs
} else {
    nativePtsUs - streamStartUs
}

internal fun isIjkSidecarEligible(
    sourceTapPreferred: Boolean,
    isHttp: Boolean,
    media3SourceEvidence: Boolean,
    hasLicenseOrDrm: Boolean,
): Boolean = sourceTapPreferred && isHttp && media3SourceEvidence && !hasLicenseOrDrm

internal fun acceptsIjkFallbackFrame(activeGeneration: Long, frameGeneration: Long): Boolean =
    activeGeneration == frameGeneration

internal fun shouldRunIjkStandaloneFallback(
    sourceReady: Boolean,
    playing: Boolean,
    paused: Boolean,
): Boolean = sourceReady && playing && !paused

internal fun ijkFallbackModelAfterInitFailure(
    attemptedModelId: String,
    configuredModelId: String,
): String? = configuredModelId.takeIf { attemptedModelId != configuredModelId }

internal class IjkFallbackLiveness(private val timeoutMs: Long) {
    private var playingElapsedMs = 0L

    fun advance(elapsedMs: Long, isPlaying: Boolean): Boolean {
        if (isPlaying) playingElapsedMs += elapsedMs.coerceAtLeast(0L)
        return playingElapsedMs >= timeoutMs
    }
}

internal class IjkFallbackLivenessArbiter {
    private enum class Terminal { WAITING, CONFIRMED, TIMED_OUT, INVALID }
    private data class State(val generation: Long, val terminal: Terminal)
    private val state = java.util.concurrent.atomic.AtomicReference(State(Long.MIN_VALUE, Terminal.INVALID))

    fun begin(generation: Long) {
        state.set(State(generation, Terminal.WAITING))
    }

    fun confirm(generation: Long): Boolean = transition(generation, Terminal.CONFIRMED)
    fun timeout(generation: Long): Boolean = transition(generation, Terminal.TIMED_OUT)
    fun isWaiting(generation: Long): Boolean = state.get() == State(generation, Terminal.WAITING)

    fun invalidate(generation: Long) {
        while (true) {
            val current = state.get()
            if (current.generation != generation || current.terminal != Terminal.WAITING) return
            if (state.compareAndSet(current, State(generation, Terminal.INVALID))) return
        }
    }

    private fun transition(generation: Long, terminal: Terminal): Boolean {
        while (true) {
            val current = state.get()
            if (current.generation != generation || current.terminal != Terminal.WAITING) return false
            if (state.compareAndSet(current, State(generation, terminal))) return true
        }
    }
}

private const val FALLBACK_LIVENESS_TIMEOUT_MS = 5_000L
private const val FALLBACK_LIVENESS_TICK_MS = 100L

/** 旧组件（无位置事件）的兜底位置轮询间隔；工作线程执行，事件一到即停止 */
private const val FALLBACK_POSITION_POLL_INTERVAL_MS = 1_000L

/** 位置事件约 200 ms 一次；卡住时内核不再报位置，外推最多这么多 */
private const val PCM_TAP_POSITION_EXTRAPOLATE_MAX_MS = 500L

/** 包队列字节上限：没设 max-buffer-size，用 IJK 的默认值（即它允许的最大值 15 MB） */
private const val IJK_MAX_BUFFER_BYTES = 15L * 1024 * 1024

@OptIn(UnstableApi::class)
class IjkVideoPlayer(
    private val context: Context,
    private val coroutineScope: CoroutineScope,
) : VideoPlayer(coroutineScope),
    IMediaPlayer.OnPreparedListener,
    IMediaPlayer.OnVideoSizeChangedListener,
    IMediaPlayer.OnErrorListener,
    IMediaPlayer.OnInfoListener,
    IMediaPlayer.OnTimedTextListener,
    IMediaPlayer.OnSeekCompleteListener,
    IMediaPlayer.OnCompletionListener {

    private val logger = Logger.create("IjkVideoPlayer")
    private var ijkLibLoader: IjkLibLoader? = null
    private var initJob: Job? = null
    private var initialized = false

    override val supportsColdStartLoadTimeoutRetry = true

    /** 组件未就绪报错后挂起的观察者：组件变为 Ready 时自动重试初始化并重新起播 */
    private var componentReadyRetryJob: Job? = null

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

    /** 工作线程也要能立刻看到 release() 的置空，否则内核调用会落到已销毁的实例上 */
    @Volatile private var _player: IjkMediaPlayer? = null
    private var cachedVolume = 1f
    /** 已下发的播放速率，读回不再同步访问内核 */
    private var appliedSpeed = 1f
    private val player: IjkMediaPlayer
        get() = _player ?: run {
            val loader = ijkLibLoader
            if (loader == null || !initialized) {
                logger.w("Player accessed before initialization completed")
                throw IllegalStateException("IJK player not initialized")
            }
            IjkMediaPlayer(context.applicationContext, loader).also { _player = it }
        }
    private var cacheSurfaceView: SurfaceView? = null
    private var cacheSurfaceHolderCallback: SurfaceHolder.Callback? = null
    private var cacheSurfaceTexture: Surface? = null
    private var rawVideoSurface: Surface? = null
    private var prepareJob: Job? = null
    private var fallbackPositionJob: Job? = null

    /**
     * 内核销毁/重建（reset/stop/release）必须串行。IJK 的 reset 内部会 release 原生播放器
     * 并 join 读/解码线程；两次 reset 并发时，后一次 join 到的 pthread 已被前一次回收，
     * bionic 直接 abort（issue #371：长按左键快退，每次按键重载 URL，播放进程闪退）。
     * prepare() 里的 cancel() 打断不了正在阻塞的 JNI 调用，光取消挡不住并发。
     */
    private val kernelMutex = Mutex()

    /** 内核是否已上报位置事件（0.9.1+ 组件）；上报后旧组件用的兜底轮询退出 */
    @Volatile private var kernelPositionEventsSeen = false

    /** 实测码率/帧率计量器；声明值缺失时回退用，按源重建 */
    private var streamStatsMeter: RealtimeStreamStatsMeter? = null

    private var asrPipeline: AsrPipeline? = null
    private var ijkAudioTap: IjkNativePcmTap? = null
    private var asrTapCollectJob: Job? = null
    private var asrSubtitleCollectJob: Job? = null
    private var fallbackPipelineInitJob: Job? = null
    private var fallbackLivenessJob: Job? = null
    private var failedPlaybackStreamingFallbackModelId: String? = null
    private var hlsAheadEnabled = false
    private var sourceReadyForFallback = false
    private var resumeAsrOnPlay = false
    private var pendingFallbackGeneration: SourceGeneration? = null
    private var activeAheadSource: HlsAheadSource? = null
    /** 当前源的包级旁路领先识别（主线程读写）；不在该模式、或已改用其他来源时为 null */
    private var packetTap: PacketTapAhead? = null
    /** 原生包级旁路回调写入的缓冲：内核 reset 完（旧源的回调不会再来）才挂上，原生回调线程读取 */
    @Volatile private var packetTapReceiver: IjkPacketTapFrameBuffer? = null
    @Volatile private var lastPlaybackPositionMs = 0L
    /** [lastPlaybackPositionMs] 的取样时刻（System.nanoTime），[pcmTapPositionUs] 据此外推当前位置 */
    @Volatile private var lastPlaybackPositionAtNanos = 0L
    /** 解码后 PCM 的订阅（融合频道对齐）；和字幕共用内核唯一的原生 PCM 监听位，见 [nativeAudioDispatcher] */
    @Volatile private var pcmTap: PcmTap? = null
    /** 原生 PCM 的字幕一路（领先旁路对时或兜底识别）；经 [setAsrNativeAudioListener] 设置 */
    @Volatile private var asrNativeAudioListener: IjkMediaPlayer.OnNativeAudioFrameListener? = null
    /** 码流起始时间 ic->start_time（微秒），onPrepared 时读取；未知为 Long.MIN_VALUE，原生 PCM 回调线程读取 */
    @Volatile private var ijkStreamStartUs = Long.MIN_VALUE
    /** 内核上报的时长（MEDIA_INFO_DURATION_CHANGED），回看结束判定用 */
    @Volatile private var lastKnownDurationMs = 0L
    @Volatile private var playbackIsPlaying = false
    @Volatile private var replayPlayback = false
    @Volatile private var replayWindowMs = 0L
    @Volatile private var preparingPlayback = false
    private val playbackEndedReported = AtomicBoolean(true)
    private var selectedAudioIdentity: IjkAudioTrackIdentity? = null
    private var latestAheadGeneration = SourceGeneration(0L)
    private val sourceOwnershipToken = AtomicLong(0L)
    private val awaitingPreparedSourceToken = AtomicLong(Long.MIN_VALUE)
    private val fallbackFrameGeneration = AtomicLong(Long.MIN_VALUE)
    private val fallbackLivenessArbiter = IjkFallbackLivenessArbiter()
    private var acceptedSnapshotVersion: IjkSnapshotVersion? = null
    private var acceptedNativeInstanceId: Long? = null

    private fun readMediaInfo(player: IMediaPlayer): MediaInfo? {
        if (player !== _player) return null
        return try {
            player.mediaInfo
        } catch (error: UnsatisfiedLinkError) {
            logger.w("IJK native media snapshot API unavailable: ${error.message}")
            null
        } catch (error: RuntimeException) {
            logger.w("IJK media snapshot failed: ${error.message}")
            null
        }
    }

    private fun applyMediaSnapshot(info: MediaInfo) {
        metadata = metadata.copy(
            video = info.mMeta?.mVideoStream?.toVideoMetadata()?.copy(
                decoder = info.mVideoDecoderImpl,
            ) ?: metadata.video,
            audio = info.mMeta?.mAudioStream?.toAudioMetadata()?.copy(
                decoder = info.mAudioDecoderImpl,
            ) ?: metadata.audio,
        )
        triggerMetadata(metadata)
    }

    private fun acceptMediaSnapshot(info: MediaInfo): Boolean {
        if (info.mSchemaVersion < IjkMediaMeta.IJKM_SCHEMA_VERSION) return true
        val incoming = IjkSnapshotVersion.from(info) ?: return false
        val expectedInstance = acceptedNativeInstanceId
        if (expectedInstance != null && incoming.nativeInstanceId != expectedInstance) return false
        val previous = acceptedSnapshotVersion
        val accepted = previous == null || when {
            incoming.nativeInstanceId != previous.nativeInstanceId -> false
            incoming.sourceGeneration < previous.sourceGeneration -> false
            incoming.sourceGeneration > previous.sourceGeneration -> incoming.revision > previous.revision
            incoming.videoComponentEpoch < previous.videoComponentEpoch -> false
            incoming.audioComponentEpoch < previous.audioComponentEpoch -> false
            else -> incoming.revision > previous.revision
        }
        if (accepted) {
            acceptedNativeInstanceId = incoming.nativeInstanceId
            acceptedSnapshotVersion = incoming
        }
        return accepted
    }

    private fun refreshMediaSnapshot(player: IMediaPlayer): MediaInfo? =
        readAcceptedMediaInfo(player)?.also(::applyMediaSnapshot)

    private fun readAcceptedMediaInfo(player: IMediaPlayer): MediaInfo? =
        readMediaInfo(player)?.takeIf(::acceptMediaSnapshot)

    private val aheadCoordinator = HlsAheadCoordinator(
        scope = coroutineScope,
        pipelineFactory = AheadPipelineFactory { createAheadPipelineSession() },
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
                preferredAudioLanguage = selectedAudioIdentity?.language,
                visiblePcmAvailable = true,
            ).also(::attachAheadVisiblePcm)
        },
        adapter = IjkAheadAdapter(),
        leadTimeUsProvider = { Configs.videoPlayerASRLeadTimeMs.coerceAtLeast(0) * 1_000L },
    )

    /** 内核只有一个原生 PCM 监听位：字幕一路与 [pcmTap] 都从这里分发，各取各的 */
    private val nativeAudioDispatcher = IjkMediaPlayer.OnNativeAudioFrameListener { pcm, ptsUs ->
        asrNativeAudioListener?.onAudioFrame(pcm, ptsUs)
        val tap = pcmTap
        if (tap != null && ptsUs != Long.MIN_VALUE) {
            tap.onPcm(pcm, 16_000, 1, ijkNativePcmPtsToPositionUs(ptsUs, ijkStreamStartUs))
        }
    }

    /** 换字幕一路的原生 PCM 监听（null = 不要）；有 [pcmTap] 时监听位保留给它 */
    private fun setAsrNativeAudioListener(
        target: IjkMediaPlayer?,
        listener: IjkMediaPlayer.OnNativeAudioFrameListener?,
    ) {
        asrNativeAudioListener = listener
        refreshNativeAudioListener(target)
    }

    private fun refreshNativeAudioListener(target: IjkMediaPlayer?) {
        target ?: return
        target.setOnNativeAudioFrameListener(
            if (asrNativeAudioListener == null && pcmTap == null) null else nativeAudioDispatcher,
        )
    }

    /**
     * 领先识别期间把原生 PCM 交给旁路做直播对时（只算包络，不送识别）。兜底启动时 stopNativeFallback
     * 会先清掉监听再换成兜底的，协调器拆旁路时也会经 stopFallback 清掉。
     */
    private fun attachAheadVisiblePcm(sidecar: Media3AudioSidecar) {
        setAsrNativeAudioListener(_player, IjkMediaPlayer.OnNativeAudioFrameListener { pcm, ptsUs ->
            val startUs = ijkStreamStartUs
            if (startUs != Long.MIN_VALUE && ptsUs != Long.MIN_VALUE) {
                sidecar.pushVisiblePcm(pcm, 16_000, 1, ijkNativePcmPtsToPositionUs(ptsUs, startUs))
            }
        })
    }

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

    /**
     * 内核调用一律不占主线程：IJK 原生层的起播/停止/属性读取都可能等内核线程（读线程、
     * 解码线程）让出内部的锁，内核一卡住这些调用就长时间不返回；放在主线程就是整个 app
     * 卡死。换台/换线时最容易撞上正在停机的内核，故起播、播放控制、停止、释放全走这里。
     */
    private fun withKernelThread(block: (IjkMediaPlayer) -> Unit) {
        val target = _player ?: return
        coroutineScope.launch(Dispatchers.IO) {
            kernelMutex.withLock {
                // release() 已把 _player 置空并在另一线程拆内核，此时再进内核就是踩已释放对象
                if (_player !== target) return@withLock
                try {
                    block(target)
                } catch (e: Exception) {
                    logger.e("IJK 内核调用失败: ${e.message}", e)
                }
            }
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
        analyzedurationUs: Long? = null,
        packetTapBufferOptions: IjkPacketTapBufferOptions? = null,
        probeEarlyExit: Boolean = false,
    ) {
        // IjkMediaPlayer.native_setLogLevel(IjkMediaPlayer.IJK_LOG_DEBUG)
        av3aModelFile?.let { file ->
            player.setOption(IjkMediaPlayer.OPT_CATEGORY_CODEC, "av3a_model_path", file.absolutePath)
        }
        // AV3A 输出声道按 sink 实际上报能力钳制（native 仅对 av3a 生效；0 = 不限制）
        val sinkMaxChannels = MultichannelOutputProbe.sinkReportedMaxChannels(context) ?: 0
        player.setOption(
            IjkMediaPlayer.OPT_CATEGORY_PLAYER,
            "max-audio-output-channels",
            sinkMaxChannels.toLong(),
        )
        // 分组级参数 IJKAD：仅对当前频道生效，未声明时按原有策略
        val analyzeduration = analyzedurationUs
            ?: if (Configs.videoPlayerApplyBetterDetection) 2500000L else 1L
        player.apply {
            // setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "dns_cache_clear", 1)
            // setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "dns_cache_timeout", 0)
            // 回看 MPEG-TS：允许使用 HTTP Range 从断点透明重连
            setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "seekable", 1)
            setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "reconnect", 1)
            setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "reconnect_streamed", 0)
            setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "multiple_requests", 1)  // 允许多次请求
            // 当前 FFmpeg 中无效，删除
            // setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "auto_reconnect", 1)
            // setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "http-detect-range-support", 0)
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
                setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "analyzeduration", analyzeduration) //分组级参数 IJKAD 可覆盖
                setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "probesize", 5000000L) //5MB
                // setOption(IjkMediaPlayer.OPT_CATEGORY_CODEC, "skip_loop_filter",0) //设置是否开启环路过滤: 0开启，画面质量高，解码开销大，48关闭，画面质量差点，解码开销小
            }else{
                fflags = "+fastseek+nobuffer"
                setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "seek2any", 0)
                setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "enable-accurate-seek", 0)
                setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "analyzeduration", analyzeduration) //分组级参数 IJKAD 可覆盖
                setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "probesize", 102400L) //100KB
                // setOption(IjkMediaPlayer.OPT_CATEGORY_CODEC, "skip_loop_filter",48) //设置是否开启环路过滤: 0开启，画面质量高，解码开销大，48关闭，画面质量差点，解码开销小
            }
            setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "fflags", fflags)
            setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "allowed_extensions", "ALL")
            // FFmpeg 8 的 HLS 解复用器（hls.c check_extension）对分片 URL 还有一道扩展名
            // 白名单，由 extension_picky 门控且默认开启：宿主代理地址没有扩展名时会被判成
            // "not in allowed_segment_extensions" 直接 -10000。上面的 allowed_extensions=ALL
            // 只作用于 file 协议，管不到分片这道闸。
            setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "extension_picky", 0L)
            // Preserve software-decoded 10-bit YUV for the PQ/HLG GLES tone-map path.
            // MediaCodec frames remain opaque SDL_FCC__AMC surfaces and bypass this choice.
            setOption(
                IjkMediaPlayer.OPT_CATEGORY_PLAYER,
                "overlay-format",
                IjkMediaPlayer.SDL_FCC__GLES2.toLong(),
            )
            setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "soundtouch", 1)
            // 融合频道的画面一路要静音：直通不受音量控制，这一路只能出 PCM
            setOption(
                IjkMediaPlayer.OPT_CATEGORY_PLAYER,
                "audio-passthrough",
                if (line?.fusionId != null) 0L else 1L,
            )
            // 融合频道的声音一路：只开音频流（ff_ffplay 的 video_disable），不建视频解码器，
            // 没有视频流时刷新线程不画，也就不等 Surface。reset() 后选项回默认，每次起播都要设
            if (audioOnly) setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "vn", 1L)
            if (Configs.videoPlayerForceSoftDecode)
                setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "mediacodec", 0)
            else{
                setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "mediacodec", 1)
                setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "mediacodec-all-videos", 1)
                setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "mediacodec-hevc", 1)
                setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "mediacodec-handle-resolution-change", 1)
            }
            // 白名单里的 socks/socks5 只是占位：libavformat 并无该协议，SOCKS 代理见下面的告警
            setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "protocol_whitelist", "async,cache,crypto,file,http,https,ijkhttphook,ijkinject,ijklivehook,ijklongurl,ijksegment,ijktcphook,pipe,rtp,tcp,tls,udp,rtmp,rtsp,data,socks,socks5")
            setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "opensles", 0)
            setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "framedrop", 5)
            setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "fast", 1)

            if (!proxy.isNullOrBlank()) {
                if (isSocksProxy(proxy)) {
                    // FFmpeg 的 http_proxy 只认 http://（http.c/tls.c 均要求该前缀），
                    // libavformat 里没有 SOCKS 协议，填 socks:// 会被静默忽略
                    logger.w("IJK 基于 FFmpeg，不支持 SOCKS 代理，将直连目标: $proxy")
                }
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
            // 包队列沿用 IJK 自带上限（max-buffer-size 默认即最大值 15MB，加上 min-frames），不按内存另算；
            // 不开 infbuf：它取消这道上限，解码卡死时原生内存会无限增长
            setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "flush_packets", 1L)
            setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "min-frames",
                    max(25L, (Configs.videoPlayerBufferTime.toLong() * 0.03).toLong())
            )
            setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "start-on-prepared", 1)
            if (probeEarlyExit) {
                // 直播源：首路音视频参数齐就结束探测，不被迟到的副轨/图文流拖到探测上限
                setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "probe-early-exit", 1)
            }
            setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "user_agent", userAgent)
            // 组件内 OpenSSL 的默认 CA 目录被编译成构建机路径，设备上没有根证书；
            // 不关校验则所有 HTTPS 源都会 certificate verify failed
            setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "verify", 0)
            //  关闭播放器缓冲，这个必须关闭，否则会出现播放一段时间后，一直卡住，控制台打印 FFP_MSG_BUFFERING_START
            setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "packet-buffering", 0)
            setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "subtitle", 1)

            // ASR PCM hook (only meaningful when the patched libijkplayer.so is in place)
            // 融合频道两路也打开：原生开关只能在 prepare 前设，之后才订阅的 PcmTap（校准页）也要收得到
            if (Configs.videoPlayerRealTimeASR || pcmTapArmedForCurrentSource) {
                setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "asr-pcm-callback", 1L)
            }
            // 包级旁路领先识别（只在该模式下）：覆盖上面的 min-frames，读线程要读在播放位置之前够提前量；
            // 实时直播源再打开 packet-buffering，起播 / 卡顿后都缓冲到「提前量 + 500 ms」才放行（R4）
            packetTapBufferOptions?.let { options ->
                setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "asr-packet-tap", 1L)
                setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "min-frames",
                    max(options.minFrames, (Configs.videoPlayerBufferTime.toLong() * 0.03).toLong())
                )
                options.highWaterMarkMs?.let { hwmMs ->
                    setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "packet-buffering", 1L)
                    setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "first-high-water-mark-ms", hwmMs)
                    setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "next-high-water-mark-ms", hwmMs)
                    setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "last-high-water-mark-ms", hwmMs)
                }
            }
        }
    }

    private fun resolveASRModelForPlayback(ahead: Boolean): ASRModel? {
        val selected = ASRModels.findById(Configs.videoPlayerASRModel) ?: return null
        if (ahead || !Configs.videoPlayerASRAutoStreamingFallback || selected.isStreaming) return selected
        return ASRModelManager.findDownloadedStreamingModel(selected.language)
            ?.takeIf { it.id != failedPlaybackStreamingFallbackModelId }
            ?: selected
    }

    private suspend fun createPipelineSession(ahead: Boolean): AheadPipelineSession? {
        if (!asrEnabledForCurrentSource) return null
        val configuredModelId = Configs.videoPlayerASRModel
        var model = resolveASRModelForPlayback(ahead) ?: return null
        while (true) {
            val session = createPipelineSession(model, ahead)
            if (session != null) return session
            val retryModelId = ijkFallbackModelAfterInitFailure(model.id, configuredModelId) ?: return null
            failedPlaybackStreamingFallbackModelId = model.id
            model = ASRModels.findById(retryModelId) ?: return null
        }
    }

    private suspend fun createPipelineSession(
        model: ASRModel,
        ahead: Boolean,
    ): AheadPipelineSession? = withContext(Dispatchers.IO) {
        // 云端引擎不需要 sherpa native 库
        if (!model.isCloud && !SherpaNativeLoader.ensureLoaded()) return@withContext null
        currentCoroutineContext().ensureActive()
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
            AsrPipeline(
                engine,
                coroutineScope,
                vad.takeIf { usesVad },
                if (ahead) AsrOfflineScheduling.FIFO_BACKPRESSURED else AsrOfflineScheduling.CHASE_LATEST,
            ),
            isStreaming = false,
            usesVad = usesVad,
        )
    }

    private suspend fun createAheadPipelineSession(): AheadPipelineSession? = createPipelineSession(ahead = true)

    private fun clearAheadSubtitleState() {
        ptsStore.clear()
        translationStore.clear()
        resetASRSentenceState()
        lastASRText = null
        triggerCues(lastCues)
    }

    private fun stopNativeFallback() {
        val generation = fallbackFrameGeneration.getAndSet(Long.MIN_VALUE)
        fallbackLivenessArbiter.invalidate(generation)
        fallbackLivenessJob?.cancel()
        fallbackLivenessJob = null
        fallbackPipelineInitJob?.cancel()
        fallbackPipelineInitJob = null
        asrTapCollectJob?.cancel()
        asrTapCollectJob = null
        asrSubtitleCollectJob?.cancel()
        asrSubtitleCollectJob = null
        ijkAudioTap?.onFirstFrame = null
        ijkAudioTap?.close()
        ijkAudioTap = null
        asrPipeline?.stop()
        asrPipeline = null
        setAsrNativeAudioListener(_player, null)
        asrUseStreaming = false
        asrUseVad = false
    }

    override fun onSubtitleTrackAvailable() {
        aheadCoordinator.stop()
        pendingFallbackGeneration = null
        stopNativeFallback()
        hlsAheadEnabled = false
        sourceReadyForFallback = false
        resumeAsrOnPlay = false
        activeAheadSource = null
        clearPacketTap()
        asrUseGatedDisplay = false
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
     * 包级旁路起播后迟迟不出声（AV3A 不出旁路、旁路解码器打不开等）：源适合 Media3 旁路就改用它，
     * 否则改用解码级兜底；之后 seek / 换音轨都沿用新来源。由旁路解码器在协程里调用，切换另起协程，免得在它自己的拆除里重入。
     */
    private fun onPacketTapSilent(source: HlsAheadSource) {
        coroutineScope.launch {
            val tap = packetTap
            if (tap == null || tap.source !== source || activeAheadSource !== source) return@launch
            val fallbackSource = tap.fallbackSource
            val fallback = ijkPacketTapSilentFallback(sidecarAvailable = fallbackSource != null)
            logger.w("包级旁路 ${IJK_PACKET_TAP_LIVENESS_TIMEOUT_MS}ms 未出声，改用 $fallback")
            clearPacketTap()
            // 暂停中（协调器已停）只换来源：恢复播放时 restartFallbackGeneration 按新来源重启
            when (fallback) {
                IjkPacketTapFallback.MEDIA3_SIDECAR -> {
                    activeAheadSource = fallbackSource
                    if (!resumeAsrOnPlay) aheadCoordinator.start(checkNotNull(fallbackSource))
                }
                IjkPacketTapFallback.DECODE_STAGE -> {
                    hlsAheadEnabled = false
                    activeAheadSource = null
                    if (!resumeAsrOnPlay) aheadCoordinator.startFallbackOnly()
                }
            }
        }
    }

    override fun currentAsrAheadLeadMs(): Long? =
        if (hlsAheadEnabled) aheadCoordinator.currentLeadUs()?.div(1000) else null

    /** 原生 PCM 回调要在 prepare 前打开（融合频道两路会预先打开，见 [pcmTapArmedForCurrentSource]） */
    override val pcmTapSupported: Boolean get() = true

    override fun setPcmTap(tap: PcmTap?) {
        pcmTap = tap
        refreshNativeAudioListener(_player)
    }

    /**
     * 原生 PCM 的时间戳在解码时打（16 kHz 单声道，约 50 ms 一块），已换到 getCurrentPosition 的时钟上。
     * 当前位置不在主线程读内核（会卡），用约 200 ms 一次的位置事件按流逝时间外推。
     */
    override fun pcmTapPositionUs(): Long? {
        if (_player == null || preparingPlayback) return null
        val elapsedMs = if (playbackIsPlaying) {
            ((System.nanoTime() - lastPlaybackPositionAtNanos) / 1_000_000L)
                .coerceIn(0L, PCM_TAP_POSITION_EXTRAPOLATE_MAX_MS)
        } else {
            0L
        }
        return (lastPlaybackPositionMs + elapsedMs) * 1_000L
    }

    /**
     * 融合频道退回原声：加载时识别被压着。已就绪就走暂停后续播的入口（加载时建好的领先旁路重新起一代，
     * 没有就起解码端兜底，原生 PCM 回调融合线路加载前已打开）；还在起播就同加载时一样先挂兜底，
     * 就绪时接着起。领先旁路已随加载起了的，建识别管线时才看开关，放开后自己就会跑。
     */
    override fun startAsrWithoutReload(): Boolean {
        if (!initialized || !asrEnabledForCurrentSource) return false
        when {
            sourceReadyForFallback -> restartFallbackGeneration()
            !hlsAheadEnabled -> aheadCoordinator.startFallbackOnly()
        }
        return true
    }

    /**
     * 融合频道：包队列字节上限（[IJK_MAX_BUFFER_BYTES]）按码率折成时长。已缓冲的要读内核属性，
     * 主线程不读，不扣；读线程攒够 min-frames 就先停读，余下的留在连接里，所以这只是上限口径
     */
    override fun fusionHoldBudgetMs(): Long? =
        streamBitrateEstimateBps?.let { IJK_MAX_BUFFER_BYTES * 8_000L / it }

    private fun restartFallbackGeneration() {
        if (!sourceReadyForFallback || !asrEnabledForCurrentSource) return
        if (hlsAheadEnabled) {
            activeAheadSource?.let(aheadCoordinator::start)
        } else {
            aheadCoordinator.startFallbackOnly()
        }
    }

    private fun startNativeFallback(generation: SourceGeneration) {
        stopNativeFallback()
        if (!initialized || !asrEnabledForCurrentSource) {
            aheadCoordinator.notifyFallbackUnavailable(generation)
            return
        }
        val targetPlayer = try { player } catch (_: IllegalStateException) {
            aheadCoordinator.notifyFallbackUnavailable(generation)
            return
        }
        if (!sourceReadyForFallback) {
            aheadCoordinator.notifyFallbackUnavailable(generation)
            return
        }
        fallbackFrameGeneration.set(generation.value)
        fallbackLivenessArbiter.begin(generation.value)
        fallbackPipelineInitJob = coroutineScope.launch(Dispatchers.IO) {
            val session = createPipelineSession(ahead = false) ?: run {
                aheadCoordinator.notifyFallbackUnavailable(generation)
                return@launch
            }
            if (_player !== targetPlayer || !sourceReadyForFallback ||
                fallbackFrameGeneration.get() != generation.value
            ) {
                session.pipeline.stop()
                return@launch
            }
            session.pipeline.start()
            if (_player !== targetPlayer || !sourceReadyForFallback ||
                fallbackFrameGeneration.get() != generation.value
            ) {
                session.pipeline.stop()
                return@launch
            }
            val tap = IjkNativePcmTap()
            tap.onFirstFrame = {
                // The native callback only performs the lock-free terminal CAS and posts Job/state
                // mutation; it never waits or mutates coroutine Job fields directly.
                if (fallbackLivenessArbiter.confirm(generation.value)) {
                    coroutineScope.launch {
                        fallbackLivenessJob?.cancel()
                        fallbackLivenessJob = null
                        aheadCoordinator.notifyFallbackFrame(generation)
                    }
                }
            }
            tap.start()
            val tapCollectJob = coroutineScope.launch(Dispatchers.IO) {
                tap.frames.collect { frame ->
                    while (currentCoroutineContext().isActive &&
                        frame.ptsUs > ijkPlaybackPositionUs(lastPlaybackPositionMs) +
                            Configs.videoPlayerASRLeadTimeMs.coerceAtLeast(0) * 1_000L
                    ) delay(50L)
                    if (fallbackFrameGeneration.get() == generation.value) session.pipeline.feed(frame)
                }
            }
            val subtitleCollectJob = coroutineScope.launch {
                session.pipeline.subtitleFlow.collect { result ->
                    if (fallbackFrameGeneration.get() == generation.value) triggerASRResult(result)
                }
            }
            withContext(Dispatchers.Main.immediate) {
                if (_player !== targetPlayer || !sourceReadyForFallback ||
                    fallbackFrameGeneration.get() != generation.value
                ) {
                    tap.onFirstFrame = null
                    tap.close()
                    tapCollectJob.cancel()
                    subtitleCollectJob.cancel()
                    session.pipeline.stop()
                } else {
                    asrPipeline = session.pipeline
                    asrUseStreaming = session.isStreaming
                    asrUseVad = session.usesVad
                    asrUseGatedDisplay = true
                    ijkAudioTap = tap
                    asrTapCollectJob = tapCollectJob
                    asrSubtitleCollectJob = subtitleCollectJob
                    setAsrNativeAudioListener(targetPlayer, IjkMediaPlayer.OnNativeAudioFrameListener { pcm, ptsUs ->
                        if (fallbackFrameGeneration.get() == generation.value) {
                            tap.onFrame(pcm, ijkNativePcmPtsToPositionUs(ptsUs, ijkStreamStartUs))
                        }
                    })
                    if (fallbackLivenessArbiter.isWaiting(generation.value)) {
                        startFallbackLivenessWatch(generation, targetPlayer)
                    }
                }
            }
        }
    }

    private fun startFallbackLivenessWatch(
        generation: SourceGeneration,
        targetPlayer: IjkMediaPlayer,
    ) {
        fallbackLivenessJob?.cancel()
        fallbackLivenessJob = coroutineScope.launch {
            val liveness = IjkFallbackLiveness(FALLBACK_LIVENESS_TIMEOUT_MS)
            var previousMs = SystemClock.elapsedRealtime()
            while (fallbackFrameGeneration.get() == generation.value &&
                fallbackLivenessArbiter.isWaiting(generation.value)
            ) {
                delay(FALLBACK_LIVENESS_TICK_MS)
                val nowMs = SystemClock.elapsedRealtime()
                if (liveness.advance(nowMs - previousMs, playbackIsPlaying) &&
                    fallbackLivenessArbiter.timeout(generation.value)
                ) {
                    if (fallbackFrameGeneration.compareAndSet(generation.value, Long.MIN_VALUE)) {
                        setAsrNativeAudioListener(targetPlayer, null)
                        stopNativeFallback()
                        aheadCoordinator.notifyFallbackUnavailable(generation)
                    }
                    return@launch
                }
                previousMs = nowMs
            }
        }
    }

    private inner class IjkAheadAdapter : HlsAheadPlayerAdapter {
        override val fallbackAvailable: Boolean get() = asrEnabledForCurrentSource && initialized
        override fun playbackPositionUs(): Long = ijkPlaybackPositionUs(lastPlaybackPositionMs)
        override fun selectionPositionUs(): Long = playbackPositionUs()
        override fun selectedAudioObservation(): HlsAudioTrackObservation? =
            selectedAudioIdentity?.toObservation(latestAheadGeneration.value)
        override fun startFallback(generation: SourceGeneration) {
            if (!asrEnabledForCurrentSource) {
                pendingFallbackGeneration = null
                stopNativeFallback()
                aheadCoordinator.notifyFallbackUnavailable(generation)
                return
            }
            clearAheadSubtitleState()
            asrUseGatedDisplay = false
            pendingFallbackGeneration = generation
            if (sourceReadyForFallback) startNativeFallback(generation)
        }
        override fun stopFallback() {
            pendingFallbackGeneration = null
            stopNativeFallback()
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
        override fun onAheadResult(
            generation: SourceGeneration,
            result: AsrResult,
        ) {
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
    private suspend fun Call.awaitAheadResponse(): AheadHttpResponse = kotlinx.coroutines.suspendCancellableCoroutine { continuation ->
        enqueue(object : okhttp3.Callback {
            override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)
            override fun onResponse(call: Call, response: Response) {
                // 只能调 cancel()：close() 会对未读完的响应体做阻塞 socket 读来回收连接，
                // 而 onCancellation 在取消方的线程上同步执行，主线程取消即抛
                // NetworkOnMainThreadException 导致崩溃。
                continuation.resume(IjkAheadResponse(call, response), onCancellation = { _, value, _ -> value.cancel() })
            }
        })
        continuation.invokeOnCancellation { cancel() }
    }

    private class IjkAheadResponse(private val call: Call, private val response: Response) : AheadHttpResponse {
        override val status get() = response.code
        override val finalUri get() = URI(response.request.url.toString())
        override val responseHeaders get() = response.headers.toMultimap()
        override val byteStream get() = checkNotNull(response.body).byteStream()
        override fun cancel() = call.cancel()
        override fun close() = response.close()
    }

    internal fun setReplayPlayback(isReplay: Boolean, windowMs: Long = 0L) {
        replayPlayback = isReplay
        replayWindowMs = if (isReplay) windowMs else 0L
    }

    override fun prepare(line: ChannelLine) {
        if (!playbackAllowed()) return
        preparingPlayback = true
        lastKnownDurationMs = 0L
        kernelPositionEventsSeen = false
        stopFallbackPositionPoll()
        aheadCoordinator.stop()
        stopNativeFallback()
        hlsAheadEnabled = false
        sourceReadyForFallback = false
        playbackIsPlaying = false
        playbackEndedReported.set(false)
        lastPlaybackPositionMs = 0L
        ijkStreamStartUs = Long.MIN_VALUE
        resumeAsrOnPlay = false
        pendingFallbackGeneration = null
        activeAheadSource = null
        clearPacketTap()
        selectedAudioIdentity = null
        acceptedNativeInstanceId = null
        acceptedSnapshotVersion = null
        failedPlaybackStreamingFallbackModelId = null
        val prepareToken = sourceOwnershipToken.incrementAndGet()
        awaitingPreparedSourceToken.set(Long.MIN_VALUE)
        // 每个源一个计量器：换台/换线时旧计量器停掉，实测值从新源重新统计
        streamStatsMeter?.stop()
        streamStatsMeter = RealtimeStreamStatsMeter(
            scope = coroutineScope,
            // 视频包队列的字节/时长比即为视频流本身的码率；不用流量统计（那是网速）
            videoBitrateProvider = {
                _player?.let { player ->
                    RealtimeStreamStatsMeter.cachedVideoBitrateBps(
                        cachedBytes = player.getVideoCachedBytes(),
                        cachedDurationMs = player.getVideoCachedDuration(),
                    )
                }
            },
            onBitrate = { bps -> triggerRealtimeBitrate(bps) },
            onFrameRate = { fps -> triggerRealtimeFrameRate(fps) },
            // 帧率走 IJK 自己算好的解码 fps，不做累计差分
            frameRateProvider = { _player?.getVideoDecodeFramesPerSecond() },
        )
        super.prepare(line)
        ptsStore.clear()
        translationStore.clear()
        resetASRSentenceState()
        if (!initialized && initJob?.isActive != true) startNativeInitIfNeeded()

        // 取消之前的 prepare 协程，避免切换源时的竞态条件
        val previousPrepareJob = prepareJob
        previousPrepareJob?.cancel()
        prepareJob = coroutineScope.launch {
            // cancel() 打断不了正卡在阻塞 JNI 里的上一次 prepare：必须等它退出内核
            // （reset 的 release + 线程 join 跑完），否则两个线程并发 reset 同一个内核。
            previousPrepareJob?.cancelAndJoin()
            initJob?.join()
            if (!initialized || sourceOwnershipToken.get() != prepareToken) {
                if (!initialized) {
                    triggerError(PlaybackException.COMPONENT_NOT_READY)
                    watchComponentReadyForRetry()
                }
                return@launch
            }
            // Capture player instance to avoid race condition with release()
            val playerInstance = try {
                player
            } catch (e: IllegalStateException) {
                triggerError(PlaybackException.COMPONENT_NOT_READY)
                watchComponentReadyForRetry()
                return@launch
            }

            if (Configs.videoPlayerStopPreviousMediaItem) {
                withContext(Dispatchers.IO) {
                    kernelMutex.withLock { playerInstance.stop() }
                }
            }
            val playData = getPlayableData()
            if (sourceOwnershipToken.get() != prepareToken) return@launch
            if (playData == null)
            {
                triggerError(PlaybackException("No playable data found for line: ${line.name}", 10087))
                logger.e("No playable data found for line: ${line.name}")
                return@launch
            }
            val uri = playData.url
            if (uri.isBlank()) {
                triggerError(PlaybackException("Empty URL for line: ${line.name}", 10087))
                logger.e("Empty URL for line: ${line.name}")
                return@launch
            }
            val httpStack = PlayerHttpStackFactory.create(buildPlayerHttpRequestConfig(playData))
            val sourceTapPreferred = Configs.videoPlayerASRMode == Configs.ASRMode.SOURCE_TAP_PREFERRED
            val media3SourceEvidence = Media3AudioSidecar.hasMedia3SourceEvidence(
                line.manifestType,
                uri.substringBefore('?'),
            )
            val sidecarEligible = isIjkSidecarEligible(
                sourceTapPreferred = sourceTapPreferred,
                isHttp = uri.startsWith("http", ignoreCase = true),
                media3SourceEvidence = media3SourceEvidence,
                hasLicenseOrDrm = line.licenseKey != null,
            )
            val sidecarSource = if (sidecarEligible) {
                HlsAheadSource(
                    uri = uri,
                    httpClient = createAheadHttpClient(httpStack),
                    hasLicenseOrDrm = false,
                    hlsEvidence = line.manifestType == "hls" ||
                        uri.substringBefore('?').endsWith(".m3u8", ignoreCase = true),
                    decoderEligible = true,
                    inheritedHeaders = httpStack.inheritedHeaders,
                    sensitiveHeaderNames = httpStack.sensitiveHeaderNames,
                    delegateMediaResolutionToDecoder = true,
                    httpStack = httpStack,
                )
            } else {
                null
            }
            // 源旁路优先：所有协议先走原生包级旁路（与画面同一时钟、不多花流量），不出声再退回 Media3 旁路 / 解码级兜底
            val tap = if (isIjkPacketTapPreferred(sourceTapPreferred, asrEnabledForCurrentSource)) {
                PacketTapAhead(
                    source = HlsAheadSource(
                        uri = uri,
                        httpClient = createAheadHttpClient(httpStack),
                        hasLicenseOrDrm = false,
                        hlsEvidence = false,
                        decoderEligible = true,
                        delegateMediaResolutionToDecoder = true,
                    ),
                    buffer = IjkPacketTapFrameBuffer(),
                    fallbackSource = sidecarSource,
                )
            } else {
                null
            }
            packetTap = tap
            val realtimeLiveSource = isIjkRealtimeLiveSource(uri, media3SourceEvidence)
            val packetTapBufferOptions = tap?.let {
                ijkPacketTapBufferOptions(
                    leadMs = Configs.videoPlayerASRLeadTimeMs.coerceAtLeast(0).toLong(),
                    realtimeLive = realtimeLiveSource,
                ).also { options -> logger.i("领先识别走包级旁路: $options") }
            }
            val aheadSource = tap?.source ?: sidecarSource
            if (aheadSource != null) {
                hlsAheadEnabled = true
                activeAheadSource = aheadSource
                aheadCoordinator.start(aheadSource)
            } else if (asrEnabledForCurrentSource) {
                aheadCoordinator.startFallbackOnly()
            }
            val headers = httpStack.inheritedHeaders
            val userAgent = httpStack.userAgent ?: ""
            logger.i("播放地址: ${AheadLogSanitizer.describe(SourceGeneration(0L), uri)}")
            logger.i("请求头数量: ${headers.size}")
            logger.i("User-Agent已配置: ${userAgent.isNotBlank()}")
            // 起播前的内核调用（reset/setDataSource/setOption/prepareAsync）全部下工作线程：
            // 内核线程卡住时它们会长时间不返回，占住主线程就是整个 app 卡死。
            withContext(Dispatchers.IO) {
                kernelMutex.withLock { playerInstance.reset() }
            }
            // reset() 会整棵重建原生播放器；这期间一旦 release() 拆掉内核，后面的
            // setDataSource/prepareAsync 踩的就是已释放对象
            if (sourceOwnershipToken.get() != prepareToken || _player !== playerInstance) return@launch
            // 旧源的原生旁路已随 reset 停掉，此后的包级旁路回调都属于新源
            packetTapReceiver = packetTap?.buffer
            refreshNativeAudioListener(playerInstance)
            // Clear source labels synchronously before the next native snapshot arrives.
            acceptedNativeInstanceId = null
            acceptedSnapshotVersion = null
            metadata = Metadata()
            triggerMetadata(metadata)
            withContext(Dispatchers.IO) {
                kernelMutex.withLock {
                    playerInstance.setDataSource(
                        uri,
                        headers
                    )
                }
            }

            val effectiveProxy = resolveEffectiveProxy(uri)

            val av3aModelFile = copyModelBinToCache()
            if (sourceOwnershipToken.get() != prepareToken || _player !== playerInstance) return@launch
            withContext(Dispatchers.IO) {
                kernelMutex.withLock {
                    setOption(
                        userAgent,
                        effectiveProxy,
                        av3aModelFile,
                        line.ijkAnalyzeDurationUs,
                        packetTapBufferOptions,
                        realtimeLiveSource,
                    )
                    // reset() 会把音量还原为默认，prepare 前重新应用缓存音量（多屏静音依赖此值）
                    playerInstance.setVolume(cachedVolume, cachedVolume)
                    awaitingPreparedSourceToken.set(prepareToken)
                    playerInstance.prepareAsync()
                }
            }
            triggerPrepared()
        }
    }

    override fun play() {
        if (!initialized) return
        val holder = cacheSurfaceView?.holder
        withKernelThread { target ->
            holder?.let { attachSurfaceHolder(it) }
            target.start()
        }
        playbackIsPlaying = true
        lastPlaybackPositionAtNanos = System.nanoTime()
        triggerIsPlayingChanged(true)
        if (resumeAsrOnPlay) {
            sourceReadyForFallback = true
            resumeAsrOnPlay = false
            restartFallbackGeneration()
        }
    }

    override fun pause() {
        if (!initialized) return
        withKernelThread { it.pause() }
        playbackIsPlaying = false
        triggerIsPlayingChanged(false)
        if (sourceReadyForFallback && asrEnabledForCurrentSource) {
            resumeAsrOnPlay = true
            sourceReadyForFallback = false
            aheadCoordinator.stop()
        }
    }

    override fun seekTo(position: Long) {
        if (!initialized) return
        clearAheadSubtitleState()
        val shouldRestartStandalone = sourceReadyForFallback && !hlsAheadEnabled &&
            asrEnabledForCurrentSource
        if (hlsAheadEnabled) {
            sourceReadyForFallback = false
            // 包级旁路的时间轴跟着内核走：旧位置读到的帧作废
            packetTap?.buffer?.clear(seekTargetUs = position * 1_000L)
            aheadCoordinator.seekTo(position * 1_000L)
        } else if (shouldRestartStandalone) {
            sourceReadyForFallback = false
            aheadCoordinator.stop()
            resumeAsrOnPlay = true
        }
        withKernelThread { it.seekTo(position) }
    }

    override fun setVolume(volume: Float) {
        cachedVolume = volume
        // 使用 _player 而非 player getter：初始化完成前 getter 会抛异常；此时仅缓存，
        // 等待 prepare 中重新应用
        _player?.setVolume(volume, volume)
    }

    override fun getVolume(): Float {
        return cachedVolume
    }

    override fun setSpeed(speed: Float) {
        if (!initialized) return
        appliedSpeed = speed
        withKernelThread { it.setSpeed(speed) }
    }

    /** 读回本地记录：原实现同步读内核属性，换台时这一读同样可能卡在主线程上 */
    override fun getSpeed(): Float {
        if (!initialized) return 1f
        return appliedSpeed
    }

    override fun stop() {
        // 只取消不清引用：取消是异步的，协程可能还卡在内核 reset() 里，
        // release() 要留着这个引用等它收尾，否则又与拆内核并发执行
        prepareJob?.cancel()
        preparingPlayback = false
        aheadCoordinator.stop()
        hlsAheadEnabled = false
        sourceReadyForFallback = false
        playbackIsPlaying = false
        lastPlaybackPositionMs = 0L
        ijkStreamStartUs = Long.MIN_VALUE
        resumeAsrOnPlay = false
        pendingFallbackGeneration = null
        activeAheadSource = null
        clearPacketTap()
        selectedAudioIdentity = null
        acceptedNativeInstanceId = null
        acceptedSnapshotVersion = null
        failedPlaybackStreamingFallbackModelId = null
        sourceOwnershipToken.incrementAndGet()
        awaitingPreparedSourceToken.set(Long.MIN_VALUE)
        stopNativeFallback()
        stopFallbackPositionPoll()
        streamStatsMeter?.stop()
        streamStatsMeter = null
        replayPlayback = false
        playbackEndedReported.set(true)
        if (!initialized) {
            super.stop()
            return
        }
        withKernelThread { it.stop() }
        playbackIsPlaying = false
        triggerIsPlayingChanged(false)
        lastPlaybackPositionMs = 0L
        super.stop()
    }

    override fun selectVideoTrack(track: Metadata.Video?) {
        if (!initialized) return
        if (track?.index == null)
            metadata.video?.index?.let { player.deselectTrack(it) }
        else
            player.selectTrack(track.index)
        val snapshot = readAcceptedMediaInfo(player)
        updateVideoInfo(player, snapshot)
        if(track != null) {
            metadata = metadata.copy(
                video = track.copy(
                    decoder = snapshot?.mVideoDecoderImpl,
                ),
            )
        } else {
            metadata = metadata.copy(video = null)
        }
        triggerMetadata(metadata)
    }

    override fun selectAudioTrack(track: Metadata.Audio?) {
        if (!initialized) return
        clearAheadSubtitleState()
        if (!hlsAheadEnabled && sourceReadyForFallback && asrEnabledForCurrentSource) {
            sourceReadyForFallback = false
            aheadCoordinator.stop()
            resumeAsrOnPlay = true
        }
        if (track?.index == null)
            metadata.audio?.index?.let { player.deselectTrack(it) }
        else
            player.selectTrack(track.index)
        val snapshot = readAcceptedMediaInfo(player)
        val audioChanged = updateAudioInfo(player, snapshot)
        sourceReadyForFallback = true
        if (hlsAheadEnabled && audioChanged) {
            // selectTrack 返回时原生旧音轨的旁路已停：攒的旧音轨帧作废，重新等新音轨出声（AV3A 不出旁路）
            packetTap?.buffer?.clear(resetLiveness = true)
            aheadCoordinator.updateSelectedAudio(
                selectedAudioIdentity?.toObservation(latestAheadGeneration.value),
            )
        }
        if (resumeAsrOnPlay && !hlsAheadEnabled &&
            shouldRunIjkStandaloneFallback(
                sourceReady = sourceReadyForFallback,
                playing = playbackIsPlaying,
                paused = false,
            )
        ) {
            resumeAsrOnPlay = false
            restartFallbackGeneration()
        }

        if(track != null) {
            metadata = metadata.copy(
                audio = track.copy(
                    decoder = snapshot?.mAudioDecoderImpl,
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
        rawVideoSurface = null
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
        applySurfaceFrameRate(
            rawVideoSurface ?: cacheSurfaceView?.getHolder()?.getSurface(),
            frameRate,
        )
    }

    override fun setVideoTextureView(textureView: TextureView) {
        rawVideoSurface = null
        cacheSurfaceView?.holder?.let { holder ->
            cacheSurfaceHolderCallback?.let { holder.removeCallback(it) }
        }
        cacheSurfaceView = null
        cacheSurfaceHolderCallback = null
        cacheSurfaceTexture?.release()
        cacheSurfaceTexture = null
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

    override fun setVideoSurface(surface: Surface?) {
        cacheSurfaceView?.holder?.let { holder ->
            cacheSurfaceHolderCallback?.let { holder.removeCallback(it) }
        }
        cacheSurfaceView = null
        cacheSurfaceHolderCallback = null
        cacheSurfaceTexture?.release()
        cacheSurfaceTexture = null
        rawVideoSurface = surface
        if (initialized) {
            _player?.setSurface(surface)
        }
    }

    override fun reattachSurface() {
        if (!initialized) return
        cacheSurfaceView?.let {
            if (it.holder.surface.isValid) player.setDisplay(it.holder)
        }
        rawVideoSurface?.let { player.setSurface(it) }
            ?: cacheSurfaceTexture?.let { player.setSurface(it) }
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
                watchComponentReadyForRetry()
                return@launch
            }
            ijkLibLoader = createIjkLibLoader()
            initialized = true
            withContext(Dispatchers.Main) {
                player.setOnPreparedListener(this@IjkVideoPlayer)
                player.setOnVideoSizeChangedListener(this@IjkVideoPlayer)
                player.setOnErrorListener(this@IjkVideoPlayer)
                player.setOnInfoListener(this@IjkVideoPlayer)
                player.setOnCompletionListener(this@IjkVideoPlayer)
                // 原生旁路线程上回调：只入队，不回调内核
                player.setOnNativeAsrPacketFrameListener { pcm, ptsUs -> packetTapReceiver?.offer(pcm, ptsUs) }
            }
        }
    }

    /**
     * 组件未就绪而中止起播后，等组件状态变为 Ready（如用户在设置里补下好组件）时
     * 自动重试。状态已是 Ready 仍失败说明问题不在组件本身，重试无意义，不再挂起。
     */
    private fun watchComponentReadyForRetry() {
        if (componentReadyRetryJob?.isActive == true) return
        if (NativeLibraryManager.currentState(NativeComponent.IJK) is ComponentState.Ready) return
        componentReadyRetryJob = coroutineScope.launch {
            NativeLibraryManager.state(NativeComponent.IJK).first { it is ComponentState.Ready }
            if (initialized) return@launch
            logger.i("IJK组件就绪，自动重试起播")
            startNativeInitIfNeeded()
            initJob?.join()
            line?.let { prepare(it) }
        }
    }

    override fun release() {
        sourceOwnershipToken.incrementAndGet()
        preparingPlayback = false
        awaitingPreparedSourceToken.set(Long.MIN_VALUE)
        aheadCoordinator.close()
        hlsAheadEnabled = false
        sourceReadyForFallback = false
        playbackIsPlaying = false
        replayPlayback = false
        playbackEndedReported.set(true)
        lastPlaybackPositionMs = 0L
        ijkStreamStartUs = Long.MIN_VALUE
        resumeAsrOnPlay = false
        pendingFallbackGeneration = null
        activeAheadSource = null
        clearPacketTap()
        selectedAudioIdentity = null
        failedPlaybackStreamingFallbackModelId = null
        pcmTap = null
        stopNativeFallback()
        stopFallbackPositionPoll()
        streamStatsMeter?.stop()
        streamStatsMeter = null
        componentReadyRetryJob?.cancel()
        componentReadyRetryJob = null
        initJob?.cancel()
        initJob = null
        initialized = false
        val inFlightPrepare = prepareJob
        prepareJob = null
        val releasedPlayer = _player
        _player = null
        releasedPlayer?.setOnNativeAudioFrameListener(null)
        releasedPlayer?.setOnNativeAsrPacketFrameListener(null)
        releasedPlayer?.setOnPreparedListener(null)
        releasedPlayer?.setOnVideoSizeChangedListener(null)
        releasedPlayer?.setOnErrorListener(null)
        releasedPlayer?.setOnInfoListener(null)
        releasedPlayer?.setOnCompletionListener(null)
        // 内核 stop/release 会等读线程、解码线程退出，内核卡住时一直不返回，不能占主线程；
        // 用一个独立 scope，父 scope 已取消（页面已退出）也要释放干净（与 VLC 内核一致）。
        CoroutineScope(Dispatchers.IO).launch {
            try {
                // 先在飞的 prepare 收尾再拆内核：prepare 里的 reset() 就是一次完整的
                // 原生播放器销毁重建（JNI reset = release + native_setup），两者并发等于
                // 两个线程同时对同一个 VideoState 跑 stream_close，解码线程跟着踩已释放
                // 内存崩溃（换台时旧实例被回收的那一下）。
                inFlightPrepare?.cancelAndJoin()
                kernelMutex.withLock {
                    releasedPlayer?.stop()
                    releasedPlayer?.setDisplay(null)
                    releasedPlayer?.setSurface(null)
                    releasedPlayer?.release()
                }
            } catch (e: Exception) {
                logger.e("IJK 内核释放失败: ${e.message}", e)
            }
        }
        rawVideoSurface = null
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
        if (player !== _player || awaitingPreparedSourceToken.get() != sourceOwnershipToken.get()) return
        preparingPlayback = false
        awaitingPreparedSourceToken.set(Long.MIN_VALUE)
        sourceReadyForFallback = true
        playbackIsPlaying = player.isPlaying
        lastPlaybackPositionMs = player.currentPosition
        lastPlaybackPositionAtNanos = System.nanoTime()
        cacheSurfaceView?.let { player.setDisplay(it.holder) }
        rawVideoSurface?.let { player.setSurface(it) }
            ?: cacheSurfaceTexture?.let { player.setSurface(it) }

        metadata = metadata.copy(
                videoTracks = emptyList(),
                audioTracks = emptyList(),
                subtitleTracks = emptyList()
            )
        triggerMetadata(metadata)

        val preparedSnapshot = readAcceptedMediaInfo(player)
        // 码流没有起始时间时内核不写 start_us，读出 0，换算时原样使用原生 PTS
        ijkStreamStartUs = preparedSnapshot?.mMeta?.mStartUS
            ?: readMediaInfo(player)?.mMeta?.mStartUS
            ?: 0L
        updateVideoInfo(player, preparedSnapshot)
        val audioChanged = updateAudioInfo(player, preparedSnapshot)
        updateSubtitleInfo(player)

        if (hlsAheadEnabled && audioChanged) {
            aheadCoordinator.updateSelectedAudio(
                selectedAudioIdentity?.toObservation(latestAheadGeneration.value),
            )
        }
        pendingFallbackGeneration?.let { generation ->
            if (fallbackFrameGeneration.get() != generation.value) startNativeFallback(generation)
        }

        triggerReady()
        triggerBuffering(false)
        triggerDuration(player.duration)
        // 旧组件（0.9.1 前）不上报位置事件，用低频兜底轮询；内核一开始上报事件它就自行退出，
        // 且轮询只跑工作线程：内核线程卡住时，主线程上的原生轮询会把整个 UI 一起拖死。
        startFallbackPositionPoll(player)
    }

    /**
     * 低频兜底位置轮询：仅在旧组件（不发位置事件）下工作，事件一到即退出。
     * 间隔远比原来的 50ms 大，且不占主线程。
     */
    private fun startFallbackPositionPoll(target: IMediaPlayer) {
        fallbackPositionJob?.cancel()
        fallbackPositionJob = coroutineScope.launch(Dispatchers.IO) {
            while (!kernelPositionEventsSeen && initialized && _player === target) {
                delay(FALLBACK_POSITION_POLL_INTERVAL_MS)
                if (kernelPositionEventsSeen || !initialized || _player !== target) break
                val positionMs = runCatching { target.currentPosition }.getOrNull() ?: break
                val durationMs = runCatching { target.duration }.getOrNull() ?: 0L
                if (durationMs > 0L && durationMs != lastKnownDurationMs) {
                    lastKnownDurationMs = durationMs
                    triggerDuration(durationMs)
                }
                onKernelPositionChanged(positionMs)
            }
        }
    }

    private fun stopFallbackPositionPoll() {
        fallbackPositionJob?.cancel()
        fallbackPositionJob = null
    }

    /**
     * 位置更新（内核事件或旧组件兜底轮询）：刷新进度与停滞看门狗，并做回看结束判定。
     */
    private fun onKernelPositionChanged(positionMs: Long) {
        lastPlaybackPositionMs = positionMs
        lastPlaybackPositionAtNanos = System.nanoTime()
        // 位置在推进即内核在播（prepare 后内核自动起播，App 未必走过 play()）
        if (!playbackIsPlaying) {
            playbackIsPlaying = true
            triggerIsPlayingChanged(true)
        }
        triggerCurrentPosition(positionMs)
        if (!replayPlayback) return

        val windowExhausted = shouldReportIjkReplayWindowExhausted(
            isReplay = true,
            positionMs = positionMs,
            windowMs = replayWindowMs,
            alreadyReported = playbackEndedReported.get(),
        )
        if ((windowExhausted ||
                shouldReportIjkReplayEnded(
                    isReplay = true,
                    positionMs = positionMs,
                    durationMs = lastKnownDurationMs,
                    alreadyReported = playbackEndedReported.get(),
                )) && markIjkReplayEnded(playbackEndedReported)
        ) {
            playbackIsPlaying = false
            withKernelThread { it.pause() }
            triggerIsPlayingChanged(false)
            triggerCurrentPosition(if (windowExhausted) replayWindowMs else lastKnownDurationMs)
            triggerPlaybackEnded()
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
        val hasDataspaceMetadata = mColorPrimaries != null || mColorTransfer != null ||
            mColorRange != null || mBitDepth > 0
        val sourceFormatLabel = when (mHdrFormat) {
            "dolby_vision" -> "Dolby Vision"
            "hdr10_plus" -> "HDR10+"
            "hdr10" -> "HDR10"
            "hlg" -> "HLG"
            "pq" -> "HDR (PQ-only)"
            else -> null
        }
        val baseColor = if (hasDataspaceMetadata) {
            ColorInfo.Builder()
                .setColorSpace(
                    ColorInfo.isoColorPrimariesToColorSpace(
                        mColorPrimaries ?: Format.NO_VALUE,
                    ),
                )
                .setColorTransfer(
                    ColorInfo.isoTransferCharacteristicsToColorTransfer(
                        mColorTransfer ?: Format.NO_VALUE,
                    ),
                )
                .setColorRange(
                    when (mColorRange) {
                        1 -> C.COLOR_RANGE_LIMITED
                        2 -> C.COLOR_RANGE_FULL
                        else -> Format.NO_VALUE
                    },
                )
                .apply {
                    if (mBitDepth > 0) {
                        setLumaBitdepth(mBitDepth)
                        setChromaBitdepth(mBitDepth)
                    }
                }
                .build()
                .toLogString()
        } else null
        val exactFormat = when (sourceFormatLabel) {
            "HDR10" -> sourceFormatLabel.takeUnless {
                baseColor?.contains("PQ", ignoreCase = true) == true
            }
            "HLG" -> sourceFormatLabel.takeUnless {
                baseColor?.contains("HLG", ignoreCase = true) == true
            }
            else -> sourceFormatLabel
        }
        val color = listOfNotNull(baseColor, exactFormat)
            .takeIf { it.isNotEmpty() }
            ?.joinToString(", ")
        val videoMetadata = Metadata.Video(
            index = mIndex,
            width = mWidth,
            height = mHeight,
            color = color,
            frameRate = frameRate,
            fieldsPerSecond = fieldsPerSecond,
            scanType = scanType,
            bitrate = mBitrate.takeIf { it in 1..Int.MAX_VALUE.toLong() }?.toInt(),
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
            bitrate = mBitrate.takeIf { it in 1..Int.MAX_VALUE.toLong() }?.toInt(),
            mimeType = mCodecName,
            language = mLanguage,
            codecProfile = when {
                mAtmosPresent != true -> mCodecProfile
                mCodecProfile?.contains("atmos", ignoreCase = true) == true -> mCodecProfile
                mAtmosEvidence == "truehd_atmos_profile" -> "Dolby TrueHD + Dolby Atmos"
                mAtmosEvidence == "eac3_ddp_atmos_profile" -> "Dolby Digital Plus + Dolby Atmos"
                else -> mCodecProfile
            },
        )
    }

    private fun IjkMediaMeta.IjkStreamMeta.toSubtitleMetadata(): Metadata.Subtitle {
        return Metadata.Subtitle(
            index = mIndex,
            language = mLanguage ?: "Unknown",
            mimeType = mCodecName,
            bitrate = mBitrate.takeIf { it in 1..Int.MAX_VALUE.toLong() }?.toInt(),
            isSelected = false,
        )
    }

    override fun onError(player: IMediaPlayer, what: Int, extra: Int): Boolean {
        if (player !== _player) return false
        readAcceptedMediaInfo(player)?.let(::applyMediaSnapshot)
        val exception = ijkPlaybackException(what, extra)
        logger.e("IJK onError: what=$what extra=$extra -> ${exception.errorCodeName}(${exception.errorCode})")
        triggerError(exception)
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

    override fun onInfo(player: IMediaPlayer, what: Int, extra: Int): Boolean {
        if (player !== _player) return false
        return when (what) {
            IMediaPlayer.MEDIA_INFO_BUFFERING_START -> {
                triggerBuffering(true)
                true
            }
            IMediaPlayer.MEDIA_INFO_BUFFERING_END -> {
                triggerBuffering(false)
                true
            }
            IMediaPlayer.MEDIA_INFO_METADATA_UPDATE -> {
                // 802 is invalidation only. Every fact comes from one complete atomic snapshot.
                refreshMediaSnapshot(player)
                true
            }
            IMediaPlayer.MEDIA_INFO_POSITION_CHANGED -> {
                // 内核自己上报位置了，旧组件的兜底轮询不需要再跑
                kernelPositionEventsSeen = true
                stopFallbackPositionPoll()
                onKernelPositionChanged(extra.coerceAtLeast(0).toLong())
                true
            }
            IMediaPlayer.MEDIA_INFO_DURATION_CHANGED -> {
                lastKnownDurationMs = extra.coerceAtLeast(0).toLong()
                triggerDuration(lastKnownDurationMs)
                true
            }
            else -> false
        }
    }

    override fun onSeekComplete(player: IMediaPlayer) {
        if (player !== _player) return
        sourceReadyForFallback = true
        val snapshot = readAcceptedMediaInfo(player)
        updateVideoInfo(player, snapshot)
        val audioChanged = updateAudioInfo(player, snapshot)
        updateSubtitleInfo(player)
        if (hlsAheadEnabled && audioChanged) {
            aheadCoordinator.updateSelectedAudio(
                selectedAudioIdentity?.toObservation(latestAheadGeneration.value),
            )
        }
        pendingFallbackGeneration?.let { generation ->
            if (fallbackFrameGeneration.get() != generation.value) startNativeFallback(generation)
        }
        triggerDuration(player.duration)
        lastPlaybackPositionMs = player.currentPosition
        lastPlaybackPositionAtNanos = System.nanoTime()
        triggerCurrentPosition(lastPlaybackPositionMs)
        if (resumeAsrOnPlay &&
            shouldRunIjkStandaloneFallback(
                sourceReady = sourceReadyForFallback,
                playing = playbackIsPlaying,
                paused = false,
            )
        ) {
            resumeAsrOnPlay = false
            restartFallbackGeneration()
        }
    }

    override fun onCompletion(player: IMediaPlayer) {
        if (player !== _player || preparingPlayback ||
            !markIjkReplayEnded(playbackEndedReported)
        ) return
        readAcceptedMediaInfo(player)?.let(::applyMediaSnapshot)
        playbackIsPlaying = false
        triggerIsPlayingChanged(false)
        triggerPlaybackEnded()
    }

    private fun updateVideoInfo(player: IMediaPlayer, snapshot: MediaInfo? = null) {

        val tracks = this.player.getTrackInfo().orEmpty()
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

        val info = snapshot ?: readAcceptedMediaInfo(player)
        metadata = metadata.copy(
            videoTracks = videoFormats,
            video = info?.mMeta?.mVideoStream?.toVideoMetadata()?.copy(
                decoder = info.mVideoDecoderImpl,
            ) ?: metadata.video,
        )
        triggerMetadata(metadata)
    }

    private fun updateAudioInfo(player: IMediaPlayer, snapshot: MediaInfo? = null): Boolean {
        val tracks = this.player.getTrackInfo().orEmpty()
        val audioSelectedTrack = this.player.getSelectedTrack(
            ITrackInfo.MEDIA_TRACK_TYPE_AUDIO
        )
        val audioTrackInfo = tracks
            .filter { it.getTrackType() == ITrackInfo.MEDIA_TRACK_TYPE_AUDIO }
        val audioFormats = audioTrackInfo.map {
            val metadata = it.getStreamMeta().toAudioMetadata()
            metadata.copy(
                isSelected = metadata.index == audioSelectedTrack,
            )
        }
        val selectedIdentity = selectedIjkAudioTrackIdentity(
            tracks = audioTrackInfo.map { track ->
                val stream = track.getStreamMeta()
                IjkAudioTrackMetadata(
                    index = stream.mIndex,
                    language = stream.mLanguage,
                    title = stream.getString(IjkMediaMeta.IJKM_KEY_TITLE),
                    codec = stream.mCodecName,
                    channelCount = stream.toAudioMetadata().channels?.takeIf { it > 0 },
                    bitrate = stream.mBitrate
                        .takeIf { it in 1..Int.MAX_VALUE.toLong() }
                        ?.toInt(),
                )
            },
            selectedIndex = audioSelectedTrack,
        )
        val reduced = reduceIjkSelectedAudioObservation(selectedAudioIdentity, selectedIdentity)
        if (reduced.changed) {
            selectedAudioIdentity = reduced.identity
        }
        val info = snapshot ?: readAcceptedMediaInfo(player)
        metadata = metadata.copy(
            audioTracks = audioFormats,
            audio = info?.mMeta?.mAudioStream?.toAudioMetadata()?.copy(
                decoder = info.mAudioDecoderImpl,
            ) ?: metadata.audio,
        )
        triggerMetadata(metadata)
        return reduced.changed
    }

    private fun updateSubtitleInfo(player: IMediaPlayer) {
        val tracks = this.player.getTrackInfo().orEmpty()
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

internal fun markIjkReplayEnded(reported: AtomicBoolean): Boolean =
    reported.compareAndSet(false, true)

internal fun shouldReportIjkReplayEnded(
    isReplay: Boolean,
    positionMs: Long,
    durationMs: Long,
    alreadyReported: Boolean,
): Boolean =
    durationMs > 0L && isReplay && !alreadyReported &&
        positionMs >= (durationMs - IJK_REPLAY_END_TOLERANCE_MS).coerceAtLeast(0L)

private const val IJK_REPLAY_END_TOLERANCE_MS = 500L

/**
 * 回放源提前结束时，IJK 会透明重连并让 position 继续增长，此时 duration 通常为 0，
 * [shouldReportIjkReplayEnded] 无法触发。改用已知的回放窗口长度兜底判定，
 * 留出宽限以容忍 EPG 时间偏差与服务器补帧。
 */
internal fun shouldReportIjkReplayWindowExhausted(
    isReplay: Boolean,
    positionMs: Long,
    windowMs: Long,
    alreadyReported: Boolean,
): Boolean =
    windowMs > 0L && isReplay && !alreadyReported &&
        positionMs >= windowMs + IJK_REPLAY_WINDOW_OVERRUN_MS

private const val IJK_REPLAY_WINDOW_OVERRUN_MS = 10_000L

private data class IjkSnapshotVersion(
    val nativeInstanceId: Long,
    val sourceGeneration: Long,
    val videoComponentEpoch: Long,
    val audioComponentEpoch: Long,
    val revision: Long,
) {
    companion object {
        fun from(info: MediaInfo): IjkSnapshotVersion? {
            if (info.mNativeInstanceId <= 0L || info.mSourceGeneration < 0L ||
                info.mVideoComponentEpoch < 0L || info.mAudioComponentEpoch < 0L ||
                info.mRevision < 0L || info.mSnapshotState.isNullOrBlank()
            ) return null
            return IjkSnapshotVersion(
                nativeInstanceId = info.mNativeInstanceId,
                sourceGeneration = info.mSourceGeneration,
                videoComponentEpoch = info.mVideoComponentEpoch,
                audioComponentEpoch = info.mAudioComponentEpoch,
                revision = info.mRevision,
            )
        }
    }
}
