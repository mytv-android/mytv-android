package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player

import android.os.Build
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import top.yogiczy.mytv.core.data.utils.Globals
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * sherpa-onnx 原生 .so 运行时下载与加载器
 *
 * .so 已通过 packaging.jniLibs.excludes 从 APK 排除，需在使用前下载到
 * filesDir/sherpa_libs/<abi>/ 然后按依赖顺序 System.load。
 *
 * 加载顺序很关键：libsherpa-onnx-jni.so 通过 dlopen 软链依赖 libonnxruntime.so，
 * 必须先加载 libonnxruntime.so。
 */
object SherpaNativeLoader {
    private const val TAG = "SherpaNativeLoader"
    private const val VERSION = "1.13.0"
    private const val DIR_NAME = "sherpa_libs"

    private const val LIB_ONNX = "libonnxruntime.so"
    private const val LIB_JNI = "libsherpa-onnx-jni.so"

    /** 与 Gitee 上 sherpa-onnx-runtime-v1.13.0.sha256 一致 */
    private val sha256ByAbi = mapOf(
        "arm64-v8a" to "486096895bb4a39ad59d0d4a0e7ecb29197092bbc2692b0a50051b64a752b96c",
        "armeabi-v7a" to "344e0f006553d2ab31de62125bfef7895eaef8aab1a2c94da077b684035a1535",
        "x86" to "2027fa6f851251ddd40455d52b7c532016adc233a5c5317f673a8652fda61728",
        "x86_64" to "4e9123e08e4071179a04637e7b445c378d8a95d4d2d6cc1db4b2d4ee239eb510",
    )

    sealed class State {
        data object Idle : State()
        data class Downloading(val progress: Float) : State()
        data object Extracting : State()
        data object Loading : State()
        data object Ready : State()
        data class Error(val message: String) : State()
    }

    @Volatile
    private var loaded: Boolean = false

    private val mutex = Mutex()
    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    fun isLoaded(): Boolean = loaded

    private fun pickAbi(): String {
        for (abi in Build.SUPPORTED_ABIS.orEmpty()) {
            if (abi in sha256ByAbi) return abi
        }
        error("No supported ABI: ${Build.SUPPORTED_ABIS?.joinToString()}")
    }

    private fun urlFor(abi: String): String =
        "https://gitee.com/mytv-android/mytv_lib/releases/download/" +
            "sherpa-runtime-v$VERSION/sherpa-onnx-runtime-v$VERSION-$abi.tar.bz2"

    private val baseDir: File get() = File(Globals.fileDir, DIR_NAME)

    /**
     * 幂等：已加载直接返回 true。
     * 否则按当前 ABI 检查/下载/校验/解压/System.load。
     */
    suspend fun ensureLoaded(): Boolean = mutex.withLock {
        if (loaded) return@withLock true

        try {
            val abi = pickAbi()
            val abiDir = File(baseDir, abi)
            val onnx = File(abiDir, LIB_ONNX)
            val jni = File(abiDir, LIB_JNI)

            if (!onnx.exists() || !jni.exists()) {
                downloadAndExtract(abi, abiDir)
            }
            if (!onnx.exists() || !jni.exists()) {
                throw IllegalStateException("Libs missing after extract: $abiDir")
            }

            _state.value = State.Loading
            // 先 onnxruntime，后 sherpa-onnx-jni
            System.load(onnx.absolutePath)
            System.load(jni.absolutePath)

            loaded = true
            _state.value = State.Ready
            Log.i(TAG, "Loaded sherpa-onnx native libs from $abiDir")
            true
        } catch (e: Throwable) {
            Log.e(TAG, "Failed to load sherpa-onnx native libs: ${e.message}", e)
            _state.value = State.Error(e.message ?: "Unknown error")
            false
        }
    }

    private suspend fun downloadAndExtract(abi: String, abiDir: File) =
        withContext(Dispatchers.IO) {
            baseDir.mkdirs()
            val tmp = File(baseDir, "$abi.tar.bz2.tmp")
            try {
                _state.value = State.Downloading(0f)
                downloadFile(urlFor(abi), tmp) { p ->
                    _state.value = State.Downloading(p)
                }

                val expected = sha256ByAbi[abi]
                    ?: throw IllegalStateException("No SHA256 entry for $abi")
                val actual = sha256(tmp)
                if (!actual.equals(expected, ignoreCase = true)) {
                    throw IllegalStateException(
                        "SHA256 mismatch for $abi: expected=$expected actual=$actual"
                    )
                }

                _state.value = State.Extracting
                if (abiDir.exists()) abiDir.deleteRecursively()
                extractTarBz2(tmp, baseDir)
            } finally {
                tmp.delete()
            }
        }

    private fun downloadFile(urlStr: String, dest: File, onProgress: (Float) -> Unit) {
        var connection: HttpURLConnection? = null
        var redirectCount = 0
        var currentUrl = urlStr
        while (redirectCount < 5) {
            connection = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 30_000
                readTimeout = 120_000
                instanceFollowRedirects = false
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

        val totalSize = connection.contentLengthLong.coerceAtLeast(1L)
        connection.inputStream.use { input ->
            FileOutputStream(dest).use { output ->
                val buf = ByteArray(8192)
                var totalRead = 0L
                var n: Int
                while (input.read(buf).also { n = it } != -1) {
                    output.write(buf, 0, n)
                    totalRead += n
                    onProgress((totalRead.toFloat() / totalSize).coerceIn(0f, 1f))
                }
            }
        }
        connection.disconnect()
    }

    private fun extractTarBz2(archive: File, destDir: File) {
        TarArchiveInputStream(
            BZip2CompressorInputStream(BufferedInputStream(FileInputStream(archive)))
        ).use { tis ->
            var entry = tis.nextTarEntry
            while (entry != null) {
                val outputFile = File(destDir, entry.name)
                if (entry.isDirectory) {
                    outputFile.mkdirs()
                } else {
                    outputFile.parentFile?.mkdirs()
                    FileOutputStream(outputFile).use { fos ->
                        val buf = ByteArray(8192)
                        var n: Int
                        while (tis.read(buf).also { n = it } != -1) {
                            fos.write(buf, 0, n)
                        }
                    }
                }
                entry = tis.nextTarEntry
            }
        }
    }

    private fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { fis ->
            val buf = ByteArray(1 shl 16)
            var n: Int
            while (fis.read(buf).also { n = it } != -1) md.update(buf, 0, n)
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
