package com.github.mytv.android.php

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
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * PHP 服务管理：每个服务一个 [PhpHttpServer] 监听端口，请求经 [PhpExecutor]
 * 在进程内执行用户脚本（单文件 Web 语义，见 assets/php/mytv_runner.php）。
 *
 * 与 Python 服务的差异：脚本不自行监听、不存在“脚本自行退出/秒退循环”，
 * 因此没有崩溃哨兵与自动重启（autoRestart/extraArgs/envVars 对 PHP 不生效）；
 * 停止服务只关监听端口，解释器保持常驻。脚本拉取/更新复用 PythonServiceManager
 * 的 fetchCode/refreshServiceCode（目标文件参数化为 PHP 服务目录）。
 */
object PhpServiceManager {
    private const val TAG = "PhpServiceManager"

    /** 脚本自动更新检查间隔（每个服务的到期判断基于其自身的更新频率） */
    private const val AUTO_REFRESH_TICK_MS = 30 * 60 * 1000L

    sealed class ServiceState {
        data object Stopped : ServiceState()
        data object Starting : ServiceState()
        data class Running(val ready: Boolean, val address: String?) : ServiceState()
        data object Stopping : ServiceState()
        data class Error(val message: String) : ServiceState()
    }

    // 状态 DTO 复用 PythonServiceManager 的 RuntimeInfo/ServiceInfo/Status，
    // 使面板 /api/python/status 能把两类服务混排进同一个数组。

    private val managerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val servers = ConcurrentHashMap<String, PhpHttpServer>()
    private val _states = MutableStateFlow<Map<String, ServiceState>>(emptyMap())
    private val autoRefreshStarted = AtomicBoolean(false)

    val states: StateFlow<Map<String, ServiceState>> = _states.asStateFlow()

    private fun setState(id: String, state: ServiceState) {
        _states.update { it + (id to state) }
    }

    /** 本机回环地址（播放器在本机订阅时使用） */
    fun localUrl(service: PythonService): String = "http://127.0.0.1:${service.port}"

    /** 局域网地址（其他设备订阅时使用） */
    fun lanUrl(service: PythonService): String = "http://${localIpAddress()}:${service.port}"

    /** 把运行时状态与各服务状态整理成面板/设置页需要的 JSON 结构 */
    fun status(services: List<PythonService>): PythonServiceManager.Status {
        val runtimeState = PhpRuntimeManager.checkStatus()
        val runtime = PythonServiceManager.RuntimeInfo(
            supported = PhpRuntimeManager.isDeviceSupported(),
            state = when (runtimeState) {
                is PhpRuntimeManager.State.Ready -> "ready"
                is PhpRuntimeManager.State.NotDownloaded -> "notDownloaded"
                is PhpRuntimeManager.State.Downloading -> "downloading"
                is PhpRuntimeManager.State.Verifying -> "verifying"
                is PhpRuntimeManager.State.Extracting -> "extracting"
                is PhpRuntimeManager.State.Error -> "error"
                is PhpRuntimeManager.State.Unsupported -> "unsupported"
            },
            version = PhpRuntimeManager.VERSION,
            abi = runCatching { PhpRuntimeManager.abi() }.getOrDefault(""),
            error = (runtimeState as? PhpRuntimeManager.State.Error)?.message,
            progress = (runtimeState as? PhpRuntimeManager.State.Downloading)?.progress,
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
                scriptExists = PhpRuntimeManager.serviceScriptFile(svc.id).exists(),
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
                language = PythonService.LANGUAGE_PHP,
                error = (state as? ServiceState.Error)?.message,
            )
        }
        return PythonServiceManager.Status(runtime = runtime, services = infos)
    }

    /** 刷新状态表（读取监听线程存活 + state.json），供 UI/面板轮询 */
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
        val file = PhpRuntimeManager.serviceStateFile(id)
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
        val runtimeState = PhpRuntimeManager.checkStatus()
        if (runtimeState !is PhpRuntimeManager.State.Ready) {
            setState(
                service.id,
                ServiceState.Error(
                    if (PhpRuntimeManager.isDeviceSupported()) "PHP 运行环境未安装" else "需要 Android 7.0+"
                ),
            )
            return
        }
        val script = PhpRuntimeManager.serviceScriptFile(service.id)
        if (!script.exists()) {
            setState(service.id, ServiceState.Error("脚本文件不存在，请在网页面板重新加载代码"))
            return
        }
        PhpExecutor.ensureReady().getOrElse { e ->
            setState(service.id, ServiceState.Error(e.message ?: "PHP 解释器初始化失败"))
            return
        }

        setState(service.id, ServiceState.Starting)
        PhpRuntimeManager.ensureServiceDir(service.id)
        val server = PhpHttpServer(service.id, service.port, service.lanShare)
        if (!server.start()) {
            setState(service.id, ServiceState.Error(server.lastError ?: "启动失败"))
            return
        }
        servers[service.id] = server
        setState(service.id, computeState(service.id))
    }

    /** 请求停止服务：关闭监听端口并等待接受线程退出 */
    fun stopService(id: String) {
        managerScope.launch { stopServiceNow(id) }
    }

    private suspend fun stopServiceNow(id: String) {
        val server = servers[id]
        if (server == null || !server.isAlive) {
            servers.remove(id)
            setState(id, ServiceState.Stopped)
            return
        }
        setState(id, ServiceState.Stopping)
        withContext(Dispatchers.IO) { server.stop() }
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

    /** 应用/服务启动时拉起所有启用的 PHP 服务 */
    fun startEnabledServices(services: List<PythonService>) {
        managerScope.launch {
            val enabled = services.filter { it.enabled && it.language == PythonService.LANGUAGE_PHP }
            if (enabled.isEmpty()) return@launch
            if (PhpRuntimeManager.checkStatus() !is PhpRuntimeManager.State.Ready) return@launch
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
        val file = PhpRuntimeManager.serviceScriptFile(serviceId)
        file.parentFile?.mkdirs()
        file.writeText(code)
        return file
    }

    fun readScript(serviceId: String): String? =
        PhpRuntimeManager.serviceScriptFile(serviceId).takeIf { it.exists() }?.readText()

    fun deleteServiceFiles(serviceId: String) {
        PhpRuntimeManager.serviceDir(serviceId).deleteRecursively()
    }

    /** 读取服务日志尾部 */
    fun readLogTail(serviceId: String, maxBytes: Int = 64 * 1024): String = runCatching {
        val file = PhpRuntimeManager.serviceLogFile(serviceId)
        if (!file.exists()) return@runCatching ""
        val length = file.length()
        val start = (length - maxBytes).coerceAtLeast(0)
        file.inputStream().use { input ->
            if (start > 0) input.skip(start)
            input.readBytes().decodeToString()
        }
    }.getOrDefault("")

    /** 拉取/更新服务脚本（复用 PythonServiceManager 的实现，目标文件指向 PHP 服务目录） */
    suspend fun refreshCode(service: PythonService, force: Boolean = false): Result<Boolean> =
        PythonServiceManager.refreshServiceCode(
            service = service,
            force = force,
            targetFile = PhpRuntimeManager.serviceScriptFile(service.id),
        )

    /**
     * 后台自动更新循环：应用运行期间周期检查各 PHP 服务的脚本是否到期。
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
                    it.enabled && it.language == PythonService.LANGUAGE_PHP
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
