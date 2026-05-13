package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr

import androidx.media3.common.C
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.ASREngine
import java.io.ByteArrayOutputStream

data class AsrResult(val text: String, val ptsUs: Long)

class AsrPipeline(
    private val engine: ASREngine,
    private val scope: CoroutineScope,
    private val chunkDurationMs: Long = 2000L,
) {
    private val _subtitleFlow = MutableSharedFlow<AsrResult>(extraBufferCapacity = 8)
    val subtitleFlow: SharedFlow<AsrResult> = _subtitleFlow.asSharedFlow()

    private val frameFlow = MutableSharedFlow<AudioFrame>(extraBufferCapacity = 64)

    private var chunkBuffer = ByteArrayOutputStream()
    private var accumulatedFrames: Long = 0L
    private var chunkStartPtsUs: Long = -1L
    private var currentSampleRate: Int = 16000
    private var currentChannelCount: Int = 1
    private var currentEncoding: Int = C.ENCODING_PCM_16BIT
    private var asrJob: Job? = null
    private var collectJob: Job? = null

    fun start() {
        collectJob = scope.launch(Dispatchers.Default) {
            frameFlow.collect { frame ->
                accumulate(frame)
            }
        }
    }

    private fun accumulate(frame: AudioFrame) {
        currentSampleRate = frame.sampleRate
        currentChannelCount = frame.channelCount
        currentEncoding = C.ENCODING_PCM_16BIT

        if (chunkStartPtsUs < 0) {
            chunkStartPtsUs = frame.ptsUs
        }

        chunkBuffer.write(frame.data)

        val bytesPerSample = 2
        val frames = frame.data.size.toLong() / (bytesPerSample * frame.channelCount)
        accumulatedFrames += frames

        val chunkFrames = currentSampleRate.toLong() * chunkDurationMs / 1000L
        if (accumulatedFrames >= chunkFrames) {
            submitChunk()
        }
    }

    private fun submitChunk() {
        val audioData = chunkBuffer.toByteArray()
        if (audioData.isEmpty()) return
        val startPts = chunkStartPtsUs
        val sr = currentSampleRate
        val ch = currentChannelCount
        val enc = currentEncoding

        asrJob?.cancel()
        asrJob = scope.launch(Dispatchers.Default) {
            val result = engine.recognize(audioData, sr, ch, enc)
            if (result != null) {
                _subtitleFlow.tryEmit(AsrResult(result, startPts))
            }
        }

        chunkBuffer = ByteArrayOutputStream()
        accumulatedFrames = 0L
        chunkStartPtsUs = -1L
    }

    fun feed(frame: AudioFrame) {
        frameFlow.tryEmit(frame)
    }

    fun stop() {
        collectJob?.cancel()
        collectJob = null
        asrJob?.cancel()
        asrJob = null
        chunkBuffer = ByteArrayOutputStream()
        accumulatedFrames = 0L
        chunkStartPtsUs = -1L
    }
}