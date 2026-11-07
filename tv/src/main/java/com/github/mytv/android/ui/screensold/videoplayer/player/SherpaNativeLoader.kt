package com.github.mytv.android.ui.screensold.videoplayer.player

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
import com.github.mytv.android.utlis.NativeLibReadOnly
import com.github.mytv.core.data.utils.Globals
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
    private const val LIB_C_API = "libsherpa-onnx-c-api.so"
    private const val LIB_CXX_API = "libsherpa-onnx-cxx-api.so"
    private const val LIB_JNI = "libsherpa-onnx-jni.so"

    internal data class RuntimeArtifact(
        val version: String,
        val sha256: String,
    )

    private val runtimeByAbi = mapOf(
        "arm64-v8a" to RuntimeArtifact(
            version = "1.13.4",
            sha256 = "b27d6ae81885f0c8840dd8c4c5ca5677f67578b7cb72545a2a08f3db99dd32ac",
        ),
        "armeabi-v7a" to RuntimeArtifact(
            version = "1.13.4",
            sha256 = "a8c599eaaf56b4af7aba9fb35f662a571a88b2ee35edbcc7f201498ccfd3cc9a",
        ),
        "x86" to RuntimeArtifact(
            version = "1.13.4",
            sha256 = "2e041b6ff5aa77bdd278c0bc71e1642844511e97e33f21913c72109fd0ee10c6",
        ),
        "x86_64" to RuntimeArtifact(
            version = "1.13.4",
            sha256 = "bc092cfd1302dd654c58f0e3bef30d93a0f2deb3295c9f5804b226594aee515f",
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

    /** 运行库是否已解压到本地（供组件管理页显示状态用，不触发加载） */
    fun isRuntimeInstalled(): Boolean = runCatching {
        val abi = pickAbi()
        val abiDir = File(File(baseDir, runtimeArtifact(abi).version), abi)
        abiDir.listFiles()?.any { it.name.endsWith(".so") } == true
    }.getOrDefault(false)

    /** 让其他按需下载的 JNI 组件也能被 Java 的 System.loadLibrary() 找到。 */
    internal fun prepareNativeLibraryPath(dir: File) {
        addNativeLibraryDir(dir)
        addRuntimeLibPath(dir)
    }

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
            val packagedOnnxRuntimeLoaded = loadPackagedOnnxRuntime()
            val onnx = File(abiDir, LIB_ONNX)
            val cApi = File(abiDir, LIB_C_API)
            val cxxApi = File(abiDir, LIB_CXX_API)
            val jni = File(abiDir, LIB_JNI)

            if ((!packagedOnnxRuntimeLoaded && !onnx.exists()) || !jni.exists()) {
                downloadAndExtract(abi, abiDir)
            }
            if ((!packagedOnnxRuntimeLoaded && !onnx.exists()) || !jni.exists()) {
                throw IllegalStateException("Libs missing after extract: $abiDir")
            }

            // Ensure System.loadLibrary() can find the .so files.
            // The sherpa-onnx Java classes have a companion-object init that calls
            // System.loadLibrary("sherpa-onnx-jni"). Since we excluded the .so from
            // the APK, the default ClassLoader cannot resolve the name. Adding our
            // download directory to the ClassLoader's native library search path
            // makes it discoverable.
            prepareNativeLibraryPath(abiDir)

            _state.value = State.Loading
            // 按依赖顺序加载：onnxruntime → c-api → cxx-api → jni
            if (!packagedOnnxRuntimeLoaded) loadReadOnly(onnx)
            if (cApi.exists()) loadReadOnly(cApi)
            if (cxxApi.exists()) loadReadOnly(cxxApi)
            loadReadOnly(jni)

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
     * ONNX Runtime Android AAR 与 sherpa-onnx 共享同名核心库。优先加载 APK 中的 ABI 版本，
     * 让两个 JNI 入口使用同一个进程级 runtime；只有没有打包核心库时才走旧的在线下载路径。
     */
    private fun loadPackagedOnnxRuntime(): Boolean {
        return try {
            System.loadLibrary("onnxruntime")
            Log.i(TAG, "Using packaged ONNX Runtime native library")
            true
        } catch (error: Throwable) {
            Log.i(TAG, "Packaged ONNX Runtime native library is unavailable", error)
            false
        }
    }

    /** Android 17 起 System.load 的文件必须只读，先标记再加载 */
    private fun loadReadOnly(file: File) {
        NativeLibReadOnly.mark(file)
        System.load(file.absolutePath)
    }

    /**
     * 沿父类链查找已声明字段。getDeclaredField 只在当前类查找，不包含继承字段，
     * 因此查找 ClassLoader 实例的 pathList（声明在 BaseDexClassLoader）时必须向上遍历。
     */
    private fun findDeclaredField(clazz: Class<*>, name: String): java.lang.reflect.Field? {
        var c: Class<*>? = clazz
        while (c != null) {
            try {
                return c.getDeclaredField(name)
            } catch (_: NoSuchFieldException) {
                c = c.superclass
            }
        }
        return null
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
            // pathList 声明在 BaseDexClassLoader（父类），而运行时类是 PathClassLoader
            // 等子类。getDeclaredField 不查找继承字段，直接在 cl.javaClass 上取会抛
            // NoSuchFieldException 并被外层吞掉，导致 ClassLoader 路径注入失效
            // （Android 10+ 的 loadLibrary0 走 loader!=null 分支依赖此路径）。
            val pathListField = findDeclaredField(cl.javaClass, "pathList")
                ?: throw NoSuchFieldException("pathList not found on ${cl.javaClass.name}")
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

    /**
     * Android 9 (API 28) 的 Runtime.loadLibrary0 loader==null 分支用 java.library.path
     * 查找 .so，既不查应用 ClassLoader 路径，也不复用 System.load 已加载的库。
     * 把下载目录加入 java.library.path 并重置 Runtime.mLibPaths 缓存，使该分支能定位到
     * System.load 已加载的库（nativeLoad 按 path 去重返回）。
     */
    private fun addRuntimeLibPath(dir: File) {
        try {
            val sep = File.pathSeparatorChar
            val dirPath = dir.absolutePath
            val current = System.getProperty("java.library.path") ?: ""
            if (current.split(sep).none { it == dirPath }) {
                val newValue = if (current.isEmpty()) dirPath else "$current$sep$dirPath"
                System.setProperty("java.library.path", newValue)
            }
            val runtime = Runtime.getRuntime()
            val field = Runtime::class.java.getDeclaredField("mLibPaths")
            field.isAccessible = true
            field.set(runtime, null)
            Log.i(TAG, "Injected $dirPath into java.library.path")
        } catch (e: Throwable) {
            Log.w(TAG, "Failed to inject $dir into java.library.path: ${e.message}")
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

        val totalSize = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            connection.contentLengthLong
        } else {
            connection.contentLength.toLong()
        }.coerceAtLeast(1L)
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
