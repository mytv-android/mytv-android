package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player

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
    ): String? = synchronized(this) {
        val rec = recognizer ?: return null

        try {
            val samples = pcmToFloatSamples(audioData, encoding)
            val mono = mixToMono(samples, channelCount)
            val resampled = resampleTo16k(mono, sampleRate)

            val stream = rec.createStream()
            try {
                stream.acceptWaveform(resampled, 16000)
                rec.decode(stream)
                val text = rec.getResult(stream).text?.trim()
                if (text.isNullOrEmpty()) null else text
            } finally {
                stream.release()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Recognition failed: ${e.message}", e)
            null
        }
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
