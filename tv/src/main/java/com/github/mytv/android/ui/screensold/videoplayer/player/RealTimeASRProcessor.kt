package com.github.mytv.android.ui.screensold.videoplayer.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AudioFrame
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

@UnstableApi
internal class RealTimeASRProcessor(
    private val coroutineScope: CoroutineScope,
    asrEngine: ASREngine,
    private val chunkDurationMs: Long = 2000L,
) : BaseAudioProcessor() {

    @Volatile
    var asrEngine: ASREngine = asrEngine

    private var sampleRateHz: Int = 48_000
    private var channelCount: Int = 2
    private var inputEncoding: Int = C.ENCODING_PCM_16BIT

    private var chunkBuffer = ByteArrayOutputStream()
    private var accumulatedFrames: Long = 0L
    private var chunkStartPtsUs: Long = -1L
    private var asrJob: Job? = null

    var onASRResult: ((String) -> Unit)? = null

    /** PTS anchor: set externally to player.currentPosition * 1000 */
    @Volatile
    var processorStartPtsUs: Long = -1L

    /** When set, emits AudioFrame instead of calling ASR directly (new pipeline path) */
    var onAudioFrame: ((AudioFrame) -> Unit)? = null

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        return when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT,
            C.ENCODING_PCM_FLOAT,
            -> {
                inputEncoding = inputAudioFormat.encoding
                sampleRateHz = inputAudioFormat.sampleRate.takeIf { it > 0 } ?: 48_000
                channelCount = inputAudioFormat.channelCount.takeIf { it > 0 } ?: 2
                chunkStartPtsUs = processorStartPtsUs
                resetBuffer()
                inputAudioFormat
            }

            else -> AudioProcessor.AudioFormat.NOT_SET
        }
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return

        val size = inputBuffer.remaining()

        val captureCopy = ByteArray(size)
        inputBuffer.duplicate().order(ByteOrder.nativeOrder()).get(captureCopy)

        val out = replaceOutputBuffer(size)
        out.put(inputBuffer)
        out.flip()

        val bytesPerSample = if (inputEncoding == C.ENCODING_PCM_FLOAT) 4 else 2
        val frames = size.toLong() / (bytesPerSample * channelCount)
        accumulatedFrames += frames

        chunkBuffer.write(captureCopy)

        // Emit AudioFrame to pipeline (new path)
        if (onAudioFrame != null) {
            val ptsUs = computePtsUs()
            onAudioFrame?.invoke(
                AudioFrame(
                    data = captureCopy,
                    sampleRate = sampleRateHz,
                    channelCount = channelCount,
                    ptsUs = ptsUs,
                )
            )
        }

        val chunkFrames = sampleRateHz.toLong() * chunkDurationMs / 1000L
        if (accumulatedFrames >= chunkFrames) {
            // Legacy path: call ASR directly when no pipeline attached
            if (onAudioFrame == null) {
                submitASRChunk()
            }
            // Advance PTS for next chunk
            advancePts()
            resetBuffer()
        }
    }

    private fun computePtsUs(): Long {
        if (chunkStartPtsUs < 0) return 0L
        val bytesPerSample = if (inputEncoding == C.ENCODING_PCM_FLOAT) 4 else 2
        val elapsedUs = accumulatedFrames * 1_000_000L / sampleRateHz
        return chunkStartPtsUs + elapsedUs
    }

    private fun advancePts() {
        if (chunkStartPtsUs >= 0) {
            val bytesPerSample = if (inputEncoding == C.ENCODING_PCM_FLOAT) 4 else 2
            val totalFrames = chunkBuffer.size().toLong() / (bytesPerSample * channelCount)
            chunkStartPtsUs += totalFrames * 1_000_000L / sampleRateHz
        }
    }

    private fun submitASRChunk() {
        val audioData = chunkBuffer.toByteArray()
        if (audioData.isEmpty()) return
        val sampleRate = sampleRateHz
        val channels = channelCount
        val encoding = inputEncoding

        asrJob?.cancel()

        asrJob = coroutineScope.launch(Dispatchers.Default) {
            val result = asrEngine.recognize(audioData, sampleRate, channels, encoding)
            if (result != null) {
                withContext(Dispatchers.Main) {
                    onASRResult?.invoke(result.text)
                }
            }
        }
    }

    private fun resetBuffer() {
        chunkBuffer = ByteArrayOutputStream()
        accumulatedFrames = 0L
    }

    override fun onFlush() {
        chunkStartPtsUs = processorStartPtsUs
        resetBuffer()
    }

    override fun onReset() {
        asrJob?.cancel()
        asrJob = null
        chunkStartPtsUs = processorStartPtsUs
        resetBuffer()
    }
}