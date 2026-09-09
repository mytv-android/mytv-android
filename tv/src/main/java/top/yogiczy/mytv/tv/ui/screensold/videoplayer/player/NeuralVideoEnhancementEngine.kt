package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import top.yogiczy.mytv.core.data.utils.Globals
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipInputStream

enum class NeuralVideoEnhancementBackend {
    RIFE,
    REAL_ESRGAN,
}

sealed class NeuralVideoEnhancementState {
    data object Idle : NeuralVideoEnhancementState()
    data class Downloading(val progress: Float) : NeuralVideoEnhancementState()
    data object Extracting : NeuralVideoEnhancementState()
    data object Loading : NeuralVideoEnhancementState()
    data object Ready : NeuralVideoEnhancementState()
    data class Error(val message: String) : NeuralVideoEnhancementState()
}

/**
 * ncnn Vulkan/CPU backend for frame-level neural enhancement.
 *
 * The current live GLES renderer is intentionally kept separate from this backend: model
 * inference can take longer than one display interval, so callers should use this engine from
 * a VOD/frame-processing pipeline and feed it direct RGBA buffers. The engine owns model
 * downloads and initializes the native ncnn network once per process.
 */
object NeuralVideoEnhancementEngine {
    private const val TAG = "NeuralVideoEnhancement"
    private const val MODEL_ROOT = "video_enhancement_models"
    private const val RIFE_VERSION = "rife-v4.6"
    private const val REAL_ESRGAN_VERSION = "realesrgan-x4"

    private const val RIFE_MODEL_BASE_URL =
        "https://github.com/nihui/rife-ncnn-vulkan/raw/refs/heads/master/models/rife-v4.6"
    private const val REAL_ESRGAN_ASSETS_URL =
        "https://github.com/tumuyan/RealSR-NCNN-Android/releases/download/1.11.1/assets.zip"
    private const val REAL_ESRGAN_ASSETS_SHA256 =
        "611bdffc62c2f0496703e0396e0a4dc4792f837c238774b2f6c130ed6a2f2af1"
    private const val REAL_ESRGAN_PARAM_ENTRY =
        "assets/realsr/models-Real-ESRGAN/x4.param"
    private const val REAL_ESRGAN_BIN_ENTRY =
        "assets/realsr/models-Real-ESRGAN/x4.bin"

    private val states = ConcurrentHashMap<NeuralVideoEnhancementBackend, MutableStateFlow<NeuralVideoEnhancementState>>()
    private val mutexes = ConcurrentHashMap<NeuralVideoEnhancementBackend, Mutex>()
    private val nativeInitialized = ConcurrentHashMap<NeuralVideoEnhancementBackend, Boolean>()

    private fun stateFlow(backend: NeuralVideoEnhancementBackend): MutableStateFlow<NeuralVideoEnhancementState> =
        states[backend] ?: MutableStateFlow<NeuralVideoEnhancementState>(NeuralVideoEnhancementState.Idle)
            .let { created -> states.putIfAbsent(backend, created) ?: created }

    private fun mutex(backend: NeuralVideoEnhancementBackend): Mutex =
        mutexes[backend] ?: Mutex().let { created -> mutexes.putIfAbsent(backend, created) ?: created }

    fun state(backend: NeuralVideoEnhancementBackend): StateFlow<NeuralVideoEnhancementState> =
        stateFlow(backend).asStateFlow()

    fun isReady(backend: NeuralVideoEnhancementBackend): Boolean =
        nativeInitialized[backend] == true

