package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import com.github.mytv.android.ui.screensold.videoplayer.player.ASREngine
import com.github.mytv.android.ui.screensold.videoplayer.player.ASRStreamingEngine

data class AsrResult(
    val text: String,
    val ptsUs: Long,
    val endPtsUs: Long = -1L,
    /** 流式管线的增量结果置 false，终态置 true；离线管线始终 true。
     *  下游据此决定是否进入翻译、是否最终化当前句。 */
    val isFinal: Boolean = true,
    /** token 级绝对 PTS(仅离线 final 路径非空)。流式 partial 为空。
     *  非空时下游走词级卡拉OK渲染，否则退回整句纯色显示。 */
    val tokens: List<AsrToken> = emptyList(),
    /** 引擎自带译文时非空（Gemini live-translate），此时下游跳过外部翻译引擎 */
    val translation: String? = null,
)

enum class AsrOfflineScheduling {
    CHASE_LATEST,
    FIFO_BACKPRESSURED,
}

class AsrPipeline private constructor(
    private val engine: ASREngine?,
    private val streamingEngine: ASRStreamingEngine?,
    private val scope: CoroutineScope,
    private val vadDetector: VadDetector?,
    private val offlineScheduling: AsrOfflineScheduling,
) {

    /** 离线管线：engine + 可选 VAD */
    constructor(
        engine: ASREngine,
        scope: CoroutineScope,
        vadDetector: VadDetector? = null,
        offlineScheduling: AsrOfflineScheduling = AsrOfflineScheduling.CHASE_LATEST,
    ) : this(
        engine = engine,
        streamingEngine = null,
        scope = scope,
        vadDetector = vadDetector,
        offlineScheduling = offlineScheduling,
    )

    /** 流式管线：streamingEngine，无 VAD（由 OnlineRecognizer 内置 endpoint） */
    constructor(
        streamingEngine: ASRStreamingEngine,
        scope: CoroutineScope,
    ) : this(
        engine = null,
        streamingEngine = streamingEngine,
        scope = scope,
        vadDetector = null,
        offlineScheduling = AsrOfflineScheduling.CHASE_LATEST,
    )

    private val _subtitleFlow = MutableSharedFlow<AsrResult>(extraBufferCapacity = 8)
    val subtitleFlow: SharedFlow<AsrResult> = _subtitleFlow.asSharedFlow()

    private val frameFlow = MutableSharedFlow<AudioFrame>(extraBufferCapacity = 64)

    /** VAD 未启用时的固定分块参数 */
    private var chunkBuffer = ByteArrayBuilder()
    private var accumulatedFrames: Long = 0L
    private var chunkStartPtsUs: Long = -1L
    private var currentSampleRate: Int = 16000
    private var currentChannelCount: Int = 1
    private var currentEncoding: Int = 2 // ENCODING_PCM_16BIT

    private data class AsrTask(
        val audioData: ByteArray,
        val sampleRate: Int,
        val channelCount: Int,
        val encoding: Int,
        val startPtsUs: Long,
        val endPtsUs: Long,
    )

    /** 串行处理离线识别任务。
     *  追实时策略：worker 取 task 前先 drain channel 只留最新一条，
     *  丢弃积压的旧段——ASR 永远追最近的语音，避免慢于实时时延迟累积。
     *  (对齐原版 SherpaVadAsrEngine "只识别最新段" 语义) */
    private val asrTaskChannel = Channel<AsrTask>(capacity = Channel.UNLIMITED)
    private var asrWorkerJob: Job? = null
    private var collectJob: Job? = null
    private val aheadFeedMutex = Mutex()
    @Volatile private var stopped = false

    private val useVad: Boolean get() = vadDetector != null
    private val useStreaming: Boolean get() = streamingEngine != null

    /** 流式：当前一句的锚定 PTS。-1 = 还没听到内容；命中 endpoint 后归 -1。 */
    private var utteranceStartPtsUs: Long = -1L
    private var lastEmittedText: String = ""

    /** 流式：轮询/发结果的状态（[utteranceStartPtsUs]、[lastEmittedText]）只在此锁内读写 */
    private val streamingPollLock = Any()

    /** 流式：云端引擎的结果经网络异步到达，与喂音节奏无关 */
    private val streamingIsAsync: Boolean = streamingEngine?.isAsync == true

    /** 流式：把"文本到达"折算回句首 PTS。本地引擎的识别延迟按媒体时间计，云端按墙钟时间计 */
    private val anchorEstimator: UtteranceAnchorEstimator? = streamingEngine?.let {
        if (streamingIsAsync) {
            UtteranceAnchorEstimator(UtteranceAnchorEstimator.Mode.ASYNC, ASYNC_DEFAULT_LATENCY_MS)
        } else {
            UtteranceAnchorEstimator(UtteranceAnchorEstimator.Mode.SYNC, SYNC_DEFAULT_LATENCY_MS)
        }
    }
    private val onsetDetector: SpeechOnsetDetector? = streamingEngine?.let { SpeechOnsetDetector() }

    /** 流式领先：[feedAhead] 的有界队列，满了挂起上游（解码器）而不是丢帧 */
    private val aheadStreamingFrames = Channel<AudioFrame>(capacity = AHEAD_STREAMING_QUEUE_FRAMES)
    private var aheadStreamingJob: Job? = null
    private var pollTickerJob: Job? = null

    /** 云端引擎领先喂音的限速基准（仅 [aheadStreamingJob] 内读写） */
    private var paceBaseWallNanos = -1L
    private var paceBaseMediaUs = 0L
    private var paceLastPtsUs = 0L
    private var paceRate = ASYNC_AHEAD_MAX_RATE

    /**
     * 领先喂音的追赶参照：当前播放位置（微秒，与喂入帧 PTS 同一时钟，未知为负）。由领先协调器设置，
     * 帧领先播放位置不足追赶阈值（[ASYNC_AHEAD_CATCH_UP_LEAD_US] 与「[aheadTargetLeadUs] −
     * [ASYNC_AHEAD_CATCH_UP_MARGIN_US]」取大）时按 [ASYNC_AHEAD_CATCH_UP_RATE] 喂
     */
    @Volatile var aheadPlayheadUs: (() -> Long)? = null

    /**
     * 领先喂音的目标提前量（微秒）。追赶一直持续到「目标 − [ASYNC_AHEAD_CATCH_UP_MARGIN_US]」：
     * 云端引擎要等一个单元说完才回文本（百炼 3.8 译成中文时开口到文字到达约 4–6s），
     * 只追到固定的 2.5s 再按 1.25 倍慢慢拉开，设 6s 也要十几秒才到位，这段时间字幕都偏晚
     */
    @Volatile var aheadTargetLeadUs: (() -> Long)? = null

    /** 最后一个已送入流式引擎的采样的 PTS；未知（离线管线/尚未喂音）为 -1。用于显示实际领先量 */
    val lastFedPtsUs: Long get() = anchorEstimator?.lastFedPtsUs ?: -1L

    fun start() {
        stopped = false
        if (offlineScheduling != AsrOfflineScheduling.FIFO_BACKPRESSURED) {
            collectJob = scope.launch(Dispatchers.Default) {
                frameFlow.collect { frame ->
                    when {
                        useStreaming -> processStreaming(frame)
                        useVad -> processWithVad(frame, ::submitToAsr)
                        else -> accumulateFixed(frame, ::submitToAsr)
                    }
                }
            }
        }
        if (useStreaming) {
            // 领先路径：逐帧消费 feedAhead 队列；云端引擎限速到不超过 1.25 倍媒体速率
            aheadStreamingJob = scope.launch(Dispatchers.Default) {
                for (frame in aheadStreamingFrames) {
                    if (streamingIsAsync) paceAsyncAheadFrame(frame.ptsUs)
                    processStreaming(frame)
                }
            }
            // 云端结果随时可能到：独立定时轮询，避免两段分片之间到达的文本拖到下一段首帧才被取走
            if (streamingIsAsync) {
                pollTickerJob = scope.launch(Dispatchers.Default) {
                    while (isActive) {
                        pollStreaming()
                        delay(ASYNC_POLL_INTERVAL_MS)
                    }
                }
            }
        }
        if (!useStreaming && offlineScheduling == AsrOfflineScheduling.CHASE_LATEST) {
            asrWorkerJob = scope.launch(Dispatchers.Default) {
                for (task in asrTaskChannel) {
                    // drain：丢弃积压旧段，只识别最新一条。慢于实时时不累积延迟。
                    var latest = task
                    while (true) {
                        val next = asrTaskChannel.tryReceive().getOrNull() ?: break
                        latest = next
                    }
                    recognizeAndEmit(latest, suspendingEmit = false)
                }
            }
        }
    }

    private suspend fun recognizeAndEmit(task: AsrTask, suspendingEmit: Boolean) {
        val result = try {
            withContext(Dispatchers.Default) {
                engine!!.recognize(task.audioData, task.sampleRate, task.channelCount, task.encoding)
            }
        } catch (e: CancellationException) {
            throw e
        }
        currentCoroutineContext().ensureActive()
        if (stopped || result == null) return
        val absTokens = result.rawTokens.map { it.toAsrToken(task.startPtsUs) }
        val asrResult = AsrResult(
            result.text, task.startPtsUs, task.endPtsUs,
            isFinal = true, tokens = absTokens,
        )
        if (suspendingEmit) {
            _subtitleFlow.emit(asrResult)
        } else if (!stopped) {
            _subtitleFlow.tryEmit(asrResult)
        }
    }

    private fun processStreaming(frame: AudioFrame) {
        val eng = streamingEngine ?: return
        // Convert to 16k mono float, then feed engine
        val samples = pcm16ToFloat(frame.data)
        val mono = mixToMono(samples, frame.channelCount)
        val resampled = resampleTo16k(mono, frame.sampleRate)
        recordStreamingSamples(resampled, frame.ptsUs)
        eng.acceptWaveform(resampled, 16000)

        // 本地引擎在 acceptWaveform 内同步解码，喂完即轮询；云端引擎由定时器轮询
        if (!streamingIsAsync) pollStreaming()
    }

    /** 送入引擎前记下这段采样的 PTS/喂入时刻，并检测其中的说话起点，供句首锚点估计 */
    private fun recordStreamingSamples(samples: FloatArray, ptsUs: Long) {
        val estimator = anchorEstimator ?: return
        val firstSampleIndex = estimator.fedSamples
        estimator.onSamplesFed(samples.size, ptsUs, System.nanoTime())
        onsetDetector?.process(samples, firstSampleIndex)?.forEach(estimator::onOnset)
    }

    private fun pollStreaming() {
        val eng = streamingEngine ?: return
        val estimator = anchorEstimator ?: return
        synchronized(streamingPollLock) {
            // 尚未喂入任何音频时结果无从定位，先不取
            if (stopped || estimator.fedSamples <= 0L) return
            val poll = eng.pollResult() ?: return
            val nowNanos = System.nanoTime()

            // 锚定当前句的 PTS：引擎首次吐出非空文本时，按文本到达时刻与识别延迟
            // 反推这句话在音频里的起点（引擎给出准确起点时直接用）
            if (utteranceStartPtsUs < 0 && poll.text.isNotEmpty()) {
                utteranceStartPtsUs = estimator.beginUtterance(
                    nowNanos,
                    poll.textArrivalNanos.takeIf { it > 0 },
                    poll.audioStartMs.takeIf { it >= 0 },
                    poll.previousTextArrivalNanos.takeIf { it > 0 },
                )
            }
            val speechPtsUs = estimator.currentSpeechPts(nowNanos)
            val pts = if (utteranceStartPtsUs >= 0) utteranceStartPtsUs else speechPtsUs

            if (poll.text != lastEmittedText || poll.isEndpoint) {
                _subtitleFlow.tryEmit(
                    AsrResult(
                        poll.text, pts,
                        endPtsUs = maxOf(pts, speechPtsUs),
                        isFinal = poll.isEndpoint,
                        translation = poll.translation,
                    ),
                )
                lastEmittedText = if (poll.isEndpoint) "" else poll.text
            }
            if (poll.isEndpoint) {
                utteranceStartPtsUs = -1L
            }
        }
    }

    /**
     * 云端引擎领先喂音限速：不超过 [ASYNC_AHEAD_MAX_RATE] 倍媒体速率；领先不足时放宽到
     * [ASYNC_AHEAD_CATCH_UP_RATE] 尽快拉开（仍逐帧限速，不整段灌入）。
     * 整段分片瞬间灌入会让「喂入时刻 ↔ 音频位置」的对应失真，句首反推随之失准。
     * 时间轴回退/跳变、换速率时重新起算；落后计划太多（解码器空闲后）也重新起算，不把积压一口气灌进去。
     */
    private suspend fun paceAsyncAheadFrame(ptsUs: Long) {
        val nowNanos = System.nanoTime()
        val playheadUs = aheadPlayheadUs?.invoke() ?: -1L
        val catchUpLeadUs = maxOf(
            ASYNC_AHEAD_CATCH_UP_LEAD_US,
            (aheadTargetLeadUs?.invoke() ?: 0L) - ASYNC_AHEAD_CATCH_UP_MARGIN_US,
        )
        val rate = if (playheadUs >= 0 && ptsUs - playheadUs < catchUpLeadUs) {
            ASYNC_AHEAD_CATCH_UP_RATE
        } else {
            ASYNC_AHEAD_MAX_RATE
        }
        val discontinuous = paceBaseWallNanos < 0 || rate != paceRate ||
            ptsUs < paceLastPtsUs - PACE_REBASE_BACKWARD_US ||
            ptsUs > paceLastPtsUs + PACE_REBASE_FORWARD_US
        paceLastPtsUs = ptsUs
        if (!discontinuous) {
            val dueNanos = paceBaseWallNanos +
                ((ptsUs - paceBaseMediaUs) * 1_000L / rate).toLong()
            val waitNanos = dueNanos - nowNanos
            if (waitNanos > 0) {
                delay((waitNanos + 999_999L) / 1_000_000L)
                return
            }
            if (-waitNanos <= PACE_REBASE_BEHIND_NANOS) return
        }
        paceBaseWallNanos = nowNanos
        paceBaseMediaUs = ptsUs
        paceRate = rate
    }

    private suspend fun processWithVad(
        frame: AudioFrame,
        submit: suspend (AsrTask) -> Unit,
    ) {
        val detector = vadDetector ?: return
        val segments = detector.feed(frame)

        for (seg in segments) {
            if (seg.pcmData.size < MIN_ASR_SEGMENT_BYTES) continue
            submit(
                AsrTask(
                    seg.pcmData, seg.sampleRate, seg.channelCount, seg.encoding,
                    seg.startPtsUs, seg.endPtsUs,
                ),
            )
        }
    }

    private suspend fun accumulateFixed(
        frame: AudioFrame,
        submit: suspend (AsrTask) -> Unit,
    ) {
        currentSampleRate = frame.sampleRate
        currentChannelCount = frame.channelCount
        currentEncoding = 2

        if (chunkStartPtsUs < 0) {
            chunkStartPtsUs = frame.ptsUs
        }

        chunkBuffer.append(frame.data)

        val bytesPerSample = 2
        val frames = frame.data.size.toLong() / (bytesPerSample * frame.channelCount)
        accumulatedFrames += frames

        val chunkFrames = currentSampleRate.toLong() * CHUNK_DURATION_MS / 1000L
        if (accumulatedFrames >= chunkFrames) {
            submitChunk(submit)
        }
    }

    private suspend fun submitChunk(submit: suspend (AsrTask) -> Unit) {
        val audioData = chunkBuffer.toByteArray()
        if (audioData.isEmpty()) return
        val startPts = chunkStartPtsUs
        val sr = currentSampleRate
        val ch = currentChannelCount
        val enc = currentEncoding

        // 固定分块没有 VAD 闭合时刻，按已积累帧数估算 endPts
        val bytesPerSample = 2
        val totalFrames = audioData.size.toLong() / (bytesPerSample * ch)
        val durationUs = if (sr > 0) totalFrames * 1_000_000L / sr else 0L
        val endPts = if (startPts >= 0) startPts + durationUs else -1L

        val task = AsrTask(audioData, sr, ch, enc, startPts, endPts)

        chunkBuffer.reset()
        accumulatedFrames = 0L
        chunkStartPtsUs = -1L
        submit(task)
    }

    private suspend fun submitToAsr(task: AsrTask) {
        if (task.audioData.isEmpty()) return
        if (task.audioData.size < MIN_ASR_SEGMENT_BYTES) return
        asrTaskChannel.send(task)
    }

    fun feed(frame: AudioFrame) {
        frameFlow.tryEmit(frame)
    }

    /**
     * 领先路径喂音：挂起式背压，不丢帧。流式管线入有界队列（满了挂起调用方），
     * 离线管线仅 FIFO_BACKPRESSURED 调度可用，识别完一段才返回。
     */
    suspend fun feedAhead(frame: AudioFrame) {
        if (useStreaming) {
            currentCoroutineContext().ensureActive()
            check(!stopped)
            aheadStreamingFrames.send(frame)
            return
        }
        check(offlineScheduling == AsrOfflineScheduling.FIFO_BACKPRESSURED)
        aheadFeedMutex.withLock {
            currentCoroutineContext().ensureActive()
            check(!stopped)
            when {
                useVad -> processWithVad(frame) { task ->
                    recognizeAndEmit(task, suspendingEmit = true)
                }
                else -> accumulateFixed(frame) { task ->
                    recognizeAndEmit(task, suspendingEmit = true)
                }
            }
        }
    }

    fun stop() {
        if (stopped) return
        stopped = true
        collectJob?.cancel()
        collectJob = null

        if (useStreaming) {
            pollTickerJob?.cancel()
            pollTickerJob = null
            aheadStreamingJob?.cancel()
            aheadStreamingJob = null
            // cancel 而非 close：消费方已停，close 会让挂起在 send 上的调用方永远等下去
            aheadStreamingFrames.cancel()
            streamingEngine?.release()
            return
        }

        if (offlineScheduling == AsrOfflineScheduling.FIFO_BACKPRESSURED) {
            scope.launch(Dispatchers.Default) {
                aheadFeedMutex.withLock {
                    vadDetector?.release()
                    chunkBuffer.reset()
                    accumulatedFrames = 0L
                    chunkStartPtsUs = -1L
                }
            }
            return
        }

        // VAD 模式：刷出残余语音段，仍走 channel 由 worker 串行消费
        if (useVad) {
            val segments = vadDetector?.flush().orEmpty()
            for (seg in segments) {
                asrTaskChannel.trySend(
                    AsrTask(
                        seg.pcmData, seg.sampleRate, seg.channelCount, seg.encoding,
                        seg.startPtsUs, seg.endPtsUs,
                    ),
                )
            }
            vadDetector?.release()
        }

        asrTaskChannel.close()
        asrWorkerJob = null

        chunkBuffer.reset()
        accumulatedFrames = 0L
        chunkStartPtsUs = -1L
    }

    private fun pcm16ToFloat(data: ByteArray): FloatArray {
        val n = data.size / 2
        return FloatArray(n) { i ->
            val low = data[i * 2].toInt() and 0xFF
            val high = data[i * 2 + 1].toInt()
            ((high shl 8) or low).toFloat() / 32768.0f
        }
    }

    private fun mixToMono(samples: FloatArray, channelCount: Int): FloatArray {
        if (channelCount <= 1) return samples
        val frames = samples.size / channelCount
        return FloatArray(frames) { f ->
            var sum = 0.0f
            for (ch in 0 until channelCount) sum += samples[f * channelCount + ch]
            sum / channelCount
        }
    }

    private fun resampleTo16k(samples: FloatArray, originalRate: Int): FloatArray {
        if (originalRate == 16000) return samples
        val ratio = 16000.0 / originalRate
        val newLen = (samples.size * ratio).toInt()
        return FloatArray(newLen) { i ->
            val srcPos = i / ratio
            val idx = srcPos.toInt()
            val frac = srcPos - idx
            if (idx + 1 < samples.size) {
                samples[idx] * (1f - frac.toFloat()) + samples[idx + 1] * frac.toFloat()
            } else {
                samples[idx.coerceAtMost(samples.lastIndex)]
            }
        }
    }

    companion object {
        private const val CHUNK_DURATION_MS = 2000L
        /** 16kHz mono PCM16：200ms = 3200 samples = 6400 bytes。低于此长度的语音段不送识别。 */
        private const val MIN_ASR_SEGMENT_BYTES = 6400

        /** 句首反推的初始识别延迟：本地流式（媒体时间）/ 云端（墙钟，含上行攒包与网络往返） */
        private const val SYNC_DEFAULT_LATENCY_MS = 400L
        private const val ASYNC_DEFAULT_LATENCY_MS = 1000L

        /** 云端引擎结果轮询间隔 */
        private const val ASYNC_POLL_INTERVAL_MS = 50L

        /** 流式领先队列容量（帧） */
        private const val AHEAD_STREAMING_QUEUE_FRAMES = 32

        /** 云端引擎领先喂音的最高速率（相对媒体时间） */
        private const val ASYNC_AHEAD_MAX_RATE = 1.25

        /**
         * 领先不足追赶阈值时（起播、换台、seek 后）的追赶速率：
         * 只按 1.25 倍，拉开 2.5 秒领先要 10 秒，这段时间的字幕都偏晚。阈值至少 2.5 秒
         */
        private const val ASYNC_AHEAD_CATCH_UP_RATE = 3.0
        private const val ASYNC_AHEAD_CATCH_UP_LEAD_US = 2_500_000L

        /** 追赶到距目标提前量还差这么多时改回常速 */
        private const val ASYNC_AHEAD_CATCH_UP_MARGIN_US = 500_000L

        /** 限速重新起算：PTS 回退超过 100ms、前跳超过 2s，或落后计划超过 3s */
        private const val PACE_REBASE_BACKWARD_US = 100_000L
        private const val PACE_REBASE_FORWARD_US = 2_000_000L
        private const val PACE_REBASE_BEHIND_NANOS = 3_000_000_000L
    }

    private class ByteArrayBuilder {
        private var buffer = ByteArray(4096)
        private var size = 0

        fun append(data: ByteArray) {
            ensureCapacity(size + data.size)
            System.arraycopy(data, 0, buffer, size, data.size)
            size += data.size
        }

        fun toByteArray(): ByteArray = buffer.copyOf(size)

        fun reset() {
            size = 0
        }

        private fun ensureCapacity(minCap: Int) {
            if (minCap <= buffer.size) return
            var newCap = buffer.size
            while (newCap < minCap) newCap *= 2
            buffer = buffer.copyOf(newCap)
        }
    }
}

