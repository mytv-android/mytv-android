package top.yogiczy.mytv.tv.python

import android.system.Os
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import top.yogiczy.mytv.core.data.utils.Globals
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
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

    /** 运行哨兵在窗口期内残留视为崩溃循环（脚本 native crash 会连带杀死应用进程） */
    private const val CRASH_SENTINEL_WINDOW_MS = 5 * 60 * 1000L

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
        val codeUrl: String,
        val localUrl: String,
        val lanUrl: String,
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

    @Volatile
    private var api: PythonCapi? = null

    @Volatile
    @Suppress("unused")
    private var mainThreadState: Pointer? = null

    private val threads = ConcurrentHashMap<String, Thread>()
    private val _states = MutableStateFlow<Map<String, ServiceState>>(emptyMap())

    val states: StateFlow<Map<String, ServiceState>> = _states.asStateFlow()

    private fun setState(id: String, state: ServiceState) {
        _states.value = _states.value + (id to state)
    }

    private fun escapePyString(value: String): String =
        value.replace("\\", "\\\\").replace("'", "\\'")

    /**
     * 初始化解释器（幂等）。需在主进程调用。
     *
     * 顺序关键：先设置 PYTHONHOME/PYTHONPATH/TMPDIR/HOME（CPython 的路径探测只在
     * Py_InitializeEx 时读取一次），再按依赖顺序 System.load 原生库，最后 JNA 绑定并
     * 初始化；初始化完成后立刻 PyEval_SaveThread 释放主线程的 GIL，其他线程才能通过
     * PyGILState_Ensure 进入 Python。
     */
    suspend fun ensureInterpreter(): Result<Unit> = initMutex.withLock {
        if (interpreterReady.get()) return@withLock Result.success(Unit)
        if (!PythonRuntimeManager.isDeviceSupported()) {
            return@withLock Result.failure(IllegalStateException("Python 服务需要 Android 7.0 及以上"))
        }
        if (PythonRuntimeManager.checkStatus() !is PythonRuntimeManager.State.Ready) {
            return@withLock Result.failure(IllegalStateException("Python 运行环境未安装"))
        }
        runCatching { withContext(Dispatchers.IO) { initInterpreterLocked() } }
    }

    private fun initInterpreterLocked() {
        PythonRuntimeManager.ensureRuntimeDirs()
        val abiDir = PythonRuntimeManager.abiDir()
        installBootstrapAsset()

        Os.setenv("PYTHONHOME", abiDir.absolutePath, true)
        Os.setenv("HOME", Globals.fileDir.absolutePath, true)
        Os.setenv("TMPDIR", PythonRuntimeManager.tmpDir().absolutePath, true)
        // Chaquopy 的 OpenSSL 构建忽略了 AT_SECURE，环境变量可以作为兜底路径
        Os.setenv("SSL_CERT_FILE", PythonRuntimeManager.cacertFile().absolutePath, true)

        for (so in PythonRuntimeManager.SO_FILES) {
            System.load(File(abiDir, so).absolutePath)
        }

        val libPython = File(abiDir, "lib/libpython3.11.so").absolutePath
        val binding = runCatching {
            Native.load(libPython, PythonCapi::class.java)
        }.getOrElse {
            // 个别 ROM 对按绝对路径 dlopen 有限制；退化为按 soname 绑定已 System.load 的库
            Log.w(TAG, "Native.load($libPython) failed: ${it.message}, retry by soname")
            Native.load("libpython3.11.so", PythonCapi::class.java)
        }

        binding.Py_InitializeEx(0)
        // site-packages 追加在 sys.path 末尾（不能走 PYTHONPATH：会排在标准库之前造成遮蔽）
        val configureCode = buildString {
            append("import sys; sys.path.append(r'${escapePyString(PythonRuntimeManager.sitePackagesDir().absolutePath)}'); ")
            append("import mytv_service; mytv_service.configure(")
            append("r'${escapePyString(PythonRuntimeManager.servicesDir().absolutePath)}', ")
            append("r'${escapePyString(PythonRuntimeManager.cacertFile().absolutePath)}', ")
            append("r'${escapePyString(PythonRuntimeManager.sitePackagesDir().absolutePath)}')")
        }
        if (binding.PyRun_SimpleString(configureCode) != 0) {
            throw IllegalStateException("mytv_service.configure 执行失败，详见 logcat")
        }
        mainThreadState = binding.PyEval_SaveThread()

        api = binding
        interpreterReady.set(true)
        Log.i(TAG, "Python 运行时初始化完成: ${binding.Py_GetVersion()}")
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
                codeUrl = svc.codeUrl,
                localUrl = localUrl(svc),
                lanUrl = lanUrl(svc),
                error = (state as? ServiceState.Error)?.message,
            )
        }
        return Status(runtime = runtime, services = infos)
    }

    /** 刷新状态表（读取线程存活 + state.json），供 UI/面板轮询 */
    fun refreshStatuses(services: List<PythonService>) {
        var next = _states.value
        for (svc in services) {
            next = next + (svc.id to computeState(svc.id))
        }
        _states.value = next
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
        val error = stateJson?.get("error")?.jsonPrimitive?.content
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

    /** 停止后重新启动：改端口/局域网共享/代码后应用新配置 */
    fun restartService(service: PythonService) {
        managerScope.launch {
            stopServiceNow(service.id)
            startServiceNow(service)
        }
    }

    /** 停止服务并删除其脚本/日志目录 */
    fun removeService(id: String) {
        managerScope.launch {
            stopServiceNow(id)
            deleteServiceFiles(id)
            _states.value = _states.value - id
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
        val argv0 = script.absolutePath
        val bind = if (service.lanShare) "0.0.0.0" else "127.0.0.1"
        val code = buildString {
            append("import mytv_service; mytv_service.run_service('${service.id}', ")
            append("r'${escapePyString(script.absolutePath)}', ")
            append("[r'${escapePyString(argv0)}', '${service.port}', '--bind', '$bind'], ")
            append("r'${escapePyString(PythonRuntimeManager.serviceDir(service.id).absolutePath)}')")
        }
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
    }

    private fun runningLockFile(id: String): File =
        File(PythonRuntimeManager.serviceDir(id), "running.lock")

    /**
     * 运行哨兵：启动时写入，正常结束/停止时清除。
     * 脚本硬崩溃（native crash）或被强杀会留下哨兵，下次启动据此跳过自动启动，
     * 避免崩溃-重启死循环；运行超过窗口期后退出（如被杀进程/内存回收）则视为正常。
     */
    private fun markRunningLock(id: String) {
        runCatching { runningLockFile(id).writeText(System.currentTimeMillis().toString()) }
    }

    private fun clearRunningLock(id: String) {
        runCatching { runningLockFile(id).delete() }
    }

    private fun suspectCrashLoop(id: String): Boolean {
        val lock = runningLockFile(id)
        if (!lock.exists()) return false
        val age = System.currentTimeMillis() - lock.lastModified()
        if (age in 0..CRASH_SENTINEL_WINDOW_MS) return true
        clearRunningLock(id)
        return false
    }

    /** 请求停止服务：关闭脚本创建的 socketserver；脚本未使用 http.server 时无法停止 */
    fun stopService(id: String) {
        managerScope.launch { stopServiceNow(id) }
    }

    private suspend fun stopServiceNow(id: String) {
        val t = threads[id]
        if (t == null || !t.isAlive) {
            setState(id, ServiceState.Stopped)
            return
        }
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
            val enabled = services.filter { it.enabled }
            if (enabled.isEmpty()) return@launch
            if (PythonRuntimeManager.checkStatus() !is PythonRuntimeManager.State.Ready) return@launch
            for (service in enabled) {
                // 本进程已拉起过（哨兵属于当前运行）时无需检查
                if (threads[service.id]?.isAlive == true) continue
                if (suspectCrashLoop(service.id)) {
                    setState(
                        service.id,
                        ServiceState.Error("上次启动后异常退出（可能崩溃），已跳过自动启动；请在网页面板检查脚本后手动启动"),
                    )
                    continue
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
    suspend fun fetchCode(urlStr: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            var currentUrl = urlStr.trim()
            require(currentUrl.startsWith("http://") || currentUrl.startsWith("https://")) {
                "仅支持 http/https 链接"
            }
            var redirects = 0
            var connection: HttpURLConnection
            while (true) {
                connection = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 30_000
                    readTimeout = 60_000
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) mytv-android")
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
