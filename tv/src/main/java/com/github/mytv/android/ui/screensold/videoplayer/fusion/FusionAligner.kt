package com.github.mytv.android.ui.screensold.videoplayer.fusion

import com.github.mytv.android.ui.screensold.videoplayer.fusion.FusionPlaybackCoordinator.Side
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AudioEnvelope
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.Envelope
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.EnvelopeTrack
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.Peak
import kotlin.math.abs
import kotlin.math.max

/**
 * 融合频道自动对齐的核心：两路声音各留 40 秒 10 ms RMS 包络（与字幕旁路同一套 [AudioEnvelope]），
 * 双向做去均值归一化互相关，求「声音一路此刻在内容上比画面一路早多少」。纯逻辑，不依赖 Android。
 *
 * 换算（[measure]）：
 * - 两路 PCM 各按自己内核的时间轴打标（tV、tA，见 PcmTap）。互相关给出同一段声音在两边的对应：tV = tA + d。
 * - 同一时刻 W 两路正在播出的位置是 pV、pA（同一时间轴）。内容 c 在画面一路的墙钟 W + (tV − pV) 播出，
 *   在声音一路的墙钟 W + (tA − pA) 播出，声音早了 e = (tV − pV) − (tA − pA) = pA + d − pV（正 = 声音早）。
 * - 协调器的 lag（声音比画面晚多少）每多 1 ms，声音就多晚 1 ms、e 就少 1 ms：只要两路都没重新加载，
 *   lag + e 恒定，就是「两路对上时 lag 应有的值」。所以建议的偏移 = 同一时刻的 currentLagMs() + e。
 *   已施加的偏移只改变 lag 和 e 怎么分，不改变和：对齐后再测 e ≈ 0，结果不变。不用 PROGRAM-DATE-TIME。
 *
 * 双向：拿画面一路最近 8 秒去声音一路 40 秒历史里找（声音早时找得到），再反过来找（声音晚时找得到），
 * 能覆盖约 ±30 秒。峰值 ≥ 0.6 且比次峰高 15% 才算可信；两边都可信又对不上时，高出另一边 15% 的才采信，
 * 否则算没找到，不给一个错的偏移。静音、平坦段由互相关自己跳过。
 *
 * push 在两路的音频线程调用，只做包络累加与短暂加锁；[snapshot] 只在锁内拷贝包络，
 * [measure] 是纯计算（两个方向共约五百万次乘加），放后台线程。
 */
internal class FusionAligner {

    private val lock = Any()
    private val video = EnvelopeTrack(HISTORY_BINS)
    private val audio = EnvelopeTrack(HISTORY_BINS)

    /** 任一路清空时加一：清空前拍的快照、读的位置都作废 */
    @Volatile var epoch = 0
        private set

    fun push(side: Side, pcm: ByteArray, sampleRate: Int, channelCount: Int, ptsUs: Long) {
        synchronized(lock) { trackOf(side).pushPcm16(pcm, sampleRate, channelCount, ptsUs) }
    }

    fun push(side: Side, samples: ShortArray, sampleRate: Int, channelCount: Int, ptsUs: Long) {
        synchronized(lock) { trackOf(side).pushPcm16(samples, sampleRate, channelCount, ptsUs) }
    }

    /** 这一路的时间轴变了（重新加载、换了播放器）：丢掉它的包络 */
    fun reset(side: Side) {
        synchronized(lock) {
            trackOf(side).clear()
            epoch++
        }
    }

    fun clear() {
        synchronized(lock) {
            video.clear()
            audio.clear()
            epoch++
        }
    }

    /** 两路各自最近连续 8 秒有效包络与全部历史；在锁内拷贝，便宜 */
    fun snapshot(): Snapshot = synchronized(lock) {
        Snapshot(
            videoWindow = video.latestValidWindow(WINDOW_BINS),
            videoHistory = video.snapshot(),
            audioWindow = audio.latestValidWindow(WINDOW_BINS),
            audioHistory = audio.snapshot(),
        )
    }

    /**
     * 画面一路有没有声音：攒够 8 秒有效包络后，40 秒历史里最大的包络仍在 [SILENT_RMS] 以下就是没声音；
     * 一直收不到 PCM（源里没有音轨）而声音一路已攒了 [NO_PCM_DECISION_BINS] 也算没声音。
     */
    fun videoSound(): VideoSound = synchronized(lock) {
        val videoValid = video.validCount()
        when {
            videoValid >= WINDOW_BINS ->
                if (video.maxValue() < SILENT_RMS) VideoSound.SILENT else VideoSound.PRESENT
            videoValid == 0 && audio.validCount() >= NO_PCM_DECISION_BINS -> VideoSound.SILENT
            else -> VideoSound.UNKNOWN
        }
    }

    /**
     * 波形：此刻往前 [points] 个点、每点 10 ms 的包络，旧 → 新。第 i 点是墙钟上距此刻
     * (points − 1 − i) × 10 ms 时这一路正在播出的声音，按 [positionUs]（此刻这一路正在播出的位置）换算，
     * 两路因此落在同一墙钟网格上：偏移调对时同一个峰上下对齐。没有数据的点为 NaN。
     */
    fun waveform(side: Side, positionUs: Long, points: Int): FloatArray = synchronized(lock) {
        val track = trackOf(side)
        FloatArray(points) { i ->
            val mediaUs = positionUs - (points - 1 - i) * AudioEnvelope.BIN_US
            track.valueAt(mediaUs.floorDiv(AudioEnvelope.BIN_US))
        }
    }

