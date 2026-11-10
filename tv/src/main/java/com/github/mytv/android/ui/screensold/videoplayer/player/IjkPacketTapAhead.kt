package com.github.mytv.android.ui.screensold.videoplayer.player

import android.os.SystemClock
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AheadDecoderEvent
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AudioFrame
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.MediaAheadDecoder
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.SidecarFrameDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.max

/*
 * IJK 包级旁路（原生选项 asr-packet-tap）领先识别。
 *
 * 读线程把音频包放进 audioq 时另引用一份，原生旁路线程用自己的解码器解成 16 kHz 单声道 s16，
 * 每 100 ms 经 onNativeAsrPacketFrame 回调一次，PTS 已在 getCurrentPosition 的位置时钟上。
 * 旁路领先可见播放的量就是读线程读在播放位置之前的量，ffmpeg 能播的协议都适用，也不多花流量。
 * FS 内核的同名旁路（经采样回调送帧，见 FsPacketTapSamples.kt）复用这里的缓冲、取音方与选项计算。
 */

/** 原生旁路输出的固定采样率（ff_ffplay.c ASR_TAP_SAMPLE_RATE） */
internal const val IJK_PACKET_TAP_SAMPLE_RATE = 16_000

/** 应用侧缓冲按时长封顶 120 s（与原生包队列上限一致），满了丢最旧 */
internal const val IJK_PACKET_TAP_MAX_BUFFER_US = 120_000_000L

/** 起播后累计播放这么久仍没收到一帧旁路 PCM，判定旁路不出声（AV3A 不出旁路、解码器打不开等） */
internal const val IJK_PACKET_TAP_LIVENESS_TIMEOUT_MS = 8_000L

/** PTS 比上一帧倒退超过 1 s：换了时间轴（seek、码流不连续），之前攒的帧作废 */
internal const val IJK_PACKET_TAP_BACKWARD_JUMP_US = 1_000_000L

/** seek 之后、新时间轴的帧到来之前，比目标早这么多的帧是 seek 前旧位置的残留，丢掉 */
internal const val IJK_PACKET_TAP_SEEK_FLOOR_SLACK_US = 15_000_000L

/** 读线程在起播门槛之外再多读的余量，网络抖动时旁路仍够提前量 */
internal const val IJK_PACKET_TAP_READ_AHEAD_HEADROOM_MS = 2_000L

/**
 * 每秒包数的估计上限，用来把时长换成 min-frames：读线程要音视频两路都超过 min-frames 个包才停读，
 * 停读时缓冲时长 ≈ min-frames ÷ 较慢那路的包率；较慢那路实际不超过 50 个/秒（60 fps 视频配 AAC 约 47 个/秒），
 * 按 60 估留出余量。纯音频源只看音频一路。
 */
internal const val IJK_PACKET_TAP_PACKETS_PER_SECOND = 60L

/** 原生 min-frames 选项上限（ff_ffplay_def.h MAX_MIN_FRAMES） */
internal const val IJK_MAX_MIN_FRAMES = 50_000L

/** 原生水位选项范围（DEFAULT_FIRST_HIGH_WATER_MARK_IN_MS ～ MAX_HIGH_WATER_MARK_IN_MS，0.9.4 起上限 60 s） */
internal const val IJK_MIN_HIGH_WATER_MARK_MS = 100L
internal const val IJK_MAX_HIGH_WATER_MARK_MS = 60_000L

private val IJK_REALTIME_SCHEMES = setOf(
    "udp", "rtp", "rtsp", "rtsps", "rtmp", "rtmps", "rtmpt", "rtmpe", "rtmpte", "srt", "mms", "mmsh", "mmst",
)

/** 包级旁路领先识别：源取音模式（源旁路优先）且当前源启用了 ASR 时，所有协议都走包级旁路 */
internal fun isIjkPacketTapPreferred(sourceTapPreferred: Boolean, asrEnabled: Boolean): Boolean =
    sourceTapPreferred && asrEnabled

