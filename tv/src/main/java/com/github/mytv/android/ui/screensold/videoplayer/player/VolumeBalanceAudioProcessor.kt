package com.github.mytv.android.ui.screensold.videoplayer.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt
import com.github.mytv.android.ui.utils.Configs

@UnstableApi
internal class VolumeBalanceAudioProcessor(
    level: Configs.AudioBalanceLevel = Configs.AudioBalanceLevel.Off,
) : BaseAudioProcessor() {
    @Volatile
    private var level: Configs.AudioBalanceLevel = level

    @Volatile
    private var params: Params = paramsFor(level)

    private var sampleRateHz: Int = 48_000
    private var channelCount: Int = 2
    private var inputEncoding: Int = C.ENCODING_PCM_16BIT
    private var signalAccumulatedSec: Double = 0.0
    private var calibrationSumSquares: Double = 0.0
    private var calibrationSampleCount: Long = 0L
    private var programMeanSquare: Double? = null
    private var currentGain: Float = 1.0f

    init {
        resetAdaptiveState()
    }

    fun setLevel(level: Configs.AudioBalanceLevel) {
        if (this.level == level) return
        this.level = level
        this.params = paramsFor(level)
        resetAdaptiveState()
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return

        val size = inputBuffer.remaining()
        val out = replaceOutputBuffer(size)
        out.order(ByteOrder.nativeOrder())

        val currentLevel = level
        if (currentLevel == Configs.AudioBalanceLevel.Off || !isActive) {
            out.put(inputBuffer)
            out.flip()
            return
        }

        val currentParams = params
        val bytesPerSample =
            when (inputEncoding) {
                C.ENCODING_PCM_FLOAT -> 4
                else -> 2
            }

        val inBuf = inputBuffer.duplicate().order(ByteOrder.nativeOrder())
        val startPos = inBuf.position()
        val endPos = inBuf.limit()

        val sampleCount = (endPos - startPos) / bytesPerSample
        if (sampleCount <= 0) {
            out.put(inputBuffer)
            out.flip()
            return
        }

        var sumSquares = 0.0
        var peakAbs = 0.0
        when (inputEncoding) {
            C.ENCODING_PCM_FLOAT -> {
                while (inBuf.remaining() >= 4) {
                    val sample = inBuf.getFloat().toDouble()
                    val absolute = abs(sample)
                    peakAbs = max(peakAbs, absolute)
                    sumSquares += sample * sample
                }
            }

            else -> {
                while (inBuf.remaining() >= 2) {
                    val sample = inBuf.getShort()
                    val normalized = sample.toDouble() / 32768.0
                    val absolute = abs(normalized)
                    peakAbs = max(peakAbs, absolute)
                    sumSquares += normalized * normalized
                }
            }
        }

        val meanSquare = (sumSquares / sampleCount.toDouble()).coerceAtLeast(0.0)
        val rms = sqrt(meanSquare)
        val rmsDb = if (rms > 0.0) 20.0 * log10(rms) else -120.0

        val sampleRate = sampleRateHz.coerceAtLeast(8_000)
        val channels = channelCount.coerceAtLeast(1)
        val frameCount = max(1, sampleCount / channels)
        val dtSec = frameCount.toDouble() / sampleRate.toDouble()

        if (rmsDb > currentParams.silenceGateDb) {
            signalAccumulatedSec += dtSec
            if (programMeanSquare == null) {
                calibrationSumSquares += sumSquares
                calibrationSampleCount += sampleCount.toLong()
                if (
                    signalAccumulatedSec >= currentParams.calibrationSignalSec &&
                    calibrationSampleCount > 0L
                ) {
                    programMeanSquare = calibrationSumSquares / calibrationSampleCount.toDouble()
                }
            } else {
                val previous = programMeanSquare ?: meanSquare
                val alpha = alphaForTimeConstant(dtSec, currentParams.programIntegrationSec)
                programMeanSquare = previous + alpha * (meanSquare - previous)
            }
        }

        val desiredGainDb =
            if (programMeanSquare == null) {
                currentParams.startupGainDb
            } else {
                val programRms = sqrt((programMeanSquare ?: MIN_MEAN_SQUARE).coerceAtLeast(MIN_MEAN_SQUARE))
                val programRmsDb = 20.0 * log10(programRms)
                (TARGET_RMS_DB - programRmsDb).coerceIn(currentParams.minGainDb, currentParams.maxGainDb)
            }
        val desiredGainLinear = dbToLinear(desiredGainDb)

        val peakSafeGain =
            if (peakAbs > 0.0) {
                (LIMITER_CEILING / peakAbs).toFloat()
            } else {
                Float.POSITIVE_INFINITY
            }

        val desiredGain = min(desiredGainLinear, peakSafeGain)
        val timeConstant =
            if (desiredGain < currentGain) currentParams.gainAttackSec else currentParams.gainReleaseSec
        val gainAlpha = alphaForTimeConstant(dtSec, timeConstant).toFloat()
        currentGain =
            (currentGain + gainAlpha * (desiredGain - currentGain)).coerceIn(
                currentParams.minGainLinear,
                currentParams.maxGainLinear,
            )
        if (peakSafeGain.isFinite() && peakSafeGain < currentGain) {
            currentGain = peakSafeGain
        }

        val appliedGain = currentGain
        inBuf.position(startPos)
        when (inputEncoding) {
            C.ENCODING_PCM_FLOAT -> {
                while (inBuf.remaining() >= 4) {
                    val sample = inBuf.getFloat()
                    val scaled = sample * appliedGain
                    out.putFloat(scaled.coerceIn(-1.0f, 1.0f))
                }
            }

            else -> {
                while (inBuf.remaining() >= 2) {
                    val sample = inBuf.getShort().toInt()
                    val scaled = (sample.toFloat() * appliedGain).toInt()
                    val clipped = scaled.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    out.putShort(clipped.toShort())
                }
            }
        }

        inputBuffer.position(endPos)
        out.flip()
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        return when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT,
            C.ENCODING_PCM_FLOAT,
            -> {
                inputEncoding = inputAudioFormat.encoding
                sampleRateHz = inputAudioFormat.sampleRate.takeIf { it > 0 } ?: 48_000
                channelCount = inputAudioFormat.channelCount.takeIf { it > 0 } ?: 2
                resetAdaptiveState()
                inputAudioFormat
            }

            else -> AudioProcessor.AudioFormat.NOT_SET
        }
    }

    override fun onFlush() {
        resetAdaptiveState()
    }

    override fun onReset() {
        resetAdaptiveState()
    }

    private fun resetAdaptiveState() {
        signalAccumulatedSec = 0.0
        calibrationSumSquares = 0.0
        calibrationSampleCount = 0L
        programMeanSquare = null
        currentGain =
            if (level == Configs.AudioBalanceLevel.Off) 1.0f else params.startupGainLinear
    }

    private data class Params(
        val startupGainDb: Double,
        val maxGainDb: Double,
        val minGainDb: Double,
        val silenceGateDb: Double,
        val calibrationSignalSec: Double,
        val programIntegrationSec: Double,
        val gainAttackSec: Double,
        val gainReleaseSec: Double,
        val startupGainLinear: Float,
        val maxGainLinear: Float,
        val minGainLinear: Float,
    )

    private companion object {
        private const val TARGET_RMS_DB = -20.0
        private const val LIMITER_CEILING = 0.98f
        private const val MIN_MEAN_SQUARE = 1.0e-12

        private fun paramsFor(level: Configs.AudioBalanceLevel): Params {
            val startupGainDb =
                when (level) {
                    Configs.AudioBalanceLevel.High -> -3.0
                    Configs.AudioBalanceLevel.Medium -> -1.5
                    Configs.AudioBalanceLevel.Low -> -0.5
                    Configs.AudioBalanceLevel.Off -> 0.0
                }
            val maxGainDb =
                when (level) {
                    Configs.AudioBalanceLevel.High -> 2.5
                    Configs.AudioBalanceLevel.Medium -> 2.0
                    Configs.AudioBalanceLevel.Low -> 1.0
                    Configs.AudioBalanceLevel.Off -> 0.0
                }
            val minGainDb =
                when (level) {
                    Configs.AudioBalanceLevel.High -> -16.0
                    Configs.AudioBalanceLevel.Medium -> -12.0
                    Configs.AudioBalanceLevel.Low -> -8.0
                    Configs.AudioBalanceLevel.Off -> 0.0
                }
            val silenceGateDb =
                when (level) {
                    Configs.AudioBalanceLevel.High -> -55.0
                    Configs.AudioBalanceLevel.Medium -> -53.0
                    Configs.AudioBalanceLevel.Low -> -50.0
                    Configs.AudioBalanceLevel.Off -> -120.0
                }
            val calibrationSignalSec =
                when (level) {
                    Configs.AudioBalanceLevel.High -> 1.5
                    Configs.AudioBalanceLevel.Medium -> 2.0
                    Configs.AudioBalanceLevel.Low -> 2.5
                    Configs.AudioBalanceLevel.Off -> 0.0
                }
            val programIntegrationSec =
                when (level) {
                    Configs.AudioBalanceLevel.High -> 6.0
                    Configs.AudioBalanceLevel.Medium -> 8.0
                    Configs.AudioBalanceLevel.Low -> 10.0
                    Configs.AudioBalanceLevel.Off -> 0.0
                }
            val attackSec =
                when (level) {
                    Configs.AudioBalanceLevel.High -> 1.5
                    Configs.AudioBalanceLevel.Medium -> 2.0
                    Configs.AudioBalanceLevel.Low -> 3.0
                    Configs.AudioBalanceLevel.Off -> 0.05
                }
            val releaseSec =
                when (level) {
                    Configs.AudioBalanceLevel.High -> 5.0
                    Configs.AudioBalanceLevel.Medium -> 6.0
                    Configs.AudioBalanceLevel.Low -> 8.0
                    Configs.AudioBalanceLevel.Off -> 1.2
                }

            return Params(
                startupGainDb = startupGainDb,
                maxGainDb = maxGainDb,
                minGainDb = minGainDb,
                silenceGateDb = silenceGateDb,
                calibrationSignalSec = calibrationSignalSec,
                programIntegrationSec = programIntegrationSec,
                gainAttackSec = attackSec,
                gainReleaseSec = releaseSec,
                startupGainLinear = dbToLinear(startupGainDb),
                maxGainLinear = dbToLinear(maxGainDb),
                minGainLinear = dbToLinear(minGainDb),
            )
        }

        private fun dbToLinear(db: Double): Float {
            if (!db.isFinite()) return 1.0f
            return 10.0.pow(db / 20.0).toFloat()
        }

        private fun alphaForTimeConstant(dtSec: Double, tauSec: Double): Double {
            if (!dtSec.isFinite() || !tauSec.isFinite()) return 1.0
            if (dtSec <= 0.0) return 0.0
            if (tauSec <= 0.0) return 1.0
            val alpha = 1.0 - exp(-dtSec / tauSec)
            return alpha.coerceIn(0.0, 1.0)
        }
    }
}