package com.github.mytv.android.php

import android.system.Os
import android.system.OsConstants
import android.util.Log
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.NativeLong
import com.sun.jna.Pointer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import com.github.mytv.android.utlis.NativeLibReadOnly
import com.github.mytv.core.data.utils.Globals
import java.io.File
import java.io.FileDescriptor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * mytv PHP 包装层的 JNA 绑定（方法名必须与 libmytv_php.so 导出符号一致，
 * 不能被 R8 重命名，见 proguard-rules.pro 的 keep 规则）。
 */
interface PhpCapi : Library {
    /** PHPRC 指向包含 php.ini 的目录；进程内只能成功一次 */
    fun mytv_php_init(iniDir: String): Int

    /** 执行一次请求；bootstrap 为服务目录下的 request.php（或自检脚本）；bodyPath 可为 null */
    fun mytv_php_run(
        bootstrapPath: String,
        method: String,
        uri: String,
        query: String?,
        bodyPath: String?,
    ): Int

    fun mytv_php_output(): Pointer?
    fun mytv_php_output_len(): NativeLong
    fun mytv_php_version(): String?
    fun mytv_php_status(): Int
    fun mytv_php_shutdown()
}

/** 单次执行结果；output 为 runner/脚本打印的原始字节（服务请求时即完整 HTTP 响应） */
data class PhpRunResult(
    val ok: Boolean,
    val output: ByteArray,
    val error: String? = null,
)

@Serializable
data class PhpRequestMeta(
    val method: String,
    val uri: String,
    val path: String,
    val query: String,
    val headers: Map<String, String> = emptyMap(),
    val serverPort: Int = 0,
    val remoteAddr: String = "127.0.0.1",
)

@Serializable
data class PhpSelfTest(
    val version: String = "",
    val sapi: String = "",
    val curl: String? = null,
    val openssl: String? = null,
    val json: Boolean = false,
    val mbstring: Boolean = false,
    val sockets: Boolean = false,
    val sqlite: Boolean = false,
    val dom: Boolean = false,
    val cacert: Boolean = false,
    val errors: List<String> = emptyList(),
)

/**
 * 进程内 PHP 解释器（embed SAPI）的唯一属主。
 *
 * 全部 PHP 执行串行化在一个专用线程上（解释器 NTS 构建、不可重入）；
 * 解释器初始化一次后常驻，服务停止只关监听端口，不做解释器回收
 * （embed 全 shutdown 后无法重新 init，重启应用才能重试）。
 */
object PhpExecutor {
    private const val TAG = "PhpExecutor"
    private const val RUNNER_ASSET = "php/mytv_runner.php"
    private const val EXEC_TIMEOUT_MS = 10 * 60 * 1000L

    private val initMutex = Mutex()
    private val ready = AtomicBoolean(false)

    /** 初始化失败后固定失败到进程结束 */
    @Volatile
    private var initError: String? = null

    @Volatile
    private var api: PhpCapi? = null

