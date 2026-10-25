package com.github.mytv.android.python

import android.system.Os
import android.system.OsConstants
import android.util.Log
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import com.github.mytv.core.data.network.DownloadProxy
import com.github.mytv.core.data.utils.Globals
import java.io.BufferedInputStream
import java.io.File
import java.io.FileDescriptor
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipInputStream
import kotlin.concurrent.thread

/**
 * CPython C API 的最小绑定（JNA）。
 *
 * 方法名必须与 CPython 导出符号完全一致（JNA 按名字 dlsym），因此不能按 Kotlin
 * 命名规范改成小驼峰，也不能被 R8 重命名（见 proguard-rules.pro 的 keep 规则）。
 */
interface PythonCapi : Library {
    fun Py_InitializeEx(initsigs: Int)
    fun PyEval_SaveThread(): Pointer?
    fun PyGILState_Ensure(): Int
    fun PyGILState_Release(gstate: Int)
    fun PyRun_SimpleString(code: String): Int
    fun Py_GetVersion(): String?
}

/**
 * Python 服务管理：在应用进程内（主进程）加载 CPython 并运行用户脚本。
 *
 * 解释器全局唯一、初始化后不再销毁；每个服务一个 Java 线程，进入 Python 前用
 * PyGILState_Ensure 获取 GIL。脚本侧配合 assets/python/mytv_service.py（安装到
 * site-packages）：日志分流、socketserver 注册/停止、就绪状态落盘到 state.json。
 *
 * 注意：解释器与宿主进程共享生命周期，脚本段错误会连带杀死应用；脚本无法被强杀，
 * 停止依赖脚本使用 socketserver（见 mytv_service.stop_service）。
 */
object PythonServiceManager {
    private const val TAG = "PythonServiceManager"
    private const val BOOTSTRAP_ASSET = "python/mytv_service.py"
    private const val MAX_FETCH_BYTES = 4 * 1024 * 1024

    /** 随 APK 下发的第三方包（wheel，放 assets 内） */
    private const val BUNDLED_WHEELS_ASSET_DIR = "python/wheels"

    /** site-packages 内的解包标记：内容为已安装 wheel 文件名清单，清单变化时才重新解包 */
    private const val BUNDLED_WHEELS_MARKER = ".bundled-wheels"

    /** 运行哨兵残留窗口：窗口期内首次异常死亡放行一次，连续第二次才按崩溃循环跳过自动启动 */
    private const val CRASH_SENTINEL_WINDOW_MS = 5 * 60 * 1000L

    /** 运行哨兵文件名（各服务的运行目录下） */
    private const val RUNNING_LOCK_FILE_NAME = "running.lock"

    /** 脚本自动更新检查间隔（每个服务的到期判断基于其自身的更新频率） */
    private const val AUTO_REFRESH_TICK_MS = 30 * 60 * 1000L

    /** 脚本自行退出后自动重启的冷却时间 */
    private const val AUTO_RESTART_COOLDOWN_MS = 10 * 1000L

    sealed class ServiceState {
        data object Stopped : ServiceState()
        data object Starting : ServiceState()
        data class Running(val ready: Boolean, val address: String?) : ServiceState()
        data object Stopping : ServiceState()
        data class Error(val message: String) : ServiceState()
    }

    @Serializable
    data class RuntimeInfo(
        val supported: Boolean,
        val state: String,
        val version: String,
        val abi: String,
        val error: String? = null,
        val progress: Float? = null,
    )

    @Serializable
    data class ServiceInfo(
        val id: String,
        val name: String,
        val enabled: Boolean,
        val port: Int,
        val lanShare: Boolean,
        val state: String,
        val ready: Boolean,
        val scriptExists: Boolean,
        val codeSource: Int,
        val codeUrl: String,
        val httpUserAgent: String,
        val httpProxy: String,
        val refreshIntervalHours: Int,
        val extraArgs: String,
        val envVars: String,
        val autoRestart: Boolean,
        val lastFetchedAt: Long,
        val localUrl: String,
        val lanUrl: String,
        val language: String = PythonService.LANGUAGE_PYTHON,
        val error: String? = null,
    )

    @Serializable
    data class Status(
        val runtime: RuntimeInfo,
        val services: List<ServiceInfo>,
    )

    private val managerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val initMutex = Mutex()
    private val interpreterReady = AtomicBoolean(false)

    /** 解释器初始化失败后固定失败到进程结束（Py_InitializeEx 对已初始化的解释器无效） */
    @Volatile
    private var initError: String? = null

    @Volatile
    private var api: PythonCapi? = null

    @Volatile
    @Suppress("unused")
    private var mainThreadState: Pointer? = null

    private val threads = ConcurrentHashMap<String, Thread>()
    private val _states = MutableStateFlow<Map<String, ServiceState>>(emptyMap())
    private val autoRefreshStarted = AtomicBoolean(false)

    /** 主动停止请求标记：线程退出时据此区分“用户/系统要求停止”与“脚本自行退出” */
    private val stopRequested = ConcurrentHashMap.newKeySet<String>()
    private val lastStarted = ConcurrentHashMap<String, PythonService>()
    private val startedAtMs = ConcurrentHashMap<String, Long>()
    private val quickExitCounts = ConcurrentHashMap<String, Int>()

