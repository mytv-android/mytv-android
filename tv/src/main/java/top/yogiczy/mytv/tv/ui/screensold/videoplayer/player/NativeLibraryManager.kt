package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player

import android.os.Build
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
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
import java.util.concurrent.ConcurrentHashMap

enum class NativeComponent(
    val displayName: String,
    val version: String,
    val dirName: String,
    val soFiles: List<String>,
    val sha256ByAbi: Map<String, String>,
    val urlPrefix: String,
) {
    VLC(
        displayName = "VLC播放组件",
        version = "3.7.4",
        dirName = "vlc_libs",
        soFiles = listOf("libvlc.so", "libvlcjni.so"),
        sha256ByAbi = mapOf(
            "arm64-v8a" to "2183159feda8e3dbaa25b663c797341a121a6e7e57dae31abc0d2f9d604937f6",
            "armeabi-v7a" to "4276d3181e5cc491490c84c01cdf0daa96e9a809ca992bf918316b8e879b372a",
            "x86" to "1a79b6a58dbac832bbb9f1c2f89ebf0efe23208a70ecdc2fe2da0e050015f603",
            "x86_64" to "dba9d30235c6a6236e2f5ca66851680f7eba32756baa9cb1b296388b0ab48d1c",
        ),
        urlPrefix = "vlc-libs",
    ),
    IJK(
        displayName = "IJK播放组件",
        version = "0.8.12",
        dirName = "ijk_libs",
        soFiles = listOf("libijkffmpeg.so", "libijksdl.so", "libijkplayer.so"),
        sha256ByAbi = mapOf(
            "arm64-v8a" to "7da52bf37752f9752572d3a8d71533f63af85540d93a36b0f1b3cf39cc48583d",
            "armeabi-v7a" to "90f0db4e7fdd0f79ec30596999c3040920ec31de411541f4dc04dc1fbd0d3253",
            "x86" to "ba9484285e8d1e97669bcf89f7321db8e4120a57759784935ef4da2dda793a2f",
            "x86_64" to "484ecdcd20ed4ea752197bfe9337f32b7ffbb45edd417f1ca44e49b00de6def2",
        ),
        urlPrefix = "ijk-libs",
    );
}

sealed class ComponentState {
    data object NotDownloaded : ComponentState()
    data class Downloading(val progress: Float) : ComponentState()
    data object Verifying : ComponentState()
    data object Extracting : ComponentState()
    data object Ready : ComponentState()
    data class Error(val message: String) : ComponentState()
}

object NativeLibraryManager {
    private const val TAG = "NativeLibraryManager"

    private val managerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val states = ConcurrentHashMap<NativeComponent, MutableStateFlow<ComponentState>>()
    private val mutexes = ConcurrentHashMap<NativeComponent, Mutex>()
    private val loadedFlags = ConcurrentHashMap<NativeComponent, Boolean>()

    /**
     * [ConcurrentHashMap] 上的 `getOrPut` 并不原子：并发调用会各自创建实例，后 put 的覆盖先 put 的，
     * 先到的调用方拿到一个已不在 map 中的孤儿实例——对 StateFlow 而言就是订阅者永远收不到后续更新。
     * 用 [ConcurrentHashMap.putIfAbsent] 保证所有调用方拿到同一实例（多余的实例直接丢弃）。
     */
    private fun <V : Any> ConcurrentHashMap<NativeComponent, V>.getOrCreate(
        component: NativeComponent,
        create: () -> V,
    ): V = get(component) ?: create().let { putIfAbsent(component, it) ?: it }

    private fun stateFlow(component: NativeComponent): MutableStateFlow<ComponentState> =
        states.getOrCreate(component) { MutableStateFlow(initialStateFromDisk(component)) }

