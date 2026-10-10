package com.github.mytv.android.php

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
import com.github.mytv.core.data.utils.Globals
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * PHP 运行时（PHP 8.4 进程内 embed + 静态依赖）组件。
 *
 * 与 Python 运行时相同的外置下载模式：按 ABI 从 gitee release 下载 tar.bz2，解压到
 * filesDir/php_runtime/<abi>/，由 PhpExecutor 通过 System.load + JNA 在应用进程内加载。
 * 运行包由 CI 交叉编译（.github/workflows/build-php-runtime.yml）后用 pack_php_runtime.py 打包。
 * 版本升级时需同步更新 VERSION 与 SHA256_BY_ABI（pack 脚本会打印新的校验值）。
 */
object PhpRuntimeManager {
    private const val TAG = "PhpRuntimeManager"

    const val VERSION = "8.4.26"

    /** libmytv_php.so 由 NDK API 24 交叉编译，要求 Android 7.0+ */
    private const val MIN_API = Build.VERSION_CODES.N

    private const val URL_PREFIX = "php-runtime"
    private const val RELEASE_TAG = "php-runtime-v$VERSION"
    private const val DIR_NAME = "php_runtime"

    /** 由 pack_php_runtime.py 输出；与 gitee mytv_lib 的 php-runtime-v8.4.26 包逐字节一致 */
    private val SHA256_BY_ABI = mapOf(
        "arm64-v8a" to "7f0c57c721d7af55fbf1ec21c724a6320687922ef4d3b9d343faa6d877badef0",
        "armeabi-v7a" to "40671fd879d1f1e4767e677cc964a39f1d852454f99849e7a829348d9e7055f3",
        "x86" to "3598b0371fc591ed7ca085bf97f847cd01ad42db77f145d265db3c1afc70668f",
        "x86_64" to "80ebfa6b6326d16ae1e0c893055fe4e51a09152f88e96ad04422483a08a23f66",
    )

    private val REQUIRED_FILES = listOf(
        "lib/libmytv_php.so",
        "cacert.pem",
    )

    sealed class State {
        data object NotDownloaded : State()
        data class Downloading(val progress: Float) : State()
        data object Verifying : State()
        data object Extracting : State()
        data object Ready : State()
        data class Error(val message: String) : State()

        /** 设备不支持（Android 7.0 以下） */
        data object Unsupported : State()
    }

    private val managerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val _state = MutableStateFlow<State>(
        if (isDeviceSupported()) State.NotDownloaded else State.Unsupported
    )

    val state: StateFlow<State> = _state.asStateFlow()

    fun isDeviceSupported(): Boolean = Build.VERSION.SDK_INT >= MIN_API

    fun isReady(): Boolean = _state.value is State.Ready

    private fun baseDir(): File = File(Globals.fileDir, DIR_NAME)

    private fun versionFile(): File = File(baseDir(), ".version")

    fun abi(): String {
        for (abi in Build.SUPPORTED_ABIS.orEmpty()) {
            if (abi in SHA256_BY_ABI) return abi
        }
        error("No supported ABI: ${Build.SUPPORTED_ABIS?.joinToString()}")
    }

    /** 已安装运行时的 ABI 目录（PHPRC / 库所在目录） */
    fun abiDir(): File = File(baseDir(), abi())

    /** libmytv_php.so 路径 */
    fun nativeLibFile(): File = File(abiDir(), "lib/libmytv_php.so")

    /** 应用生成的 php.ini（PHPRC 指向该目录） */
    fun phpIniFile(): File = File(abiDir(), "php.ini")

    /** 应用释放的每请求入口（与 APK 内 assets/php/mytv_runner.php 保持同步） */
    fun runnerFile(): File = File(abiDir(), "mytv_runner.php")

    fun cacertFile(): File = File(abiDir(), "cacert.pem")

    /** PHP 服务脚本与日志目录，独立于运行时可单独保留 */
    fun servicesDir(): File = File(Globals.fileDir, "php_services")

    fun tmpDir(): File = File(Globals.cacheDir, "php_tmp")

    fun serviceDir(serviceId: String): File = File(servicesDir(), serviceId)

    fun serviceScriptFile(serviceId: String): File = File(serviceDir(serviceId), "service.php")

    /** 每服务 bootstrap：定义 MYTV_SVC_DIR 后 require runner */
    fun serviceBootstrapFile(serviceId: String): File = File(serviceDir(serviceId), "request.php")

