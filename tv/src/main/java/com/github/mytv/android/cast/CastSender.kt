package com.github.mytv.android.cast

import com.github.mytv.core.data.utils.Globals
import com.github.mytv.core.data.utils.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URI

/**
 * Google Cast 投屏发送端（自研 CASTV2，不走 GMS）：
 * mDNS 发现 _googlecast._tcp 服务 → [CastV2Client] TLS 会话 LAUNCH + LOAD 推流。
 */
object CastSender {

    private val log = Logger.create("CastSender")

    /** 设备无刷新过期时间（毫秒）：PTR 查询每 3 秒一轮，设备在线会持续刷新 */
    private const val DEVICE_EXPIRE_MS = 15_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _devices = MutableStateFlow<List<CastDevice>>(emptyList())

    /** 已发现的投屏设备（按实例名去重，15 秒无刷新过期移除，按名称排序） */
    val devices: StateFlow<List<CastDevice>> = _devices.asStateFlow()

    private val _activeDevice = MutableStateFlow<CastDevice?>(null)

    /** 当前投屏目标 */
    val activeDevice: StateFlow<CastDevice?> = _activeDevice.asStateFlow()

    private val _state = MutableStateFlow(CastState.IDLE)

    /** 投屏状态 */
    val state: StateFlow<CastState> = _state.asStateFlow()

    /** 发现表：实例名 → 条目 */
    private class Entry(var device: CastDevice, var lastSeen: Long)

    private val entries = LinkedHashMap<String, Entry>()
    private var querier: Mdns.MdnsQuerier? = null
    private var pruneJob: Job? = null

    /** 投屏会话（成功后持有复用，断开时 STOP + 关闭） */
    private var client: CastV2Client? = null

    /** 开始扫描（幂等）：周期 PTR 查询 + 被动收通告；本机不接收 Cast，无需排除自己 */
    fun startScan() {
        if (querier != null) return
        val q = Mdns.MdnsQuerier(scope, ::onService, serviceType = Mdns.GOOGLE_CAST_SERVICE)
        querier = q
        q.start(Globals.context)
        pruneJob = scope.launch {
            while (isActive) {
                delay(1_000L)
                pruneExpired()
            }
        }
    }

    /** 停止扫描并清空设备列表 */
    fun stopScan() {
        querier?.stop()
        querier = null
        pruneJob?.cancel()
        pruneJob = null
        synchronized(entries) {
            entries.clear()
        }
        _devices.value = emptyList()
    }

    /** mDNS 服务回调（IO 线程）：按实例名去重刷新，地址/名称变化时更新设备 */
    private fun onService(service: Mdns.MdnsService) {
        val name = service.txt["fn"]?.takeIf { it.isNotBlank() } ?: service.instance
        val now = System.currentTimeMillis()
        var changed = false
        synchronized(entries) {
            val entry = entries[service.instance]
            if (entry == null) {
                entries[service.instance] = Entry(device(service, name), now)
                changed = true
            } else {
                entry.lastSeen = now
                val device = device(service, name)
                if (entry.device != device) {
                    entry.device = device
                    changed = true
                }
            }
        }
        if (changed) {
            log.i("发现 Cast 设备: $name -> ${service.host}:${service.port}")
            emitDevices()
        }
    }

    private fun device(service: Mdns.MdnsService, name: String) = CastDevice(
        id = service.instance,
        name = name,
        host = service.host,
        controlUrl = "http://${service.host}:${service.port}",
        protocol = CastProtocol.GOOGLE_CAST,
    )

    /** 移除 15 秒无刷新的设备（设备离线后不再应答的兜底） */
    private fun pruneExpired() {
        val now = System.currentTimeMillis()
        var changed = false
        synchronized(entries) {
            val iterator = entries.entries.iterator()
            while (iterator.hasNext()) {
                if (now - iterator.next().value.lastSeen > DEVICE_EXPIRE_MS) {
                    iterator.remove()
                    changed = true
                }
            }
        }
        if (changed) emitDevices()
    }

    private fun emitDevices() {
        _devices.value = synchronized(entries) {
            entries.values.map { it.device }.sortedBy { it.name }
        }
    }

    /**
     * 投屏到目标设备：CastV2Client LAUNCH 默认接收器 + LOAD 视频地址。
     * 成功保持会话进入 CASTING（断开时 STOP）；失败置 FAILED。title 仅日志（LOAD 无标题字段）。
     */
    suspend fun cast(device: CastDevice, url: String, title: String) {
        _state.value = CastState.CONNECTING
        _activeDevice.value = device
        // 上一个会话的关闭会写 TLS close_notify（网络写）；cast() 由投屏面板在主线程调用，
        // 关闭放到 IO 上做。每次投屏本来就新建连接，这里不等旧连接收尾。
        val previous = client
        client = null
        withContext(Dispatchers.IO) { previous?.let { runCatching { it.close() } } }
        try {
            // 端口来自 mDNS SRV，存于 controlUrl；host 用 mDNS 解析出的 IP
            val port = runCatching { URI(device.controlUrl).port }.getOrNull()?.takeIf { it > 0 }
                ?: throw IllegalStateException("Cast 端口缺失: ${device.controlUrl}")
            val castClient = CastV2Client(device.host, port)
            when (val result = castClient.launchAndLoad(url)) {
                is CastV2Result.Success -> {
                    client = castClient
                    log.i("投屏成功($title): ${device.name} -> $url")
                    _state.value = CastState.CASTING
                }
                is CastV2Result.Failure -> {
                    log.e("投屏失败: ${device.name} -> $url (${result.message})")
                    _state.value = CastState.FAILED
                }
            }
        } catch (e: Exception) {
            log.e("投屏失败: ${device.name} -> $url", e)
            _state.value = CastState.FAILED
        }
    }

    /** 断开投屏：对会话发 STOP 后关闭（失败不影响状态复位） */
    suspend fun disconnect() {
        val castClient = client
        client = null
        if (castClient != null) {
            runCatching { castClient.stop() }
                .onFailure { log.w("Stop 下发失败: ${it.message}") }
        }
        _activeDevice.value = null
        _state.value = CastState.IDLE
    }
}
