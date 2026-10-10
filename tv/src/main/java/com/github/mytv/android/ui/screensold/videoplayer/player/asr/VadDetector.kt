package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import android.util.Log
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.TenVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import com.k2fsa.sherpa.onnx.SpeechSegment as SherpaSpeechSegment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.github.mytv.core.data.utils.Globals
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * 基于 sherpa-onnx VAD 的语音活动检测器
 *
 * 将 PCM 音频帧送入 VAD，在检测到语音段结束时
 * 输出完整的语音段音频数据（16kHz mono PCM16），用于 ASR 识别。
 *
 * VAD 内部管理语音段缓冲，输出时每个 segment 已是完整语音段，
 * 无需外部再积累。
 *
 * 支持两种 VAD 后端：[vadType]="silero"(默认) 或 "ten"(TenVad，中英混杂/低信噪比下更准)。
 */
class VadDetector(
    private val threshold: Float = 0.5f,
    private val minSilenceDuration: Float = 0.35f,
    private val minSpeechDuration: Float = 0.25f,
    private val maxSpeechDuration: Float = 3.0f,
    /** VAD 后端类型："silero"(windowSize=512) 或 "ten"(TenVad，windowSize=256)。 */
    private val vadType: String = "silero",
) {
    private val TAG = "VadDetector"

    private var vad: Vad? = null
    var isInitialized = false

    /** FIFO of start PTS values, one entry per detected rising edge of speech.
     *  Each entry is consumed when a corresponding segment is popped from VAD. */
    private val pendingStartPtsQueue: ArrayDeque<Long> = ArrayDeque()
    /** 上一次 acceptWaveform 后的 isSpeechDetected 状态 */
    private var wasSpeech: Boolean = false
    /** 连续语音累积采样数（16k 域）。≥ maxSpeechForceSplitSamples 时主动 vad.flush() 强切，
     *  防止单段过长拖慢识别。对齐原版 SherpaVadAsrEngine 的强切逻辑。 */
    private var continuousSpeechSamples: Int = 0

    data class SpeechSegment(
        val pcmData: ByteArray,
        val sampleRate: Int,
        val channelCount: Int,
        val encoding: Int,
        val startPtsUs: Long,
        val endPtsUs: Long,
    )

    /**
     * 初始化 VAD，自动下载并加载 silero_vad.onnx 模型。
     * 必须在 SherpaNativeLoader.ensureLoaded() 之后调用。
     */
    suspend fun initialize(): Boolean {
        if (isInitialized) return true

        val modelFile = ensureVadModel()
        if (modelFile == null) {
            Log.e(TAG, "Failed to obtain VAD model")
            return false
        }

        return try {
            val useTen = vadType.equals("ten", ignoreCase = true)
            // windowSize 两类型不兼容：silero=512, ten=256。VadModelConfig 的 silero/ten 字段
            // 都必填，C++ 层按哪个 .model 非空走对应分支，故非选中那个传空实例(model="")。
            val config = VadModelConfig(
                sileroVadModelConfig = if (useTen) {
                    SileroVadModelConfig()
                } else {
                    SileroVadModelConfig(
                        model = modelFile.absolutePath,
                        threshold = threshold,
                        minSilenceDuration = minSilenceDuration,
                        minSpeechDuration = minSpeechDuration,
                        windowSize = 512,
                        maxSpeechDuration = maxSpeechDuration,
                    )
                },
                tenVadModelConfig = if (useTen) {
                    TenVadModelConfig(
                        model = modelFile.absolutePath,
                        threshold = threshold,
                        minSilenceDuration = minSilenceDuration,
                        minSpeechDuration = minSpeechDuration,
                        windowSize = 256,
                        maxSpeechDuration = maxSpeechDuration,
                    )
                } else {
                    TenVadModelConfig()
                },
                sampleRate = 16000,
                numThreads = 1,
                provider = "cpu",
            )
            vad = Vad(assetManager = null, config = config)
            isInitialized = true
            Log.i(TAG, "VAD initialized: type=$vadType, threshold=$threshold, minSilence=${minSilenceDuration}s")
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to init VAD: ${e.message}", e)
            false
        }
    }

    fun release() {
        vad?.release()
        vad = null
        isInitialized = false
        pendingStartPtsQueue.clear()
        wasSpeech = false
        continuousSpeechSamples = 0
    }

    /**
     * 喂入一帧音频，返回检测到的完整语音段列表。
     *
     * 每个语音段是 VAD 内部检测到的完整语音片段，
     * 音频为 16kHz mono PCM16 格式，可直接送入 ASR。
     */
    fun feed(frame: AudioFrame): List<SpeechSegment> {
        if (!isInitialized) return emptyList()
        val detector = vad ?: return emptyList()

        // 转换为 16kHz mono float 送入 VAD
        val samples = pcmToFloatSamples(frame.data)
        val mono = mixToMono(samples, frame.channelCount)
        val resampled = resampleTo16k(mono, frame.sampleRate)
        detector.acceptWaveform(resampled)

        // 检测语音起始：isSpeechDetected 从 false→true 时入队
        val isSpeechNow = detector.isSpeechDetected()
        if (!wasSpeech && isSpeechNow) {
            pendingStartPtsQueue.addLast(frame.ptsUs)
        }
        // 连续语音累积；超过阈值时强切（vad.flush），避免长段拖慢 ASR
        continuousSpeechSamples = if (isSpeechNow) continuousSpeechSamples + resampled.size else 0
        if (isSpeechNow && continuousSpeechSamples >= MAX_SPEECH_FORCE_SPLIT_SAMPLES) {
            detector.flush()
            continuousSpeechSamples = 0
        }
        wasSpeech = isSpeechNow

        // 取出 VAD 输出的完整语音段，按 FIFO 配对起始 PTS
        val segments = mutableListOf<SpeechSegment>()
        while (!detector.empty()) {
            val seg: SherpaSpeechSegment = detector.front()
            val pcmBytes = floatToPcm16(seg.samples)
            val startPts = pendingStartPtsQueue.removeFirstOrNull() ?: -1L
            val durationUs = seg.samples.size.toLong() * 1_000_000L / 16000
            val endPts = if (startPts >= 0) startPts + durationUs else -1L

            segments.add(
                SpeechSegment(
                    pcmData = pcmBytes,
                    sampleRate = 16000,
                    channelCount = 1,
                    encoding = 2,
                    startPtsUs = startPts,
                    endPtsUs = endPts,
                )
            )
            detector.pop()

            // [续段 PTS 修复] 强切/ maxSpeechDuration 切分连续语音时，sherpa 的 isSpeechDetected()
            // 保持 true（无新上升沿入队），导致第 2+ 段的 startPts=-1 被下游整段丢弃。
            // 把本段 endPts 作为续段起点补入队列；若 sherpa 已产生真实上升沿（队列非空）则不重复补入。
            if (isSpeechNow && pendingStartPtsQueue.isEmpty() && endPts >= 0) {
                pendingStartPtsQueue.addLast(endPts)
            }
        }

        return segments
    }

    /**
     * 刷出 VAD 内部缓冲的残余语音段（流结束时调用）。
     */
    fun flush(): List<SpeechSegment> {
        if (!isInitialized) return emptyList()
        val detector = vad ?: return emptyList()

        detector.flush()

        val segments = mutableListOf<SpeechSegment>()
        while (!detector.empty()) {
            val seg: SherpaSpeechSegment = detector.front()
            val pcmBytes = floatToPcm16(seg.samples)
            val startPts = pendingStartPtsQueue.removeFirstOrNull() ?: -1L
            val durationUs = seg.samples.size.toLong() * 1_000_000L / 16000
            val endPts = if (startPts >= 0) startPts + durationUs else -1L

            segments.add(
                SpeechSegment(
                    pcmData = pcmBytes,
                    sampleRate = 16000,
                    channelCount = 1,
                    encoding = 2,
                    startPtsUs = startPts,
                    endPtsUs = endPts,
                )
            )
            detector.pop()
        }

        return segments
    }

    fun reset() {
        vad?.reset()
        pendingStartPtsQueue.clear()
        wasSpeech = false
        continuousSpeechSamples = 0
    }

    private suspend fun ensureVadModel(): File? = withContext(Dispatchers.IO) {
        val useTen = vadType.equals("ten", ignoreCase = true)
        val fileName = if (useTen) "ten_vad.onnx" else "silero_vad.onnx"
        val vadDir = File(Globals.fileDir, "asr_models/vad")
        val modelFile = File(vadDir, fileName)
        if (modelFile.exists()) return@withContext modelFile

        vadDir.mkdirs()
        val url = proxiedUrl(
            "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/$fileName"
        )
        try {
            downloadFile(url, modelFile)
            if (modelFile.exists()) modelFile else null
        } catch (e: Exception) {
            Log.e(TAG, "Failed to download VAD model ($fileName): ${e.message}", e)
            null
        }
    }

    /** 对 GitHub URL 施加代理(仅中国大陆环境)，对齐 ASRModelManager 的代理策略，
     *  提升国内 VAD 模型下载成功率。非 GitHub 链接原样返回。 */
    private fun proxiedUrl(url: String): String {
        if (!url.startsWith("https://github.com/")) return url
        if (Locale.getDefault().country == "CN") {
            Log.i(TAG, "Using GitHub proxy for: $url")
            return GH_PROXY_PREFIX + url
        }
        return url
    }

    private fun downloadFile(urlStr: String, dest: File) {
        var connection: HttpURLConnection? = null
        var redirectCount = 0
        var currentUrl = urlStr
        while (redirectCount < 5) {
            connection = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 30_000
                readTimeout = 120_000
                instanceFollowRedirects = true
            }
            val code = connection.responseCode
            if (code == HttpURLConnection.HTTP_MOVED_PERM ||
                code == HttpURLConnection.HTTP_MOVED_TEMP ||
                code == 307
            ) {
                val location = connection.getHeaderField("Location") ?: break
                connection.disconnect()
                currentUrl = location
                redirectCount++
                continue
            }
            break
        }
        connection ?: throw Exception("Failed to establish connection")

        try {
            connection.inputStream.use { input ->
                FileOutputStream(dest).use { output ->
                    val buf = ByteArray(8192)
                    var n: Int
                    while (input.read(buf).also { n = it } != -1) {
                        output.write(buf, 0, n)
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun pcmToFloatSamples(data: ByteArray): FloatArray {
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

    private fun floatToPcm16(samples: FloatArray): ByteArray {
        val result = ByteArray(samples.size * 2)
        for (i in samples.indices) {
            val s = (samples[i] * 32768.0f).toInt().coerceIn(-32768, 32767)
            result[i * 2] = (s and 0xFF).toByte()
            result[i * 2 + 1] = (s shr 8).toByte()
        }
        return result
    }

    companion object {
        /** 连续语音累积到此时长就 vad.flush() 强切，避免长段拖慢识别。
         *  对齐原版 1.16.3：未启语种识别时 bufferSamples = 16000 * 2.2 = 35200。 */
        private const val MAX_SPEECH_FORCE_SPLIT_SAMPLES = 35200

        /** GitHub 下载代理前缀(中国大陆环境)，与 ASRModelManager 一致。 */
        private const val GH_PROXY_PREFIX = "https://ghfast.top/"
    }
}