    private fun initialStateFromDisk(component: NativeComponent): ComponentState {
        val abi = try {
            pickAbi(component)
        } catch (_: Exception) {
            return ComponentState.Error("No supported ABI")
        }
        val abiDir = File(baseDir(component), abi)
        val allExist = component.soFiles.all { File(abiDir, it).exists() }
        if (!allExist) return ComponentState.NotDownloaded
        val vf = versionFile(component)
        val storedVersion = if (vf.exists()) vf.readText().trim() else ""
        return if (storedVersion == component.version) ComponentState.Ready else ComponentState.NotDownloaded
    }

    private fun mutex(component: NativeComponent): Mutex =
        mutexes.getOrCreate(component) { Mutex() }

    fun isLoaded(component: NativeComponent): Boolean =
        loadedFlags[component] == true

    fun state(component: NativeComponent): StateFlow<ComponentState> =
        stateFlow(component).asStateFlow()

    fun currentState(component: NativeComponent): ComponentState =
        stateFlow(component).value

    private fun setState(component: NativeComponent, s: ComponentState) {
        stateFlow(component).value = s
    }

    private fun pickAbi(component: NativeComponent): String {
        for (abi in Build.SUPPORTED_ABIS.orEmpty()) {
            if (abi in component.sha256ByAbi) return abi
        }
        error("No supported ABI for ${component.name}: ${Build.SUPPORTED_ABIS?.joinToString()}")
    }

    private fun urlFor(component: NativeComponent, abi: String): String =
        "https://gitee.com/mytv-android/mytv_lib/releases/download/" +
            "${component.urlPrefix}-v${component.version}/${component.urlPrefix}-${component.version}-$abi.tar.bz2"

    private fun baseDir(component: NativeComponent): File =
        File(Globals.fileDir, component.dirName)

    private fun versionFile(component: NativeComponent): File =
        File(baseDir(component), ".version")

    private fun cleanComponentDir(component: NativeComponent, abi: String) {
        val abiDir = File(baseDir(component), abi)
        if (abiDir.exists()) {
            abiDir.deleteRecursively()
            Log.w(TAG, "Cleaned ${component.displayName} dir: $abiDir")
        }
    }

    suspend fun ensureLoaded(component: NativeComponent): Boolean =
        mutex(component).withLock {
            if (isLoaded(component)) return@withLock true

            val abi = try {
                pickAbi(component)
            } catch (e: Throwable) {
                Log.e(TAG, "Failed to resolve ABI for ${component.displayName}: ${e.message}", e)
                setState(component, ComponentState.Error(e.message ?: "No supported ABI"))
                return@withLock false
            }

            val abiDir = File(baseDir(component), abi)
            val allFilesExist = component.soFiles.all { File(abiDir, it).exists() }
            if (!allFilesExist) {
                setState(component, ComponentState.NotDownloaded)
                Log.w(TAG, "${component.displayName} libs missing: $abiDir")
                return@withLock false
            }

            val vf = versionFile(component)
            val storedVersion = if (vf.exists()) vf.readText().trim() else ""
            if (storedVersion != component.version) {
                cleanComponentDir(component, abi)
                vf.delete()
                setState(component, ComponentState.NotDownloaded)
                Log.w(TAG, "${component.displayName} version mismatch: stored=$storedVersion expected=${component.version}")
                return@withLock false
            }

            val loaded = loadSoFiles(component)
            if (loaded) {
                loadedFlags[component] = true
                setState(component, ComponentState.Ready)
                Log.i(TAG, "Loaded ${component.displayName} from $abiDir")
            }
            return@withLock loaded
        }