    suspend fun ensureReady(backend: NeuralVideoEnhancementBackend): Boolean =
        mutex(backend).withLock {
            if (isReady(backend)) return@withLock true
            try {
                setState(backend, NeuralVideoEnhancementState.Downloading(0f))
                val modelDirectory = when (backend) {
                    NeuralVideoEnhancementBackend.RIFE -> ensureRifeModel()
                    NeuralVideoEnhancementBackend.REAL_ESRGAN -> ensureRealEsrganModel()
                }
                setState(backend, NeuralVideoEnhancementState.Loading)
                if (!NcnnVideoEnhancementBridge.ensureLoaded()) {
                    throw IllegalStateException("ncnn native library is unavailable for ${backend.name}")
                }
                val result = when (backend) {
                    NeuralVideoEnhancementBackend.RIFE ->
                        NcnnVideoEnhancementBridge.nativeInitRife(modelDirectory.absolutePath)

                    NeuralVideoEnhancementBackend.REAL_ESRGAN ->
                        NcnnVideoEnhancementBridge.nativeInitRealEsrgan(modelDirectory.absolutePath)
                }
                if (result != 0) throw IllegalStateException("native ${backend.name} model load failed: $result")
                nativeInitialized[backend] = true
                setState(backend, NeuralVideoEnhancementState.Ready)
                true
            } catch (error: Throwable) {
                nativeInitialized[backend] = false
                setState(
                    backend,
                    NeuralVideoEnhancementState.Error(error.message ?: "unknown model error"),
                )
                Log.e(TAG, "Failed to initialize ${backend.name}", error)
                false
            }
        }

    fun processRife(
        firstFrame: ByteBuffer,
        secondFrame: ByteBuffer,
        width: Int,
        height: Int,
        outputFrame: ByteBuffer,
    ): Boolean = nativeInitialized[NeuralVideoEnhancementBackend.RIFE] == true &&
        NcnnVideoEnhancementBridge.nativeProcessRife(
            firstFrame,
            secondFrame,
            width,
            height,
            outputFrame,
        ) == 0

    fun processRealEsrgan(
        inputFrame: ByteBuffer,
        width: Int,
        height: Int,
        outputFrame: ByteBuffer,
    ): Boolean = nativeInitialized[NeuralVideoEnhancementBackend.REAL_ESRGAN] == true &&
        NcnnVideoEnhancementBridge.nativeProcessRealEsrgan(
            inputFrame,
            width,
            height,
            outputFrame,
        ) == 0

    fun release() {
        nativeInitialized.clear()
        NcnnVideoEnhancementBridge.release()
    }

    private fun setState(
        backend: NeuralVideoEnhancementBackend,
        state: NeuralVideoEnhancementState,
    ) {
        stateFlow(backend).value = state
    }

    private suspend fun ensureRifeModel(): File = withContext(kotlinx.coroutines.Dispatchers.IO) {
        val directory = File(modelRoot(), RIFE_VERSION)
        val param = File(directory, "flownet.param")
        val bin = File(directory, "flownet.bin")
        if (param.length() > 1_000L && bin.length() > 1_000_000L) return@withContext directory

        directory.deleteRecursively()
        directory.mkdirs()
        downloadFile("$RIFE_MODEL_BASE_URL/flownet.param", param) { setProgress(NeuralVideoEnhancementBackend.RIFE, it * 0.1f) }
        downloadFile("$RIFE_MODEL_BASE_URL/flownet.bin", bin) { setProgress(NeuralVideoEnhancementBackend.RIFE, 0.1f + it * 0.9f) }
        require(param.length() > 1_000L && bin.length() > 1_000_000L) { "RIFE model download is incomplete" }
        directory
    }

