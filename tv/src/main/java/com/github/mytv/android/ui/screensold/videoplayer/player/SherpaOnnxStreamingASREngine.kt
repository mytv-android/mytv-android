package com.github.mytv.android.ui.screensold.videoplayer.player

import android.util.Log
import com.k2fsa.sherpa.onnx.EndpointConfig
import com.k2fsa.sherpa.onnx.EndpointRule
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineParaformerModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import com.k2fsa.sherpa.onnx.OnlineZipformer2CtcModelConfig
import com.github.mytv.android.ui.utils.Configs
import java.io.File

/**
 * 基于 sherpa-onnx OnlineRecognizer 的流式（增量）识别引擎。
 *
 * 支持模型类型：
 *  - "zipformer2"     → OnlineTransducerModelConfig（encoder/decoder/joiner）
 *  - "paraformer"     → OnlineParaformerModelConfig（encoder/decoder）
 *  - "zipformer2-ctc" → OnlineZipformer2CtcModelConfig（单 model.onnx）
 *
 * 内部维持一条 OnlineStream，按段（utterance）滚动：
 *  - acceptWaveform 写入新音频；
 *  - 在 acceptWaveform 中循环 decode 至 !isReady；
 *  - pollResult 读 getResult().text，并通过 isEndpoint 判断句子结束；
 *  - endpoint 命中时调用 recognizer.reset(stream)，下一句重新开始。
 */
