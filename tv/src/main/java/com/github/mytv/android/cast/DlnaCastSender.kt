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
import java.net.URI
import java.util.concurrent.TimeUnit

/**
 * DLNA 投屏发送端（DMC，Digital Media Controller）：
 * SSDP 发现投屏设备 → GET 设备描述 XML 解析 AVTransport 控制地址 →
 * SOAP 下发 SetAVTransportURI + Play 控制目标设备播放。
 */
object DlnaCastSender {

    private val log = Logger.create("DlnaCastSender")

    /** AVTransport 服务类型（SOAP action 命名空间） */
    private const val AV_TRANSPORT_TYPE = "urn:schemas-upnp-org:service:AVTransport:1"

    /** 设备无刷新过期时间（毫秒）：M-SEARCH 每 3 秒一轮，设备在线会持续刷新 */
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

    /** 已发现的投屏设备（按 id 去重，15 秒无刷新过期移除，按名称排序） */
    val devices: StateFlow<List<CastDevice>> = _devices.asStateFlow()

    private val _activeDevice = MutableStateFlow<CastDevice?>(null)

    /** 当前投屏目标 */
    val activeDevice: StateFlow<CastDevice?> = _activeDevice.asStateFlow()

    private val _state = MutableStateFlow(CastState.IDLE)

    /** 投屏状态 */
    val state: StateFlow<CastState> = _state.asStateFlow()

    /** 发现表：UDN → 条目 */
    private class Entry(
        var location: String,
        var device: CastDevice?,
        var lastSeen: Long,
    )

    private val entries = LinkedHashMap<String, Entry>()
    private val pendingFetch = mutableSetOf<String>()
    private var scanner: Ssdp.SsdpScanner? = null
    private var pruneJob: Job? = null

    /** 开始扫描（幂等）：周期 M-SEARCH + 被动收 NOTIFY */
    fun startScan() {
        if (scanner != null) return
        val s = Ssdp.SsdpScanner(scope, ::onAnnouncement)
        scanner = s
        s.start(Globals.context)
        pruneJob = scope.launch {
            while (isActive) {
                delay(1_000L)
                pruneExpired()
            }
        }
    }

    /** 停止扫描并清空设备列表 */
    fun stopScan() {
        scanner?.stop()
        scanner = null
        pruneJob?.cancel()
        pruneJob = null
        synchronized(entries) {
            entries.clear()
        }
        _devices.value = emptyList()
    }

    /** SSDP 通告回调（IO 线程）：刷新在线时间，新设备或地址变化时拉取描述 XML */
    private fun onAnnouncement(announcement: Ssdp.SsdpAnnouncement) {
        val id = Ssdp.usnToUdn(announcement.usn) ?: return
        val now = System.currentTimeMillis()
        var toFetch: String? = null
        synchronized(entries) {
            val entry = entries[id]
            when {
                !announcement.alive -> entries.remove(id)
                entry == null -> {
                    if (announcement.location.isNotBlank()) {
                        entries[id] = Entry(announcement.location, null, now)
                        toFetch = announcement.location
                    }
                }
                entry.location != announcement.location -> {
                    // 描述地址变化（设备换 IP/端口），重新拉取
                    entry.location = announcement.location
                    entry.device = null
                    entry.lastSeen = now
                    toFetch = announcement.location
                }
                else -> entry.lastSeen = now
            }
        }
        if (toFetch != null) {
            emitDevices()
            fetchDescription(id, toFetch!!)
        } else if (!announcement.alive) {
            emitDevices()
        }
    }

    /** 移除 15 秒无刷新的设备（设备离线后不再响应 M-SEARCH 也不发 byebye 的兜底） */
    private fun pruneExpired() {
        val now = System.currentTimeMillis()
        var changed = false
        synchronized(entries) {
            val it = entries.entries.iterator()
            while (it.hasNext()) {
                if (now - it.next().value.lastSeen > DEVICE_EXPIRE_MS) {
                    it.remove()
                    changed = true
                }
            }
        }
        if (changed) emitDevices()
    }

    private fun emitDevices() {
        _devices.value = synchronized(entries) {
            entries.values.mapNotNull { it.device }.sortedBy { it.name }
        }
    }

    /** 拉取设备描述 XML，解析 friendlyName 与 AVTransport 控制地址 */
    private fun fetchDescription(id: String, location: String) {
        scope.launch {
            if (!synchronized(pendingFetch) { pendingFetch.add(id) }) return@launch
            try {
                val xml = withContext(Dispatchers.IO) {
                    client.newCall(Request.Builder().url(location).build()).execute().use { resp ->
                        if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                        resp.body?.string().orEmpty()
                    }
                }
                val host = runCatching { URI(location).host }.getOrNull().orEmpty()
                val device = parseDescription(id, xml, location, host) ?: return@launch
                var changed = false
                synchronized(entries) {
                    val entry = entries[id] ?: return@synchronized
                    if (entry.location == location) {
                        entry.device = device
                        changed = true
                    }
                }
                if (changed) {
                    log.i("发现投屏设备: ${device.name} -> ${device.controlUrl}")
                    emitDevices()
                }
            } catch (e: Exception) {
                log.w("设备描述拉取失败($location): ${e.message}")
            } finally {
                synchronized(pendingFetch) { pendingFetch.remove(id) }
            }
        }
    }