    private suspend fun ensureRealEsrganModel(): File = withContext(kotlinx.coroutines.Dispatchers.IO) {
        val directory = File(modelRoot(), REAL_ESRGAN_VERSION)
        val param = File(directory, "x4.param")
        val bin = File(directory, "x4.bin")
        if (param.length() > 10_000L && bin.length() > 1_000_000L) return@withContext directory

        directory.deleteRecursively()
        directory.mkdirs()
        val archive = File(directory.parentFile, "real-esrgan-assets.zip.tmp")
        try {
            downloadFile(REAL_ESRGAN_ASSETS_URL, archive) {
                setProgress(NeuralVideoEnhancementBackend.REAL_ESRGAN, it)
            }
            require(sha256(archive).equals(REAL_ESRGAN_ASSETS_SHA256, ignoreCase = true)) {
                "Real-ESRGAN assets checksum mismatch"
            }
            setState(
                NeuralVideoEnhancementBackend.REAL_ESRGAN,
                NeuralVideoEnhancementState.Extracting,
            )
            extractZipEntries(archive, directory, setOf(REAL_ESRGAN_PARAM_ENTRY, REAL_ESRGAN_BIN_ENTRY))
            require(param.length() > 10_000L && bin.length() > 1_000_000L) {
                "Real-ESRGAN model extraction is incomplete"
            }
            directory
        } finally {
            archive.delete()
        }
    }

    private fun modelRoot(): File = File(Globals.fileDir, MODEL_ROOT)

    private fun setProgress(backend: NeuralVideoEnhancementBackend, progress: Float) {
        stateFlow(backend).value = NeuralVideoEnhancementState.Downloading(progress.coerceIn(0f, 1f))
    }

    private fun downloadFile(urlString: String, destination: File, onProgress: (Float) -> Unit) {
        var connection: HttpURLConnection? = null
        var currentUrl = urlString
        var redirects = 0
        while (true) {
            connection = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 30_000
                readTimeout = 120_000
                instanceFollowRedirects = false
            }
            when (connection!!.responseCode) {
                HttpURLConnection.HTTP_MOVED_PERM,
                HttpURLConnection.HTTP_MOVED_TEMP,
                307,
                308 -> {
                    if (redirects++ >= 5) error("too many download redirects")
                    currentUrl = connection!!.getHeaderField("Location")
                        ?: error("download redirect has no location")
                    connection!!.disconnect()
                    connection = null
                }

                else -> break
            }
        }
        val activeConnection = connection ?: error("unable to follow download redirect")
        require(activeConnection.responseCode in 200..299) { "HTTP ${activeConnection.responseCode}" }
        val total = activeConnection.contentLengthLong.coerceAtLeast(1L)
        destination.parentFile?.mkdirs()
        activeConnection.inputStream.use { input ->
            FileOutputStream(destination).use { output ->
                val buffer = ByteArray(128 * 1024)
                var readTotal = 0L
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                    readTotal += read
                    onProgress(readTotal.toFloat() / total)
                }
            }
        }
        activeConnection.disconnect()
    }

    private fun extractZipEntries(archive: File, destination: File, entries: Set<String>) {
        ZipInputStream(BufferedInputStream(FileInputStream(archive))).use { input ->
            while (true) {
                val entry = input.nextEntry ?: break
                if (entry.isDirectory || entry.name !in entries) continue
                val outputFile = File(destination, File(entry.name).name)
                FileOutputStream(outputFile).use { output -> input.copyTo(output, 128 * 1024) }
            }
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(128 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

private object NcnnVideoEnhancementBridge {
    @Volatile
    private var loaded = false

    fun ensureLoaded(): Boolean {
        if (loaded) return true
        return try {
            System.loadLibrary("ncnn")
            System.loadLibrary("mytv_video_enhancement")
            loaded = true
            true
        } catch (error: Throwable) {
            Log.e("NcnnVideoEnhancement", "Unable to load native ncnn backend", error)
            false
        }
    }

    external fun nativeInitRife(modelDirectory: String): Int

    external fun nativeInitRealEsrgan(modelDirectory: String): Int

    external fun nativeProcessRife(
        firstFrame: ByteBuffer,
        secondFrame: ByteBuffer,
        width: Int,
        height: Int,
        outputFrame: ByteBuffer,
    ): Int

    external fun nativeProcessRealEsrgan(
        inputFrame: ByteBuffer,
        width: Int,
        height: Int,
        outputFrame: ByteBuffer,
    ): Int

    external fun nativeRelease()

    fun release() {
        if (loaded) nativeRelease()
    }
}