    fun serviceRequestMetaFile(serviceId: String): File = File(serviceDir(serviceId), "request.json")

    fun serviceRequestBodyFile(serviceId: String): File = File(serviceDir(serviceId), "request.body")

    fun serviceLogFile(serviceId: String): File = File(serviceDir(serviceId), "service.log")

    fun serviceStateFile(serviceId: String): File = File(serviceDir(serviceId), "state.json")

    /** 服务数据目录（脚本 cwd），不受运行时删除影响 */
    fun ensureServiceDir(serviceId: String): File =
        serviceDir(serviceId).apply { mkdirs() }

    fun ensureRuntimeDirs() {
        baseDir().mkdirs()
        servicesDir().mkdirs()
        tmpDir().mkdirs()
    }

    fun checkStatus(): State {
        if (!isDeviceSupported()) {
            _state.value = State.Unsupported
            return State.Unsupported
        }
        val current = runCatching {
            val abiDir = abiDir()
            val allExist = REQUIRED_FILES.all { File(abiDir, it).exists() }
            if (!allExist) return@runCatching State.NotDownloaded
            val storedVersion = versionFile().takeIf { it.exists() }?.readText()?.trim().orEmpty()
            if (storedVersion == VERSION) State.Ready else State.NotDownloaded
        }.getOrElse { State.Error(it.message ?: "Unknown error") }
        _state.value = current
        return current
    }

    /**
     * 下载运行环境。[onReady] 在安装成功后回调（本就已安装时也会触发），
     * 用于补拉起启动时因运行环境缺失而跳过的启用服务。
     */
    fun download(onReady: () -> Unit = {}) {
        managerScope.launch {
            if (downloadAndWait(force = true) is State.Ready) onReady()
        }
    }

    suspend fun downloadAndWait(force: Boolean = false): State = mutex.withLock {
        if (!isDeviceSupported()) {
            _state.value = State.Unsupported
            return@withLock State.Unsupported
        }
        try {
            val current = checkStatus()
            if (!force && current is State.Ready) return@withLock current

            val abi = abi()
            val abiDir = File(baseDir(), abi)
            if (abiDir.exists()) abiDir.deleteRecursively()
            downloadAndExtract(abi, abiDir)
            ensureRuntimeDirs()
            checkStatus()
        } catch (e: Throwable) {
            Log.e(TAG, "Failed to download php runtime: ${e.message}", e)
            runCatching { File(baseDir(), abi()).deleteRecursively() }
            val error = State.Error(e.message ?: "Unknown error")
            _state.value = error
            error
        }
    }

    suspend fun delete() = mutex.withLock {
        runCatching { baseDir().deleteRecursively() }
        _state.value = if (isDeviceSupported()) State.NotDownloaded else State.Unsupported
        Log.i(TAG, "Deleted php runtime")
    }

    private suspend fun downloadAndExtract(abi: String, abiDir: File) = withContext(Dispatchers.IO) {
        baseDir().mkdirs()
        val url = "https://gitee.com/mytv-android/mytv_lib/releases/download/" +
            "$RELEASE_TAG/$URL_PREFIX-$VERSION-$abi.tar.bz2"
        val expectedSha = SHA256_BY_ABI[abi]
            ?: throw IllegalStateException("No SHA256 entry for $abi")
        val tmp = File(baseDir(), "$abi-$VERSION.download")
        try {
            _state.value = State.Downloading(0f)
            downloadFile(url, tmp) { progress ->
                _state.value = State.Downloading(progress)
            }

            _state.value = State.Verifying
            val actual = sha256(tmp)
            if (!actual.equals(expectedSha, ignoreCase = true)) {
                throw IllegalStateException(
                    "SHA256 mismatch for php runtime $abi: expected=$expectedSha actual=$actual"
                )
            }

            _state.value = State.Extracting
            extractTarBz2(tmp, baseDir())
        } finally {
            tmp.delete()
        }
        versionFile().writeText(VERSION)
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
        connection ?: throw IOException("Failed to establish connection")

        val finalCode = connection.responseCode
        if (finalCode !in 200..299) {
            connection.disconnect()
            throw IOException("HTTP $finalCode: $currentUrl")
        }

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
        val canonicalDestination = destDir.canonicalFile
        TarArchiveInputStream(
            BZip2CompressorInputStream(BufferedInputStream(FileInputStream(archive)))
        ).use { tis ->
            var entry = tis.nextTarEntry
            while (entry != null) {
                val outputFile = File(destDir, entry.name).canonicalFile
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
