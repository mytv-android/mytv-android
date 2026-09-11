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
import org.json.JSONObject
import top.yogiczy.mytv.core.data.utils.Globals
import top.yogiczy.mytv.tv.ui.utils.Configs
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

enum class RealtimeVulkanRuntimeKind(
    val packageId: String,
    val displayName: String,
) {
    RIFE(
        packageId = "rife-vulkan",
        displayName = "RIFE Vulkan",
    ),
    REAL_ESRGAN(
        packageId = "real-esrgan-vulkan",
        displayName = "Real-ESRGAN Vulkan",
    ),
}

sealed interface RealtimeVulkanRuntimeState {
    data object NotPublished : RealtimeVulkanRuntimeState
    data object NotDownloaded : RealtimeVulkanRuntimeState
    data class Downloading(val progress: Float) : RealtimeVulkanRuntimeState
    data object Verifying : RealtimeVulkanRuntimeState
    data object Extracting : RealtimeVulkanRuntimeState
    data object Loading : RealtimeVulkanRuntimeState
    data object Ready : RealtimeVulkanRuntimeState
    data class Error(val message: String) : RealtimeVulkanRuntimeState
}

/**
 * 在线 Vulkan 增强运行库的安装边界。
 *
 * 运行库包采用 Gitee 上的 manifest + ABI archive 形式，archive 内包含 JNI bridge、ncnn
 * 和模型文件。当前官方 RIFE/Real-ESRGAN ncnn Vulkan 项目没有 Android AAR，因此播放器
 * 先把下载、校验、解包、加载和降级路径固定下来；manifest 发布对应 Android bridge 后，
 * 不需要随 APK 重新打包运行库。
 */
object RealtimeVulkanEnhancementRuntimeManager {
    private const val TAG = "RealtimeVulkanRuntime"
    private const val RUNTIME_DIR_NAME = "realtime_vulkan_enhancement"
    private const val MANIFEST_URL =
        "https://gitee.com/mytv-android/mytv_lib/raw/beta/realtime-enhancement.json"
    private const val CONNECT_TIMEOUT_MS = 30_000
    private const val READ_TIMEOUT_MS = 120_000
    private const val MAX_REDIRECTS = 5

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val states = ConcurrentHashMap<RealtimeVulkanRuntimeKind, MutableStateFlow<RealtimeVulkanRuntimeState>>()
    private val mutexes = ConcurrentHashMap<RealtimeVulkanRuntimeKind, Mutex>()
    private val loadedFlags = ConcurrentHashMap<RealtimeVulkanRuntimeKind, Boolean>()

    private fun <V : Any> ConcurrentHashMap<RealtimeVulkanRuntimeKind, V>.getOrCreate(
        kind: RealtimeVulkanRuntimeKind,
        create: () -> V,
    ): V = get(kind) ?: create().let { putIfAbsent(kind, it) ?: it }

    private fun stateFlow(kind: RealtimeVulkanRuntimeKind): MutableStateFlow<RealtimeVulkanRuntimeState> =
        states.getOrCreate(kind) { MutableStateFlow(initialState()) }

    private fun mutex(kind: RealtimeVulkanRuntimeKind): Mutex =
        mutexes.getOrCreate(kind) { Mutex() }

    fun state(kind: RealtimeVulkanRuntimeKind): StateFlow<RealtimeVulkanRuntimeState> =
        stateFlow(kind).asStateFlow()

    fun currentState(kind: RealtimeVulkanRuntimeKind): RealtimeVulkanRuntimeState =
        stateFlow(kind).value

    fun isReady(kind: RealtimeVulkanRuntimeKind): Boolean = loadedFlags[kind] == true

    fun requestDownload(kind: RealtimeVulkanRuntimeKind) {
        scope.launch {
            mutex(kind).withLock {
                if (isReady(kind)) return@withLock
                try {
                    if (loadInstalled(kind)) return@withLock
                    downloadAndInstall(kind)
                    loadInstalled(kind)
                } catch (_: NotPublishedException) {
                    loadedFlags[kind] = false
                    stateFlow(kind).value = RealtimeVulkanRuntimeState.NotPublished
                    Log.i(TAG, "${kind.displayName} package is not published yet")
                } catch (error: Throwable) {
                    loadedFlags[kind] = false
                    stateFlow(kind).value = RealtimeVulkanRuntimeState.Error(
                        error.message ?: "${kind.displayName} runtime is unavailable",
                    )
                    Log.e(TAG, "Failed to install ${kind.displayName}", error)
                }
            }
        }
    }

    fun effectiveSuperResolutionMode(
        selected: Configs.VideoPlayerSuperResolutionMode,
    ): Configs.VideoPlayerSuperResolutionMode {
        return when (selected) {
            Configs.VideoPlayerSuperResolutionMode.REAL_ESRGAN_VULKAN ->
                Configs.VideoPlayerSuperResolutionMode.GPU_FSR
            else -> selected
        }
    }