    /** 窗口期内首次异常死亡放行一次：由下次 markRunningLock 把 strike 计数写进哨兵 */
    private val pendingCrashStrikes = ConcurrentHashMap<String, Int>()

    val states: StateFlow<Map<String, ServiceState>> = _states.asStateFlow()

    private fun setState(id: String, state: ServiceState) {
        _states.update { it + (id to state) }
    }

    private fun escapePyString(value: String): String =
        value.replace("\\", "\\\\").replace("'", "\\'")

    /**
     * 初始化解释器（幂等）。需在主进程调用。
     *
     * 顺序关键：设置 PYTHONHOME 等环境变量（路径探测只在初始化时读取一次）→ 按依赖顺序
     * System.load 原生库 → 加载 SONAME 垫片（把 libpython 带进来）→ JNA 绑定 → Py_InitializeEx
     * → 执行引导模块 → PyEval_SaveThread 释放主线程的 GIL（此后其他线程才能通过
     * PyGILState_Ensure 进入 Python）。
     *
     * 解释器每个进程只能初始化一次：失败后本进程内固定失败（Py_InitializeEx 对已初始化的
     * 解释器不再生效），重启应用才能重试。
     */
    suspend fun ensureInterpreter(): Result<Unit> = initMutex.withLock {
        if (interpreterReady.get()) return@withLock Result.success(Unit)
        initError?.let { return@withLock Result.failure(IllegalStateException(it)) }
        if (!PythonRuntimeManager.isDeviceSupported()) {
            return@withLock Result.failure(IllegalStateException("Python 服务需要 Android 7.0 及以上"))
        }
        if (PythonRuntimeManager.checkStatus() !is PythonRuntimeManager.State.Ready) {
            return@withLock Result.failure(IllegalStateException("Python 运行环境未安装"))
        }
        val result = runCatching { withContext(Dispatchers.IO) { initInterpreterLocked() } }
        if (result.isFailure) {
            initError = "Python 运行时初始化失败（重启应用后可重试）：" +
                (result.exceptionOrNull()?.message ?: "未知错误")
            Log.e(TAG, "解释器初始化失败", result.exceptionOrNull())
        }
        result
    }

    private fun initInterpreterLocked() {
        PythonRuntimeManager.ensureRuntimeDirs()
        val abiDir = PythonRuntimeManager.abiDir()
        installBootstrapAsset()
        installBundledPackages()

        // PYTHONHOME 决定标准库搜索路径（初始化时读取一次）；HOME/TMPDIR 由 Python 代码在
        // 运行时读取（os.path.expanduser / tempfile）；CA 证书以引导模块的
        // set_default_verify_paths 补丁为主，SSL_CERT_FILE 只是兜底。
        Os.setenv("PYTHONHOME", abiDir.absolutePath, true)
        Os.setenv("HOME", Globals.fileDir.absolutePath, true)
        Os.setenv("TMPDIR", PythonRuntimeManager.tmpDir().absolutePath, true)
        Os.setenv("SSL_CERT_FILE", PythonRuntimeManager.cacertFile().absolutePath, true)

        for (so in PythonRuntimeManager.SO_FILES) {
            System.load(File(abiDir, so).absolutePath)
        }

        // 垫片先加载：把真正的 libpython 通过 NEEDED 带进本进程，供扩展模块按 SONAME 命中
        System.load(prepareSonameShim(abiDir).absolutePath)

        val libPython = File(abiDir, "lib/libpython3.11.so").absolutePath
        val binding = runCatching {
            Native.load(libPython, PythonCapi::class.java)
        }.getOrElse {
            // 个别 ROM 对按绝对路径 dlopen 有限制；退化为按名字加载
            Log.w(TAG, "Native.load($libPython) failed: ${it.message}, retry by name")
            Native.load("libpython3.11.so", PythonCapi::class.java)
        }

        val stderrLog = File(Globals.cacheDir, "python_stderr.log")
        val savedStderr = redirectNativeStderr(stderrLog)
        var initialized = false
        var configured = false
        try {
            binding.Py_InitializeEx(0)
            initialized = true

            // site-packages 追加在 sys.path 末尾（不并入 PYTHONHOME：用户包必须排在标准库之后）
            val configureCode = buildString {
                append("import sys; sys.path.append(r'${escapePyString(PythonRuntimeManager.sitePackagesDir().absolutePath)}'); ")
                append("import mytv_service; mytv_service.configure(")
                append("r'${escapePyString(PythonRuntimeManager.servicesDir().absolutePath)}', ")
                append("r'${escapePyString(PythonRuntimeManager.cacertFile().absolutePath)}', ")
                append("r'${escapePyString(PythonRuntimeManager.sitePackagesDir().absolutePath)}')")
            }
            if (binding.PyRun_SimpleString(configureCode) != 0) {
                val detail = stderrLog.takeIf { it.exists() }?.readText()?.trim()?.takeLast(1200).orEmpty()
                Log.e(TAG, "Python 初始化脚本执行失败: ${detail.ifBlank { "(no stderr output)" }}")
                throw IllegalStateException(
                    if (detail.isBlank()) "Python 初始化脚本执行失败（无 stderr 输出）" else "Python 初始化失败：$detail"
                )
            }
            mainThreadState = binding.PyEval_SaveThread()
            configured = true
        } finally {
            restoreNativeStderr(savedStderr)
            if (initialized && !configured) {
                // 初始化失败也要释放主线程的 GIL，否则后续线程 PyGILState_Ensure 会永久等待
                runCatching { binding.PyEval_SaveThread() }
            }
        }

        api = binding
        interpreterReady.set(true)
        Log.i(TAG, "Python 运行时初始化完成: ${binding.Py_GetVersion()}")
    }