/**
 * 实时直播源（服务器按实时推送，领先只能靠起播前多等）：组播 / RTSP / RTMP / SRT 等，
 * 以及没有清单或点播扩展名的 HTTP 源（HTTP-TS / FLV 直播，udpxy、rtp2httpd 转出的组播）。
 * HLS / DASH 与点播文件的未播内容服务器上都有，读线程自己能读到前面去，不算。
 */
internal fun isIjkRealtimeLiveSource(uri: String, media3SourceEvidence: Boolean): Boolean {
    val scheme = uri.substringBefore("://", missingDelimiterValue = "").lowercase()
    return when (scheme) {
        in IJK_REALTIME_SCHEMES -> true
        "http", "https" -> !media3SourceEvidence
        else -> false
    }
}

/**
 * 包级旁路模式的读线程缓冲参数。[highWaterMarkMs] 非空时同时打开 packet-buffering，
 * first / next / last 三档水位都用它：起播与卡顿后都缓冲到「提前量 + 500 ms」才放行，不逐级加码。
 */
internal data class IjkPacketTapBufferOptions(
    val minFrames: Long,
    val highWaterMarkMs: Long?,
)

/**
 * 包级旁路模式：min-frames 保证读线程至少读在播放位置之前「提前量 + 500 ms + 2 s」（各协议都要）；
 * 实时直播源（[realtimeLive]）另按「提前量 + 500 ms」设起播 / 卡顿恢复水位（R4）。
 * 包队列总量仍受原生 max-buffer-size（默认即最大 15 MB）限制，码率很高时实际领先会小于这里的目标。
 */
internal fun ijkPacketTapBufferOptions(leadMs: Long, realtimeLive: Boolean): IjkPacketTapBufferOptions {
    val startMs = leadMs.coerceAtLeast(0L) + AHEAD_START_MARGIN_MS
    val readAheadMs = startMs + IJK_PACKET_TAP_READ_AHEAD_HEADROOM_MS
    val minFrames = (readAheadMs * IJK_PACKET_TAP_PACKETS_PER_SECOND + 999L) / 1_000L
    return IjkPacketTapBufferOptions(
        minFrames = minFrames.coerceAtMost(IJK_MAX_MIN_FRAMES),
        highWaterMarkMs = if (realtimeLive) {
            startMs.coerceIn(IJK_MIN_HIGH_WATER_MARK_MS, IJK_MAX_HIGH_WATER_MARK_MS)
        } else {
            null
        },
    )
}

/** 包级旁路不出声时改用的来源 */
internal enum class IjkPacketTapFallback {
    /** 源适合 Media3 旁路（HTTP 清单 / 点播扩展名）：改用 Media3 旁路继续领先识别 */
    MEDIA3_SIDECAR,

    /** 否则改用解码级兜底（可见播放器解出的 PCM，不领先；FS 为输出端采样） */
    DECODE_STAGE,
}

internal fun ijkPacketTapSilentFallback(sidecarAvailable: Boolean): IjkPacketTapFallback =
    if (sidecarAvailable) IjkPacketTapFallback.MEDIA3_SIDECAR else IjkPacketTapFallback.DECODE_STAGE

/** 包级旁路是否出声：收到过帧即 ALIVE；只累计播放时间，满 [timeoutMs] 仍没收到为 SILENT。两者都是终态 */
internal class IjkPacketTapLiveness(private val timeoutMs: Long = IJK_PACKET_TAP_LIVENESS_TIMEOUT_MS) {
    enum class State { WAITING, ALIVE, SILENT }

    private var playingElapsedMs = 0L
    private var state = State.WAITING

    fun advance(elapsedMs: Long, isPlaying: Boolean, frameReceived: Boolean): State {
        if (state != State.WAITING) return state
        if (frameReceived) {
            state = State.ALIVE
            return state
        }
        if (isPlaying) playingElapsedMs += elapsedMs.coerceAtLeast(0L)
        if (playingElapsedMs >= timeoutMs) state = State.SILENT
        return state
    }
}