    fun effectiveFrameInterpolationMode(
        selected: Configs.VideoPlayerFrameInterpolationMode,
    ): Configs.VideoPlayerFrameInterpolationMode {
        return when (selected) {
            Configs.VideoPlayerFrameInterpolationMode.RIFE_VULKAN ->
                Configs.VideoPlayerFrameInterpolationMode.GPU_BLEND
            else -> selected
        }
    }

    private fun initialState(): RealtimeVulkanRuntimeState {
        supportedAbi() ?: return RealtimeVulkanRuntimeState.Error("No supported ABI")
        return RealtimeVulkanRuntimeState.NotDownloaded
    }

    private suspend fun downloadAndInstall(kind: RealtimeVulkanRuntimeKind) = withContext(Dispatchers.IO) {
        val abi = supportedAbi() ?: error("No supported ABI for ${kind.displayName}")
        val manifest = loadManifest()
        val packageJson = manifest
            .optJSONObject("packages")
            ?.optJSONObject(kind.packageId)
            ?: throw NotPublishedException()
        val artifacts = packageJson.optJSONObject("artifacts") ?: packageJson
        val artifact = artifacts.optJSONObject(abi) ?: throw NotPublishedException()
        val url = artifact.optString("url").takeIf { it.isNotBlank() }
            ?: throw NotPublishedException()
        val expectedSha256 = artifact.optString("sha256").takeIf { it.isNotBlank() }
            ?: throw IOException("${kind.displayName} package has no SHA-256")
        require(URL(url).protocol.equals("https", ignoreCase = true)) {
            "Only HTTPS runtime packages are allowed"
        }

        val runtimeBaseDir = baseDir(kind)
        val abiDir = abiDir(kind, abi)
        runtimeBaseDir.mkdirs()
        if (abiDir.exists()) abiDir.deleteRecursively()
        val temporaryFile = File(runtimeBaseDir, "$abi.tar.bz2.tmp")
        try {
            stateFlow(kind).value = RealtimeVulkanRuntimeState.Downloading(0f)
            downloadFile(url, temporaryFile) { progress ->
                stateFlow(kind).value = RealtimeVulkanRuntimeState.Downloading(progress)
            }
            stateFlow(kind).value = RealtimeVulkanRuntimeState.Verifying
            val actualSha256 = sha256(temporaryFile)
            check(actualSha256.equals(expectedSha256, ignoreCase = true)) {
                "SHA-256 mismatch: expected=$expectedSha256 actual=$actualSha256"
            }
            stateFlow(kind).value = RealtimeVulkanRuntimeState.Extracting
            extractTarBz2(temporaryFile, abiDir)
            check(abiDir.walkTopDown().any { it.isFile && it.extension == "so" }) {
                "${kind.displayName} archive contains no native library"
            }
            File(runtimeBaseDir, ".version").writeText(packageJson.optString("version", "unknown"))
        } finally {
            temporaryFile.delete()
        }
    }

    private fun loadInstalled(kind: RealtimeVulkanRuntimeKind): Boolean {
        val abi = supportedAbi() ?: return false
        val abiDir = abiDir(kind, abi)
        val versionFile = File(baseDir(kind), ".version")
        if (!versionFile.isFile || !abiDir.isDirectory) {
            stateFlow(kind).value = RealtimeVulkanRuntimeState.NotDownloaded
            return false
        }
        val libraries = abiDir.walkTopDown()
            .filter { it.isFile && it.extension == "so" }
            .sortedBy { if (it.name.contains("c++")) 0 else 1 }
            .toList()
        if (libraries.isEmpty()) {
            stateFlow(kind).value = RealtimeVulkanRuntimeState.NotDownloaded
            return false
        }
        stateFlow(kind).value = RealtimeVulkanRuntimeState.Loading
        return try {
            libraries.forEach { library -> System.load(library.absolutePath) }
            check(RealtimeVulkanEnhancementBridge.nativeIsAvailable(kind.packageId)) {
                "${kind.displayName} JNI bridge is unavailable"
            }
            loadedFlags[kind] = true
            stateFlow(kind).value = RealtimeVulkanRuntimeState.Ready
            true
        } catch (error: Throwable) {
            loadedFlags[kind] = false
            stateFlow(kind).value = RealtimeVulkanRuntimeState.Error(
                error.message ?: "${kind.displayName} runtime load failed",
            )
            Log.e(TAG, "Failed to load ${kind.displayName} runtime", error)
            false
        }
    }