    /**
     * 把原生 fd 2 临时重定向到日志文件。
     * 解释器初始化阶段的 Python 错误输出默认写入 /dev/null（Android 应用进程的 stderr 不接
     * logcat），重定向后才能在初始化失败时把真实原因带回给面板与日志。
     */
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

    /**
     * 准备并返回 SONAME 垫片（见 build_python_shim.py）。
     *
     * Chaquopy 的 libpython3.11.so 没有 DT_SONAME 又不在 APK 的 lib 目录，bionic 无法把
     * lib-dynload 扩展模块的 DT_NEEDED("libpython3.11.so") 解析到它（实测 dlopen 失败）。
     * 垫片（assets/python/shim-<abi>.so，链接器生成）SONAME 正是该名字，NEEDED 指向真正的
     * libpython；这里只需把 NEEDED 里的占位路径等长改写为运行时真实路径（不改动任何 ELF
     * 布局）。加载后扩展模块按 SONAME 命中垫片，Python C API 符号沿依赖闭包解析。
     */
    private fun prepareSonameShim(abiDir: File): File {
        val assetName = "python/shim-${PythonRuntimeManager.abi()}.so"
        val template = Globals.context.assets.open(assetName).use { it.readBytes() }

        val marker = "MYTV_PY_SHIM/".toByteArray(Charsets.US_ASCII)
        val start = template.indexOfBytes(marker)
        require(start >= 0) { "垫片缺少占位标记：$assetName" }
        val end = template.indexOfBytes(byteArrayOf(0), start)
        require(end > start) { "垫片占位路径未终止：$assetName" }

        val realPath = File(abiDir, "lib/libpython3.11.so").absolutePath
        val realBytes = realPath.toByteArray(Charsets.UTF_8)
        require(realBytes.size <= end - start) {
            "运行时路径过长（${realBytes.size} > ${end - start}），无法写入垫片"
        }

        val patched = template.copyOf()
        System.arraycopy(realBytes, 0, patched, start, realBytes.size)
        for (i in start + realBytes.size until end) patched[i] = 0

        val shimFile = File(abiDir, "lib/mytv-python-shim.so")
        if (!shimFile.exists() || !shimFile.readBytes().contentEquals(patched)) {
            shimFile.parentFile?.mkdirs()
            shimFile.writeBytes(patched)
        }
        return shimFile
    }

