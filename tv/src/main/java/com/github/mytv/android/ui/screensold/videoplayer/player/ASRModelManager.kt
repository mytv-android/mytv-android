package com.github.mytv.android.ui.screensold.videoplayer.player

import android.os.Build
import android.util.Log
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import com.github.mytv.core.data.utils.Globals
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * ASR 模型下载与存储管理
 *
 * 模型文件存储在 {fileDir}/asr_models/ 目录下。
 * 每个 tar.bz2 包解压后产生一个模型目录。
 */
object ASRModelManager {

    private const val TAG = "ASRModelManager"
    private const val ASR_DIR = "asr_models"

    /** GitHub 下载代理前缀，检测到中国大陆环境时自动使用 */
    private const val GH_PROXY_PREFIX = "https://ghfast.top/"

    private val modelsDir: File
        get() = File(Globals.fileDir, ASR_DIR)

    /** 缓存中国大陆检测结果，null 表示未检测 */
    private var isChineseMainland: Boolean? = null

    sealed class DownloadState {
        data object Idle : DownloadState()
        data class Downloading(val progress: Float, val modelId: String) : DownloadState()
        data class Extracting(val modelId: String) : DownloadState()
        data class Done(val modelId: String) : DownloadState()
        data class Error(val modelId: String, val message: String) : DownloadState()
    }

    private val _downloadState = MutableStateFlow<DownloadState>(DownloadState.Idle)
    val downloadState: StateFlow<DownloadState> = _downloadState

    /** 检查模型是否已下载到本地 */
    fun isModelDownloaded(model: ASRModel): Boolean {
        // 云端引擎无需下载模型文件，视为始终可用
        if (model.isCloud) return true
        return File(modelsDir, model.modelDir).exists()
    }

    /** 获取模型的本地目录，未下载返回 null */
    fun getModelDir(model: ASRModel): File? {
        val dir = File(modelsDir, model.modelDir)
        return if (dir.exists()) dir else null
    }

    /** 获取一个已下载的流式模型，优先匹配当前模型语言。 */
    fun findDownloadedStreamingModel(preferredLanguage: String? = null): ASRModel? {
        // 跳过云端模型：自动流式兜底不能把付费云端引擎静默顶替本地模型
        val streamingModels = ASRModels.available.filter {
            it.isStreaming && !it.isCloud && isModelDownloaded(it)
        }
        if (streamingModels.isEmpty()) return null
        if (preferredLanguage.isNullOrBlank()) return streamingModels.first()
        return streamingModels.firstOrNull { it.language == preferredLanguage } ?: streamingModels.first()
    }

    /** 获取已下载模型的大小 */
    fun getModelSize(model: ASRModel): Long {
        val dir = File(modelsDir, model.modelDir)
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    /** 删除已下载的模型 */
    suspend fun deleteModel(
        model: ASRModel,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    ): Boolean = withContext(ioDispatcher) {
        File(modelsDir, model.modelDir).deleteRecursively()
    }

    /**
     * 下载并解压模型
     *
     * 下载 tar.bz2 到临时文件，然后解压到 modelsDir。
     * 通过 downloadState StateFlow 报告进度。
     */
    suspend fun downloadModel(model: ASRModel) = withContext(Dispatchers.IO) {
        if (isModelDownloaded(model)) {
            _downloadState.value = DownloadState.Done(model.id)
            return@withContext
        }

        modelsDir.mkdirs()
        val tmpFile = File(modelsDir, "${model.id}.tar.bz2")

        try {
            _downloadState.value = DownloadState.Downloading(0f, model.id)
            val url = proxiedUrl(model.downloadUrl)
            downloadFile(url, tmpFile) { progress ->
                _downloadState.value = DownloadState.Downloading(progress, model.id)
            }

            _downloadState.value = DownloadState.Extracting(model.id)
            extractTarBz2(tmpFile, modelsDir)

            tmpFile.delete()
            _downloadState.value = DownloadState.Done(model.id)
            Log.i(TAG, "Model ${model.id} downloaded and extracted successfully")
        } catch (e: Exception) {
            tmpFile.delete()
            Log.e(TAG, "Failed to download model ${model.id}: ${e.message}", e)
            _downloadState.value = DownloadState.Error(model.id, e.message ?: "Unknown error")
        }
    }

    /**
     * 对 GitHub URL 施加代理（仅中国大陆环境）。
     * 非 GitHub 链接（如 Gitee）原样返回。
     */
    private fun proxiedUrl(url: String): String {
        if (!url.startsWith("https://github.com/")) return url
        if (checkChineseMainland()) {
            Log.i(TAG, "Using GitHub proxy for: $url")
            return GH_PROXY_PREFIX + url
        }
        return url
    }

    /**
     * 检测当前是否在中国大陆环境。
     * 通过 Locale 判断，缓存结果避免重复计算。
     */
    private fun checkChineseMainland(): Boolean {
        isChineseMainland?.let { return it }
        val locale = Locale.getDefault()
        val result = locale.country == "CN"
        isChineseMainland = result
        Log.i(TAG, "Chinese mainland detected: $result (locale=${locale.country})")
        return result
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
                val buffer = ByteArray(8192)
                var totalRead = 0L
                var bytesRead: Int
                while (input.read(buffer).also { bytesRead = it } != -1) {
                    output.write(buffer, 0, bytesRead)
                    totalRead += bytesRead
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
                        val buffer = ByteArray(8192)
                        var len: Int
                        while (tis.read(buffer).also { len = it } != -1) {
                            fos.write(buffer, 0, len)
                        }
                    }
                }
                entry = tis.nextTarEntry
            }
        }
    }
}
