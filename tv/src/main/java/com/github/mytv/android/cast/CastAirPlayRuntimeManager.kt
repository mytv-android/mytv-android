package com.github.mytv.android.cast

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
import com.github.mytv.core.data.utils.Globals
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * AirPlay 投屏组件（libcastairplay.so，UxPlay libplay 移植）的运行时下载管理器。
 *
 * 与 PhpRuntimeManager 相同的外置下载模式，gitee release + SHA-256 校验约定照
 * RealtimeVulkanEnhancementRuntimeManager / NativeLibraryManager：按 ABI 下载裸 .so 资产
 * （libcastairplay-<abi>.so，tag cast-airplay-v<version>），校验后拷入
 * filesDir/cast-airplay/<abi>/libcastairplay.so 并写版本标记；装载由 [AirPlayNative]
 * 按 Build.SUPPORTED_ABIS 顺序探测组件目录完成。
 *
 * libcrypto 为 NDK API 24 档静态链入，要求 Android 7.0+。安装后无需自动启动：
 * CastReceiverService 下次启动（重开投屏接收开关或重启应用）即生效。
 * 版本升级时需同步更新 VERSION 与 SHA256_BY_ABI（cast-native/build.sh 结尾打印校验值）。
 */
object CastAirPlayRuntimeManager {
    private const val TAG = "CastAirPlayRuntime"

    const val VERSION = "0.1.1"

    /** libcrypto 按 NDK API 24 构建，要求 Android 7.0+ */
    private const val MIN_API = Build.VERSION_CODES.N

    /** 资产所在 release tag：0.1.1 二进制是原地上传替换 v0.1.0 的附件（gitee 附件不能换 tag），故固定指向 v0.1.0 */
    private const val RELEASE_TAG = "cast-airplay-v0.1.0"
    private const val ASSET_PREFIX = "libcastairplay"

    /** 与 AirPlayNative 的组件目录约定一致：filesDir/cast-airplay/<abi>/libcastairplay.so */
    private const val DIR_NAME = "cast-airplay"
    private const val SO_FILE_NAME = "libcastairplay.so"

    /** 由 cast-native/build.sh 输出；与 gitee mytv_lib 的 cast-airplay-v0.1.1 资产逐字节一致 */
    private val SHA256_BY_ABI = mapOf(
        "arm64-v8a" to "deea8c70d4fb818083b1aab99dc96033c4e5b54a7fb58882fbcd541bcbea2dfe",
        "armeabi-v7a" to "77729e529516e02e89e57aa4c722ca9cf3aa02b0c24c5f6298449b9fda648b6e",
        "x86" to "c1ef68b6f02e8d7235e5d34897b12326cf2ca170e047a8a4ca0d95957ec51885",
        "x86_64" to "f4d344592af729969418fe6cf043291849b112a65b6dfd91210a805f99b4a364",
    )

    sealed class State {
        data object NotDownloaded : State()
        data class Downloading(val progress: Float) : State()
        data object Verifying : State()
        data object Ready : State()
        data class Error(val message: String) : State()

        /** 设备不支持（Android 7.0 以下） */
        data object Unsupported : State()
    }

    private val managerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val _state = MutableStateFlow<State>(
        if (isDeviceSupported()) State.NotDownloaded else State.Unsupported,
    )

    val state: StateFlow<State> = _state.asStateFlow()

    fun isDeviceSupported(): Boolean = Build.VERSION.SDK_INT >= MIN_API

    fun isReady(): Boolean = _state.value is State.Ready

    private fun baseDir(): File = File(Globals.fileDir, DIR_NAME)

    private fun versionFile(): File = File(baseDir(), ".version")

    /** Build.SUPPORTED_ABIS 顺序（与 AirPlayNative 探测顺序一致）中第一个有下载资产的 ABI */
    fun abi(): String {
        for (abi in Build.SUPPORTED_ABIS.orEmpty()) {
            if (abi in SHA256_BY_ABI) return abi
        }
        error("No supported ABI: ${Build.SUPPORTED_ABIS?.joinToString()}")
    }

    fun abiDir(): File = File(baseDir(), abi())

    /** 组件是否已安装且版本匹配（installed 状态查询） */
    fun installed(): Boolean = checkStatus() is State.Ready

    fun checkStatus(): State {
        if (!isDeviceSupported()) {
            _state.value = State.Unsupported
            return State.Unsupported
        }
        val current = runCatching {
            if (!File(abiDir(), SO_FILE_NAME).exists()) return@runCatching State.NotDownloaded
            val storedVersion = versionFile().takeIf { it.exists() }?.readText()?.trim().orEmpty()
            if (storedVersion == VERSION) State.Ready else State.NotDownloaded
        }.getOrElse { State.Error(it.message ?: "Unknown error") }
        _state.value = current
        return current
    }

    /**
     * 确保组件已安装：未安装时后台下载安装（进度经 [state] 推送）。
     * [onReady] 在安装成功后回调（本就已安装时也会触发），供调用方做后续联动。
     */
    fun ensureInstalled(onReady: () -> Unit = {}) {
        managerScope.launch {
            if (ensureInstalledAndWait() is State.Ready) onReady()
        }
    }

    suspend fun ensureInstalledAndWait(force: Boolean = false): State = mutex.withLock {
        if (!isDeviceSupported()) {
            _state.value = State.Unsupported
            return@withLock State.Unsupported
        }
        try {
            val current = checkStatus()
            if (!force && current is State.Ready) return@withLock current

            val abi = abi()
            downloadAndInstall(abi)
            checkStatus()
        } catch (e: Throwable) {
            Log.e(TAG, "Failed to download cast airplay runtime: ${e.message}", e)
            runCatching { File(baseDir(), abi()).deleteRecursively() }
            val error = State.Error(e.message ?: "Unknown error")
            _state.value = error
            error
        }
    }

    suspend fun uninstall() = mutex.withLock {
        runCatching { baseDir().deleteRecursively() }
        _state.value = if (isDeviceSupported()) State.NotDownloaded else State.Unsupported
        Log.i(TAG, "Deleted cast airplay runtime")
    }

    /** 下载到临时文件 → SHA256 校验 → 拷入组件目录 → 写版本标记文件 */
    private suspend fun downloadAndInstall(abi: String) = withContext(Dispatchers.IO) {
        val expectedSha = SHA256_BY_ABI[abi]
            ?: throw IllegalStateException("No SHA256 entry for $abi")
        val url = "https://gitee.com/mytv-android/mytv_lib/releases/download/" +
            "$RELEASE_TAG/$ASSET_PREFIX-$abi.so"
        baseDir().mkdirs()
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
                    "SHA256 mismatch for cast airplay $abi: expected=$expectedSha actual=$actual",
                )
            }

            installTo(tmp, abi)
        } finally {
            tmp.delete()
        }
        versionFile().writeText(VERSION)
    }

    /** 校验通过的临时文件拷入 filesDir/cast-airplay/<abi>/libcastairplay.so（旧文件先清） */
    private fun installTo(downloaded: File, abi: String): File {
        val abiDir = File(baseDir(), abi)
        if (abiDir.exists()) abiDir.deleteRecursively()
        abiDir.mkdirs()
        val dest = File(abiDir, SO_FILE_NAME)
        FileInputStream(downloaded).use { input ->
            FileOutputStream(dest).use { output -> input.copyTo(output) }
        }
        return dest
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