/**
 * 原生旁路帧的应用侧缓冲：原生回调线程 [offer]（只入队、不阻塞），领先识别的喂音协程 [take]。
 * 按时长封顶 [maxBufferedUs]，满了丢最旧；取用时按「播放位置 + 提前量」节流，落后播放位置 1 s 以上的帧丢弃。
 */
internal class IjkPacketTapFrameBuffer(
    private val maxBufferedUs: Long = IJK_PACKET_TAP_MAX_BUFFER_US,
) {
    private val lock = Any()
    private val frames = ArrayDeque<AudioFrame>()
    private var bufferedUs = 0L
    private var lastOfferedPtsUs = Long.MIN_VALUE
    private var seekFloorUs = Long.MIN_VALUE

    /** 自上次 [clear]（resetLiveness）以来是否收到过帧；喂音协程判断旁路是否出声 */
    @Volatile
    var hasReceivedFrame: Boolean = false
        private set

    /** 当前缓冲的音频时长（微秒） */
    val bufferedDurationUs: Long
        get() = synchronized(lock) { bufferedUs }

    fun offer(pcm: ByteArray, ptsUs: Long) {
        if (ptsUs == Long.MIN_VALUE || pcm.isEmpty()) return
        val frame = AudioFrame(pcm, IJK_PACKET_TAP_SAMPLE_RATE, 1, ptsUs)
        synchronized(lock) {
            if (seekFloorUs != Long.MIN_VALUE) {
                if (ptsUs < seekFloorUs) return
                seekFloorUs = Long.MIN_VALUE
            }
            if (lastOfferedPtsUs != Long.MIN_VALUE && ptsUs < lastOfferedPtsUs - IJK_PACKET_TAP_BACKWARD_JUMP_US) {
                clearFramesLocked()
            }
            lastOfferedPtsUs = ptsUs
            frames.addLast(frame)
            bufferedUs += SidecarFrameDispatcher.durationUs(frame)
            while (bufferedUs > maxBufferedUs && frames.size > 1) {
                bufferedUs -= SidecarFrameDispatcher.durationUs(frames.removeFirst())
            }
            hasReceivedFrame = true
        }
    }

    /**
     * 取下一帧：先丢掉已落后 [positionUs] 超过 1 s 的帧；队首超出「[positionUs] + [leadUs]」时先不给（返回 null），
     * 识别管线只拿到提前量以内的音频。
     */
    fun take(positionUs: Long, leadUs: Long): AudioFrame? {
        val staleBeforeUs = positionUs - SidecarFrameDispatcher.STALE_TOLERANCE_US
        val limitUs = positionUs + leadUs.coerceAtLeast(0L)
        return synchronized(lock) {
            var head = frames.firstOrNull()
            while (head != null && head.ptsUs + SidecarFrameDispatcher.durationUs(head) < staleBeforeUs) {
                bufferedUs -= SidecarFrameDispatcher.durationUs(frames.removeFirst())
                head = frames.firstOrNull()
            }
            if (head == null || head.ptsUs > limitUs) {
                null
            } else {
                frames.removeFirst()
                bufferedUs -= SidecarFrameDispatcher.durationUs(head)
                head
            }
        }
    }

    /**
     * 清空。[seekTargetUs] 非空（seek）时，新时间轴的第一帧到来之前，比目标早 15 s 以上的帧当作旧位置残留丢掉；
     * [resetLiveness]（换音轨，原生旁路换了解码器）时重新等新音轨出声。
     */
    fun clear(seekTargetUs: Long? = null, resetLiveness: Boolean = false) {
        synchronized(lock) {
            clearFramesLocked()
            lastOfferedPtsUs = Long.MIN_VALUE
            seekFloorUs = seekTargetUs?.let { (it - IJK_PACKET_TAP_SEEK_FLOOR_SLACK_US).coerceAtLeast(0L) }
                ?: Long.MIN_VALUE
            if (resetLiveness) hasReceivedFrame = false
        }
    }

    private fun clearFramesLocked() {
        frames.clear()
        bufferedUs = 0L
    }
}

