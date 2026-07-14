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
 * filesDir/sherpa_libs/<version>/<abi>/ 然后按依赖顺序 System.load。
 *
 * 加载顺序很关键：libsherpa-onnx-jni.so 通过 dlopen 软链依赖 libonnxruntime.so，
 * 必须先加载 libonnxruntime.so。
 */
object SherpaNativeLoader {
    private const val TAG = "SherpaNativeLoader"
    private const val DIR_NAME = "sherpa_libs"
    private const val LIB_ONNX = "libonnxruntime.so"
    private const val LIB_JNI = "libsherpa-onnx-jni.so"

    internal data class RuntimeArtifact(
        val version: String,
        val sha256: String,
    )

    private val runtimeByAbi = mapOf(
        "arm64-v8a" to RuntimeArtifact(
            version = "1.13.3",
            sha256 = "da460e3e8c965bc31bac9c40c113d45930403edfc12be513a53865bc2efe82ea",
        ),
        // 1.13.3's armeabi-v7a ONNX runtime crashes with SIGBUS/BUS_ADRALN on ARMv7.
        // Keep the last known stable runtime for this ABI; other ABIs remain on 1.13.3.
        "armeabi-v7a" to RuntimeArtifact(
            version = "1.13.1",
            sha256 = "f574d9d7fcc9198ecfe49d15e2cd1d974bb18bd64c17398147bfed3dd6a4aaef",
        ),
        "x86" to RuntimeArtifact(
            version = "1.13.3",
            sha256 = "9f59a66b971afe1ba3bef53511325e74a09ddc784cd9c0b543de871f332b2a76",
        ),
        "x86_64" to RuntimeArtifact(
            version = "1.13.3",
            sha256 = "4c2fbbbf9d4136032d171662f2cfed03b4b16ee5824a7cf1dcc90620c4e0474a",
        ),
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
            if (abi in runtimeByAbi) return abi
        }
        error("No supported ABI: ${Build.SUPPORTED_ABIS?.joinToString()}")
    }

    internal fun runtimeArtifact(abi: String): RuntimeArtifact =
        runtimeByAbi[abi] ?: error("No runtime artifact for ABI: $abi")

    internal fun runtimeUrl(abi: String): String {
        val version = runtimeArtifact(abi).version
        return "https://gitee.com/mytv-android/mytv_lib/releases/download/" +
            "sherpa-runtime-v$version/sherpa-onnx-runtime-v$version-$abi.tar.bz2"
    }

    internal fun runtimeRelativeDirectory(abi: String): String =
        "$DIR_NAME/${runtimeArtifact(abi).version}/$abi"

    private fun urlFor(abi: String): String = runtimeUrl(abi)

    private val baseDir: File get() = File(Globals.fileDir, DIR_NAME)

    /**
     * 幂等：已加载直接返回 true。
     * 否则按当前 ABI 检查/下载/校验/解压/System.load。
     */
    suspend fun ensureLoaded(): Boolean = mutex.withLock {
        if (loaded) return@withLock true

        try {
            val abi = pickAbi()
            val artifact = runtimeArtifact(abi)
            val abiDir = File(File(baseDir, artifact.version), abi)
            val onnx = File(abiDir, LIB_ONNX)
            val jni = File(abiDir, LIB_JNI)

            if (!onnx.exists() || !jni.exists()) {
                downloadAndExtract(abi, abiDir)
            }
            if (!onnx.exists() || !jni.exists()) {
                throw IllegalStateException("Libs missing after extract: $abiDir")
            }

            // Ensure System.loadLibrary() can find the .so files.
            // The sherpa-onnx Java classes have a companion-object init that calls
            // System.loadLibrary("sherpa-onnx-jni"). Since we excluded the .so from
            // the APK, the default ClassLoader cannot resolve the name. Adding our
            // download directory to the ClassLoader's native library search path
            // makes it discoverable.
            addNativeLibraryDir(abiDir)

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

    /**
     * Append [dir] to the application ClassLoader's native library search path
     * so that System.loadLibrary() can find .so files there.
     *
     * Android's PathClassLoader uses DexPathList to resolve library names.
     * We inject our download directory via reflection so that the sherpa-onnx
     * companion-object init (System.loadLibrary("sherpa-onnx-jni")) can succeed
     * even though the .so was excluded from the APK.
     */
    private fun addNativeLibraryDir(dir: File) {
        try {
            val cl = Globals.context.classLoader
            val pathListField = cl.javaClass.getDeclaredField("pathList")
            pathListField.isAccessible = true
            val dexPathList = pathListField.get(cl)

            // API <= 26: DexPathList.findNativeLibrary iterates nativeLibraryDirectories
            val nativeLibDirsField = dexPathList.javaClass.getDeclaredField("nativeLibraryDirectories")
            nativeLibDirsField.isAccessible = true
            @Suppress("UNCHECKED_CAST")
            val dirs = nativeLibDirsField.get(dexPathList) as? ArrayList<File>
            if (dirs != null && dirs.none { it.absolutePath == dir.absolutePath }) {
                dirs.add(0, dir)
            }

            // API >= 27: DexPathList.findNativeLibrary uses nativeLibraryPathElements
            try {
                val pathElementsField = dexPathList.javaClass.getDeclaredField("nativeLibraryPathElements")
                pathElementsField.isAccessible = true
                val elements = pathElementsField.get(dexPathList) as? Array<*>
                if (elements != null) {
                    val elementClass = elements::class.java.componentType ?: return
                    val pathField = elementClass.getDeclaredField("path")
                    pathField.isAccessible = true
                    // Check if already present
                    if (elements.any { pathField.get(it)?.toString() == dir.absolutePath }) return

                    // Try NativeLibraryElement(File, boolean, File) constructor (API 27-29)
                    // or NativeLibraryElement(File) constructor (API 30+)
                    val newElement = try {
                        val ctor = elementClass.getDeclaredConstructor(File::class.java, Boolean::class.javaPrimitiveType, File::class.java)
                        ctor.isAccessible = true
                        ctor.newInstance(dir, false, dir)
                    } catch (_: Exception) {
                        try {
                            val ctor = elementClass.getDeclaredConstructor(File::class.java)
                            ctor.isAccessible = true
                            ctor.newInstance(dir)
                        } catch (_: Exception) {
                            null
                        }
                    }
                    if (newElement != null) {
                        val newElements = java.lang.reflect.Array.newInstance(elementClass, elements.size + 1) as Array<Any>
                        newElements[0] = newElement
                        System.arraycopy(elements, 0, newElements, 1, elements.size)
                        pathElementsField.set(dexPathList, newElements)
                    }
                }
            } catch (_: NoSuchFieldException) { /* API < 27, no nativeLibraryPathElements */ }

            Log.i(TAG, "Added ${dir.absolutePath} to ClassLoader native library path")
        } catch (e: Exception) {
            Log.w(TAG, "Failed to add ${dir.absolutePath} to native library path: ${e.message}")
        }
    }

    private suspend fun downloadAndExtract(abi: String, abiDir: File) =
        withContext(Dispatchers.IO) {
            baseDir.mkdirs()
            val artifact = runtimeArtifact(abi)
            val tmp = File(baseDir, "$abi-${artifact.version}.tar.bz2.tmp")
            try {
                _state.value = State.Downloading(0f)
                downloadFile(urlFor(abi), tmp) { p ->
                    _state.value = State.Downloading(p)
                }

                val expected = artifact.sha256
                val actual = sha256(tmp)
                if (!actual.equals(expected, ignoreCase = true)) {
                    throw IllegalStateException(
                        "SHA256 mismatch for $abi: expected=$expected actual=$actual"
                    )
                }

                _state.value = State.Extracting
                if (abiDir.exists()) abiDir.deleteRecursively()
                extractTarBz2(tmp, abiDir.parentFile ?: baseDir)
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
