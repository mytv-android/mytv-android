package com.github.mytv.android.ui.screensold.videoplayer.player

import android.util.Log
import androidx.media3.common.C
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineParaformerModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import com.k2fsa.sherpa.onnx.OfflineZipformerCtcModelConfig
import com.k2fsa.sherpa.onnx.OfflineNemoEncDecCtcModelConfig
import com.k2fsa.sherpa.onnx.OfflineMoonshineModelConfig
import com.k2fsa.sherpa.onnx.OfflineDolphinModelConfig
import com.k2fsa.sherpa.onnx.OfflineWenetCtcModelConfig
import com.k2fsa.sherpa.onnx.OfflineMedAsrCtcModelConfig
import java.io.File

/**
 * 基于 Sherpa-ONNX 的离线 ASR 引擎
 *
 * 使用 sherpa-onnx OfflineRecognizer 进行语音识别。
 * 支持：zipformer2-ctc, paraformer, whisper, sensevoice。
 */
class SherpaOnnxASREngine(
    private val model: ASRModel,
) : ASREngine {

    private val TAG = "SherpaOnnxASREngine"

    @Volatile
    private var recognizer: OfflineRecognizer? = null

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
            recognizer = OfflineRecognizer(null, config)
            Log.i(TAG, "Recognizer initialized for model: ${model.id}")
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize recognizer: ${e.message}", e)
            false
        }
    }

    @Synchronized
    fun release() {
        recognizer?.release()
        recognizer = null
    }

    override suspend fun recognize(
        audioData: ByteArray,
        sampleRate: Int,
        channelCount: Int,
        encoding: Int,
    ): AsrRecognizeResult? = synchronized(this) {
        val rec = recognizer ?: return null

        try {
            val samples = pcmToFloatSamples(audioData, encoding)
            val mono = mixToMono(samples, channelCount)
            val resampled = resampleTo16k(mono, sampleRate)

            val stream = rec.createStream()
            try {
                stream.acceptWaveform(resampled, 16000)
                rec.decode(stream)
                val result = rec.getResult(stream)
                val text = result.text?.trim().orEmpty()
                val toks = result.tokens
                val ts = result.timestamps
                val rawTokens = if (toks != null && ts != null && toks.size == ts.size && toks.isNotEmpty()) {
                    toks.mapIndexed { i, t -> RawToken(cleanToken(t), ts[i]) }
                } else emptyList()
                if (text.isEmpty() && rawTokens.isEmpty()) null
                else AsrRecognizeResult(text, rawTokens)
            } finally {
                stream.release()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Recognition failed: ${e.message}", e)
            null
        }
    }

    /** 去掉 sherpa BPE 词边界标记 ▁(U+2581)：开头出现则丢弃，词中 ▁ 替换为空格(英文分词)。
     *  中文模型 token 通常无该标记，原样返回。 */
    private fun cleanToken(raw: String): String {
        if (raw.isEmpty()) return raw
        return raw.replace('▁', ' ').trimStart()
    }

    @Suppress("ComplexMethod")
    private fun buildRecognizerConfig(modelDir: File): OfflineRecognizerConfig {
        val modelConfig = when (model.modelType) {
            "sensevoice" -> OfflineModelConfig(
                senseVoice = OfflineSenseVoiceModelConfig(
                    model = File(modelDir, "model.int8.onnx").absolutePath,
                    language = "auto",
                    useInverseTextNormalization = true,
                ),
                tokens = File(modelDir, "tokens.txt").absolutePath,
                modelType = "sensevoice",
                numThreads = 2,
                provider = "cpu",
            )

            "whisper" -> {
                // Whisper archives use {name}-encoder.onnx, {name}-decoder.onnx, {name}-tokens.txt
                val encoder = modelDir.listFiles()
                    ?.firstOrNull { it.name.endsWith("-encoder.onnx") || it.name == "encoder.onnx" }
                val decoder = modelDir.listFiles()
                    ?.firstOrNull { it.name.endsWith("-decoder.onnx") || it.name == "decoder.onnx" }
                val tokens = modelDir.listFiles()
                    ?.firstOrNull { it.name.endsWith("-tokens.txt") || it.name == "tokens.txt" }
                if (encoder == null || decoder == null || tokens == null) {
                    throw IllegalArgumentException(
                        "Whisper model files not found in ${modelDir.absolutePath}"
                    )
                }
                // Whisper does NOT accept "auto" (that is a SenseVoice convention).
                // It expects "" (auto-detect for multilingual; ignored for .en models)
                // or a specific language code such as "en"/"zh". Passing "auto" causes a
                // SIGSEGV in native code while resolving the language token id.
                OfflineModelConfig(
                    whisper = OfflineWhisperModelConfig(
                        encoder = encoder.absolutePath,
                        decoder = decoder.absolutePath,
                        language = "",
                        task = "transcribe",
                    ),
                    tokens = tokens.absolutePath,
                    modelType = "whisper",
                    numThreads = 2,
                    provider = "cpu",
                )
            }

            "paraformer" -> OfflineModelConfig(
                paraformer = OfflineParaformerModelConfig(
                    model = File(modelDir, "model.int8.onnx").absolutePath,
                ),
                tokens = File(modelDir, "tokens.txt").absolutePath,
                modelType = "paraformer",
                numThreads = 2,
                provider = "cpu",
            )

            "zipformer2-ctc" -> OfflineModelConfig(
                zipformerCtc = OfflineZipformerCtcModelConfig(
                    model = File(modelDir, "model.int8.onnx").absolutePath,
                ),
                tokens = File(modelDir, "tokens.txt").absolutePath,
                modelType = "zipformer2-ctc",
                numThreads = 2,
                provider = "cpu",
            )

            "zipformer2" -> {
                // Transducer models: encoder + decoder + joiner (file names vary by model)
                val encoder = modelDir.listFiles()
                    ?.firstOrNull { it.name.contains("encoder") && it.name.endsWith(".onnx") }
                val decoder = modelDir.listFiles()
                    ?.firstOrNull { it.name.contains("decoder") && it.name.endsWith(".onnx") }
                val joiner = modelDir.listFiles()
                    ?.firstOrNull { it.name.contains("joiner") && it.name.endsWith(".onnx") }
                val tokens = modelDir.listFiles()
                    ?.firstOrNull { it.name == "tokens.txt" }
                if (encoder == null || decoder == null || joiner == null || tokens == null) {
                    throw IllegalArgumentException(
                        "Zipformer transducer model files not found in ${modelDir.absolutePath}"
                    )
                }
                OfflineModelConfig(
                    transducer = OfflineTransducerModelConfig(
                        encoder = encoder.absolutePath,
                        decoder = decoder.absolutePath,
                        joiner = joiner.absolutePath,
                    ),
                    tokens = tokens.absolutePath,
                    modelType = "transducer",
                    numThreads = 2,
                    provider = "cpu",
                )
            }

            "nemo-ctc" -> {
                val modelFile = modelDir.listFiles()
                    ?.firstOrNull { it.name.endsWith(".onnx") && !it.name.contains("int8") }
                    ?: modelDir.listFiles()
                        ?.firstOrNull { it.name.endsWith(".onnx") }
                if (modelFile == null) {
                    throw IllegalArgumentException(
                        "NeMo CTC model file not found in ${modelDir.absolutePath}"
                    )
                }
                OfflineModelConfig(
                    nemo = OfflineNemoEncDecCtcModelConfig(
                        model = modelFile.absolutePath,
                    ),
                    tokens = File(modelDir, "tokens.txt").absolutePath,
                    modelType = "nemo_ctc",
                    numThreads = 2,
                    provider = "cpu",
                )
            }

            "moonshine" -> {
                // v1（仅英文）：preprocess.onnx + encode.onnx + uncached_decode.onnx + cached_decode.onnx
                // v2（2026-02-27 多语言）：encoder_model.ort + decoder_model_merged.ort
                // sherpa-onnx 按 merged_decoder 是否为空在 v1/v2 两套实现间分派，两种布局都要能认出来
                val files = modelDir.listFiles()
                val preprocessor = files?.firstOrNull {
                    it.name.startsWith("preprocess") && it.name.endsWith(".onnx")
                }
                val v1Encoder = files?.firstOrNull {
                    it.name.startsWith("encode") && it.name.endsWith(".onnx")
                }
                val uncachedDecoder = files?.firstOrNull {
                    it.name.startsWith("uncached_decode") && it.name.endsWith(".onnx")
                }
                val cachedDecoder = files?.firstOrNull {
                    it.name.startsWith("cached_decode") && it.name.endsWith(".onnx")
                }
                val v2Encoder = files?.firstOrNull { it.name == "encoder_model.ort" }
                val mergedDecoder = files?.firstOrNull { it.name == "decoder_model_merged.ort" }
                val moonshineConfig = when {
                    v2Encoder != null && mergedDecoder != null ->
                        OfflineMoonshineModelConfig(
                            encoder = v2Encoder.absolutePath,
                            mergedDecoder = mergedDecoder.absolutePath,
                        )

                    preprocessor != null && v1Encoder != null &&
                        uncachedDecoder != null && cachedDecoder != null ->
                        OfflineMoonshineModelConfig(
                            preprocessor = preprocessor.absolutePath,
                            encoder = v1Encoder.absolutePath,
                            uncachedDecoder = uncachedDecoder.absolutePath,
                            cachedDecoder = cachedDecoder.absolutePath,
                        )

                    else -> throw IllegalArgumentException(
                        "Moonshine model files not found in ${modelDir.absolutePath}"
                    )
                }
                OfflineModelConfig(
                    moonshine = moonshineConfig,
                    tokens = File(modelDir, "tokens.txt").absolutePath,
                    modelType = "moonshine",
                    numThreads = 2,
                    provider = "cpu",
                )
            }

            "dolphin" -> {
                val modelFile = modelDir.listFiles()
                    ?.firstOrNull { it.name.endsWith(".int8.onnx") }
                    ?: modelDir.listFiles()
                        ?.firstOrNull { it.name.endsWith(".onnx") }
                if (modelFile == null) {
                    throw IllegalArgumentException(
                        "Dolphin model file not found in ${modelDir.absolutePath}"
                    )
                }
                OfflineModelConfig(
                    dolphin = OfflineDolphinModelConfig(
                        model = modelFile.absolutePath,
                    ),
                    tokens = File(modelDir, "tokens.txt").absolutePath,
                    modelType = "dolphin",
                    numThreads = 2,
                    provider = "cpu",
                )
            }

            "wenet-ctc" -> {
                val modelFile = modelDir.listFiles()
                    ?.firstOrNull { it.name.endsWith(".int8.onnx") }
                    ?: modelDir.listFiles()
                        ?.firstOrNull { it.name.endsWith(".onnx") }
                val tokensFile = modelDir.listFiles()
                    ?.firstOrNull { it.name == "tokens.txt" }
                    ?: modelDir.listFiles()
                        ?.firstOrNull { it.name == "units.txt" }
                if (modelFile == null || tokensFile == null) {
                    throw IllegalArgumentException(
                        "Wenet CTC model files not found in ${modelDir.absolutePath}"
                    )
                }
                OfflineModelConfig(
                    wenetCtc = OfflineWenetCtcModelConfig(
                        model = modelFile.absolutePath,
                    ),
                    tokens = tokensFile.absolutePath,
                    modelType = "wenet_ctc",
                    numThreads = 2,
                    provider = "cpu",
                )
            }

            "medasr" -> {
                val modelFile = modelDir.listFiles()
                    ?.firstOrNull { it.name.endsWith(".int8.onnx") }
                    ?: modelDir.listFiles()
                        ?.firstOrNull { it.name.endsWith(".onnx") }
                if (modelFile == null) {
                    throw IllegalArgumentException(
                        "MedASR model file not found in ${modelDir.absolutePath}"
                    )
                }
                OfflineModelConfig(
                    medasr = OfflineMedAsrCtcModelConfig(
                        model = modelFile.absolutePath,
                    ),
                    tokens = File(modelDir, "tokens.txt").absolutePath,
                    modelType = "medasr",
                    numThreads = 2,
                    provider = "cpu",
                )
            }

            "telespeech" -> {
                // TeleSpeech CTC: single model file, set teleSpeech path directly on OfflineModelConfig.
                val modelFile = modelDir.listFiles()
                    ?.firstOrNull { it.name.endsWith(".int8.onnx") }
                    ?: modelDir.listFiles()
                        ?.firstOrNull { it.name.endsWith(".onnx") }
                if (modelFile == null) {
                    throw IllegalArgumentException(
                        "TeleSpeech model file not found in ${modelDir.absolutePath}"
                    )
                }
                OfflineModelConfig(
                    teleSpeech = modelFile.absolutePath,
                    tokens = File(modelDir, "tokens.txt").absolutePath,
                    modelType = "telespeech_ctc",
                    numThreads = 2,
                    provider = "cpu",
                )
            }

            else -> throw IllegalArgumentException("Unsupported model type: ${model.modelType}")
        }

        return OfflineRecognizerConfig(modelConfig = modelConfig)
    }

    private fun pcmToFloatSamples(data: ByteArray, encoding: Int): FloatArray {
        return when (encoding) {
            C.ENCODING_PCM_FLOAT -> {
                val n = data.size / 4
                FloatArray(n) { i ->
                    Float.fromBits(
                        (data[i * 4].toInt() and 0xFF) or
                            ((data[i * 4 + 1].toInt() and 0xFF) shl 8) or
                            ((data[i * 4 + 2].toInt() and 0xFF) shl 16) or
                            ((data[i * 4 + 3].toInt() and 0xFF) shl 24)
                    )
                }
            }
            else -> {
                val n = data.size / 2
                FloatArray(n) { i ->
                    val low = data[i * 2].toInt() and 0xFF
                    val high = data[i * 2 + 1].toInt()
                    ((high shl 8) or low).toFloat() / 32768.0f
                }
            }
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
}