    /** 解析设备描述 XML：friendlyName + AVTransport 的 controlURL/eventSubURL（相对地址按 LOCATION 基址拼绝对） */
    private fun parseDescription(id: String, xml: String, location: String, host: String): CastDevice? {
        val name = Regex("<friendlyName>(.*?)</friendlyName>", RegexOption.DOT_MATCHES_ALL)
            .find(xml)?.groupValues?.get(1)?.trim()
            ?.let { CastXml.unescape(it) }
            ?.takeIf { it.isNotBlank() }
            ?: host.takeIf { it.isNotBlank() }
            ?: location
        val service = Regex("<service>(.*?)</service>", RegexOption.DOT_MATCHES_ALL)
            .findAll(xml)
            .firstOrNull { it.groupValues[1].contains("AVTransport") }
            ?.groupValues?.get(1)
            ?: run {
                log.w("设备描述未找到 AVTransport 服务: $name")
                return null
            }
        val controlUrl = service.tag("controlURL")?.resolveUrl(location) ?: run {
            log.w("AVTransport 缺少 controlURL: $name")
            return null
        }
        val eventUrl = service.tag("eventSubURL")?.resolveUrl(location)
        return CastDevice(
            id = id,
            name = name,
            host = host,
            controlUrl = controlUrl,
            eventUrl = eventUrl,
        )
    }

    /** 取 XML 块里的单个标签文本 */
    private fun String.tag(name: String): String? =
        Regex("<$name>(.*?)</$name>", RegexOption.DOT_MATCHES_ALL)
            .find(this)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotBlank() }

    /** 相对地址按基址拼绝对，已是绝对地址则原样返回 */
    private fun String.resolveUrl(base: String): String =
        runCatching { URI(base).resolve(this.trim()).toString() }.getOrElse { this }

    /**
     * 投屏到目标设备：SetAVTransportURI（带 DIDL Lite 元数据 dc:title）→ Play。
     * 成功后状态进入 CASTING；任一步失败置 FAILED。
     */
    suspend fun cast(device: CastDevice, url: String, title: String) {
        _state.value = CastState.CONNECTING
        _activeDevice.value = device
        try {
            val metadata = didlLite(title, url)
            soapAction(
                device.controlUrl, "SetAVTransportURI",
                "<InstanceID>0</InstanceID>" +
                    "<CurrentURI>${CastXml.escape(url)}</CurrentURI>" +
                    "<CurrentURIMetaData>${CastXml.escape(metadata)}</CurrentURIMetaData>",
            )
            soapAction(
                device.controlUrl, "Play",
                "<InstanceID>0</InstanceID><Speed>1</Speed>",
            )
            log.i("投屏成功: ${device.name} -> $url")
            _state.value = CastState.CASTING
        } catch (e: Exception) {
            log.e("投屏失败: ${device.name} -> $url", e)
            _state.value = CastState.FAILED
        }
    }

    /** 断开投屏：对当前目标下发 Stop（失败不影响回 IDLE） */
    suspend fun disconnect() {
        val device = _activeDevice.value
        if (device != null) {
            runCatching {
                soapAction(device.controlUrl, "Stop", "<InstanceID>0</InstanceID>")
            }.onFailure { log.w("Stop 下发失败: ${it.message}") }
        }
        _activeDevice.value = null
        _state.value = CastState.IDLE
    }

    /** SOAP 1.1 控制动作：POST controlURL，超时 3 秒，HTTP 非 2xx 或 SOAP fault 视为失败 */
    private suspend fun soapAction(controlUrl: String, action: String, args: String) =
        withContext(Dispatchers.IO) {
            val envelope = """
                <?xml version="1.0" encoding="utf-8"?>
                <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
                <s:Body>
                <u:$action xmlns:u="$AV_TRANSPORT_TYPE">
                $args
                </u:$action>
                </s:Body>
                </s:Envelope>
            """.trimIndent()
            val request = Request.Builder()
                .url(controlUrl)
                .header("Content-Type", "text/xml; charset=utf-8")
                .header("SOAPAction", "\"$AV_TRANSPORT_TYPE#$action\"")
                .post(envelope.toRequestBody("text/xml; charset=utf-8".toMediaType()))
                .build()
            client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("SOAP $action HTTP ${resp.code}")
                // 个别设备 200 也回 fault
                if (resp.body?.string().orEmpty().contains("<faultcode>")) {
                    throw IOException("SOAP $action fault")
                }
            }
        }

    /** DIDL Lite 元数据（SOAP 正文里整体再转义一次） */
    private fun didlLite(title: String, url: String) = """
        <?xml version="1.0" encoding="utf-8"?>
        <DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/">
        <item id="0" parentID="-1" restricted="1">
        <dc:title>${CastXml.escape(title)}</dc:title>
        <upnp:class>object.item.videoItem</upnp:class>
        <res>${CastXml.escape(url)}</res>
        </item>
        </DIDL-Lite>
    """.trimIndent()
}
