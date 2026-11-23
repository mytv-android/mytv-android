package com.github.mytv.android.ui.screensold.videoplayer.player

import android.os.Build
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import com.github.mytv.core.data.network.GithubMirror
import com.github.mytv.core.data.network.GithubReleaseDownloader
import com.github.mytv.core.data.utils.Globals
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * 在线实时超分模型的下载与缓存。
 *
 * 运行库由 ONNX Runtime Android AAR 提供，模型单独下载到应用私有目录，避免把模型和 APK
 * 绑定在一起。模型原是 ONNX Runtime 官方移动端超分样例的轻量模型，输入输出带有图像编解码
 * 节点，适合接入实时帧的异步、限频处理路径；微软删掉 onnxruntime-inference-examples 之后
 * 改由 mytv-lib 的 Release 托管。
 */
object RealtimeSuperResolutionModelManager {
    private const val TAG = "RealtimeSrModelManager"
    private const val MODEL_DIR_NAME = "realtime_sr_models"
    private const val MODEL_FILE_NAME = "pytorch_superresolution_with_pre_post_processing_op18.onnx"
    private const val MIN_MODEL_SIZE_BYTES = 128L * 1024L

    private const val MODEL_RELEASE_TAG = "ai-lite-sr-model-v1"
    private const val MODEL_URL =
        "https://github.com/${GithubReleaseDownloader.REPO}/releases/download/" +
            "$MODEL_RELEASE_TAG/$MODEL_FILE_NAME"

    val model = RealtimeSuperResolutionModel(
        id = "onnxruntime-pytorch-sr-op18",
        displayName = "ONNX Runtime 轻量超分",
        urls = listOf(MODEL_URL),
    )

    sealed interface State {
        data object NotDownloaded : State
        data class Downloading(val progress: Float) : State
        data object Ready : State
        data class Error(val message: String) : State
    }

    private val modelScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val downloadLock = Any()
    private val cachedModelFile: File
        get() = File(File(Globals.fileDir, MODEL_DIR_NAME), MODEL_FILE_NAME)

    private val _state = MutableStateFlow<State>(State.NotDownloaded)

    val state: StateFlow<State> = _state.asStateFlow()

    fun isDownloaded(): Boolean = cachedModelFile.isFile &&
        cachedModelFile.length() >= MIN_MODEL_SIZE_BYTES

    /** 同步磁盘状态，供设置页在进入时恢复模型组件状态。 */
    fun checkStatus(): State {
        if (_state.value !is State.Downloading) {
            _state.value = if (isDownloaded()) State.Ready else State.NotDownloaded
        }
        return _state.value
    }

    fun getModelFile(): File? = cachedModelFile.takeIf { isDownloaded() }

    /** 供设置页或其他入口主动开始下载，重复调用共享同一把下载锁。 */
    fun download() {
        modelScope.launch {
            try {
                ensureDownloadedBlocking()
            } catch (error: Throwable) {
                Log.e(TAG, "Failed to download ${model.displayName}: ${error.message}", error)
                _state.value = State.Error(error.message ?: "Model download failed")
            }
        }
    }

    /** 在实时推理工作线程中调用，避免阻塞播放器和 GL 线程。 */
    fun ensureDownloadedBlocking(): File = synchronized(downloadLock) {
        if (isDownloaded()) {
            _state.value = State.Ready
            return@synchronized cachedModelFile
        }

        val parent = cachedModelFile.parentFile ?: error("Unable to create realtime model directory")
        parent.mkdirs()
        var lastError: Throwable? = null
        // 模型放在 GitHub Release 上，按镜像线路顺序逐个试，直连兜底。
        // 之前这里是 listOf(prefix) + model.urls，第一项只是个前缀不是完整地址，
        // 下载必然失败，等于后面的地址全都走了直连、镜像白配。
        val candidateUrls = model.urls.flatMap { target ->
            GithubMirror.candidates(target, GithubMirror.selected()).mapNotNull { it.urlFor(target) }
        }
        for (url in candidateUrls) {
            val temporaryFile = File(parent, "$MODEL_FILE_NAME.tmp")
            try {
                _state.value = State.Downloading(0f)
                downloadFile(url, temporaryFile) { progress ->
                    _state.value = State.Downloading(progress)
                }
                if (temporaryFile.length() < MIN_MODEL_SIZE_BYTES) {
                    throw IOException("Downloaded model is too small: ${temporaryFile.length()} bytes")
                }
                if (cachedModelFile.exists() && !cachedModelFile.delete()) {
                    throw IOException("Unable to replace cached realtime model")
                }
                if (!temporaryFile.renameTo(cachedModelFile)) {
                    temporaryFile.copyTo(cachedModelFile, overwrite = true)
                    temporaryFile.delete()
                }
                _state.value = State.Ready
                return@synchronized cachedModelFile
            } catch (error: Throwable) {
                lastError = error
                temporaryFile.delete()
                Log.w(TAG, "Realtime model endpoint failed: $url", error)
            }
        }

        val failure = lastError ?: IOException("No realtime model endpoint available")
        _state.value = State.Error(failure.message ?: "Model download failed")
        throw failure
    }

    fun delete() = synchronized(downloadLock) {
        cachedModelFile.delete()
        cachedModelFile.parentFile?.let { parent ->
            File(parent, "$MODEL_FILE_NAME.tmp").delete()
        }
        _state.value = State.NotDownloaded
    }

    private fun downloadFile(urlString: String, destination: File, onProgress: (Float) -> Unit) {
        var currentUrl = urlString
        var redirectCount = 0
        var connection: HttpURLConnection? = null
        try {
            while (true) {
                if (redirectCount >= MAX_REDIRECTS) {
                    throw IOException("Too many redirects: $currentUrl")
                }
                connection = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", "mytv-android-realtime-sr")
                }
                when (val responseCode = connection.responseCode) {
                    HttpURLConnection.HTTP_MOVED_PERM,
                    HttpURLConnection.HTTP_MOVED_TEMP,
                    HttpURLConnection.HTTP_SEE_OTHER,
                    HTTP_TEMPORARY_REDIRECT,
                    HTTP_PERMANENT_REDIRECT,
                    -> {
                        val location = connection.getHeaderField("Location")
                            ?: throw IOException("Redirect without Location: $responseCode")
                        val nextUrl = URL(URL(currentUrl), location)
                        if (!nextUrl.protocol.equals("https", ignoreCase = true)) {
                            throw IOException("Insecure realtime model redirect: $nextUrl")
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

            val connected = connection ?: throw IOException("Too many redirects: $currentUrl")
            val contentLength = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                connected.contentLengthLong
            } else {
                connected.contentLength.toLong()
            }.coerceAtLeast(1L)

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

    data class RealtimeSuperResolutionModel(
        val id: String,
        val displayName: String,
        val urls: List<String>,
    )

    private const val CONNECT_TIMEOUT_MS = 30_000
    private const val READ_TIMEOUT_MS = 120_000
    private const val MAX_REDIRECTS = 5
    private const val HTTP_TEMPORARY_REDIRECT = 307
    private const val HTTP_PERMANENT_REDIRECT = 308
}
