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
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * AirPlay 视频投屏发送端（经典 /play 推送，无加密）：
 * mDNS 发现 _airplay._tcp 服务 → HTTP POST /play 推送视频地址。
 */
object AirPlaySender {

    private val log = Logger.create("AirPlaySender")

    /** 设备无刷新过期时间（毫秒）：PTR 查询每 3 秒一轮，设备在线会持续刷新 */
    private const val DEVICE_EXPIRE_MS = 15_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(3, TimeUnit.SECONDS)
            .writeTimeout(3, TimeUnit.SECONDS)
            .build()
    }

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

    /** 开始扫描（幂等）：周期 PTR 查询 + 被动收通告；excludeInstance 排除本机接收端 */
    fun startScan() {
        if (querier != null) return
        val q = Mdns.MdnsQuerier(scope, ::onService, excludeInstance = Mdns.deviceInstanceName())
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
        val name = service.txt["name"]?.takeIf { it.isNotBlank() } ?: service.instance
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
            log.i("发现 AirPlay 设备: $name -> ${service.host}:${service.port}")
            emitDevices()
        }
    }

    private fun device(service: Mdns.MdnsService, name: String) = CastDevice(
        id = service.instance,
        name = name,
        host = service.host,
        controlUrl = "http://${service.host}:${service.port}",
        protocol = CastProtocol.AIRPLAY,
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
     * 投屏到目标设备：POST /play 推送视频地址（经典 AirPlay 文本参数格式）。
     * HTTP 2xx 即成功进入 CASTING；title 无对应字段，仅日志。
     */
    suspend fun cast(device: CastDevice, url: String, title: String) {
        _state.value = CastState.CONNECTING
        _activeDevice.value = device
        try {
            httpPost("${device.controlUrl.trimEnd('/')}/play", "Content-Location: $url\nStart-Position: 0\n")
            log.i("投屏成功($title): ${device.name} -> $url")
            _state.value = CastState.CASTING
        } catch (e: Exception) {
            log.e("投屏失败: ${device.name} -> $url", e)
            _state.value = CastState.FAILED
        }
    }

    /** 断开投屏：对当前目标 POST /stop 后回 IDLE（失败不影响状态复位） */
    suspend fun disconnect() {
        val device = _activeDevice.value
        if (device != null) {
            runCatching {
                httpPost("${device.controlUrl.trimEnd('/')}/stop", "")
            }.onFailure { log.w("Stop 下发失败: ${it.message}") }
        }
        _activeDevice.value = null
        _state.value = CastState.IDLE
    }

    /** POST text/parameters 正文，超时 3 秒，HTTP 非 2xx 视为失败 */
    private suspend fun httpPost(url: String, body: String) = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .header("Content-Type", "text/parameters")
            .header("User-Agent", "MediaControl/1.0")
            .post(body.toRequestBody("text/parameters".toMediaType()))
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("AirPlay HTTP ${response.code}")
        }
    }
}