    /**
     * 启动组件下载。下载运行在 [managerScope] 中，与调用方的协程作用域解耦：
     * 即便调用方（例如某个 Compose 页面）被销毁，下载仍会继续，进度通过 [state] 持续更新。
     * 若同一组件的下载已在进行中，重复调用只会触发一次实际下载。
     */
    fun download(component: NativeComponent) {
        managerScope.launch {
            mutex(component).withLock {
                try {
                    val abi = pickAbi(component)
                    val abiDir = File(baseDir(component), abi)
                    cleanComponentDir(component, abi)
                    downloadAndExtract(component, abi, abiDir)
                    checkStatus(component)
                } catch (e: Throwable) {
                    Log.e(TAG, "Failed to download ${component.displayName}: ${e.message}", e)
                    try {
                        cleanComponentDir(component, pickAbi(component))
                    } catch (_: Exception) {
                        // best effort
                    }
                    setState(component, ComponentState.Error(e.message ?: "Unknown error"))
                }
            }
        }
    }

    suspend fun delete(component: NativeComponent) = mutex(component).withLock {
        val abi = try {
            pickAbi(component)
        } catch (_: Exception) {
            return@withLock
        }
        cleanComponentDir(component, abi)
        versionFile(component).delete()
        loadedFlags[component] = false
        setState(component, ComponentState.NotDownloaded)
        Log.i(TAG, "Deleted ${component.displayName}")
    }

    fun loadSoFiles(component: NativeComponent): Boolean {
        val abi = pickAbi(component)
        val abiDir = File(baseDir(component), abi)
        return try {
            for (so in component.soFiles) {
                System.load(File(abiDir, so).absolutePath)
            }
            Log.i(TAG, "Loaded ${component.displayName} .so files from $abiDir")
            if (component == NativeComponent.VLC) {
                markLibVlcLoaded()
            }
            true
        } catch (e: Throwable) {
            Log.e(TAG, "Failed to load ${component.displayName} .so files: ${e.message}", e)
            setState(component, ComponentState.Error(e.message ?: "Unknown error"))
            false
        }
    }

    fun markLibVlcLoaded() {
        try {
            val clazz = Class.forName("org.videolan.libvlc.LibVLC")
            val field = clazz.getDeclaredField("sLoaded")
            field.isAccessible = true
            field.setBoolean(null, true)
            Log.i(TAG, "Marked LibVLC.sLoaded = true")
        } catch (e: Throwable) {
            Log.w(TAG, "Failed to mark LibVLC.sLoaded: ${e.message}")
        }
    }

    fun checkStatus(component: NativeComponent): ComponentState {
        val abi = try {
            pickAbi(component)
        } catch (_: Exception) {
            return ComponentState.Error("No supported ABI")
        }
        val abiDir = File(baseDir(component), abi)
        val allExist = component.soFiles.all { File(abiDir, it).exists() }
        if (!allExist) {
            setState(component, ComponentState.NotDownloaded)
            return ComponentState.NotDownloaded
        }
        val vf = versionFile(component)
        val storedVersion = if (vf.exists()) vf.readText().trim() else ""
        val current = if (storedVersion == component.version) ComponentState.Ready else ComponentState.NotDownloaded
        setState(component, current)
        return current
    }

    private suspend fun downloadAndExtract(
        component: NativeComponent,
        abi: String,
        abiDir: File,
    ) = withContext(Dispatchers.IO) {
        baseDir(component).mkdirs()
        val tmp = File(baseDir(component), "$abi.tar.bz2.tmp")
        try {
            setState(component, ComponentState.Downloading(0f))
            downloadFile(urlFor(component, abi), tmp) { p ->
                setState(component, ComponentState.Downloading(p))
            }

            setState(component, ComponentState.Verifying)
            val expected = component.sha256ByAbi[abi]
                ?: throw IllegalStateException("No SHA256 entry for $abi")
            val actual = sha256(tmp)
            if (!actual.equals(expected, ignoreCase = true)) {
                throw IllegalStateException(
                    "SHA256 mismatch for ${component.displayName} $abi: expected=$expected actual=$actual"
                )
            }

            setState(component, ComponentState.Extracting)
            if (abiDir.exists()) abiDir.deleteRecursively()
            extractTarBz2(tmp, baseDir(component))
            versionFile(component).writeText(component.version)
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
