package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.Tracks
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.github.mytv.core.data.utils.Logger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max

/**
 * Hidden Media3 audio sidecar for IJK/VLC/FS（以及 Media3 内核的 DASH / Smooth / 渐进式点播与加密 HLS）.
 * Creates a muted, surface-less ExoPlayer that shares the
 * same [DataSource.Factory] / HTTP stack as the visible player, and captures PCM via an
 * [BaseAudioProcessor] inserted into the audio sink.
 *
 * The sidecar implements [MediaAheadDecoder] so the [HlsAheadCoordinator] treats it
 * identically to the old hand-written decoder — same state/cue/contract wiring, no
 * self-parsing of m3u8/tags/segments (Media3's built-in HLS parser handles everything).
 *
 * 时间坐标：PCM 一律用旁路自己的单调媒体时间打标（点播 = 窗口位置，直播 = 周期坐标，窗口滑动不跳变），
 * 再经 [SidecarClockAligner] 换到可见播放器的时钟后才送出。点播两边都从 0 起，偏移为 0；
 * 直播靠可见侧 PCM（[pushVisiblePcm]）做包络互相关对时，对齐前的帧先攒着。
 * 可见侧给不出 PCM（[visiblePcmAvailable] = false，即 VLC）时，直播源直接报不可用。
 *
 * Lifecycle: [start] creates and prepares the hidden player; [seekTo] repositions it;
 * [close] releases all native resources. 点播时漂移检查让旁路保持在「可见位置 + 提前量」之前；
 * 直播不按可见位置 seek，旁路从贴近直播边缘的默认位置起播，实际领先跌破 0.5 s 才回到默认位置。
 */
