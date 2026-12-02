package com.github.mytv.android.ui.screensold.videoplayer.fusion

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.github.mytv.android.ui.screensold.videoplayer.fusion.FusionPlaybackCoordinator.Side
import com.github.mytv.android.ui.screensold.videoplayer.player.PcmTap
import com.github.mytv.android.ui.screensold.videoplayer.player.VideoPlayer
import com.github.mytv.core.data.utils.Loggable
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

/** 不能自动对齐的原因（校准页按钮置灰、波形那一条显示原因） */
enum class FusionAlignUnavailableReason {
    /** 画面一路的内核（VLC / MPV）取不到 PCM */
    VIDEO_CORE_NO_PCM,

    /** 画面源没有声音（一直静音或没有音轨） */
    VIDEO_SILENT,

    /** 声音一路退回的内核（MPV）取不到 PCM */
    AUDIO_CORE_NO_PCM,

    /** 声音一路全部播不出，已退回画面源原声 */
    ORIGINAL_AUDIO,
}

/** 一次自动对齐的结果：[FusionAlignStatus.Found] / [FusionAlignStatus.NotFound] / [FusionAlignStatus.Unavailable] */
sealed interface FusionAlignResult

/** 自动对齐的状态，Compose 可观察（[FusionAudioSession.alignStatus]） */
sealed interface FusionAlignStatus {
    /** 能对，眼下没在对 */
    data object Available : FusionAlignStatus

    /** 不能对：按钮置灰，提示 [reason] */
    data class Unavailable(val reason: FusionAlignUnavailableReason) : FusionAlignStatus, FusionAlignResult

    /** 正在攒数据（两路各 8 秒有效包络）、在比 */
    data object Collecting : FusionAlignStatus

    /** 找到了：建议把声音偏移设成 [offsetMs]（正 = 声音延后）；[similarity] 是互相关峰值（0.6–1） */
    data class Found(val offsetMs: Int, val similarity: Float) : FusionAlignStatus, FusionAlignResult

    /** 没找到（两路声音不一样，或 30 秒内一直没有可信的峰）：看对照窗手调 */
    data object NotFound : FusionAlignStatus, FusionAlignResult
}

/**
 * 校准页两条波形的一帧：最近 9 秒、每点 10 ms 的 RMS 包络（0–1，未归一化），旧 → 新，最后一点是此刻听到/看到的。
 * 两条按各自的播放位置换算到同一墙钟网格，偏移调对时同一个峰上下对齐。没有数据的点是 NaN（画成 0 或断开）。
 */
class FusionWaveform(
    /** 最后一点对应的墙钟（SystemClock.elapsedRealtime，毫秒） */
    val nowMs: Long,
    /** 点距（毫秒） */
    val stepMs: Int,
    /** 画面源原声；取不到为 null，原因见 [videoUnavailable] */
    val video: FloatArray?,
    val videoUnavailable: FusionAlignUnavailableReason?,
    /** 声音源；取不到为 null，原因见 [audioUnavailable] */
    val audio: FloatArray?,
    val audioUnavailable: FusionAlignUnavailableReason?,
)

/**
 * 一个融合频道的自动对齐、波形与播放中复测：订阅两路的 [PcmTap] 喂给 [FusionAligner]。
 * 只在有人要的时候订阅：校准页 [startCapture]、自动对齐请求进行中、自动对齐过的频道复测；都没有时零开销。
 * 声音一路换线路 / 换内核、画面一路换播放器实例时由会话调 [onPlayersChanged] 重新订阅，
 * 某一路重新加载时调 [onRestarted] 丢掉它的包络（时间轴变了）。全部在主线程调用。
 */
