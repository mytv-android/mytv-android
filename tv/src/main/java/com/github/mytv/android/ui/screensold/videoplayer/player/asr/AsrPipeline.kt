package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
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
        eng.acceptWaveform(resampled, 16000)

        val poll = eng.pollResult() ?: return

        // 锚定当前句的 PTS：在引擎首次吐出非空文本时记下"这段音频会被播到哪个时刻"
        if (utteranceStartPtsUs < 0 && poll.text.isNotEmpty()) {
            utteranceStartPtsUs = frame.ptsUs
        }
        val pts = if (utteranceStartPtsUs >= 0) utteranceStartPtsUs else frame.ptsUs

        if (poll.text != lastEmittedText || poll.isEndpoint) {
            _subtitleFlow.tryEmit(
                AsrResult(
                    poll.text, pts,
                    endPtsUs = frame.ptsUs,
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

    suspend fun feedAhead(frame: AudioFrame) {
        check(!useStreaming && offlineScheduling == AsrOfflineScheduling.FIFO_BACKPRESSURED)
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