@UnstableApi
class Media3AudioSidecar(
    private val context: Context,
    private val dataSourceFactory: DataSource.Factory,
    private val mediaUri: String,
    private val scope: CoroutineScope,
    private val playbackPositionUsProvider: () -> Long,
    private val leadTimeUsProvider: () -> Long,
    private val preferredAudioLanguage: String? = null,
    /** 可见播放器能否推送自己的 PCM 做直播对时（IJK 原生回调、FS 输出回调、Media3 渲染器能；VLC 不能） */
    private val visiblePcmAvailable: Boolean = false,
    /** MIME 提示（清单类型只写在线路配置里时）；为 null 时按地址扩展名推断 */
    private val mimeType: String? = null,
) : MediaAheadDecoder {

    private val logger = Logger.create("Media3AudioSidecar")
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _frames = MutableSharedFlow<AudioFrame>(replay = 0, extraBufferCapacity = 128)
    private val _events = MutableSharedFlow<AheadDecoderEvent>(replay = 2, extraBufferCapacity = 2)

    @Volatile override var decodedUntilUs: Long = 0L
        private set
    @Volatile override var unsupportedReason: String? = null
        private set
    @Volatile override var lastIterationSummary: String = "not started"
        private set

    override val frames: SharedFlow<AudioFrame> = _frames.asSharedFlow()
    override val events: SharedFlow<AheadDecoderEvent> = _events.asSharedFlow()

    @Volatile private var closed = false
    @Volatile private var pendingSeekUs: Long? = null
    @Volatile private var player: ExoPlayer? = null
    private var pcmCapture: SidecarPcmCaptureProcessor? = null
    private var driftJob: Job? = null
    private var frameDispatcher: SidecarFrameDispatcher? = null
    private var playerListener: Player.Listener? = null
    private val clockAligner = SidecarClockAligner(leadTimeUsProvider())

    /** 首个真实时间线到来才定起播位置（主线程读写）：点播 seek 到可见位置 + 提前量，直播留在默认位置 */
    private var startPositionResolved = false

    override fun start(frameSink: (suspend (AudioFrame) -> Unit)?) {
        if (closed) return
        val capture = SidecarPcmCaptureProcessor()
        pcmCapture = capture
        mainHandler.post {
            if (closed) return@post
            try {
                startOnMain(capture, frameSink)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onPlayerFailure("sidecar init failed (${e.javaClass.simpleName})")
            }
        }
    }

    /** 可见播放器的 PCM（音频线程调用，不阻塞）：只用来算包络做直播对时，不送识别 */
    fun pushVisiblePcm(pcm: ByteArray, sampleRate: Int, channelCount: Int, ptsUs: Long) {
        if (!closed) clockAligner.pushVisible(pcm, sampleRate, channelCount, ptsUs)
    }

    /** 同上，交错 short 采样 */
    fun pushVisiblePcm(samples: ShortArray, sampleRate: Int, channelCount: Int, ptsUs: Long) {
        if (!closed) clockAligner.pushVisible(samples, sampleRate, channelCount, ptsUs)
    }

    /**
     * 可见播放器时钟上某一位置对应的绝对时间（Media3 可见侧有窗口起点绝对时间时提供）：
     * 两边都有绝对时间时直播即刻精确对时，不必等包络互相关。主线程调用。
     */
    fun onVisibleAbsoluteTime(visiblePtsUs: Long, absoluteTimeUs: Long) {
        if (closed) return
        val before = clockAligner.offsetUs()
        clockAligner.onVisibleAbsoluteTime(visiblePtsUs, absoluteTimeUs)
        if (clockAligner.offsetUs() != before) frameDispatcher?.wake()
    }

    private fun startOnMain(
        capture: SidecarPcmCaptureProcessor,
        frameSink: (suspend (AudioFrame) -> Unit)?,
    ) {
        val renderersFactory = object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioOutputPlaybackParams: Boolean,
            ): AudioSink = DefaultAudioSink.Builder(context)
                .setEnableFloatOutput(false)
                .setEnableAudioOutputPlaybackParameters(false)
                .setAudioProcessors(arrayOf(capture))
                .build()
        }

        val trackSelector = DefaultTrackSelector(context).apply {
            parameters = buildUponParameters()
                .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .apply {
                    val lang = preferredAudioLanguage
                    if (!lang.isNullOrBlank()) setPreferredAudioLanguage(lang)
                }
                .build()
        }

        val mp = ExoPlayer.Builder(context)
            .setRenderersFactory(renderersFactory)
            .setTrackSelector(trackSelector)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NONE)
            .build()

        mp.volume = 0f
        mp.setAudioAttributes(AudioAttributes.DEFAULT, /* handleAudioFocus = */ false)

        val mediaItem = MediaItem.Builder()
            .setUri(mediaUri)
            .setMimeType(mimeType ?: inferMediaMimeType(mediaUri))
            // 直播贴着直播边缘播：IJK/FS 起播约落后边缘 3 个分片，旁路因此天然领先；点播不受影响
            .setLiveConfiguration(
                MediaItem.LiveConfiguration.Builder()
                    .setTargetOffsetMs(LIVE_TARGET_OFFSET_MS)
                    .build(),
            )
            .build()
        val localConfiguration = checkNotNull(mediaItem.localConfiguration)
        val isHls = Util.inferContentTypeForUriAndMimeType(
            localConfiguration.uri,
            localConfiguration.mimeType,
        ) == C.CONTENT_TYPE_HLS
        val mediaSource = if (isHls) {
            // 旁路只为取音频，HLS 必须关 chunkless 准备：它只按清单 CODECS 建轨，
            // CODECS 缺音频字段（IPTV 常见 "avc1.640028,"）时音频组不建，旁路拿不到 PCM（#378）
            HlsMediaSource.Factory(dataSourceFactory)
                .setAllowChunklessPreparation(false)
                .createMediaSource(mediaItem)
        } else {
            DefaultMediaSourceFactory(context)
                .setDataSourceFactory(dataSourceFactory)
                .createMediaSource(mediaItem)
        }

        val dispatcher = SidecarFrameDispatcher(
            scope = scope,
            offsetUsProvider = clockAligner::offsetUs,
            visiblePositionUsProvider = playbackPositionUsProvider,
        ) { frame ->
            decodedUntilUs = max(decodedUntilUs, frame.ptsUs)
            if (frameSink != null) frameSink(frame) else _frames.tryEmit(frame)
        }
        frameDispatcher = dispatcher
        capture.onFrame = { frame ->
            clockAligner.pushSidecar(frame.data, frame.sampleRate, frame.channelCount, frame.ptsUs)
            dispatcher.offer(frame)
        }

        mp.setMediaSource(mediaSource)
        mp.prepare()
        // 起播位置等首个真实时间线到来再定（见 onSidecarTimeline）：直播与点播处理不同

        mp.playWhenReady = true

        val listener = object : Player.Listener {
            override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                onSidecarTimeline(mp)
            }

            override fun onTracksChanged(tracks: Tracks) {
                val hasSelectedAudio = tracks.groups.any { group ->
                    group.type == C.TRACK_TYPE_AUDIO &&
                        (0 until group.length).any(group::isTrackSelected)
                }
                if (!hasSelectedAudio) return
                _events.tryEmit(AheadDecoderEvent.Active)
            }

            override fun onPlayerError(error: PlaybackException) {
                onPlayerFailure("sidecar player error code=${error.errorCode}")
            }
        }
        mp.addListener(listener)
        playerListener = listener
        player = mp

        lastIterationSummary = "sidecar preparing " +
            "preferredAudioLanguage=${preferredAudioLanguage ?: "default"}"
        logger.i(lastIterationSummary)

        // ExoPlayer 只能在主线程访问；互相关放到 Default，不占主线程也不占音频线程
        driftJob = scope.launch(Dispatchers.Main) {
            while (isActive && !closed) {
                delay(DRIFT_CHECK_INTERVAL_MS)
                val offsetChanged = withContext(Dispatchers.Default) {
                    clockAligner.maybeRealign(System.nanoTime())
                }
                if (offsetChanged) {
                    dispatcher.wake()
                    lastIterationSummary = "clock offset=${clockAligner.offsetUs()}us"
                    logger.i(lastIterationSummary)
                }
                syncDrift()
            }
        }
    }

    /** 时间线到来/刷新（主线程）：确定直播与否、记录绝对时间；首次到来时决定起播位置 */
    private fun onSidecarTimeline(mp: ExoPlayer) {
        if (closed) return
        val window = resolvedWindow(mp) ?: return
        clockAligner.setLive(window.isLive)
        if (window.isLive && window.windowStartTimeMs != C.TIME_UNSET) {
            // PROGRAM-DATE-TIME：窗口起点的绝对时间，对应旁路媒体时间 positionInFirstPeriodUs
            clockAligner.onSidecarAbsoluteTime(
                sidecarPtsUs = window.positionInFirstPeriodUs,
                absoluteTimeUs = window.windowStartTimeMs * 1_000L,
            )
        }
        frameDispatcher?.wake()
        if (startPositionResolved) return
        startPositionResolved = true
        if (window.isLive) {
            pendingSeekUs = null
            if (!visiblePcmAvailable) {
                // 没有可见侧参照无法对时，宁可不出领先字幕也不出错位字幕
                onPlayerFailure("live sidecar has no visible PCM reference for clock alignment")
                return
            }
            lastIterationSummary = "sidecar live: default position, awaiting clock alignment"
            logger.i(lastIterationSummary)
            return
        }
        val targetUs = initialTargetUs(
            pendingSeekUs = pendingSeekUs,
            visiblePositionUs = playbackPositionUsProvider().coerceAtLeast(0L),
            leadTimeUs = leadTimeUsProvider(),
        )
        pendingSeekUs = null
        if (targetUs > 1_000L) mp.seekTo(targetUs / 1_000L)
    }

    /** 主线程：点播落后「可见位置 + 提前量」超过阈值则前跳；直播按对时后的实际领先决定是否回到默认位置 */
    private fun syncDrift() {
        val mp = player ?: return
        if (closed) return
        val window = resolvedWindow(mp) ?: return
        val sidecarPosUs = mp.currentPosition.coerceAtLeast(0L) * 1_000L
        val visiblePosUs = playbackPositionUsProvider().coerceAtLeast(0L)

        if (window.isLive) {
            // 两边时间坐标不同，不能拿可见位置去 seek 旁路
            val offsetUs = clockAligner.offsetUs() ?: return
            val mappedLeadUs = sidecarMediaTimeUs(
                isLive = true,
                windowPositionUs = sidecarPosUs,
                positionInFirstPeriodUs = window.positionInFirstPeriodUs,
            ) + offsetUs - visiblePosUs
            if (shouldReseekLive(mappedLeadUs, sidecarPosUs, window.defaultPositionUs)) {
                mp.seekToDefaultPosition()
                lastIterationSummary = "live reseek lead=${mappedLeadUs}us sidecar=${sidecarPosUs}us " +
                    "default=${window.defaultPositionUs}us"
                logger.i(lastIterationSummary)
            }
            return
        }

        val leadTime = leadTimeUsProvider().coerceAtLeast(0L)
        val targetUs = checkedAddUs(visiblePosUs, leadTime) ?: return
        if (shouldResync(sidecarPosUs, targetUs)) {
            mp.seekTo(targetUs / 1_000L)
            lastIterationSummary = "drift resync sidecar=${sidecarPosUs}us visible=${visiblePosUs}us " +
                "target=${targetUs}us"
            logger.i(lastIterationSummary)
        }
    }

    /** 当前非占位窗口；时间线未就绪为 null。只在主线程调用 */
    private fun resolvedWindow(mp: ExoPlayer): Timeline.Window? {
        val timeline = mp.currentTimeline
        val index = mp.currentMediaItemIndex
        if (timeline.isEmpty || index !in 0 until timeline.windowCount) return null
        return timeline.getWindow(index, Timeline.Window()).takeUnless { it.isPlaceholder }
    }

    private fun onPlayerFailure(reason: String) {
        if (closed) return
        unsupportedReason = reason
        lastIterationSummary = reason
        logger.e(reason)
        _events.tryEmit(AheadDecoderEvent.Failure(UnsupportedMediaFailure(reason)))
    }

    override fun seekTo(positionUs: Long) {
        pendingSeekUs = positionUs
        decodedUntilUs = positionUs
        val mp = player ?: return
        mainHandler.post {
            // 起播位置未定时由 onSidecarTimeline 消费 pendingSeekUs；直播不按可见位置 seek
            if (closed || player !== mp || !startPositionResolved) return@post
            pendingSeekUs = null
            if (resolvedWindow(mp)?.isLive == false) mp.seekTo(positionUs / 1_000L)
        }
    }

    override fun close() {
        closed = true
        driftJob?.cancel()
        driftJob = null
        val mp = player
        player = null
        val listener = playerListener
        playerListener = null
        pcmCapture?.onFrame = null
        pcmCapture = null
        frameDispatcher?.close()
        frameDispatcher = null
        if (mp != null) {
            mainHandler.post {
                try {
                    if (listener != null) mp.removeListener(listener)
                    mp.release()
                } catch (_: Exception) {
                    // Best-effort release; must not mask cancellation.
                }
            }
        }
    }

    companion object {
        private const val DRIFT_CHECK_INTERVAL_MS = 1_000L

        /** Drift threshold in microseconds (500 ms). */
        internal const val DRIFT_THRESHOLD_US = 500_000L

        /** 直播旁路的实际领先跌破 0.5 s 才回到默认直播位置 */
        internal const val MIN_LIVE_LEAD_US = 500_000L

        /** 旁路直播目标偏移：0 会被 Media3 钳到直播边缘允许的最小值，起播于最新分片 */
        private const val LIVE_TARGET_OFFSET_MS = 0L

        /**
         * Returns true when the sidecar has fallen behind the target position by more than
         * the drift threshold. Forward drift (sidecar ahead) is intentionally tolerated so
         * that live-edge streams are not force-seeked into the future.
         */
        internal fun shouldResync(sidecarPosUs: Long, targetUs: Long): Boolean {
            val behindUs = try {
                Math.subtractExact(targetUs, sidecarPosUs)
            } catch (_: ArithmeticException) {
                return false
            }
            return behindUs > DRIFT_THRESHOLD_US
        }

        /**
         * 直播：对时后的实际领先（换算到可见时钟的旁路位置 − 可见位置）跌破 [MIN_LIVE_LEAD_US]，
         * 且默认直播位置确实在旁路前方时才回到默认位置；旁路已在默认位置附近时 seek 也拉不开领先。
         */
        internal fun shouldReseekLive(
            mappedLeadUs: Long,
            sidecarWindowPositionUs: Long,
            defaultPositionUs: Long,
        ): Boolean = mappedLeadUs < MIN_LIVE_LEAD_US &&
            defaultPositionUs != C.TIME_UNSET &&
            defaultPositionUs - sidecarWindowPositionUs > MIN_LIVE_LEAD_US

        /**
         * 旁路自身的单调媒体时间：点播就是窗口位置；直播换算到周期坐标（窗口位置 + 窗口在首个周期里的偏移），
         * 直播窗口滑动时不跳变。与 Media3AsrPlaybackPosition 的周期坐标同口径，但不走墙钟换算。
         */
        internal fun sidecarMediaTimeUs(
            isLive: Boolean,
            windowPositionUs: Long,
            positionInFirstPeriodUs: Long,
        ): Long = if (isLive) windowPositionUs + positionInFirstPeriodUs else windowPositionUs

        internal fun checkedAddUs(firstUs: Long, secondUs: Long): Long? = try {
            Math.addExact(firstUs, secondUs)
        } catch (_: ArithmeticException) {
            null
        }

        internal fun initialTargetUs(
            pendingSeekUs: Long?,
            visiblePositionUs: Long,
            leadTimeUs: Long,
        ): Long = pendingSeekUs?.coerceAtLeast(0L)
            ?: checkedAddUs(
                visiblePositionUs.coerceAtLeast(0L),
                leadTimeUs.coerceAtLeast(0L),
            )?.coerceAtLeast(0L)
            ?: visiblePositionUs.coerceAtLeast(0L)

        internal fun inferMediaMimeType(uri: String): String? {
            val path = uri.substringBefore('?').lowercase()
            return when {
                path.endsWith(".m3u8") -> MimeTypes.APPLICATION_M3U8
                path.endsWith(".mpd") -> MimeTypes.APPLICATION_MPD
                else -> null
            }
        }

        /**
         * 旁路能接的源：Media3 认得的清单（HLS/DASH/Smooth），或渐进式点播扩展名。
         * [path] 为不带查询串的地址或路径。
         */
        internal fun hasMedia3SourceEvidence(manifestType: String?, path: String?): Boolean =
            manifestType in MEDIA3_MANIFEST_TYPES ||
                (path != null && MEDIA3_SOURCE_EXTENSIONS.any { path.endsWith(it, ignoreCase = true) })

        private val MEDIA3_MANIFEST_TYPES = setOf("hls", "mpd", "dash", "ism")
        private val MEDIA3_SOURCE_EXTENSIONS = listOf(
            ".m3u8", ".mpd", ".ism", ".isml",
            ".mp4", ".m4a", ".mkv", ".webm", ".mp3", ".aac", ".flac", ".ogg", ".wav",
        )
    }
}