    private fun trackOf(side: Side): EnvelopeTrack = if (side == Side.VIDEO) video else audio

    enum class VideoSound { UNKNOWN, SILENT, PRESENT }

    class Snapshot(
        val videoWindow: Envelope?,
        val videoHistory: Envelope?,
        val audioWindow: Envelope?,
        val audioHistory: Envelope?,
    )

    sealed interface Measurement {
        /** 某一路还没有连续 8 秒有效包络 */
        data object NotEnoughData : Measurement

        /** 两个方向都没有可比的东西（静音、平坦、历史全是缺口）：这次不算 */
        data object NoSignal : Measurement

        /** 有可比的数据，但没找到可信的峰（两路声音不一样，或模棱两可） */
        data class NotFound(val bestSimilarity: Float) : Measurement

        /** 声音一路此刻在内容上比画面一路早 [audioLeadMs]（负 = 晚），[similarity] 为互相关峰值 */
        data class Found(val audioLeadMs: Long, val similarity: Float) : Measurement
    }

    companion object {
        /** 两路各留 40 秒包络 */
        const val HISTORY_BINS = 4_000

        /** 各取最近 8 秒去另一边找 */
        const val WINDOW_BINS = 800

        /** 40 秒里最大的 10 ms RMS 不到约 −54 dBFS：画面源没声音 */
        const val SILENT_RMS = 2e-3f

        /** 画面一路一块 PCM 都没有、声音一路已攒 15 秒：画面源没有音轨 */
        const val NO_PCM_DECISION_BINS = 1_500

        /** 两个方向都可信时，差这么多以内算同一个结果 */
        private const val DIRECTION_AGREE_US = 100_000L

        /**
         * 用快照和同一时刻两路的播放位置（各自 PCM 时间轴，微秒）测一次，推导见类注释。纯计算，后台线程调用。
         */
        fun measure(snapshot: Snapshot, videoPositionUs: Long, audioPositionUs: Long): Measurement {
            val videoWindow = snapshot.videoWindow
            val audioWindow = snapshot.audioWindow
            val videoHistory = snapshot.videoHistory
            val audioHistory = snapshot.audioHistory
            if (videoWindow == null || audioWindow == null || videoHistory == null || audioHistory == null) {
                return Measurement.NotEnoughData
            }
            // 画面一路最近 8 秒在声音一路历史里找：offset = tV − tA = d
            val forward = correlate(videoWindow, audioHistory)
            // 声音一路最近 8 秒在画面一路历史里找：offset = tA − tV = −d
            val backward = correlate(audioWindow, videoHistory)
            if (forward == null && backward == null) return Measurement.NoSignal

            val candidates = buildList {
                forward?.takeIf { it.isConfident }?.let { add(Candidate(it.offsetUs, it.value)) }
                backward?.takeIf { it.isConfident }?.let { add(Candidate(-it.offsetUs, it.value)) }
            }.sortedByDescending { it.similarity }
            val best = candidates.firstOrNull() ?: return Measurement.NotFound(
                max(forward?.value ?: -1f, backward?.value ?: -1f),
            )
            val other = candidates.getOrNull(1)
            if (other != null && abs(best.contentShiftUs - other.contentShiftUs) > DIRECTION_AGREE_US &&
                best.similarity < AudioEnvelope.MIN_PEAK_RATIO * other.similarity
            ) {
                return Measurement.NotFound(best.similarity)
            }
            val leadUs = audioPositionUs + best.contentShiftUs - videoPositionUs
            return Measurement.Found(roundUsToMs(leadUs), best.similarity)
        }

        private fun correlate(window: Envelope, history: Envelope): Peak? = AudioEnvelope.correlate(
            window = window.values,
            windowStartBin = window.startBin,
            history = history.values,
            historyStartBin = history.startBin,
            expectedHistoryStartBin = null,
            maxDeviationBins = 0,
        )

        private fun roundUsToMs(us: Long): Long = Math.floorDiv(us + 500L, 1_000L)
    }

    /** 一个方向的可信结果：[contentShiftUs] = d（tV − tA） */
    private class Candidate(val contentShiftUs: Long, val similarity: Float)
}

/**
 * 播放中复测的判定：偏差超过 200 ms，且和上一次测得的方向相同、大小相差不超过 100 ms，才采信。
 * 偏差 = 测得的建议偏移（currentLagMs() + e）− 当前偏移；协调器已收敛时就是 e，纠正进行中也不会误判。
 * 采信后清空；偏差在 200 ms 以内说明还对着，也清空。没找到不交（不打断「连续」，也不改偏移）。
 * 某一路重新加载后由调用方 [reset]。
 */
internal class FusionRecheckGate {
    private var pendingDeviationMs: Long? = null

    /** 交一次测得的偏差（毫秒，正 = 声音还要再往后延）；返回 true = 这次该改 */
    fun offer(deviationMs: Long): Boolean {
        if (abs(deviationMs) <= THRESHOLD_MS) {
            pendingDeviationMs = null
            return false
        }
        val pending = pendingDeviationMs
        if (pending != null && (pending > 0) == (deviationMs > 0) && abs(pending - deviationMs) <= AGREE_MS) {
            pendingDeviationMs = null
            return true
        }
        pendingDeviationMs = deviationMs
        return false
    }

    fun reset() {
        pendingDeviationMs = null
    }

    companion object {
        const val THRESHOLD_MS = 200L
        const val AGREE_MS = 100L
    }
}