class SherpaOnnxStreamingASREngine(
    private val model: ASRModel,
) : ASRStreamingEngine {

    private val TAG = "SherpaOnnxStreamingASR"

    @Volatile
    private var recognizer: OnlineRecognizer? = null

    @Volatile
    private var stream: OnlineStream? = null

    /** 上一次 pollResult 返回的文本，仅在变化时才再次回报，减少下游 churn */
    private var lastReportedText: String = ""

    /** 当前句结束后置 true，下一次 poll 把 endpoint 抛给调用方，然后由 poll 内部完成 reset */
    private var pendingEndpoint: Boolean = false

    @Synchronized
    fun initialize(): Boolean {
        if (recognizer != null) return true
        val modelDir = ASRModelManager.getModelDir(model)
        if (modelDir == null) {
            Log.e(TAG, "Model not downloaded: ${model.id}")
            return false
        }
        return try {
            val config = buildRecognizerConfig(modelDir)
            val rec = OnlineRecognizer(assetManager = null, config = config)
            recognizer = rec
            stream = rec.createStream()
            Log.i(TAG, "Streaming recognizer initialized: ${model.id}")
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize streaming recognizer: ${e.message}", e)
            false
        }
    }

    override fun acceptWaveform(samples: FloatArray, sampleRate: Int) {
        val rec = recognizer ?: return
        val st = stream ?: return
        try {
            synchronized(this) {
                st.acceptWaveform(samples, sampleRate)
                while (rec.isReady(st)) {
                    rec.decode(st)
                }
                if (rec.isEndpoint(st)) {
                    pendingEndpoint = true
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "acceptWaveform failed: ${e.message}", e)
        }
    }

    override fun pollResult(): StreamingAsrResult? {
        val rec = recognizer ?: return null
        val st = stream ?: return null
        return synchronized(this) {
            val text = try {
                rec.getResult(st).text.trim()
            } catch (e: Exception) {
                Log.e(TAG, "getResult failed: ${e.message}", e)
                return@synchronized null
            }
            val endpoint = pendingEndpoint
            // 没新内容也没 endpoint，不打扰下游
            if (text == lastReportedText && !endpoint) return@synchronized null

            val report = StreamingAsrResult(text = text, isEndpoint = endpoint)
            if (endpoint) {
                // 重置流，让下一句从零开始解码
                try { rec.reset(st) } catch (_: Exception) {}
                lastReportedText = ""
                pendingEndpoint = false
            } else {
                lastReportedText = text
            }
            report
        }
    }

    @Synchronized
    override fun release() {
        try { stream?.release() } catch (_: Exception) {}
        stream = null
        try { recognizer?.release() } catch (_: Exception) {}
        recognizer = null
        lastReportedText = ""
        pendingEndpoint = false
    }

    private fun buildRecognizerConfig(modelDir: File): OnlineRecognizerConfig {
        val modelConfig: OnlineModelConfig = when (model.modelType) {
            "zipformer2" -> {
                // 流式 transducer：encoder/decoder/joiner，文件名差异较大，按子串匹配
                val files = modelDir.listFiles().orEmpty()
                val encoder = files.firstOrNull { it.name.contains("encoder") && it.name.endsWith(".onnx") }
                val decoder = files.firstOrNull { it.name.contains("decoder") && it.name.endsWith(".onnx") }
                val joiner = files.firstOrNull { it.name.contains("joiner") && it.name.endsWith(".onnx") }
                val tokens = files.firstOrNull { it.name == "tokens.txt" }
                if (encoder == null || decoder == null || joiner == null || tokens == null) {
                    throw IllegalArgumentException(
                        "Streaming zipformer transducer model files not found in ${modelDir.absolutePath}",
                    )
                }
                OnlineModelConfig(
                    transducer = OnlineTransducerModelConfig(
                        encoder = encoder.absolutePath,
                        decoder = decoder.absolutePath,
                        joiner = joiner.absolutePath,
                    ),
                    tokens = tokens.absolutePath,
                    modelType = "zipformer2",
                    numThreads = 2,
                    provider = "cpu",
                )
            }

            "paraformer" -> {
                val files = modelDir.listFiles().orEmpty()
                val encoder = files.firstOrNull {
                    it.name.contains("encoder") && it.name.endsWith(".onnx")
                }
                val decoder = files.firstOrNull {
                    it.name.contains("decoder") && it.name.endsWith(".onnx")
                }
                val tokens = files.firstOrNull { it.name == "tokens.txt" }
                if (encoder == null || decoder == null || tokens == null) {
                    throw IllegalArgumentException(
                        "Streaming paraformer model files not found in ${modelDir.absolutePath}",
                    )
                }
                OnlineModelConfig(
                    paraformer = OnlineParaformerModelConfig(
                        encoder = encoder.absolutePath,
                        decoder = decoder.absolutePath,
                    ),
                    tokens = tokens.absolutePath,
                    modelType = "paraformer",
                    numThreads = 2,
                    provider = "cpu",
                )
            }

            "zipformer2-ctc" -> {
                val files = modelDir.listFiles().orEmpty()
                val modelFile = files.firstOrNull { it.name.endsWith(".int8.onnx") }
                    ?: files.firstOrNull { it.name.endsWith(".onnx") }
                val tokens = files.firstOrNull { it.name == "tokens.txt" }
                if (modelFile == null || tokens == null) {
                    throw IllegalArgumentException(
                        "Streaming zipformer2-ctc model files not found in ${modelDir.absolutePath}",
                    )
                }
                OnlineModelConfig(
                    zipformer2Ctc = OnlineZipformer2CtcModelConfig(
                        model = modelFile.absolutePath,
                    ),
                    tokens = tokens.absolutePath,
                    numThreads = 2,
                    provider = "cpu",
                )
            }

            else -> throw IllegalArgumentException(
                "Unsupported streaming model type: ${model.modelType}",
            )
        }

        val silenceThresholdSec = Configs.videoPlayerASRSilenceThresholdMs / 1000f

        return OnlineRecognizerConfig(
            featConfig = FeatureConfig(sampleRate = 16000, featureDim = 80),
            modelConfig = modelConfig,
            endpointConfig = EndpointConfig(
                // rule1: 静音 N s 立即闭合（说话还没开始也算）
                rule1 = EndpointRule(false, 1.5f, 0.0f),
                // rule2: 检测到语音后，静音 N s 闭合
                rule2 = EndpointRule(true, silenceThresholdSec, 0.0f),
                // rule3: 一句话最长 N s 强制闭合
                rule3 = EndpointRule(false, 0.0f, 15.0f),
            ),
            enableEndpoint = true,
            decodingMethod = "greedy_search",
        )
    }
}