/**
 * 旁路帧出口：对时前先攒着（最多 [MAX_PENDING_US] 音频，超出丢最旧），对时后按偏移换到可见时钟再送出，
 * 换算后已落后可见位置超过 [STALE_TOLERANCE_US] 的帧直接丢弃。
 * 生产方（音频处理线程）只入队、不阻塞；送出在 IO 协程里，可被识别管线挂起背压。
 */
internal class SidecarFrameDispatcher(
    scope: CoroutineScope,
    private val offsetUsProvider: () -> Long? = { 0L },
    private val visiblePositionUsProvider: (() -> Long)? = null,
    private val sink: suspend (AudioFrame) -> Unit,
) : AutoCloseable {
    private val lock = Any()
    private val pending = ArrayDeque<AudioFrame>()
    private var pendingUs = 0L
    private var closed = false
    private val wakeups = Channel<Unit>(Channel.CONFLATED)

    init {
        scope.launch(Dispatchers.IO) {
            while (true) {
                val frame = takeReady()
                if (frame != null) {
                    sink(frame)
                    continue
                }
                if (wakeups.receiveCatching().isClosed) break
            }
        }
    }

    fun offer(frame: AudioFrame) {
        synchronized(lock) {
            if (closed) return
            pending.addLast(frame)
            pendingUs += durationUs(frame)
            while (pendingUs > MAX_PENDING_US && pending.size > 1) {
                pendingUs -= durationUs(pending.removeFirst())
            }
        }
        wakeups.trySend(Unit)
    }

    /** 对时状态变化后唤醒出口，把攒着的帧放出去 */
    fun wake() {
        wakeups.trySend(Unit)
    }

    private fun takeReady(): AudioFrame? {
        val offsetUs = offsetUsProvider() ?: return null
        val visibleUs = visiblePositionUsProvider?.invoke()
        synchronized(lock) {
            var frame = pending.removeFirstOrNull()
            while (frame != null) {
                pendingUs -= durationUs(frame)
                val mappedUs = frame.ptsUs + offsetUs
                if (visibleUs == null || mappedUs >= visibleUs - STALE_TOLERANCE_US) {
                    return if (offsetUs == 0L) frame else frame.copy(ptsUs = mappedUs)
                }
                frame = pending.removeFirstOrNull()
            }
        }
        return null
    }

    override fun close() {
        synchronized(lock) {
            closed = true
            pending.clear()
            pendingUs = 0L
        }
        wakeups.close()
    }

    companion object {
        /** 对时前最多攒 60 s 音频（16 kHz 单声道约 1.9 MB） */
        internal const val MAX_PENDING_US = 60_000_000L

        /** 换算到可见时钟后落后可见位置超过 1 s 的帧已来不及显示 */
        internal const val STALE_TOLERANCE_US = 1_000_000L

        internal fun durationUs(frame: AudioFrame): Long {
            val bytesPerFrame = 2L * frame.channelCount.coerceAtLeast(1)
            return frame.data.size / bytesPerFrame * 1_000_000L / frame.sampleRate.coerceAtLeast(1)
        }
    }
}

