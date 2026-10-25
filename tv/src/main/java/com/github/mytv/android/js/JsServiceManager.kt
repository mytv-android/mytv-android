package com.github.mytv.android.js

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import com.github.mytv.core.data.utils.Globals
import com.github.mytv.android.python.PythonService
import com.github.mytv.android.python.PythonServiceManager
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * JS 服务管理：每个服务一个 [NanoScriptHost]（QuickJS 运行 nanoService 脚本）加一个
 * [JsHttpServer] 监听端口（/all.m3u 订阅、/live 播放解析、/media 媒体透传）。
 *
 * 与 PHP 服务类似：脚本不自行监听、无崩溃重启循环（autoRestart/extraArgs/envVars 不生效）；
 * 运行时内置（QuickJS 随 APK 分发），无需下载。脚本拉取/更新复用 PythonServiceManager
 * 的 fetchCode/refreshServiceCode（目标文件参数化为 JS 服务目录）。
 */
object JsServiceManager {
    private const val TAG = "JsServiceManager"

    /** 脚本自动更新检查间隔（每个服务的到期判断基于其自身的更新频率） */
    private const val AUTO_REFRESH_TICK_MS = 30 * 60 * 1000L

    sealed class ServiceState {
        data object Stopped : ServiceState()
        data object Starting : ServiceState()
        data class Running(val ready: Boolean, val address: String?) : ServiceState()
        data object Stopping : ServiceState()
        data class Error(val message: String) : ServiceState()
    }

    private val managerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val servers = ConcurrentHashMap<String, JsHttpServer>()
    private val hosts = ConcurrentHashMap<String, NanoScriptHost>()
    private val _states = MutableStateFlow<Map<String, ServiceState>>(emptyMap())
    private val autoRefreshStarted = AtomicBoolean(false)

    val states: StateFlow<Map<String, ServiceState>> = _states.asStateFlow()

    /** 本机回环地址（播放器在本机订阅时使用） */
    fun localUrl(service: PythonService): String = "http://127.0.0.1:${service.port}"

    /** 局域网地址（其他设备订阅时使用） */
    fun lanUrl(service: PythonService): String = "http://${localIpAddress()}:${service.port}"

    /** 把运行时状态与各服务状态整理成面板/设置页需要的 JSON 结构 */
    fun status(services: List<PythonService>): PythonServiceManager.Status {
        val runtime = PythonServiceManager.RuntimeInfo(
            supported = true,
            state = "ready",
            version = JsRuntimeManager.VERSION,
            abi = "quickjs",
        )
        val infos = services.map { svc ->
            val state = computeState(svc.id)
            PythonServiceManager.ServiceInfo(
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
                scriptExists = JsRuntimeManager.serviceScriptFile(svc.id).exists(),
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
                language = PythonService.LANGUAGE_JS,
                error = (state as? ServiceState.Error)?.message,
            )
        }
        return PythonServiceManager.Status(runtime = runtime, services = infos)
    }

    /** 刷新状态表（读监听线程存活 + state.json），供 UI/面板轮询 */
    fun refreshStatuses(services: List<PythonService>) {
        val before = _states.value
        val refreshed = services.associate { it.id to computeState(it.id) }
        _states.update { current ->
            current.toMutableMap().apply {
                // Preserve concurrent start/stop results while the status files are being read.
                for ((id, state) in refreshed) {
                    if (current[id] == before[id]) this[id] = state
                }
            }
        }
    }

    private fun setState(id: String, state: ServiceState) {
        _states.update { it + (id to state) }
    }

    private fun computeState(id: String): ServiceState {
        val alive = servers[id]?.isAlive == true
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
        val file = JsRuntimeManager.serviceStateFile(id)
        if (!file.exists()) return@runCatching null
        Globals.json.parseToJsonElement(file.readText()).jsonObject
    }.getOrNull()

    /** 启动一个服务；已在运行则忽略 */
    fun startService(service: PythonService) {
        managerScope.launch { startServiceNow(service) }
    }