    /** 单执行线程：所有 mytv_php_run 调用都在这里排队 */
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "php-executor")
    }

    fun isReady(): Boolean = ready.get()

    suspend fun ensureReady(): Result<Unit> = initMutex.withLock {
        if (ready.get()) return@withLock Result.success(Unit)
        initError?.let { return@withLock Result.failure(IllegalStateException(it)) }
        if (!PhpRuntimeManager.isDeviceSupported()) {
            return@withLock Result.failure(IllegalStateException("PHP 服务需要 Android 7.0 及以上"))
        }
        if (PhpRuntimeManager.checkStatus() !is PhpRuntimeManager.State.Ready) {
            return@withLock Result.failure(IllegalStateException("PHP 运行环境未安装"))
        }
        val result = runCatching { withContext(Dispatchers.IO) { initLocked() } }
        if (result.isFailure) {
            initError = "PHP 运行时初始化失败（重启应用后可重试）：" +
                (result.exceptionOrNull()?.message ?: "未知错误")
            Log.e(TAG, "解释器初始化失败", result.exceptionOrNull())
        }
        result
    }

    private fun initLocked() {
        PhpRuntimeManager.ensureRuntimeDirs()
        val abiDir = PhpRuntimeManager.abiDir()
        releaseRunnerAsset()
        writePhpIni()

        val libFile = PhpRuntimeManager.nativeLibFile()
        check(libFile.exists()) { "缺少 ${libFile.name}，请重新下载 PHP 运行环境" }
        // Android 17 起 System.load/dlopen 的文件必须只读，否则 UnsatisfiedLinkError
        NativeLibReadOnly.mark(libFile)

        // TMPDIR 供 PHP 临时文件使用（upload/临时流）；HOME 不设置，与 NativePHP 一致
        Os.setenv("TMPDIR", PhpRuntimeManager.tmpDir().absolutePath, true)

        System.load(libFile.absolutePath)
        val binding = Native.load(libFile.absolutePath, PhpCapi::class.java)

        val stderrLog = File(Globals.cacheDir, "php_stderr.log")
        val savedStderr = redirectNativeStderr(stderrLog)
        try {
            val rc = binding.mytv_php_init(abiDir.absolutePath)
            if (rc != 0) {
                val detail = stderrLog.takeIf { it.exists() }?.readText()?.trim()?.takeLast(1200).orEmpty()
                throw IllegalStateException(
                    if (detail.isBlank()) "mytv_php_init 失败（无 stderr 输出）" else "PHP 初始化失败：$detail"
                )
            }
        } finally {
            restoreNativeStderr(savedStderr)
        }

        api = binding
        ready.set(true)
        Log.i(TAG, "PHP 运行时初始化完成: ${binding.mytv_php_version()} (status=${binding.mytv_php_status()})")
    }

    /** php.ini 由应用生成（路径依赖设备），HARDCODED_INI 之外的设置都从这里下发 */
    private fun writePhpIni() {
        val abiDir = PhpRuntimeManager.abiDir().absolutePath
        val cacert = PhpRuntimeManager.cacertFile().absolutePath
        val content = buildString {
            append("; mytv PHP 运行环境配置（应用自动生成，升级运行环境后会被覆盖）\n")
            append("expose_php = Off\n")
            append("display_errors = Off\n")
            append("log_errors = On\n")
            append("error_reporting = E_ALL\n")
            append("memory_limit = 256M\n")
            append("post_max_size = 16M\n")
            append("upload_max_filesize = 16M\n")
            append("default_socket_timeout = 60\n")
            append("date.timezone = Asia/Shanghai\n")
            append("allow_url_fopen = On\n")
            append("allow_url_include = Off\n")
            append("curl.cainfo = \"$cacert\"\n")
            append("openssl.cafile = \"$cacert\"\n")
            append("session.save_path = \"$abiDir/sessions\"\n")
        }
        val iniFile = PhpRuntimeManager.phpIniFile()
        if (!iniFile.exists() || iniFile.readText() != content) {
            iniFile.writeText(content)
        }
        File(abiDir, "sessions").mkdirs()
    }

    /** 释放 assets 中的 runner（与 APK 内版本绑定，内容变化时覆盖） */
    private fun releaseRunnerAsset() {
        val content = Globals.context.assets.open(RUNNER_ASSET).use { it.readBytes() }
        val target = PhpRuntimeManager.runnerFile()
        if (!target.exists() || !target.readBytes().contentEquals(content)) {
            target.parentFile?.mkdirs()
            target.writeBytes(content)
            Log.i(TAG, "已更新 runner: ${target.absolutePath}")
        }
    }

    /**
     * 服务请求入口：写 request.json / request.body 后在执行线程上跑一次请求周期。
     * [response] 即 runner 打印的原始 HTTP 响应字节，可直接回写给客户端。
     */
    fun executeRequest(
        serviceId: String,
        method: String,
        uri: String,
        query: String,
        headers: Map<String, String>,
        body: ByteArray,
        serverPort: Int,
        remoteAddr: String,
    ): PhpRunResult {
        val capi = api ?: return PhpRunResult(false, ByteArray(0), "PHP 解释器未初始化")
        val svcDir = PhpRuntimeManager.ensureServiceDir(serviceId)
        val meta = PhpRequestMeta(
            method = method,
            uri = uri,
            path = uri.substringBefore('?', uri),
            query = query,
            headers = headers,
            serverPort = serverPort,
            remoteAddr = remoteAddr,
        )
        return submitAndWait(capi) {
            PhpRuntimeManager.serviceRequestMetaFile(serviceId)
                .writeText(Globals.json.encodeToString(PhpRequestMeta.serializer(), meta))
            val bodyFile = PhpRuntimeManager.serviceRequestBodyFile(serviceId)
            bodyFile.writeBytes(body)
            ensureBootstrap(serviceId, svcDir)
            runOnExecutor(
                capi,
                PhpRuntimeManager.serviceBootstrapFile(serviceId),
                method,
                uri,
                query,
                bodyFile,
            )
        }
    }

    /** 独立执行一个 PHP 文件（自检、预检等），不做请求语义包装 */
    fun runStandalone(scriptFile: File, method: String = "GET", uri: String = "/"): PhpRunResult {
        val capi = api ?: return PhpRunResult(false, ByteArray(0), "PHP 解释器未初始化")
        return submitAndWait(capi) { runOnExecutor(capi, scriptFile, method, uri, "", null) }
    }

    suspend fun selfTest(): Result<PhpSelfTest> = withContext(Dispatchers.IO) {
        runCatching {
            ensureReady().getOrThrow()
            val scriptFile = File(PhpRuntimeManager.abiDir(), "mytv_selftest.php")
            scriptFile.writeText(SELF_TEST_SCRIPT)
            val result = runStandalone(scriptFile)
            check(result.ok) { result.error ?: "自检执行失败" }
            val text = result.output.decodeToString().trim()
            check(text.isNotEmpty()) { "自检未输出结果" }
            Globals.json.decodeFromString(PhpSelfTest.serializer(), text)
        }
    }

    private inline fun submitAndWait(capi: PhpCapi, crossinline block: () -> PhpRunResult): PhpRunResult {
        val future = executor.submit<PhpRunResult> { block() }
        return try {
            future.get(EXEC_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        } catch (e: Exception) {
            future.cancel(true)
            PhpRunResult(false, ByteArray(0), "PHP 执行超时或异常：${e.message}")
        }
    }

    private fun runOnExecutor(
        capi: PhpCapi,
        scriptFile: File,
        method: String,
        uri: String,
        query: String,
        bodyFile: File?,
    ): PhpRunResult {
        return try {
            val rc = capi.mytv_php_run(
                scriptFile.absolutePath,
                method,
                uri,
                query.ifBlank { null },
                bodyFile?.absolutePath,
            )
            if (rc != 0) {
                return PhpRunResult(false, ByteArray(0), runErrorText(rc))
            }
            val len = capi.mytv_php_output_len().toLong().coerceAtLeast(0L)
            val ptr = capi.mytv_php_output()
            val bytes = if (ptr != null && len > 0) {
                ptr.getByteArray(0, len.toInt())
            } else {
                ByteArray(0)
            }
            PhpRunResult(true, bytes)
        } catch (e: Throwable) {
            Log.e(TAG, "PHP 执行异常: ${e.message}", e)
            PhpRunResult(false, ByteArray(0), "PHP 执行异常：${e.message}")
        }
    }

    private fun runErrorText(rc: Int): String = when (rc) {
        1 -> "PHP 运行环境未初始化"
        2 -> "PHP 请求初始化失败"
        3 -> "PHP 脚本发生致命错误（详见服务日志）"
        4 -> "PHP 脚本执行失败（详见服务日志）"
        5 -> "PHP 响应超过 32MB 捕获上限"
        else -> "PHP 执行失败（code=$rc）"
    }

    private fun ensureBootstrap(serviceId: String, svcDir: File) {
        val bootstrap = PhpRuntimeManager.serviceBootstrapFile(serviceId)
        val content = buildString {
            append("<?php\n")
            append("\$GLOBALS['MYTV_SVC_DIR'] = '${escapePhp(svcDir.absolutePath)}';\n")
            append("require '${escapePhp(PhpRuntimeManager.runnerFile().absolutePath)}';\n")
        }
        if (!bootstrap.exists() || bootstrap.readText() != content) {
            bootstrap.writeText(content)
        }
    }

    private fun escapePhp(value: String): String = value.replace("\\", "\\\\").replace("'", "\\'")

    /** 把原生 fd 2 临时重定向到日志文件（同 PythonServiceManager，用于初始化失败时带回原因） */
    private fun redirectNativeStderr(logFile: File): FileDescriptor? = runCatching {
        val saved = Os.dup(FileDescriptor.err)
        val fd = Os.open(
            logFile.absolutePath,
            OsConstants.O_CREAT or OsConstants.O_TRUNC or OsConstants.O_WRONLY,
            0x180, // 0600
        )
        Os.dup2(fd, 2)
        Os.close(fd)
        saved
    }.getOrElse {
        Log.w(TAG, "redirectNativeStderr failed: ${it.message}")
        null
    }

    private fun restoreNativeStderr(saved: FileDescriptor?) {
        if (saved == null) return
        runCatching {
            Os.dup2(saved, 2)
            Os.close(saved)
        }
    }

    private val SELF_TEST_SCRIPT = """
        <?php
        ${'$'}info = [
            'version' => PHP_VERSION,
            'sapi' => PHP_SAPI,
            'curl' => function_exists('curl_version') ? (curl_version()['version'] ?? null) : null,
            'openssl' => defined('OPENSSL_VERSION_TEXT') ? OPENSSL_VERSION_TEXT : null,
            'json' => function_exists('json_encode'),
            'mbstring' => function_exists('mb_convert_encoding'),
            'sockets' => function_exists('socket_create'),
            'sqlite' => class_exists('SQLite3'),
            'dom' => class_exists('DOMDocument'),
            'cacert' => false,
            'errors' => [],
        ];
        ${'$'}cacert = ini_get('curl.cainfo');
        ${'$'}info['cacert'] = is_string(${'$'}cacert) && ${'$'}cacert !== '' && file_exists(${'$'}cacert);
        if (!${'$'}info['curl']) ${'$'}info['errors'][] = 'curl 扩展不可用';
        if (!${'$'}info['openssl']) ${'$'}info['errors'][] = 'openssl 扩展不可用';
        echo json_encode(${'$'}info, JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES);
    """.trimIndent()
}