/**
 * 领先识别一代在包级旁路上的取音方：从 [buffer] 按「播放位置 + 提前量」节流取帧，经挂起式 frameSink
 * （识别管线 feedAhead）背压送出，首帧送出时报 Active。时间轴跟着可见播放器走（seek / 换音轨由播放器清缓冲），
 * 这里不另行定位。起播后 [IJK_PACKET_TAP_LIVENESS_TIMEOUT_MS] 播放时间内没收到帧时调用 [onSilent]（在 [scope] 上）。
 */
internal class IjkPacketTapAheadDecoder(
    private val buffer: IjkPacketTapFrameBuffer,
    private val scope: CoroutineScope,
    private val playbackPositionUsProvider: () -> Long,
    private val leadTimeUsProvider: () -> Long,
    private val isPlayingProvider: () -> Boolean,
    private val onSilent: () -> Unit,
) : MediaAheadDecoder {

    private val _frames = MutableSharedFlow<AudioFrame>(replay = 0, extraBufferCapacity = 128)
    private val _events = MutableSharedFlow<AheadDecoderEvent>(replay = 2, extraBufferCapacity = 2)

    @Volatile override var decodedUntilUs: Long = 0L
        private set
    override val unsupportedReason: String? = null
    @Volatile override var lastIterationSummary: String = "not started"
        private set

    override val frames: SharedFlow<AudioFrame> = _frames.asSharedFlow()
    override val events: SharedFlow<AheadDecoderEvent> = _events.asSharedFlow()

    @Volatile private var closed = false
    private var feedJob: Job? = null
    private var livenessJob: Job? = null

    override fun start(frameSink: (suspend (AudioFrame) -> Unit)?) {
        if (closed || feedJob != null) return
        lastIterationSummary = "waiting for packet tap PCM"
        feedJob = scope.launch(Dispatchers.IO) {
            var active = false
            while (isActive) {
                val frame = buffer.take(playbackPositionUsProvider(), leadTimeUsProvider())
                if (frame == null) {
                    delay(FEED_POLL_INTERVAL_MS)
                    continue
                }
                if (!active) {
                    active = true
                    lastIterationSummary = "packet tap active firstPts=${frame.ptsUs}us"
                    _events.tryEmit(AheadDecoderEvent.Active)
                }
                decodedUntilUs = max(decodedUntilUs, frame.ptsUs + SidecarFrameDispatcher.durationUs(frame))
                if (frameSink != null) frameSink(frame) else _frames.tryEmit(frame)
            }
        }
        livenessJob = scope.launch {
            val liveness = IjkPacketTapLiveness()
            var previousMs = SystemClock.elapsedRealtime()
            while (isActive) {
                delay(LIVENESS_TICK_MS)
                val nowMs = SystemClock.elapsedRealtime()
                val state = liveness.advance(nowMs - previousMs, isPlayingProvider(), buffer.hasReceivedFrame)
                previousMs = nowMs
                when (state) {
                    IjkPacketTapLiveness.State.WAITING -> Unit
                    IjkPacketTapLiveness.State.ALIVE -> return@launch
                    IjkPacketTapLiveness.State.SILENT -> {
                        lastIterationSummary = "packet tap silent for ${IJK_PACKET_TAP_LIVENESS_TIMEOUT_MS}ms"
                        if (!closed) onSilent()
                        return@launch
                    }
                }
            }
        }
    }

    /** 时间轴跟着可见播放器走，播放器 seek 时已清掉缓冲，这里不另行定位 */
    override fun seekTo(positionUs: Long) {
        decodedUntilUs = positionUs
    }

    override fun close() {
        closed = true
        feedJob?.cancel()
        feedJob = null
        livenessJob?.cancel()
        livenessJob = null
    }

    private companion object {
        const val FEED_POLL_INTERVAL_MS = 40L
        const val LIVENESS_TICK_MS = 100L
    }
}