    /**
     * 停止后重新启动：改端口/局域网共享/代码后应用新配置。
     * 启动前先同步脚本（远程到期才拉取、本地文件按内容变化）。
     */
    fun restartService(service: PythonService, onRefreshed: (PythonService) -> Unit = {}) {
        managerScope.launch {
            stopServiceNow(service.id)
            if (service.codeUrl.isNotBlank()) {
                refreshCode(service).onSuccess {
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
        if (servers[service.id]?.isAlive == true) return
        if (!JsRuntimeManager.isDeviceSupported()) {
            setState(service.id, ServiceState.Error("当前设备不支持 JS 运行时"))
            return
        }
        val script = JsRuntimeManager.serviceScriptFile(service.id)
        if (!script.exists()) {
            setState(service.id, ServiceState.Error("脚本文件不存在，请在网页面板重新加载代码"))
            return
        }

        setState(service.id, ServiceState.Starting)
        JsRuntimeManager.ensureServiceDir(service.id)
        val host = NanoScriptHost(service.id) { line -> appendLog(service.id, line) }
        try {
            host.loadAndStart(script.readText())
        } catch (e: Exception) {
            hosts.remove(service.id)
            setState(service.id, ServiceState.Error("脚本启动失败：${e.message}"))
            return
        }
        hosts[service.id] = host
        val server = JsHttpServer(service.id, service.port, service.lanShare, host) { line ->
            appendLog(service.id, line)
        }
        if (!server.start()) {
            runCatching { host.stop() }
            hosts.remove(service.id)
            setState(service.id, ServiceState.Error(server.lastError ?: "启动失败"))
            return
        }
        servers[service.id] = server
        setState(service.id, computeState(service.id))
    }

    /** 停止服务：关闭监听端口并销毁脚本上下文 */
    fun stopService(id: String) {
        managerScope.launch { stopServiceNow(id) }
    }

    private suspend fun stopServiceNow(id: String) {
        val server = servers[id]
        if (server == null && hosts[id] == null) {
            setState(id, ServiceState.Stopped)
            return
        }
        setState(id, ServiceState.Stopping)
        withContext(Dispatchers.IO) {
            server?.stop()
            hosts.remove(id)?.stop()
        }
        servers.remove(id)
        setState(id, ServiceState.Stopped)
    }

    fun stopAll() {
        managerScope.launch {
            for (id in servers.keys.toList()) {
                stopServiceNow(id)
            }
        }
    }

    /** 应用/服务启动时拉起所有启用的 JS 服务 */
    fun startEnabledServices(services: List<PythonService>) {
        managerScope.launch {
            val enabled = services.filter { it.enabled && it.language == PythonService.LANGUAGE_JS }
            if (enabled.isEmpty()) return@launch
            for (service in enabled) {
                if (servers[service.id]?.isAlive == true) continue
                // 启动前先同步脚本（远程到期才拉取、本地文件按内容变化），避免运行旧版本
                if (service.codeUrl.isNotBlank()) {
                    withTimeoutOrNull(20_000) { refreshCode(service) }
                        ?.onFailure { Log.w(TAG, "启动前拉取脚本失败(${service.name}): ${it.message}") }
                }
                startServiceNow(service)
                delay(500)
            }
        }
    }

    /** 写入脚本文件（UTF-8） */
    fun writeScript(serviceId: String, code: String): File {
        val file = JsRuntimeManager.serviceScriptFile(serviceId)
        file.parentFile?.mkdirs()
        file.writeText(code)
        return file
    }

    fun readScript(serviceId: String): String? =
        JsRuntimeManager.serviceScriptFile(serviceId).takeIf { it.exists() }?.readText()

    fun deleteServiceFiles(serviceId: String) {
        JsRuntimeManager.serviceDir(serviceId).deleteRecursively()
    }

    /** 读取服务日志尾部 */
    fun readLogTail(serviceId: String, maxBytes: Int = 64 * 1024): String = runCatching {
        val file = JsRuntimeManager.serviceLogFile(serviceId)
        if (!file.exists()) return@runCatching ""
        val length = file.length()
        val start = (length - maxBytes).coerceAtLeast(0)
        file.inputStream().use { input ->
            if (start > 0) input.skip(start)
            input.readBytes().decodeToString()
        }
    }.getOrDefault("")

    /** 追加一行服务日志（脚本 log、宿主与 HTTP 事件共用） */
    private val logLock = Any()

    fun appendLog(serviceId: String, line: String) {
        Log.i(TAG, "[$serviceId] $line")
        runCatching {
            val stamp = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.getDefault()).format(Date())
            synchronized(logLock) {
                JsRuntimeManager.serviceLogFile(serviceId).appendText("[$stamp] $line\n")
            }
        }
    }

    /** 拉取/更新服务脚本（复用 PythonServiceManager 的实现，目标文件指向 JS 服务目录） */
    suspend fun refreshCode(service: PythonService, force: Boolean = false): Result<Boolean> =
        PythonServiceManager.refreshServiceCode(
            service = service,
            force = force,
            targetFile = JsRuntimeManager.serviceScriptFile(service.id),
        )

    /**
     * 后台自动更新循环：应用运行期间周期检查各 JS 服务的脚本是否到期。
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
                    it.enabled && it.language == PythonService.LANGUAGE_JS
                }
                for (service in services) {
                    val intervalMs = service.refreshIntervalHours.toLong() * 60L * 60L * 1000L
                    val due = !service.isRemoteCode ||
                        intervalMs <= 0 ||
                        System.currentTimeMillis() - service.lastFetchedAt >= intervalMs
                    if (!due) continue

                    refreshCode(service).onSuccess { changed ->
                        if (service.isRemoteCode) {
                            onServiceUpdated(service.copy(lastFetchedAt = System.currentTimeMillis()))
                        }
                        if (changed && servers[service.id]?.isAlive == true) {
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
