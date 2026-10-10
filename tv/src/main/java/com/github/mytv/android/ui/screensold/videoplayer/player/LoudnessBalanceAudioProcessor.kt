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

/**
 * 基于 ITU-R BS.1770-4 标准的 LUFS 响度均衡处理器
 * 
 * 与 RMS 电平均衡的区别：
 * - RMS：直接计算信号的有效值，不考虑人耳感知
 * - LUFS：通过 K-weighting 滤波器模拟人耳对不同频率的敏感度
 * 
 * K-weighting 滤波器包含两个阶段：
 * 1. High Shelf 滤波器：+4 dB @ 1500 Hz（模拟人耳对高频的敏感度）
 * 2. High Pass 滤波器：38 Hz 截止（模拟人耳对低频的不敏感）
 */
@UnstableApi
internal class LoudnessBalanceAudioProcessor(
    level: Configs.AudioBalanceLevel = Configs.AudioBalanceLevel.Off,
) : BaseAudioProcessor() {

    @Volatile
    private var level: Configs.AudioBalanceLevel = level

    @Volatile
    private var params: Params = paramsFor(level)

    private var sampleRateHz: Int = 48_000
    private var channelCount: Int = 2
    private var inputEncoding: Int = C.ENCODING_PCM_16BIT

    // K-weighting 滤波器状态（每个声道独立）
    private var kWeightingFilters: Array<KWeightingFilter>? = null

    // 响度测量状态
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
        val bytesPerSample = when (inputEncoding) {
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

        val channels = channelCount.coerceAtLeast(1)
        val frameCount = max(1, sampleCount / channels)

        // 读取所有样本并应用 K-weighting 滤波
        val filteredSamples = FloatArray(sampleCount)
        var peakAbs = 0.0f

        inBuf.position(startPos)
        when (inputEncoding) {
            C.ENCODING_PCM_FLOAT -> {
                for (i in 0 until sampleCount) {
                    val sample = inBuf.getFloat()
                    peakAbs = max(peakAbs, abs(sample))
                    filteredSamples[i] = sample
                }
            }

            else -> {
                for (i in 0 until sampleCount) {
                    val sample = inBuf.getShort().toFloat() / 32768.0f
                    peakAbs = max(peakAbs, abs(sample))
                    filteredSamples[i] = sample
                }
            }
        }

        // 应用 K-weighting 滤波器计算响度
        val filters = kWeightingFilters ?: Array(channels) { KWeightingFilter(sampleRateHz) }.also {
            kWeightingFilters = it
        }

        // ITU-R BS.1770-4: 每个声道分别计算均方值
        val channelMeanSquare = DoubleArray(channels)
        for (frame in 0 until frameCount) {
            for (ch in 0 until channels) {
                val idx = frame * channels + ch
                val filtered = filters[ch].process(filteredSamples[idx])
                channelMeanSquare[ch] += filtered.toDouble() * filtered.toDouble()
            }
        }

        // ITU-R BS.1770-4: L = -0.691 + 10 * log10(sum(Gi * zi))
        // Gi: 前方声道(L/R/C) = 1.0, 环绕声道(Ls/Rs) = 1.41 (~+1.5dB)
        // zi: 各声道均方值
        var weightedSum = 0.0
        for (ch in 0 until channels) {
            val zi = channelMeanSquare[ch] / frameCount.toDouble()
            // 5.1 声道布局: L=0, R=1, C=2, LFE=3, Ls=4, Rs=5
            // LFE (ch==3) 不参与响度计算
            val gi = when {
                channels <= 2 -> 1.0                    // 单声道/立体声
                ch == 3 -> 0.0                          // LFE 排除
                ch >= 4 -> 1.41                          // 环绕声道 +1.5 dB
                else -> 1.0                              // 前方声道
            }
            weightedSum += gi * zi
        }
        val meanSquare = weightedSum.coerceAtLeast(MIN_MEAN_SQUARE)
        val loudnessLufs = -0.691 + 10.0 * log10(meanSquare)

        val sampleRate = sampleRateHz.coerceAtLeast(8_000)
        val dtSec = frameCount.toDouble() / sampleRate.toDouble()

        // 更新节目响度估计（使用 K-weighted 均方值）
        if (loudnessLufs > currentParams.silenceGateDb) {
            signalAccumulatedSec += dtSec
            if (programMeanSquare == null) {
                calibrationSumSquares += meanSquare * frameCount.toDouble()
                calibrationSampleCount += frameCount.toLong()
                if (signalAccumulatedSec >= currentParams.calibrationSignalSec &&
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

        // 计算目标增益
        val desiredGainDb = if (programMeanSquare == null) {
            currentParams.startupGainDb
        } else {
            val programMeanSquareVal = (programMeanSquare ?: MIN_MEAN_SQUARE).coerceAtLeast(MIN_MEAN_SQUARE)
            val programLoudnessLufs = -0.691 + 10.0 * log10(programMeanSquareVal)
            (TARGET_LOUDNESS_LUFS - programLoudnessLufs).coerceIn(currentParams.minGainDb, currentParams.maxGainDb)
        }
        val desiredGainLinear = dbToLinear(desiredGainDb)

        // 峰值限制
        val peakSafeGain = if (peakAbs > 0.0f) {
            (LIMITER_CEILING / peakAbs).coerceAtMost(Float.MAX_VALUE)
        } else {
            Float.MAX_VALUE
        }

        val desiredGain = min(desiredGainLinear, peakSafeGain)
        val timeConstant = if (desiredGain < currentGain) {
            currentParams.gainAttackSec
        } else {
            currentParams.gainReleaseSec
        }
        val gainAlpha = alphaForTimeConstant(dtSec, timeConstant).toFloat()
        
        currentGain = (currentGain + gainAlpha * (desiredGain - currentGain)).coerceIn(
            currentParams.minGainLinear,
            currentParams.maxGainLinear,
        )
        if (peakSafeGain.isFinite() && peakSafeGain < currentGain) {
            currentGain = peakSafeGain
        }

        // 应用增益并输出
        val appliedGain = currentGain
        inBuf.position(startPos)
        when (inputEncoding) {
            C.ENCODING_PCM_FLOAT -> {
                for (i in 0 until sampleCount) {
                    val sample = inBuf.getFloat()
                    val scaled = sample * appliedGain
                    out.putFloat(scaled.coerceIn(-1.0f, 1.0f))
                }
            }

            else -> {
                for (i in 0 until sampleCount) {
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
        currentGain = if (level == Configs.AudioBalanceLevel.Off) 1.0f else params.startupGainLinear
        
        // 重置 K-weighting 滤波器
        kWeightingFilters = Array(channelCount) { KWeightingFilter(sampleRateHz) }
    }

    /**
     * K-weighting 滤波器
     * 基于 ITU-R BS.1770-4 标准实现
     * 
     * 包含两个级联的二阶 IIR 滤波器：
     * 1. High Shelf 滤波器（第一阶段）
     * 2. High Pass 滤波器（第二阶段）
     */
    private class KWeightingFilter(sampleRate: Int) {
        // 第一阶段：High Shelf 滤波器系数
        private val stage1B0: Double
        private val stage1B1: Double
        private val stage1B2: Double
        private val stage1A1: Double
        private val stage1A2: Double

        // 第二阶段：High Pass 滤波器系数
        private val stage2B0: Double
        private val stage2B1: Double
        private val stage2B2: Double
        private val stage2A1: Double
        private val stage2A2: Double

        // 滤波器状态
        private var stage1X1 = 0.0
        private var stage1X2 = 0.0
        private var stage1Y1 = 0.0
        private var stage1Y2 = 0.0

        private var stage2X1 = 0.0
        private var stage2X2 = 0.0
        private var stage2Y1 = 0.0
        private var stage2Y2 = 0.0

        init {
            // ITU-R BS.1770-4 定义的 K-weighting 滤波器系数
            // 这些系数是针对 48kHz 采样率的标准值
            // 对于其他采样率需要进行系数转换
            
            val fs = sampleRate.toDouble()
            
            // 第一阶段：High Shelf 滤波器
            // 截止频率: 1500 Hz, 增益: +4 dB
            val stage1Coeffs = calculateHighShelfCoefficients(fs, 1500.0, 4.0)
            stage1B0 = stage1Coeffs[0]
            stage1B1 = stage1Coeffs[1]
            stage1B2 = stage1Coeffs[2]
            stage1A1 = stage1Coeffs[3]
            stage1A2 = stage1Coeffs[4]

            // 第二阶段：High Pass 滤波器
            // 截止频率: 38 Hz, Q: 0.5
            val stage2Coeffs = calculateHighPassCoefficients(fs, 38.0, 0.5)
            stage2B0 = stage2Coeffs[0]
            stage2B1 = stage2Coeffs[1]
            stage2B2 = stage2Coeffs[2]
            stage2A1 = stage2Coeffs[3]
            stage2A2 = stage2Coeffs[4]
        }

        fun process(input: Float): Float {
            // 第一阶段：High Shelf
            val stage1Out = stage1B0 * input +
                    stage1B1 * stage1X1 +
                    stage1B2 * stage1X2 -
                    stage1A1 * stage1Y1 -
                    stage1A2 * stage1Y2

            stage1X2 = stage1X1
            stage1X1 = input.toDouble()
            stage1Y2 = stage1Y1
            stage1Y1 = stage1Out

            // 第二阶段：High Pass
            val stage2Out = stage2B0 * stage1Out +
                    stage2B1 * stage2X1 +
                    stage2B2 * stage2X2 -
                    stage2A1 * stage2Y1 -
                    stage2A2 * stage2Y2

            stage2X2 = stage2X1
            stage2X1 = stage1Out
            stage2Y2 = stage2Y1
            stage2Y1 = stage2Out

            return stage2Out.toFloat()
        }

        /**
         * 计算 High Shelf 滤波器系数
         * 用于模拟人耳对高频的敏感度
         */
        private fun calculateHighShelfCoefficients(
            sampleRate: Double,
            cutoffHz: Double,
            gainDb: Double
        ): DoubleArray {
            // 使用 ITU-R BS.1770-4 标准系数（针对 48kHz）
            // 对于其他采样率，使用双线性变换近似
            
            if (sampleRate == 48000.0) {
                // ITU-R BS.1770-4 标准系数
                return doubleArrayOf(
                    1.53512485958697,
                    -2.69169618940638,
                    1.19839281085285,
                    -1.69065929318241,
                    0.73248077421585
                )
            }

            // 通用计算（双线性变换）
            val omega = 2.0 * kotlin.math.PI * cutoffHz / sampleRate
            val a = 10.0.pow(gainDb / 40.0)
            val sinOmega = kotlin.math.sin(omega)
            val cosOmega = kotlin.math.cos(omega)
            // High shelf 使用 Q = 0.7071067811865476 (1/sqrt(2))
            val alpha = sinOmega / (2.0 * 0.7071067811865476)
            val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha

            val b0 = a * ((a + 1) + (a - 1) * cosOmega + twoSqrtAAlpha)
            val b1 = -2.0 * a * ((a - 1) + (a + 1) * cosOmega)
            val b2 = a * ((a + 1) + (a - 1) * cosOmega - twoSqrtAAlpha)
            val a0 = (a + 1) - (a - 1) * cosOmega + twoSqrtAAlpha
            val a1 = 2.0 * ((a - 1) - (a + 1) * cosOmega)
            val a2 = (a + 1) - (a - 1) * cosOmega - twoSqrtAAlpha

            return doubleArrayOf(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0)
        }

        /**
         * 计算 High Pass 滤波器系数
         * 用于模拟人耳对低频的不敏感
         */
        private fun calculateHighPassCoefficients(
            sampleRate: Double,
            cutoffHz: Double,
            q: Double
        ): DoubleArray {
            // 使用 ITU-R BS.1770-4 标准系数（针对 48kHz）
            
            if (sampleRate == 48000.0) {
                // ITU-R BS.1770-4 标准系数
                return doubleArrayOf(
                    1.0,
                    -2.0,
                    1.0,
                    -1.99004745483398,
                    0.99007225036621
                )
            }

            // 通用计算（双线性变换）
            val omega = 2.0 * kotlin.math.PI * cutoffHz / sampleRate
            val sinOmega = kotlin.math.sin(omega)
            val cosOmega = kotlin.math.cos(omega)
            val alpha = sinOmega / (2.0 * q)

            val b0 = (1.0 + cosOmega) / 2.0
            val b1 = -(1.0 + cosOmega)
            val b2 = (1.0 + cosOmega) / 2.0
            val a0 = 1.0 + alpha
            val a1 = -2.0 * cosOmega
            val a2 = 1.0 - alpha

            return doubleArrayOf(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0)
        }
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
        // EBU R128 推荐目标响度：-23 LUFS
        // 这里使用 -20 LUFS 略高于广播标准，适合网络流媒体
        private const val TARGET_LOUDNESS_LUFS = -20.0
        private const val LIMITER_CEILING = 0.98f
        private const val MIN_MEAN_SQUARE = 1.0e-12

        private fun paramsFor(level: Configs.AudioBalanceLevel): Params {
            val startupGainDb = when (level) {
                Configs.AudioBalanceLevel.High -> -3.0
                Configs.AudioBalanceLevel.Medium -> -1.5
                Configs.AudioBalanceLevel.Low -> -0.5
                Configs.AudioBalanceLevel.Off -> 0.0
            }
            val maxGainDb = when (level) {
                Configs.AudioBalanceLevel.High -> 2.5
                Configs.AudioBalanceLevel.Medium -> 2.0
                Configs.AudioBalanceLevel.Low -> 1.0
                Configs.AudioBalanceLevel.Off -> 0.0
            }
            val minGainDb = when (level) {
                Configs.AudioBalanceLevel.High -> -16.0
                Configs.AudioBalanceLevel.Medium -> -12.0
                Configs.AudioBalanceLevel.Low -> -8.0
                Configs.AudioBalanceLevel.Off -> 0.0
            }
            // LUFS 的静音门限比 RMS 更低，因为 K-weighting 会衰减低频
            val silenceGateDb = when (level) {
                Configs.AudioBalanceLevel.High -> -60.0
                Configs.AudioBalanceLevel.Medium -> -58.0
                Configs.AudioBalanceLevel.Low -> -55.0
                Configs.AudioBalanceLevel.Off -> -120.0
            }
            val calibrationSignalSec = when (level) {
                Configs.AudioBalanceLevel.High -> 1.5
                Configs.AudioBalanceLevel.Medium -> 2.0
                Configs.AudioBalanceLevel.Low -> 2.5
                Configs.AudioBalanceLevel.Off -> 0.0
            }
            val programIntegrationSec = when (level) {
                Configs.AudioBalanceLevel.High -> 6.0
                Configs.AudioBalanceLevel.Medium -> 8.0
                Configs.AudioBalanceLevel.Low -> 10.0
                Configs.AudioBalanceLevel.Off -> 0.0
            }
            val attackSec = when (level) {
                Configs.AudioBalanceLevel.High -> 1.5
                Configs.AudioBalanceLevel.Medium -> 2.0
                Configs.AudioBalanceLevel.Low -> 3.0
                Configs.AudioBalanceLevel.Off -> 0.05
            }
            val releaseSec = when (level) {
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