class FusionAlignment internal constructor(
    private val coroutineScope: CoroutineScope,
    /** 互相关在这上面算（每次约五百万次乘加），不占主线程 */
    private val computeDispatcher: CoroutineDispatcher,
    private val host: Host,
) : Loggable("FusionAlignment") {

    internal interface Host {
        val videoPlayer: VideoPlayer?

        /** 声音一路；还没起播或已退回原声为 null */
        val audioPlayer: VideoPlayer?
        val originalAudio: Boolean
        val audioOffsetMs: Int
        fun currentLagMs(): Long?

        /** 改运行时偏移（只改这次播放，不写回存储） */
        fun setAudioOffset(ms: Int)
    }

    private val aligner = FusionAligner()
    private val recheckGate = FusionRecheckGate()
    private val videoTap = SideTap(Side.VIDEO)
    private val audioTap = SideTap(Side.AUDIO)

    var status by mutableStateOf<FusionAlignStatus>(FusionAlignStatus.Available)
        private set

    private var captureRequested = false
    private var recheckEnabled = false
    private val pendingCallbacks = mutableListOf<(FusionAlignResult) -> Unit>()
    private var lastResult: FusionAlignStatus? = null
    private var videoTapPlayer: VideoPlayer? = null
    private var audioTapPlayer: VideoPlayer? = null
    private var requestJob: Job? = null
    private var recheckJob: Job? = null
    private var statusJob: Job? = null
    private var released = false

    /** 校准页开着或有自动对齐请求：要波形、要状态，复测让路 */
    private val calibrating: Boolean get() = captureRequested || pendingCallbacks.isNotEmpty()

    /** 校准页进来时调用：开始订阅两路 PCM（波形、自动对齐要用） */
    fun startCapture() {
        if (released || captureRequested) return
        captureRequested = true
        lastResult = null
        updateTaps()
    }

    /** 校准页退出时调用；有自动对齐请求在跑时等它结束再退订 */
    fun stopCapture() {
        if (!captureRequested) return
        captureRequested = false
        updateTaps()
    }

    /**
     * 自动对齐一次：两路各攒够 8 秒有效包络后比，找不到每 2 秒再试，30 秒还没找到算没找到。
     * 结果在主线程回调；只给建议偏移，改不改由调用方定（[FusionAudioSession.setAudioOffset]）。
     * 已有请求在跑时并入它，一起回调。
     */
    fun requestAutoAlign(onResult: (FusionAlignResult) -> Unit) {
        if (released) return
        unavailableReason()?.let { reason ->
            refreshStatus()
            onResult(FusionAlignStatus.Unavailable(reason))
            return
        }
        pendingCallbacks += onResult
        if (requestJob?.isActive == true) return
        lastResult = null
        updateTaps()
        requestJob = coroutineScope.launch {
            val deadline = SystemClock.elapsedRealtime() + AUTO_ALIGN_TIMEOUT_MS
            var result: FusionAlignResult = FusionAlignStatus.NotFound
            while (true) {
                val reason = unavailableReason()
                if (reason != null) {
                    result = FusionAlignStatus.Unavailable(reason)
                    break
                }
                val attempt = measureOnce()
                val measurement = attempt?.measurement
                if (attempt != null && measurement is FusionAligner.Measurement.Found) {
                    val offsetMs = attempt.lagMs + measurement.audioLeadMs
                    if (abs(offsetMs) <= MAX_OFFSET_MS) {
                        log.i("自动对齐找到：声音早 ${measurement.audioLeadMs}ms，建议偏移 ${offsetMs}ms（相似度 ${measurement.similarity}）")
                        result = FusionAlignStatus.Found(offsetMs.toInt(), measurement.similarity)
                        break
                    }
                }
                if (SystemClock.elapsedRealtime() >= deadline) break
                val waitingForData = measurement == null || measurement == FusionAligner.Measurement.NotEnoughData
                delay(if (waitingForData) DATA_POLL_INTERVAL_MS else AUTO_ALIGN_RETRY_MS)
            }
            finishRequest(result)
        }
    }

    /**
     * 取消进行中的自动对齐（校准页手动按过 ◀ / ▶，这一轮不再自动改）：已登记的回调都不再回调，
     * 状态回到能对 / 不能对。没在对时什么都不做。
     */
    fun cancelAutoAlign() {
        if (released || pendingCallbacks.isEmpty()) return
        requestJob?.cancel()
        requestJob = null
        pendingCallbacks.clear()
        lastResult = null
        updateTaps()
    }

    /**
     * 波形快照（校准页约每 50 ms 取一次）：锁内按位置取两路各 900 个点，不做别的。要先 [startCapture]。
     */
    fun waveformSnapshot(): FusionWaveform {
        val nowMs = SystemClock.elapsedRealtime()
        val videoReason = when {
            host.videoPlayer?.pcmTapSupported != true -> FusionAlignUnavailableReason.VIDEO_CORE_NO_PCM
            (status as? FusionAlignStatus.Unavailable)?.reason == FusionAlignUnavailableReason.VIDEO_SILENT ->
                FusionAlignUnavailableReason.VIDEO_SILENT
            else -> null
        }
        val audioReason = when {
            host.originalAudio -> FusionAlignUnavailableReason.ORIGINAL_AUDIO
            host.audioPlayer?.pcmTapSupported == false -> FusionAlignUnavailableReason.AUDIO_CORE_NO_PCM
            else -> null
        }
        return FusionWaveform(
            nowMs = nowMs,
            stepMs = WAVEFORM_STEP_MS,
            video = if (videoReason == null) waveformOf(Side.VIDEO, videoTapPlayer) else null,
            videoUnavailable = videoReason,
            audio = if (audioReason == null) waveformOf(Side.AUDIO, audioTapPlayer) else null,
            audioUnavailable = audioReason,
        )
    }

    /** 播放中复测开关：自动对齐成功过的融合频道打开（每 10 秒测一次，偏差稳定超过 200 ms 才改运行时偏移） */
    fun setRecheckEnabled(enabled: Boolean) {
        if (released || recheckEnabled == enabled) return
        recheckEnabled = enabled
        recheckGate.reset()
        recheckJob?.cancel()
        recheckJob = if (enabled) launchRecheck() else null
        updateTaps()
    }

    /** 画面一路换了播放器实例、声音一路建了 / 释放了播放器、退回了原声：改挂订阅 */
    fun onPlayersChanged() {
        if (released) return
        updateTaps()
    }

    /** 这一路重新加载了（换源、重试、追直播边缘）：时间轴变了，丢掉它的包络 */
    fun onRestarted(side: Side) {
        if (released) return
        aligner.reset(side)
        recheckGate.reset()
    }

    fun release() {
        if (released) return
        released = true
        requestJob?.cancel()
        recheckJob?.cancel()
        statusJob?.cancel()
        pendingCallbacks.clear()
        videoTapPlayer?.setPcmTap(null)
        audioTapPlayer?.setPcmTap(null)
        videoTapPlayer = null
        audioTapPlayer = null
        aligner.clear()
    }

    private fun finishRequest(result: FusionAlignResult) {
        if (released) return
        lastResult = result as? FusionAlignStatus.Found ?: (result as? FusionAlignStatus.NotFound)
        val callbacks = pendingCallbacks.toList()
        pendingCallbacks.clear()
        updateTaps()
        callbacks.forEach { it(result) }
    }

    private fun launchRecheck(): Job = coroutineScope.launch {
        while (true) {
            delay(RECHECK_INTERVAL_MS)
            // 校准页开着：用户在手调或在自动对齐，复测不插手
            if (calibrating) {
                recheckGate.reset()
                continue
            }
            val attempt = measureOnce() ?: continue
            val found = attempt.measurement as? FusionAligner.Measurement.Found ?: continue
            val targetMs = attempt.lagMs + found.audioLeadMs
            // 偏差按「对齐时 lag 应有的值 − 当前偏移」算：协调器收敛后就是 e，纠正进行中也不会误判
            if (!recheckGate.offer(targetMs - host.audioOffsetMs)) continue
            if (abs(targetMs) > MAX_OFFSET_MS) continue
            log.i("播放中复测：声音偏移 ${host.audioOffsetMs}ms → ${targetMs}ms（相似度 ${found.similarity}）")
            host.setAudioOffset(targetMs.toInt())
        }
    }

    /** 同一时刻读两路位置、协调器 lag、拍包络快照，互相关放后台；某一路中途清空过则作废 */
    private suspend fun measureOnce(): Attempt? {
        val video = videoTapPlayer ?: return null
        val audio = audioTapPlayer ?: return null
        val lagMs = host.currentLagMs() ?: return null
        val videoPositionUs = video.pcmTapPositionUs() ?: return null
        val audioPositionUs = audio.pcmTapPositionUs() ?: return null
        val epoch = aligner.epoch
        val snapshot = aligner.snapshot()
        val measurement = withContext(computeDispatcher) {
            FusionAligner.measure(snapshot, videoPositionUs, audioPositionUs)
        }
        if (released || aligner.epoch != epoch) return null
        return Attempt(measurement, lagMs)
    }

    private fun waveformOf(side: Side, player: VideoPlayer?): FloatArray {
        val positionUs = player?.pcmTapPositionUs() ?: return FloatArray(WAVEFORM_POINTS) { Float.NaN }
        return aligner.waveform(side, positionUs, WAVEFORM_POINTS)
    }

    /** 按现在谁要 PCM 挂 / 摘两路的订阅；换了实例的那一路丢掉包络 */
    private fun updateTaps() {
        // 复测只在两路都取得到 PCM 时订阅；取不到的那种组合播放时零开销
        val recheck = recheckEnabled && !host.originalAudio &&
            host.videoPlayer?.pcmTapSupported == true && host.audioPlayer?.pcmTapSupported != false
        val wantVideo = !released && (calibrating || recheck)
        val wantAudio = !released && !host.originalAudio && (calibrating || recheck)
        val video = host.videoPlayer?.takeIf { wantVideo && it.pcmTapSupported }
        val audio = host.audioPlayer?.takeIf { wantAudio && it.pcmTapSupported }
        if (video !== videoTapPlayer) {
            videoTapPlayer?.setPcmTap(null)
            aligner.reset(Side.VIDEO)
            video?.setPcmTap(videoTap)
            videoTapPlayer = video
        }
        if (audio !== audioTapPlayer) {
            audioTapPlayer?.setPcmTap(null)
            aligner.reset(Side.AUDIO)
            audio?.setPcmTap(audioTap)
            audioTapPlayer = audio
        }
        if (calibrating && !released) {
            if (statusJob?.isActive != true) {
                statusJob = coroutineScope.launch {
                    while (true) {
                        refreshStatus()
                        delay(STATUS_REFRESH_INTERVAL_MS)
                    }
                }
            }
        } else {
            statusJob?.cancel()
            statusJob = null
        }
        refreshStatus()
    }

    private fun refreshStatus() {
        if (released) return
        val reason = unavailableReason()
        status = when {
            reason != null -> FusionAlignStatus.Unavailable(reason)
            pendingCallbacks.isNotEmpty() -> FusionAlignStatus.Collecting
            else -> lastResult ?: FusionAlignStatus.Available
        }
    }

    private fun unavailableReason(): FusionAlignUnavailableReason? = when {
        host.originalAudio -> FusionAlignUnavailableReason.ORIGINAL_AUDIO
        host.videoPlayer?.pcmTapSupported != true -> FusionAlignUnavailableReason.VIDEO_CORE_NO_PCM
        host.audioPlayer?.pcmTapSupported == false -> FusionAlignUnavailableReason.AUDIO_CORE_NO_PCM
        videoTapPlayer != null && aligner.videoSound() == FusionAligner.VideoSound.SILENT ->
            FusionAlignUnavailableReason.VIDEO_SILENT
        else -> null
    }

    private class Attempt(val measurement: FusionAligner.Measurement, val lagMs: Long)

    private inner class SideTap(private val side: Side) : PcmTap {
        override fun onPcm(pcm: ByteArray, sampleRate: Int, channelCount: Int, presentationTimeUs: Long) {
            aligner.push(side, pcm, sampleRate, channelCount, presentationTimeUs)
        }

        override fun onPcm(samples: ShortArray, sampleRate: Int, channelCount: Int, presentationTimeUs: Long) {
            aligner.push(side, samples, sampleRate, channelCount, presentationTimeUs)
        }
    }

    private companion object {
        const val AUTO_ALIGN_TIMEOUT_MS = 30_000L

        /** 比过一次没找到，隔这么久再比 */
        const val AUTO_ALIGN_RETRY_MS = 2_000L

        /** 还没攒够数据时隔这么久看一眼 */
        const val DATA_POLL_INTERVAL_MS = 1_000L

        const val RECHECK_INTERVAL_MS = 10_000L
        const val STATUS_REFRESH_INTERVAL_MS = 1_000L

        /** 偏移范围 ±30 秒，超出的结果不采信 */
        const val MAX_OFFSET_MS = 30_000L

        /** 波形：最近 9 秒，每点 10 ms */
        const val WAVEFORM_STEP_MS = 10
        const val WAVEFORM_POINTS = 900
    }
}