    private fun ByteArray.indexOfBytes(needle: ByteArray, from: Int = 0): Int {
        if (needle.isEmpty() || size < needle.size) return -1
        outer@ for (i in from..(size - needle.size)) {
            for (j in needle.indices) {
                if (this[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }

    private fun installBootstrapAsset() {
        val target = File(PythonRuntimeManager.sitePackagesDir(), "mytv_service.py")
        val content = Globals.context.assets.open(BOOTSTRAP_ASSET).use { it.readBytes() }
        if (!target.exists() || !target.readBytes().contentEquals(content)) {
            target.parentFile?.mkdirs()
            target.writeBytes(content)
            Log.i(TAG, "已更新引导模块: ${target.absolutePath}")
        }
    }

    /**
     * 把 assets/python/wheels 下的 wheel 解包进 site-packages。
     *
     * 运行时只带标准库，社区脚本普遍 import requests，缺失时服务启动即失败；随 APK 下发
     * 可在不重下运行时的前提下补齐。wheel 文件名含版本号，文件名清单即内容指纹，与标记
     * 一致时跳过（避免每次启动都重复解包）。
     */
    private fun installBundledPackages() {
        val assets = Globals.context.assets
        val wheels = assets.list(BUNDLED_WHEELS_ASSET_DIR)
            ?.filter { it.endsWith(".whl") }
            ?.sorted()
            .orEmpty()
        if (wheels.isEmpty()) return

        val destDir = PythonRuntimeManager.sitePackagesDir()
        val marker = File(destDir, BUNDLED_WHEELS_MARKER)
        val signature = wheels.joinToString("\n")
        if (marker.exists() && marker.readText() == signature) return

        val canonicalDest = destDir.canonicalFile
        destDir.mkdirs()
        for (wheel in wheels) {
            assets.open("$BUNDLED_WHEELS_ASSET_DIR/$wheel").use { input ->
                ZipInputStream(BufferedInputStream(input)).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        val name = entry.name
                        // .data/ 是 wheel 的安装期脚本/头文件区，不解到 site-packages
                        if (!entry.isDirectory && !name.contains(".data/")) {
                            val outputFile = File(destDir, name).canonicalFile
                            require(outputFile.path.startsWith(canonicalDest.path + File.separator)) {
                                "Wheel entry escapes site-packages: $name"
                            }
                            outputFile.parentFile?.mkdirs()
                            FileOutputStream(outputFile).use { fos ->
                                val buf = ByteArray(8192)
                                var n: Int
                                while (zis.read(buf).also { n = it } != -1) {
                                    fos.write(buf, 0, n)
                                }
                            }
                        }
                        entry = zis.nextEntry
                    }
                }
            }
            Log.i(TAG, "已解包内置依赖: $wheel")
        }
        marker.writeText(signature)
    }

    /** 在持有 GIL 的前提下执行一段 Python 代码；返回 PyRun_SimpleString 的返回值 */
    private fun runPython(code: String): Int {
        val capi = api ?: throw IllegalStateException("Python 解释器未初始化")
        val gstate = capi.PyGILState_Ensure()
        return try {
            capi.PyRun_SimpleString(code)
        } finally {
            capi.PyGILState_Release(gstate)
        }
    }

    /** 本机回环地址（播放器在本机订阅时使用，避免 localhost 解析到 ::1） */
    fun localUrl(service: PythonService): String = "http://127.0.0.1:${service.port}"

    /** 局域网地址（其他设备订阅时使用） */
    fun lanUrl(service: PythonService): String = "http://${localIpAddress()}:${service.port}"

    /** 把运行时状态与各服务状态整理成面板/设置页需要的 JSON 结构 */
    fun status(services: List<PythonService>): Status {
        val runtimeState = PythonRuntimeManager.checkStatus()
        val runtime = RuntimeInfo(
            supported = PythonRuntimeManager.isDeviceSupported(),
            state = when (runtimeState) {
                is PythonRuntimeManager.State.Ready -> "ready"
                is PythonRuntimeManager.State.NotDownloaded -> "notDownloaded"
                is PythonRuntimeManager.State.Downloading -> "downloading"
                is PythonRuntimeManager.State.Verifying -> "verifying"
                is PythonRuntimeManager.State.Extracting -> "extracting"
                is PythonRuntimeManager.State.Error -> "error"
                is PythonRuntimeManager.State.Unsupported -> "unsupported"
            },
            version = PythonRuntimeManager.VERSION,
            abi = runCatching { PythonRuntimeManager.abi() }.getOrDefault(""),
            error = (runtimeState as? PythonRuntimeManager.State.Error)?.message,
            progress = (runtimeState as? PythonRuntimeManager.State.Downloading)?.progress,
        )
        val infos = services.map { svc ->
            val state = computeState(svc.id)
            ServiceInfo(
                id = svc.id,
                name = svc.name,
                enabled = svc.enabled,
                port = svc.port,
                lanShare = svc.lanShare,
                state = when (state) {
                    is ServiceState.Stopped -> "stopped"
                    is ServiceState.Starting -> "starting"
                    is ServiceState.Running -> "running"
                    is ServiceState.Stopping -> "stopping"
                    is ServiceState.Error -> "error"
                },
                ready = state is ServiceState.Running && state.ready,
                scriptExists = PythonRuntimeManager.serviceScriptFile(svc.id).exists(),
                codeSource = svc.codeSource,
                codeUrl = svc.codeUrl,
                httpUserAgent = svc.httpUserAgent,
                httpProxy = svc.httpProxy,
                refreshIntervalHours = svc.refreshIntervalHours,
                extraArgs = svc.extraArgs,
                envVars = svc.envVars,
                autoRestart = svc.autoRestart,
                lastFetchedAt = svc.lastFetchedAt,
                localUrl = localUrl(svc),
                lanUrl = lanUrl(svc),
                language = svc.language,
                error = (state as? ServiceState.Error)?.message,
            )
        }
        return Status(runtime = runtime, services = infos)
    }

    /** 刷新状态表（读取线程存活 + state.json），供 UI/面板轮询 */
    fun refreshStatuses(services: List<PythonService>) {
        val before = _states.value
        val refreshed = services.associate { it.id to computeState(it.id) }
        _states.update { current ->
            current.toMutableMap().apply {
                for ((id, state) in refreshed) {
                    // A start/stop may complete while disk IO runs; do not overwrite its result.
                    if (current[id] == before[id]) this[id] = state
                }
            }
        }
    }

    private fun computeState(id: String): ServiceState {
        val alive = threads[id]?.isAlive == true
        val stateJson = readServiceState(id)
        val ready = stateJson?.get("ready")?.jsonPrimitive?.booleanOrNull == true
        val address = stateJson?.get("address")?.let { element ->
            runCatching {
                val parts = element.jsonArray
                "${parts[0].jsonPrimitive.content}:${parts[1].jsonPrimitive.content}"
            }.getOrNull()
        }
        // error 为 JSON null 时 jsonPrimitive.content 会得到字符串 "null"，误判成异常；
        // contentOrNull 对 JsonNull 返回 null
        val error = stateJson?.get("error")?.jsonPrimitive?.contentOrNull
        return when {
            alive && ready -> ServiceState.Running(true, address)
            alive -> ServiceState.Running(false, null)
            !error.isNullOrBlank() -> ServiceState.Error(error.trim().takeLast(300))
            else -> ServiceState.Stopped
        }
    }

    private fun readServiceState(id: String) = runCatching {
        val file = PythonRuntimeManager.serviceStateFile(id)
        if (!file.exists()) return@runCatching null
        Globals.json.parseToJsonElement(file.readText()).jsonObject
    }.getOrNull()

    /** 启动一个服务；已在运行则忽略 */
    fun startService(service: PythonService) {
        managerScope.launch { startServiceNow(service) }
    }

    /**
     * 停止后重新启动：改端口/局域网共享/代码后应用新配置。
     * 启动前先同步脚本（远程到期才拉取、本地文件按内容变化）；
     * [onRefreshed] 用于调用方持久化 lastFetchedAt。
     */
    fun restartService(service: PythonService, onRefreshed: (PythonService) -> Unit = {}) {
        managerScope.launch {
            stopServiceNow(service.id)
            if (service.codeUrl.isNotBlank()) {
                refreshServiceCode(service).onSuccess {
                    if (service.codeSource != PythonService.CODE_SOURCE_FILE) {
                        onRefreshed(service.copy(lastFetchedAt = System.currentTimeMillis()))
                    }
                }.onFailure {
                    Log.w(TAG, "启动前拉取脚本失败(${service.name}): ${it.message}")
                }
            }
            startServiceNow(service)
        }
    }

    /** 停止服务并删除其脚本/日志目录 */
    fun removeService(id: String) {
        managerScope.launch {
            stopServiceNow(id)
            deleteServiceFiles(id)
            _states.update { it - id }
        }
    }

    private suspend fun startServiceNow(service: PythonService) {
        if (threads[service.id]?.isAlive == true) return
        val runtimeState = PythonRuntimeManager.checkStatus()
        if (runtimeState !is PythonRuntimeManager.State.Ready) {
            setState(
                service.id,
                ServiceState.Error(
                    if (PythonRuntimeManager.isDeviceSupported()) "Python 运行环境未安装" else "需要 Android 7.0+"
                ),
            )
            return
        }
        val script = PythonRuntimeManager.serviceScriptFile(service.id)
        if (!script.exists()) {
            setState(service.id, ServiceState.Error("脚本文件不存在，请在网页面板重新加载代码"))
            return
        }
        ensureInterpreter().getOrElse { e ->
            setState(service.id, ServiceState.Error(e.message ?: "解释器初始化失败"))
            return
        }
        if (!isPortAvailable(service.port)) {
            setState(service.id, ServiceState.Error("端口 ${service.port} 已被占用"))
            return
        }

        setState(service.id, ServiceState.Starting)
        PythonRuntimeManager.ensureServiceDir(service.id)
        markRunningLock(service.id)
        val bind = if (service.lanShare) "0.0.0.0" else "127.0.0.1"
        val extraArgs = service.extraArgs.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        // argv 只带位置参数端口：APTV 生态脚本普遍用 argparse 严格解析，多传 --bind 会直接报错退出。
        // 绑定地址改用环境变量 MYTV_BIND 传递，脚本按需读取。
        val argv = (listOf(script.absolutePath, service.port.toString()) + extraArgs)
            .joinToString(", ") { "r'${escapePyString(it)}'" }
        val envEntries =
            (parseEnvVars(service.envVars) + proxyEnv(service.httpProxy) + mapOf("MYTV_BIND" to bind))
                .entries.joinToString(", ") { "'${escapePyString(it.key)}': '${escapePyString(it.value)}'" }
        val code = buildString {
            append("import mytv_service; mytv_service.run_service('${service.id}', ")
            append("r'${escapePyString(script.absolutePath)}', ")
            append("[$argv], ")
            append("r'${escapePyString(PythonRuntimeManager.serviceDir(service.id).absolutePath)}', ")
            append("{$envEntries})")
        }
        stopRequested.remove(service.id)
        lastStarted[service.id] = service
        startedAtMs[service.id] = System.currentTimeMillis()
        val t = thread(name = "python-service-${service.id}") {
            try {
                runPython(code)
            } catch (e: Throwable) {
                Log.e(TAG, "Service ${service.id} thread failed: ${e.message}", e)
            } finally {
                onServiceThreadExit(service.id, Thread.currentThread())
            }
        }
        threads[service.id] = t
        setState(service.id, computeState(service.id))
    }

    private fun onServiceThreadExit(id: String, self: Thread) {
        if (threads[id] === self) {
            threads.remove(id)
        }
        clearRunningLock(id)
        // 线程退出后按 state.json 决定终态（脚本异常时保留错误信息）
        setState(id, computeState(id))

        val requested = stopRequested.remove(id)
        val service = lastStarted.remove(id)
        val startedAt = startedAtMs.remove(id) ?: 0L
        if (requested || service == null || !service.autoRestart) return

        // 频繁秒退视为脚本自身问题，避免无意义的重启循环
        if (System.currentTimeMillis() - startedAt < 5_000L) {
            val count = (quickExitCounts[id] ?: 0) + 1
            quickExitCounts[id] = count
            if (count >= 3) {
                setState(id, ServiceState.Error("脚本启动后立即退出（已连续 $count 次），已停止自动重启"))
                return
            }
        } else {
            quickExitCounts.remove(id)
        }

        managerScope.launch {
            delay(AUTO_RESTART_COOLDOWN_MS)
            if (!stopRequested.contains(id)) {
                Log.i(TAG, "脚本退出，自动重启：${service.name}")
                startServiceNow(service)
            }
        }
    }

    private fun runningLockFile(id: String): File =
        File(PythonRuntimeManager.serviceDir(id), RUNNING_LOCK_FILE_NAME)

    /**
     * 运行哨兵：启动时写入，正常结束/停止时清除。
     * 内容为「写入时刻:strike 计数」，strike 由 suspectCrashLoop 放行时记入。
     * 脚本硬崩溃（native crash）或被强杀会留下哨兵，下次启动据此跳过自动启动，
     * 避免崩溃-重启死循环；运行超过窗口期后退出（如被杀进程/内存回收）则视为正常。
     */
    private fun markRunningLock(id: String) {
        val strikes = pendingCrashStrikes.remove(id) ?: 0
        runCatching { runningLockFile(id).writeText("${System.currentTimeMillis()}:$strikes") }
    }

    private fun clearRunningLock(id: String) {
        runCatching { runningLockFile(id).delete() }
    }

    /**
     * 窗口期内的异常死亡不直接判为崩溃循环：强杀、内存回收、设备重启等正常终止同样不会清理哨兵，
     * 首次一律放行（strike 记入哨兵），只有紧接着再次在窗口期内异常死亡才跳过自动启动。
     */
    private fun suspectCrashLoop(id: String): Boolean {
        val lock = runningLockFile(id)
        if (!lock.exists()) return false
        val age = System.currentTimeMillis() - lock.lastModified()
        if (age !in 0..CRASH_SENTINEL_WINDOW_MS) {
            clearRunningLock(id)
            return false
        }
        val strikes = runCatching { lock.readText() }.getOrDefault("")
            .substringAfter(':').toIntOrNull() ?: 0
        if (strikes <= 0) {
            pendingCrashStrikes[id] = 1
            Log.i(TAG, "窗口期内检测到上次异常退出，首次放行自动启动：$id")
            return false
        }
        return true
    }

    /**
     * 正常终止通知：主动退出应用、任务被移除等路径调用，清除所有运行哨兵，
     * 避免下次启动把正常终止误判为崩溃循环而静默跳过自动启动。
     */
    fun markCleanExit() {
        pendingCrashStrikes.clear()
        PythonRuntimeManager.servicesDir().listFiles().orEmpty().forEach { dir ->
            runCatching { File(dir, RUNNING_LOCK_FILE_NAME).delete() }
        }
    }

    /** 请求停止服务：关闭脚本创建的 socketserver；脚本未使用 http.server 时无法停止 */
    fun stopService(id: String) {
        managerScope.launch { stopServiceNow(id) }
    }

    private suspend fun stopServiceNow(id: String) {
        val t = threads[id]
        if (t == null || !t.isAlive) {
            stopRequested.remove(id)
            lastStarted.remove(id)
            setState(id, ServiceState.Stopped)
            return
        }
        stopRequested.add(id)
        setState(id, ServiceState.Stopping)
        // 主动停止即视为正常退出，先清哨兵：进程随后被杀不应被判定为崩溃循环
        clearRunningLock(id)
        if (api == null) {
            setState(id, ServiceState.Error("解释器未初始化"))
            return
        }
        runCatching {
            runPython("import mytv_service; mytv_service.stop_service('$id')")
        }.onFailure {
            Log.e(TAG, "stop_service($id) failed: ${it.message}", it)
        }

        if (t.isAlive) t.join(5000)
        if (t.isAlive) {
            setState(id, ServiceState.Error("脚本未通过 http.server 监听，无法停止（可重新加载代码后重试）"))
        } else {
            clearRunningLock(id)
            lastStarted.remove(id)
            setState(id, computeState(id).let { if (it is ServiceState.Error) it else ServiceState.Stopped })
        }
    }

    fun stopAll() {
        managerScope.launch {
            for (id in threads.keys.toList()) {
                stopServiceNow(id)
            }
        }
    }

    /** 应用/服务启动时拉起所有启用项（顺序启动，避免脚本 sys.argv/cwd 竞态） */
    fun startEnabledServices(services: List<PythonService>) {
        managerScope.launch {
            val enabled = services.filter { it.enabled && it.language == PythonService.LANGUAGE_PYTHON }
            if (enabled.isEmpty()) return@launch
            if (PythonRuntimeManager.checkStatus() !is PythonRuntimeManager.State.Ready) {
                // 因运行环境缺失而跳过并非脚本崩溃，清掉启动哨兵：
                // 否则运行环境后装好时补拉起会被 suspectCrashLoop 误判为崩溃循环而跳过
                enabled.forEach { clearRunningLock(it.id) }
                return@launch
            }
            for (service in enabled) {
                // 本进程已拉起过（哨兵属于当前运行）时无需检查
                if (threads[service.id]?.isAlive == true) continue
                if (suspectCrashLoop(service.id)) {
                    Log.w(TAG, "窗口期内连续异常退出，跳过自动启动：${service.name}")
                    setState(
                        service.id,
                        ServiceState.Error("上次启动后异常退出（可能崩溃），已跳过自动启动；请在网页面板检查脚本后手动启动"),
                    )
                    continue
                }
                // 启动前先同步脚本（远程到期才拉取、本地文件按内容变化），避免运行旧版本
                if (service.codeUrl.isNotBlank()) {
                    withTimeoutOrNull(20_000) { refreshServiceCode(service) }
                        ?.onFailure { Log.w(TAG, "启动前拉取脚本失败(${service.name}): ${it.message}") }
                }
                startServiceNow(service)
                delay(3000)
            }
        }
    }

    private fun isPortAvailable(port: Int): Boolean = runCatching {
        java.net.ServerSocket().use {
            it.bind(java.net.InetSocketAddress("127.0.0.1", port))
        }
        true
    }.getOrDefault(false)

    /** 写入脚本文件（UTF-8） */
    fun writeScript(serviceId: String, code: String): File {
        val file = PythonRuntimeManager.serviceScriptFile(serviceId)
        file.parentFile?.mkdirs()
        file.writeText(code)
        return file
    }

    fun readScript(serviceId: String): String? =
        PythonRuntimeManager.serviceScriptFile(serviceId).takeIf { it.exists() }?.readText()

    fun deleteServiceFiles(serviceId: String) {
        PythonRuntimeManager.serviceDir(serviceId).deleteRecursively()
    }

    /** 读取服务日志尾部 */
    fun readLogTail(serviceId: String, maxBytes: Int = 64 * 1024): String = runCatching {
        val file = PythonRuntimeManager.serviceLogFile(serviceId)
        if (!file.exists()) return@runCatching ""
        val length = file.length()
        val start = (length - maxBytes).coerceAtLeast(0)
        file.inputStream().use { input ->
            if (start > 0) input.skip(start)
            input.readBytes().decodeToString()
        }
    }.getOrDefault("")

    /** 从远程链接拉取脚本代码（应用侧发起，避免浏览器跨域/网络差异） */
    suspend fun fetchCode(
        urlStr: String,
        userAgent: String = "",
        proxy: String = "",
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            var currentUrl = urlStr.trim()
            require(currentUrl.startsWith("http://") || currentUrl.startsWith("https://")) {
                "仅支持 http/https 链接"
            }
            val javaProxy = parseProxy(proxy)?.first
            var redirects = 0
            var connection: HttpURLConnection
            while (true) {
                connection = (if (javaProxy != null) {
                    URL(currentUrl).openConnection(javaProxy)
                } else {
                    URL(currentUrl).openConnection()
                } as HttpURLConnection).apply {
                    connectTimeout = 30_000
                    readTimeout = 60_000
                    instanceFollowRedirects = false
                    setRequestProperty(
                        "User-Agent",
                        userAgent.ifBlank { PythonService.DEFAULT_USER_AGENT },
                    )
                    setRequestProperty("Accept-Encoding", "identity")
                }
                val code = connection.responseCode
                if (code in 300..399 && redirects < 5) {
                    val location = connection.getHeaderField("Location")
                        ?: throw IOException("HTTP $code 缺少 Location")
                    connection.disconnect()
                    currentUrl = if (location.startsWith("http")) {
                        location
                    } else {
                        URL(URL(currentUrl), location).toString()
                    }
                    redirects++
                    continue
                }
                if (code !in 200..299) {
                    connection.disconnect()
                    throw IOException("HTTP $code")
                }
                break
            }

            connection.inputStream.use { input ->
                val buffer = java.io.ByteArrayOutputStream()
                val chunk = ByteArray(8192)
                var total = 0
                var n: Int
                while (input.read(chunk).also { n = it } != -1) {
                    total += n
                    if (total > MAX_FETCH_BYTES) {
                        throw IOException("脚本超过 ${MAX_FETCH_BYTES / 1024 / 1024}MB，已中止")
                    }
                    buffer.write(chunk, 0, n)
                }
                buffer.toByteArray().decodeToString()
            }
        }
    }

    /**
     * 解析代理配置，返回 (Java 代理, 供脚本使用的环境变量值)。
     * 复用 DownloadProxy 解析：支持 `host:port` / `http://host:port` / `socks5://host:port`，
     * 含 `user:pass@` 认证；凭据同时注册给全局 Authenticator，HttpURLConnection 的 407
     * 代理认证会用到（原实现把 user:pass@ 并进主机名，带认证的代理完全连不上）。
     */
    private fun parseProxy(raw: String): Pair<java.net.Proxy, String>? {
        val text = raw.trim().ifBlank { return null }
        val uri = if (text.contains("://")) text else "http://$text"
        val parsed = DownloadProxy.parseProxyDetailed(uri) ?: return null
        DownloadProxy.registerProxyAuth(parsed)
        val address = parsed.proxy.address() as? java.net.InetSocketAddress ?: return null
        val scheme = if (parsed.proxy.type() == java.net.Proxy.Type.SOCKS) "socks5" else "http"
        val userInfo = parsed.username?.let { user ->
            if (parsed.password.isNullOrEmpty()) "$user@" else "$user:${parsed.password}@"
        } ?: ""
        return parsed.proxy to "$scheme://$userInfo${address.hostName}:${address.port}"
    }

    /** 脚本自身的网络请求也走同一代理：注入 HTTP(S)_PROXY（urllib 等标准库会读取） */
    private fun proxyEnv(proxy: String): Map<String, String> {
        val envValue = parseProxy(proxy)?.second ?: return emptyMap()
        return mapOf(
            "HTTP_PROXY" to envValue,
            "HTTPS_PROXY" to envValue,
            "http_proxy" to envValue,
            "https_proxy" to envValue,
        )
    }

    /** 解析每行一条 KEY=VALUE 的环境变量配置 */
    private fun parseEnvVars(raw: String): Map<String, String> = raw.lineSequence()
        .map { it.trim() }
        .filter { it.isNotBlank() && !it.startsWith("#") && it.contains('=') }
        .associate { line -> line.substringBefore('=').trim() to line.substringAfter('=').trim() }

    /**
     * 拉取/更新服务脚本：远程链接按更新间隔判断是否到期；本地文件按内容变化同步。
     * 本地上传/直接填写的脚本已由面板推送至服务目录，无需同步。
     * 返回是否发生变化（调用方据此决定是否重启服务并持久化 lastFetchedAt）。
     * [targetFile] 参数化目标路径，供 PHP 服务复用（写入 php_services 目录）。
     */
    suspend fun refreshServiceCode(
        service: PythonService,
        force: Boolean = false,
        targetFile: File = PythonRuntimeManager.serviceScriptFile(service.id),
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        runCatching {
            if (service.isUploadCode) return@runCatching false
            if (service.codeUrl.isBlank()) error("未配置代码来源")

            if (service.codeSource == PythonService.CODE_SOURCE_FILE) {
                val source = File(service.codeUrl.trim())
                if (!source.isFile) error("本地文件不存在：${service.codeUrl}")
                val content = source.readText()
                val changed = writeIfChanged(targetFile, content)
                return@runCatching changed
            }

            val intervalMs = service.refreshIntervalHours.toLong() * 60L * 60L * 1000L
            if (!force && intervalMs > 0 && System.currentTimeMillis() - service.lastFetchedAt < intervalMs) {
                return@runCatching false
            }
            val content = fetchCode(service.codeUrl, service.httpUserAgent, service.httpProxy).getOrThrow()
            writeIfChanged(targetFile, content)
        }
    }

    private fun writeIfChanged(targetFile: File, content: String): Boolean {
        if (targetFile.exists() && targetFile.readText() == content) return false
        targetFile.parentFile?.mkdirs()
        targetFile.writeText(content)
        return true
    }

    /**
     * 后台自动更新循环：应用运行期间周期检查各服务的脚本是否到期。
     * 远程脚本按 refreshIntervalHours 决定是否拉取；本地文件每次检查时同步内容。
     */
    fun startAutoRefreshLoop(
        servicesProvider: () -> List<PythonService>,
        onServiceUpdated: (PythonService) -> Unit,
    ) {
        if (!autoRefreshStarted.compareAndSet(false, true)) return
        managerScope.launch {
            while (true) {
                val services = servicesProvider().filter {
                    it.enabled && it.language == PythonService.LANGUAGE_PYTHON
                }
                for (service in services) {
                    val intervalMs = service.refreshIntervalHours.toLong() * 60L * 60L * 1000L
                    val due = !service.isRemoteCode ||
                        intervalMs <= 0 ||
                        System.currentTimeMillis() - service.lastFetchedAt >= intervalMs
                    if (!due) continue

                    refreshServiceCode(service).onSuccess { changed ->
                        if (service.isRemoteCode) {
                            onServiceUpdated(service.copy(lastFetchedAt = System.currentTimeMillis()))
                        }
                        if (changed && threads[service.id]?.isAlive == true) {
                            Log.i(TAG, "脚本已更新，重启服务：${service.name}")
                            restartService(service)
                        }
                    }.onFailure {
                        Log.w(TAG, "自动更新脚本失败(${service.name}): ${it.message}")
                    }
                    delay(2_000)
                }
                delay(AUTO_REFRESH_TICK_MS)
            }
        }
    }

    /** 静态检查脚本（语法 + 依赖），需运行时已安装。优先检查给定代码文本，否则检查已保存脚本。 */
    suspend fun checkCode(
        code: String? = null,
        serviceId: String? = null,
    ): Result<PythonCheckResult> = withContext(Dispatchers.IO) {
        runCatching {
            ensureInterpreter().getOrThrow()
            val script = when {
                !code.isNullOrBlank() -> File(Globals.cacheDir, "python_check_input.py").apply {
                    writeText(code)
                }

                !serviceId.isNullOrBlank() -> PythonRuntimeManager.serviceScriptFile(serviceId).also {
                    require(it.exists()) { "脚本文件不存在，请先加载代码" }
                }

                else -> error("缺少待检查的代码")
            }
            val resultFile = File(Globals.cacheDir, "python_check_result.json").apply { delete() }
            runPython(
                "import mytv_service; mytv_service.check_code(" +
                    "r'${escapePyString(script.absolutePath)}', r'${escapePyString(resultFile.absolutePath)}')"
            )
            require(resultFile.exists()) { "检查未返回结果，详见服务日志" }
            Globals.json.decodeFromString<PythonCheckResult>(resultFile.readText())
        }
    }

    /** 运行时自检（版本/证书/端口/模块可用性） */
    suspend fun selfTest(): Result<PythonSelfTest> = withContext(Dispatchers.IO) {
        runCatching {
            ensureInterpreter().getOrThrow()
            val resultFile = File(Globals.cacheDir, "python_selftest.json").apply { delete() }
            runPython(
                "import mytv_service; mytv_service.selftest(r'${escapePyString(resultFile.absolutePath)}')"
            )
            require(resultFile.exists()) { "自检未返回结果" }
            Globals.json.decodeFromString<PythonSelfTest>(resultFile.readText())
        }
    }

    private fun localIpAddress(): String {
        val defaultIp = "127.0.0.1"
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return defaultIp
            for (intf in interfaces) {
                if (!intf.isUp || intf.isLoopback) continue
                for (addr in intf.inetAddresses) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        return addr.hostAddress ?: continue
                    }
                }
            }
        } catch (_: Exception) {
        }
        return defaultIp
    }
}