/**
 * Minimal PCM capture processor inserted into the sidecar ExoPlayer's audio sink.
 * Emits [AudioFrame] via [onFrame] on every [queueInput] call, downmixed to 16 kHz mono.
 * PTS 用旁路自己的媒体时间：每次 flush 时 Media3 给出下一采样的位置（[AudioProcessor.StreamMetadata]），
 * 之后按累计采样数推算，不借用可见播放器的数值。
 */
@UnstableApi
internal class SidecarPcmCaptureProcessor : BaseAudioProcessor() {

    private var sampleRateHz = 48_000
    private var channelCount = 2
    private var inputEncoding = C.ENCODING_PCM_16BIT
    private var accumulatedFrames = 0L

    /** 本段（上次 flush 起）首个采样的旁路媒体时间，只在音频处理线程读写；未知时不输出帧 */
    private var ptsBaseUs = NO_PTS

    @Volatile var onFrame: ((AudioFrame) -> Unit)? = null

    override fun onConfigure(input: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        return when (input.encoding) {
            C.ENCODING_PCM_16BIT,
            C.ENCODING_PCM_FLOAT,
            -> {
                inputEncoding = input.encoding
                sampleRateHz = input.sampleRate.takeIf { it > 0 } ?: 48_000
                channelCount = input.channelCount.takeIf { it > 0 } ?: 2
                accumulatedFrames = 0L
                AudioProcessor.AudioFormat(
                    sampleRateHz,
                    channelCount,
                    outputEncoding(inputEncoding),
                )
            }

            else -> AudioProcessor.AudioFormat.NOT_SET
        }
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return
        val captureCopy = if (inputEncoding == C.ENCODING_PCM_FLOAT) {
            convertFloatPcmTo16Bit(inputBuffer.duplicate().order(ByteOrder.nativeOrder()))
        } else {
            ByteArray(inputBuffer.remaining()).also { inputBuffer.duplicate().get(it) }
        }

        val out = replaceOutputBuffer(captureCopy.size)
        out.put(captureCopy)
        out.flip()
        inputBuffer.position(inputBuffer.limit())

        val frames = captureCopy.size.toLong() / (2L * channelCount)
        val baseUs = ptsBaseUs
        val offsetFrames = accumulatedFrames
        accumulatedFrames += frames
        if (baseUs == NO_PTS) return
        val sink = onFrame ?: return
        sink(
            AudioFrame(
                data = downmixToMono16k(captureCopy, sampleRateHz, channelCount),
                sampleRate = ASR_SAMPLE_RATE,
                channelCount = 1,
                ptsUs = baseUs + offsetFrames * 1_000_000L / sampleRateHz,
            ),
        )
    }

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        accumulatedFrames = 0L
        ptsBaseUs = streamMediaTimeUs(streamMetadata)
    }

    override fun onReset() {
        accumulatedFrames = 0L
        ptsBaseUs = NO_PTS
    }

    companion object {
        private const val NO_PTS = Long.MIN_VALUE
        internal const val ASR_SAMPLE_RATE = 16_000

        internal fun outputEncoding(inputEncoding: Int): Int = when (inputEncoding) {
            C.ENCODING_PCM_16BIT,
            C.ENCODING_PCM_FLOAT,
            -> C.ENCODING_PCM_16BIT
            else -> C.ENCODING_INVALID
        }

        internal fun convertFloatPcmTo16Bit(input: ByteBuffer): ByteArray {
            val sampleCount = input.remaining() / Float.SIZE_BYTES
            val output = ByteBuffer.allocate(sampleCount * Short.SIZE_BYTES)
                .order(ByteOrder.LITTLE_ENDIAN)
            repeat(sampleCount) {
                val sample = input.getFloat().coerceIn(-1f, 1f)
                val pcm16 = if (sample <= -1f) {
                    Short.MIN_VALUE
                } else {
                    (sample * Short.MAX_VALUE).toInt().toShort()
                }
                output.putShort(pcm16)
            }
            return output.array()
        }

        /**
         * 混成单声道并降到 16 kHz（识别与对时包络都只用这个格式；对时前攒 60 s 也只占约 1.9 MB）。
         * 降采样按区间取平均，比逐点插值少些混叠；已是 16 kHz 单声道时原样返回。
         */
        internal fun downmixToMono16k(pcm: ByteArray, sampleRate: Int, channelCount: Int): ByteArray {
            val channels = channelCount.coerceAtLeast(1)
            if (sampleRate == ASR_SAMPLE_RATE && channels == 1) return pcm
            val frames = pcm.size / (2 * channels)
            val outFrames = (frames.toLong() * ASR_SAMPLE_RATE / sampleRate).toInt()
            val out = ByteArray(outFrames * 2)
            for (j in 0 until outFrames) {
                val start = (j.toLong() * sampleRate / ASR_SAMPLE_RATE).toInt()
                val end = ((j + 1).toLong() * sampleRate / ASR_SAMPLE_RATE).toInt().coerceIn(start + 1, frames)
                var sum = 0L
                for (f in start until end) {
                    var index = f * channels * 2
                    for (c in 0 until channels) {
                        sum += (pcm[index].toInt() and 0xFF) or (pcm[index + 1].toInt() shl 8)
                        index += 2
                    }
                }
                val value = (sum / ((end - start) * channels)).toInt()
                out[j * 2] = (value and 0xFF).toByte()
                out[j * 2 + 1] = ((value shr 8) and 0xFF).toByte()
            }
            return out
        }

        /**
         * flush 时 Media3 给出的下一采样位置（对齐窗口起点），换算成旁路媒体时间：
         * 直播再加上窗口在周期里的偏移，与 [Media3AudioSidecar.sidecarMediaTimeUs] 同口径。
         * 没有时间线信息时 positionOffsetUs 本就是周期坐标。Media3 可见侧给旁路对时的 PCM 也按这个口径打标。
         */
        internal fun streamMediaTimeUs(metadata: AudioProcessor.StreamMetadata): Long {
            val timeline = metadata.timeline
            val periodUid = metadata.periodUid
            if (timeline.isEmpty || periodUid == null || timeline.getIndexOfPeriod(periodUid) == C.INDEX_UNSET) {
                return metadata.positionOffsetUs
            }
            val period = timeline.getPeriodByUid(periodUid, Timeline.Period())
            val window = timeline.getWindow(period.windowIndex, Timeline.Window())
            return Media3AudioSidecar.sidecarMediaTimeUs(
                isLive = window.isLive,
                windowPositionUs = metadata.positionOffsetUs,
                positionInFirstPeriodUs = window.positionInFirstPeriodUs,
            )
        }
    }
}
