package com.github.mytv.android.python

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
 * Python 运行时（CPython 3.11 + 标准库 + CA 证书）组件。
 *
 * 与 VLC/sherpa 等原生组件相同的外置下载模式：按 ABI 从 gitee release 下载 tar.bz2，
 * 解压到 filesDir/python_runtime/<abi>/，由 PythonServiceManager 通过 System.load + JNA
 * 在应用进程内加载运行。运行包装包脚本：pack_python_runtime.py。
 * 版本升级时需同步更新 VERSION 与 SHA256_BY_ABI（脚本会打印新的校验值）。
 */
object PythonRuntimeManager {
    private const val TAG = "PythonRuntimeManager"

    const val VERSION = "3.11.14"

    /** Chaquopy 预编译的 CPython 要求 Android 7.0+ */
    private const val MIN_API = Build.VERSION_CODES.N

    private const val URL_PREFIX = "python-runtime"
    private const val RELEASE_TAG = "python-runtime-v$VERSION"
    private const val DIR_NAME = "python_runtime"

    private val SHA256_BY_ABI = mapOf(
        "arm64-v8a" to "080231e3d06693089b1296696cee7f7a6309b8ef7f38f061e14afb63bce09e8f",
        "armeabi-v7a" to "713527b15c8c7e50c983e0dc626ae126cf35b92bc7e3f63a97dab8f5c6a728a9",
        "x86" to "2fb197350cc49dec7a8d48dafad93fb6bc872d557918c66eba321e4696c4a17d",
        "x86_64" to "ba51aae387989b2703d59d3ab884efa00af23059224316856eda523da7432a23",
    )

    private val REQUIRED_FILES = listOf(
        "lib/libpython3.11.so",
        "lib/libssl_python.so",
        "lib/libcrypto_python.so",
        "lib/libsqlite3_python.so",
        "lib/python3.11/os.py",
        "lib/python3.11/lib-dynload/_socket.cpython-311.so",
        "cacert.pem",
    )

    /**
     * 需要 System.load 的依赖库，顺序即依赖顺序（_ssl 依赖 libssl_python/libcrypto_python）。
     * libpython3.11.so 不在此列：它由 SONAME 垫片的 NEEDED 带入（见 PythonServiceManager
     * 的 prepareSonameShim），扩展模块才能按 SONAME 解析依赖。
     */
    val SO_FILES = listOf(
        "lib/libcrypto_python.so",
        "lib/libssl_python.so",
        "lib/libsqlite3_python.so",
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

    /** 已安装运行时的 ABI 目录（PYTHONHOME） */
    fun abiDir(): File = File(baseDir(), abi())

    /** 用户/脚本可放入纯 Python 包的目录（运行时追加到 sys.path 末尾） */
    fun sitePackagesDir(): File = File(baseDir(), "site-packages")

    /** 服务脚本与日志目录，独立于运行时可单独保留 */
    fun servicesDir(): File = File(Globals.fileDir, "python_services")

    fun tmpDir(): File = File(Globals.cacheDir, "python_tmp")

    fun cacertFile(): File = File(abiDir(), "cacert.pem")

    fun serviceDir(serviceId: String): File = File(servicesDir(), serviceId)

    fun serviceScriptFile(serviceId: String): File = File(serviceDir(serviceId), "service.py")

    fun serviceLogFile(serviceId: String): File = File(serviceDir(serviceId), "service.log")

    fun serviceStateFile(serviceId: String): File = File(serviceDir(serviceId), "state.json")

    /** 服务数据目录（脚本 cwd），不受运行时删除影响 */
    fun ensureServiceDir(serviceId: String): File =
        serviceDir(serviceId).apply { mkdirs() }

    fun ensureRuntimeDirs() {
        baseDir().mkdirs()
        sitePackagesDir().mkdirs()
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
            Log.e(TAG, "Failed to download python runtime: ${e.message}", e)
            runCatching { File(baseDir(), abi()).deleteRecursively() }
            val error = State.Error(e.message ?: "Unknown error")
            _state.value = error
            error
        }
    }

    suspend fun delete() = mutex.withLock {
        runCatching { baseDir().deleteRecursively() }
        _state.value = if (isDeviceSupported()) State.NotDownloaded else State.Unsupported
        Log.i(TAG, "Deleted python runtime")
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
                    "SHA256 mismatch for python runtime $abi: expected=$expectedSha actual=$actual"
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