    private fun loadManifest(): JSONObject {
        var currentUrl = MANIFEST_URL
        var redirectCount = 0
        var connection: HttpURLConnection? = null
        try {
            while (true) {
                if (redirectCount >= MAX_REDIRECTS) throw IOException("Too many redirects")
                connection = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", "mytv-android-realtime-vulkan")
                }
                when (val responseCode = connection.responseCode) {
                    HttpURLConnection.HTTP_MOVED_PERM,
                    HttpURLConnection.HTTP_MOVED_TEMP,
                    HttpURLConnection.HTTP_SEE_OTHER,
                    307,
                    308,
                    -> {
                        val location = connection.getHeaderField("Location")
                            ?: throw IOException("Redirect without Location")
                        val nextUrl = URL(URL(currentUrl), location)
                        if (!nextUrl.protocol.equals("https", ignoreCase = true)) {
                            throw IOException("Insecure runtime manifest redirect")
                        }
                        currentUrl = nextUrl.toString()
                        connection.disconnect()
                        connection = null
                        redirectCount++
                    }

                    404 -> throw NotPublishedException()
                    in 200..299 -> break
                    else -> throw IOException("HTTP $responseCode: $currentUrl")
                }
            }
            val connected = connection ?: throw IOException("Unable to connect to runtime manifest")
            return connected.inputStream.bufferedReader().use { JSONObject(it.readText()) }
        } finally {
            connection?.disconnect()
        }
    }

    private fun supportedAbi(): String? = Build.SUPPORTED_ABIS.firstOrNull()

    private fun baseDir(kind: RealtimeVulkanRuntimeKind): File =
        File(File(Globals.fileDir, RUNTIME_DIR_NAME), kind.packageId)

    private fun abiDir(kind: RealtimeVulkanRuntimeKind, abi: String): File =
        File(baseDir(kind), abi)

    private fun downloadFile(urlString: String, destination: File, onProgress: (Float) -> Unit) {
        var currentUrl = urlString
        var redirectCount = 0
        var connection: HttpURLConnection? = null
        try {
            while (true) {
                if (redirectCount >= MAX_REDIRECTS) throw IOException("Too many redirects")
                connection = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", "mytv-android-realtime-vulkan")
                }
                when (val responseCode = connection.responseCode) {
                    HttpURLConnection.HTTP_MOVED_PERM,
                    HttpURLConnection.HTTP_MOVED_TEMP,
                    HttpURLConnection.HTTP_SEE_OTHER,
                    307,
                    308,
                    -> {
                        val location = connection.getHeaderField("Location")
                            ?: throw IOException("Redirect without Location")
                        val nextUrl = URL(URL(currentUrl), location)
                        if (!nextUrl.protocol.equals("https", ignoreCase = true)) {
                            throw IOException("Insecure runtime package redirect")
                        }
                        currentUrl = nextUrl.toString()
                        connection.disconnect()
                        connection = null
                        redirectCount++
                    }

                    in 200..299 -> break
                    else -> throw IOException("HTTP $responseCode: $currentUrl")
                }
            }
            val connected = connection ?: throw IOException("Unable to connect to runtime package")
            val contentLength = connected.contentLengthLong.coerceAtLeast(1L)
            connected.inputStream.use { input ->
                FileOutputStream(destination).use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    var totalRead = 0L
                    var bytesRead: Int
                    while (input.read(buffer).also { bytesRead = it } != -1) {
                        output.write(buffer, 0, bytesRead)
                        totalRead += bytesRead
                        onProgress((totalRead.toFloat() / contentLength).coerceIn(0f, 1f))
                    }
                }
            }
        } finally {
            connection?.disconnect()
        }
    }

    private fun extractTarBz2(archive: File, destination: File) {
        val canonicalDestination = destination.canonicalFile
        TarArchiveInputStream(
            BZip2CompressorInputStream(BufferedInputStream(FileInputStream(archive)))
        ).use { input ->
            var entry = input.nextTarEntry
            while (entry != null) {
                val outputFile = File(destination, entry.name).canonicalFile
                check(
                    outputFile == canonicalDestination ||
                        outputFile.path.startsWith(canonicalDestination.path + File.separator),
                ) {
                    "Runtime archive entry escapes destination: ${entry.name}"
                }
                if (entry.isDirectory) {
                    outputFile.mkdirs()
                } else {
                    outputFile.parentFile?.mkdirs()
                    FileOutputStream(outputFile).use { output ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        var bytesRead: Int
                        while (input.read(buffer).also { bytesRead = it } != -1) {
                            output.write(buffer, 0, bytesRead)
                        }
                    }
                }
                entry = input.nextTarEntry
            }
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(1 shl 16)
            var bytesRead: Int
            while (input.read(buffer).also { bytesRead = it } != -1) {
                digest.update(buffer, 0, bytesRead)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private class NotPublishedException : IOException()
}

/**
 * Native package contract. The downloaded bridge owns the implementation; Kotlin only calls it
 * after all ABI libraries have been verified and loaded.
 */
internal object RealtimeVulkanEnhancementBridge {
    external fun nativeIsAvailable(runtimeId: String): Boolean
}
