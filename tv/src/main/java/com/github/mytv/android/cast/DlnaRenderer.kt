package com.github.mytv.android.cast

import android.content.Context
import android.net.ConnectivityManager
import com.github.mytv.core.data.utils.Globals
import com.github.mytv.core.data.utils.Logger
import com.github.mytv.core.data.utils.SP
import com.koushikdutta.async.AsyncServer
import com.koushikdutta.async.http.AsyncHttpClient
import com.koushikdutta.async.http.AsyncHttpPost
import com.koushikdutta.async.http.body.StringBody
import com.koushikdutta.async.http.server.AsyncHttpServer
import com.koushikdutta.async.http.server.AsyncHttpServerRequest
import com.koushikdutta.async.http.server.AsyncHttpServerResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URI
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

/**
 * DLNA 投屏接收端（DMR，Digital Media Renderer）：
 * 本地 HTTP 服务承载设备描述 / SCPD / SOAP 控制 / GENA 事件，
 * SSDP 由 [Ssdp.SsdpResponder] 通告出去。收到 SetAVTransportURI 后回调 [onPlayRequest]。
 * 同一 HTTP 服务同时说 AirPlay：/play /stop /rate /scrub /server-info 路由 +
 * mDNS 由 [Mdns.MdnsResponder] 通告出去（收到 AirPlay /play 同样回调 [onPlayRequest]）。
 */
object DlnaRenderer {

    private val log = Logger.create("DlnaRenderer")

    /** UDN 持久化 key（随机 UUID 存 SP，跨重启稳定） */
    private const val UUID_SP_KEY = "CAST_RECEIVER_UUID"

    /** AirPlay 接收端 deviceid 持久化 key（随机 MAC 格式，跨重启稳定） */
    private const val AIRPLAY_DEVICEID_SP_KEY = "CAST_AIRPLAY_DEVICEID"

    /** UPnP 推荐的本机服务起始端口 */
    private const val DEFAULT_PORT = 49152

    private const val SERVICE_AVTRANSPORT = "AVTransport"
    private const val SERVICE_RENDERING_CONTROL = "RenderingControl"
    private const val SERVICE_CONNECTION_MANAGER = "ConnectionManager"

    private const val TRANSPORT_STOPPED = "STOPPED"
    private const val TRANSPORT_PLAYING = "PLAYING"
    private const val TRANSITIONING = "TRANSITIONING"
    private const val PAUSED_PLAYBACK = "PAUSED_PLAYBACK"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var server: AsyncHttpServer? = null
    private var responder: Ssdp.SsdpResponder? = null
    private var airplayResponder: Mdns.MdnsResponder? = null
    private var sweepJob: Job? = null

    @Volatile private var running = false
    /** 经典 AirPlay mDNS 通告是否在跑（原生核心接管后由服务据此重建 DLNA，撤掉旧通告） */
    @Volatile private var classicAirplayAdvertised = false
    @Volatile private var udn: String = ""
    @Volatile private var port = 0
    /** AirPlay deviceid（TXT 通告与 /server-info 用，start 时初始化） */
    @Volatile private var airplayDeviceId = ""

    /** 传输状态机（AVTransport TransportState） */
    @Volatile private var transportState = TRANSPORT_STOPPED
    @Volatile private var currentUri = ""
    @Volatile private var volume = 100
    @Volatile private var mute = false

    /** 收到投屏播放请求（SetAVTransportURI 成功后触发，AsyncServer 线程回调） */
    var onPlayRequest: ((url: String, title: String) -> Unit)? = null

    /** GENa 订阅（按服务路径分组） */
    private class Subscription(
        val sid: String,
        val callbackUrl: String,
        @Volatile var expiresAt: Long,
        val seq: AtomicInteger = AtomicInteger(0),
    )

    private val subscriptions = ConcurrentHashMap<String, CopyOnWriteArrayList<Subscription>>()

    fun start(context: Context, airplayEnabled: Boolean = true) {
        if (running) return
        running = true
        udn = ensureUdn()
        try {
            val s = AsyncHttpServer()
            setupRoutes(s, airplayEnabled)
            port = try {
                s.listen(AsyncServer.getDefault(), DEFAULT_PORT).localPort
            } catch (e: Exception) {
                // 端口被占换 0（系统分配）重试一次
                log.w("端口 $DEFAULT_PORT 被占，改由系统分配: ${e.message}")
                s.listen(AsyncServer.getDefault(), 0).localPort
            }
            server = s
            val location = "http://${localIpAddress()}:$port/desc.xml"
            log.i("DLNA 接收端启动: $location ($udn)")
            CastStatus.dlnaRunning = true
            CastStatus.dlnaPort = port
            responder = Ssdp.SsdpResponder(udn) { location }.also { it.start(context) }
            sweepJob = scope.launch {
                while (isActive) {
                    delay(60_000L)
                    sweepExpired()
                }
            }
            // AirPlay 接收端：同一 HTTP 服务加路由，mDNS 通告实例名与端口。
            // 原生核心（AirPlayNative）可用时由调用方传 airplayEnabled=false，
            // AirPlay 改走 libplay（_raop._tcp/_airplay._tcp 双服务、镜像/音频/视频推送）。
            if (airplayEnabled) {
                airplayDeviceId = ensureAirPlayDeviceId()
                val airplayInstance = Mdns.deviceInstanceName()
                airplayResponder = Mdns.MdnsResponder(
                    instance = airplayInstance,
                    port = port,
                    txt = mapOf(
                        "deviceid" to airplayDeviceId,
                        "features" to "0x1",
                        "model" to "AppleTV3,2",
                        "srcvers" to "220.68",
                        "flags" to "0x4",
                        "pi" to UUID.randomUUID().toString(),
                    ),
                    ipProvider = { localIpAddress() },
                ).also { it.start(context) }
                classicAirplayAdvertised = true
                log.i("AirPlay 接收端启动: $airplayInstance :$port")
            }
        } catch (e: Exception) {
            log.e("DLNA 接收端启动失败", e)
            CastStatus.dlnaRunning = false
            CastStatus.dlnaPort = 0
            stop()
        }
    }

    fun stop() {
        sweepJob?.cancel()
        sweepJob = null
        responder?.stop()
        responder = null
        airplayResponder?.stop()
        airplayResponder = null
        classicAirplayAdvertised = false
        runCatching { server?.stop() }
        server = null
        subscriptions.clear()
        transportState = TRANSPORT_STOPPED
        running = false
        CastStatus.dlnaRunning = false
        CastStatus.dlnaPort = 0
    }

    fun isRunning(): Boolean = running

    /** 运行中的 DLNA 是否仍在通告经典 AirPlay（原生核心接管时应为 false） */
    fun isClassicAirplayAdvertised(): Boolean = classicAirplayAdvertised

    // ------------------------------------------------------------------
    // HTTP 路由
    // ------------------------------------------------------------------

    private fun setupRoutes(server: AsyncHttpServer, airplayEnabled: Boolean) {
        server.get("/desc.xml") { _, response ->
            sendXml(response, descriptionXml(udn))
        }
        server.get("/scpd/AVTransport.xml") { _, response ->
            sendXml(response, SCPD_AVTRANSPORT)
        }
        server.get("/scpd/RenderingControl.xml") { _, response ->
            sendXml(response, SCPD_RENDERING_CONTROL)
        }
        server.get("/scpd/ConnectionManager.xml") { _, response ->
            sendXml(response, SCPD_CONNECTION_MANAGER)
        }

        // SOAP 控制：text/xml 不在 AndroidAsync 内建解析范围，显式给 StringBody provider
        server.addAction("POST", "/control/AVTransport", { request, response ->
            handleAvTransport(request, response)
        }) { StringBody() }
        server.addAction("POST", "/control/RenderingControl", { request, response ->
            handleRenderingControl(request, response)
        }) { StringBody() }
        server.addAction("POST", "/control/ConnectionManager", { request, response ->
            handleConnectionManager(request, response)
        }) { StringBody() }

        // GENa 事件订阅（个别发送端用 GET 发起）
        for (service in listOf(SERVICE_AVTRANSPORT, SERVICE_RENDERING_CONTROL)) {
            val path = "/event/$service"
            server.addAction("SUBSCRIBE", path, { request, response ->
                handleSubscribe(request, response, service)
            }) { StringBody() }
            server.addAction("GET", path, { request, response ->
                handleSubscribe(request, response, service)
            }) { StringBody() }
            server.addAction("UNSUBSCRIBE", path, { request, response ->
                handleUnsubscribe(request, response, service)
            }) { StringBody() }
        }

        // AirPlay 接收（与 DLNA 共用同一 HTTP 服务，不另起端口）。
        // 正文为 text/parameters，不在 AndroidAsync 内建解析范围，显式给 StringBody provider。
        // 路由按去 query 的纯路径匹配（AndroidAsync 先 split('?') 再 URLDecoder.decode），
        // POST /rate?value=1 能命中 "/rate"，query 参数走 request.query。
        // 原生核心接管时（airplayEnabled=false）不注册，避免与 libplay 的 /play 语义重叠。
        if (airplayEnabled) {
            server.addAction("POST", "/play", { request, response ->
                handleAirPlayPlay(request, response)
            }) { StringBody() }
            server.addAction("POST", "/stop", { _, response ->
                setTransportState(TRANSPORT_STOPPED)
                response.send("")
            }) { StringBody() }
            server.addAction("POST", "/rate", { request, response ->
                handleAirPlayRate(request, response)
            }) { StringBody() }
            server.addAction("POST", "/scrub", { _, response ->
                // 位置控制忽略
                response.send("")
            }) { StringBody() }
            server.get("/server-info") { _, response ->
                response.setContentType("text/x-apple-plist+xml")
                response.send(serverInfoPlist())
            }
        }
    }

    private fun sendXml(response: AsyncHttpServerResponse, xml: String) {
        response.setContentType("text/xml; charset=utf-8")
        response.send(xml)
    }

    // ------------------------------------------------------------------
    // AirPlay 接收（与 DLNA 共用同一 HTTP 服务）
    // ------------------------------------------------------------------

    /** AirPlay /play：正文按行解析取 "Content-Location: <url>"（text/parameters 格式） */
    private fun handleAirPlayPlay(request: AsyncHttpServerRequest, response: AsyncHttpServerResponse) {
        val body = request.getBody<StringBody>().get().orEmpty()
        val url = body.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.startsWith("Content-Location:", ignoreCase = true) }
            ?.substringAfter(':')
            ?.trim()
            .orEmpty()
        if (url.isNotEmpty()) {
            val title = hostOf(url) ?: url
            currentUri = url
            setTransportState(TRANSPORT_PLAYING)
            log.i("收到 AirPlay 播放请求: $title -> $url")
            runCatching { onPlayRequest?.invoke(url, title) }
                .onFailure { log.w("onPlayRequest 回调失败: ${it.message}") }
        } else {
            log.w("AirPlay /play 缺少 Content-Location")
        }
        response.send("")
    }

    /** AirPlay /rate：query 参数 value≈1 继续/开始播放，≈0 暂停 */
    private fun handleAirPlayRate(request: AsyncHttpServerRequest, response: AsyncHttpServerResponse) {
        val rate = request.query.getString("value")?.toDoubleOrNull()
        if (rate != null) {
            if (rate < 0.5) setTransportState(PAUSED_PLAYBACK) else setTransportState(TRANSPORT_PLAYING)
        }
        response.send("")
    }

    /** AirPlay /server-info 应答 plist（经典 AirPlay v1 最小集，Features=0x1 仅视频） */
    private fun serverInfoPlist(): String = """
        <?xml version="1.0" encoding="UTF-8"?>
        <!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
        <plist version="1.0">
        <dict>
        <key>DeviceID</key>
        <string>$airplayDeviceId</string>
        <key>Features</key>
        <integer>1</integer>
        <key>Model</key>
        <string>AppleTV3,2</string>
        <key>ModelName</key>
        <string>Apple TV</string>
        <key>Protocols</key>
        <string>v1</string>
        </dict>
        </plist>
    """.trimIndent()

    /** 生成或读取 AirPlay deviceid（随机 6 字节 MAC 大写冒号格式，存 SP 跨重启稳定） */
    /** 生成或读取 AirPlay deviceid（原生核心 init 与经典 /play 路由共用同一值） */
    fun ensureAirPlayDeviceId(): String {
        val saved = SP.getString(AIRPLAY_DEVICEID_SP_KEY, "")
        if (saved.isNotBlank()) return saved
        val bytes = Random.nextBytes(ByteArray(6))
        val id = bytes.joinToString(":") { (it.toInt() and 0xFF).toString(16).padStart(2, '0').uppercase() }
        SP.putString(AIRPLAY_DEVICEID_SP_KEY, id)
        return id
    }

    // ------------------------------------------------------------------
    // SOAP：AVTransport
    // ------------------------------------------------------------------

    private fun handleAvTransport(request: AsyncHttpServerRequest, response: AsyncHttpServerResponse) {
        val body = request.getBody<StringBody>().get().orEmpty()
        when (val action = actionName(request, body)) {
            "SetAVTransportURI" -> {
                val url = body.tag("CurrentURI")?.let { CastXml.unescape(it) }.orEmpty()
                if (url.isBlank()) {
                    sendSoapFault(response, Ssdp.NT_AVTRANSPORT)
                    return
                }
                // 元数据可能为空、可能 HTML 转义（多层）、可能 CDATA 包裹，解析要稳
                val metadata = body.tag("CurrentURIMetaData")?.let { CastXml.unescapeDeep(it) }.orEmpty()
                val title = metadataTitle(metadata) ?: hostOf(url) ?: url
                currentUri = url
                setTransportState(TRANSITIONING)
                sendSoapSuccess(response, Ssdp.NT_AVTRANSPORT, "SetAVTransportURI")
                log.i("收到投屏播放请求: $title -> $url")
                runCatching { onPlayRequest?.invoke(url, title) }
                    .onFailure { log.w("onPlayRequest 回调失败: ${it.message}") }
            }
            "Play" -> {
                setTransportState(TRANSPORT_PLAYING)
                sendSoapSuccess(response, Ssdp.NT_AVTRANSPORT, "Play")
            }
            "Pause" -> {
                setTransportState(PAUSED_PLAYBACK)
                sendSoapSuccess(response, Ssdp.NT_AVTRANSPORT, "Pause")
            }
            "Stop" -> {
                setTransportState(TRANSPORT_STOPPED)
                sendSoapSuccess(response, Ssdp.NT_AVTRANSPORT, "Stop")
            }
            "Seek" -> sendSoapSuccess(response, Ssdp.NT_AVTRANSPORT, "Seek")
            "GetPositionInfo" -> sendSoapSuccess(response, Ssdp.NT_AVTRANSPORT, "GetPositionInfo", """
                <Track>1</Track>
                <TrackDuration>00:00:00</TrackDuration>
                <TrackMetaData></TrackMetaData>
                <TrackURI>${CastXml.escape(currentUri)}</TrackURI>
                <RelTime>00:00:00</RelTime>
                <AbsTime>00:00:00</AbsTime>
                <RelCount>2147483647</RelCount>
                <AbsCount>2147483647</AbsCount>
            """.trimIndent())
            "GetTransportInfo" -> sendSoapSuccess(response, Ssdp.NT_AVTRANSPORT, "GetTransportInfo", """
                <CurrentTransportState>$transportState</CurrentTransportState>
                <CurrentTransportStatus>OK</CurrentTransportStatus>
                <CurrentSpeed>1</CurrentSpeed>
            """.trimIndent())
            else -> {
                log.w("未支持的 AVTransport 动作: $action")
                sendSoapFault(response, Ssdp.NT_AVTRANSPORT)
            }
        }
    }

    // ------------------------------------------------------------------
    // SOAP：RenderingControl
    // ------------------------------------------------------------------

    private fun handleRenderingControl(request: AsyncHttpServerRequest, response: AsyncHttpServerResponse) {
        val body = request.getBody<StringBody>().get().orEmpty()
        when (val action = actionName(request, body)) {
            "SetVolume" -> {
                body.tag("DesiredVolume")?.toIntOrNull()?.let { volume = it.coerceIn(0, 100) }
                sendSoapSuccess(response, Ssdp.NT_RENDERING_CONTROL, "SetVolume")
                notifySubscribers(SERVICE_RENDERING_CONTROL, renderingControlEventBody())
            }
            "GetVolume" -> sendSoapSuccess(
                response, Ssdp.NT_RENDERING_CONTROL, "GetVolume",
                "<CurrentVolume>$volume</CurrentVolume>",
            )
            "SetMute" -> {
                body.tag("DesiredMute")?.let { mute = it.equals("true", true) || it == "1" }
                sendSoapSuccess(response, Ssdp.NT_RENDERING_CONTROL, "SetMute")
                notifySubscribers(SERVICE_RENDERING_CONTROL, renderingControlEventBody())
            }
            "GetMute" -> sendSoapSuccess(
                response, Ssdp.NT_RENDERING_CONTROL, "GetMute",
                "<CurrentMute>${if (mute) 1 else 0}</CurrentMute>",
            )
            else -> {
                log.w("未支持的 RenderingControl 动作: $action")
                sendSoapFault(response, Ssdp.NT_RENDERING_CONTROL)
            }
        }
    }

    // ------------------------------------------------------------------
    // SOAP：ConnectionManager
    // ------------------------------------------------------------------

    private fun handleConnectionManager(request: AsyncHttpServerRequest, response: AsyncHttpServerResponse) {
        when (val action = actionName(request, request.getBody<StringBody>().get().orEmpty())) {
            "GetProtocolInfo" -> sendSoapSuccess(
                response, Ssdp.NT_CONNECTION_MANAGER, "GetProtocolInfo",
                "<Source/><Sink>http-get:*:*:*,http-get:*:video/*:*,http-get:*:audio/*:*,http-get:*:image/*:*</Sink>",
            )
            else -> {
                log.w("未支持的 ConnectionManager 动作: $action")
                sendSoapFault(response, Ssdp.NT_CONNECTION_MANAGER)
            }
        }
    }

    // ------------------------------------------------------------------
    // SOAP 公共
    // ------------------------------------------------------------------

    /** 优先取 SOAPACTION 头（"urn:...#Action"，可能带引号），缺失时从正文 u:Action 兜底 */
    private fun actionName(request: AsyncHttpServerRequest, body: String): String? {
        request.headers.get("SOAPACTION")?.removeSurrounding("\"")?.substringAfterLast('#')
            ?.takeIf { it.isNotBlank() }?.let { return it }
        return Regex("<u:([A-Za-z]+)").find(body)?.groupValues?.get(1)
    }

    /** 取 XML 正文里的单个参数标签文本 */
    private fun String.tag(name: String): String? =
        Regex("<$name>(.*?)</$name>", RegexOption.DOT_MATCHES_ALL)
            .find(this)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotBlank() }

    /** 从 DIDL Lite 元数据取 dc:title（调用前已做 SOAP 层反转义） */
    private fun metadataTitle(metadata: String): String? {
        if (metadata.isBlank()) return null
        var xml = metadata.trim()
        if (xml.startsWith("<![CDATA[")) {
            xml = xml.removePrefix("<![CDATA[").removeSuffix("]]>").trim()
        }
        return Regex("<dc:title[^>]*>(.*?)</dc:title>", RegexOption.DOT_MATCHES_ALL)
            .find(xml)?.groupValues?.get(1)?.trim()
            ?.takeIf { it.isNotBlank() }
            ?.let { CastXml.unescape(it) }
    }

    private fun hostOf(url: String): String? =
        runCatching { URI(url).host?.takeIf { it.isNotBlank() } }.getOrNull()

    private fun sendSoapSuccess(
        response: AsyncHttpServerResponse,
        serviceType: String,
        action: String,
        result: String = "",
    ) {
        response.setContentType("text/xml; charset=utf-8")
        response.send(soapEnvelope(serviceType, action, result))
    }

    /** 未知动作：HTTP 500 + SOAP fault（UPnP errorCode 401 Invalid Action） */
    private fun sendSoapFault(response: AsyncHttpServerResponse, serviceType: String) {
        response.setContentType("text/xml; charset=utf-8")
        response.code(500).send(
            """
                <?xml version="1.0" encoding="utf-8"?>
                <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
                <s:Body>
                <s:Fault>
                <faultcode>s:Client</faultcode>
                <faultstring>UPnPError</faultstring>
                <detail>
                <UPnPError xmlns="urn:schemas-upnp-org:control-1-0">
                <errorCode>401</errorCode>
                <errorDescription>Invalid Action</errorDescription>
                </UPnPError>
                </detail>
                </s:Fault>
                </s:Body>
                </s:Envelope>
            """.trimIndent()
        )
    }

    private fun soapEnvelope(serviceType: String, action: String, result: String) = """
        <?xml version="1.0" encoding="utf-8"?>
        <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
        <s:Body>
        <u:${action}Response xmlns:u="$serviceType">
        $result
        </u:${action}Response>
        </s:Body>
        </s:Envelope>
    """.trimIndent()

    // ------------------------------------------------------------------
    // GENa 事件
    // ------------------------------------------------------------------

    private fun handleSubscribe(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse,
        service: String,
    ) {
        val sid = request.headers.get("SID")
        if (sid != null) {
            // 带 SID 为续订，刷新过期
            val sub = subscriptionsFor(service).firstOrNull { it.sid == sid }
            if (sub == null) {
                response.code(412).send("")
                return
            }
            val timeout = parseTimeout(request.headers.get("TIMEOUT"))
            sub.expiresAt = System.currentTimeMillis() + timeout * 1000L
            response.headers.set("SID", sub.sid)
            response.headers.set("TIMEOUT", "Second-$timeout")
            response.send("")
            return
        }
        // 新订阅：解析 CALLBACK 里的回调地址
        val callback = Regex("<(http[^>]+)>")
            .find(request.headers.get("CALLBACK").orEmpty())?.groupValues?.get(1)
        if (callback == null) {
            response.code(400).send("")
            return
        }
        val timeout = parseTimeout(request.headers.get("TIMEOUT"))
        val sub = Subscription(
            sid = "uuid:" + UUID.randomUUID(),
            callbackUrl = callback,
            expiresAt = System.currentTimeMillis() + timeout * 1000L,
        )
        subscriptionsFor(service).add(sub)
        response.headers.set("SID", sub.sid)
        response.headers.set("TIMEOUT", "Second-$timeout")
        response.send("")
        log.i("GENA 订阅建立: $service -> $callback (${timeout}s)")
        // 初始事件：SEQ=0，带当前全部属性
        notifySubscriber(sub, initialEventBody(service))
    }

    private fun handleUnsubscribe(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse,
        service: String,
    ) {
        request.headers.get("SID")?.let { sid ->
            subscriptionsFor(service).removeAll { it.sid == sid }
        }
        response.send("")
    }

    private fun subscriptionsFor(service: String): CopyOnWriteArrayList<Subscription> =
        subscriptions.getOrPut(service) { CopyOnWriteArrayList() }

    /** 订阅按 TIMEOUT 过期清理（每分钟扫一遍兜底） */
    private fun sweepExpired() {
        val now = System.currentTimeMillis()
        subscriptions.values.forEach { list ->
            list.removeAll { it.expiresAt < now }
        }
    }

    private fun parseTimeout(header: String?): Int {
        val seconds = header?.removePrefix("Second-")?.toIntOrNull() ?: Ssdp.MAX_AGE
        return if (seconds <= 0) Ssdp.MAX_AGE else seconds
    }

    private fun setTransportState(state: String) {
        if (transportState == state) return
        transportState = state
        notifySubscribers(SERVICE_AVTRANSPORT, avTransportEventBody())
    }

    private fun notifySubscribers(service: String, body: String) {
        for (sub in subscriptionsFor(service)) {
            notifySubscriber(sub, body)
        }
    }

    private fun notifySubscriber(sub: Subscription, body: String) {
        runCatching {
            val request = AsyncHttpPost(sub.callbackUrl)
            request.setHeader("CONTENT-TYPE", "text/xml; charset=\"utf-8\"")
            request.setHeader("NT", "upnp:event")
            request.setHeader("NTS", "upnp:propchange")
            request.setHeader("SID", sub.sid)
            request.setHeader("SEQ", sub.seq.getAndIncrement().toString())
            request.body = StringBody(body)
            AsyncHttpClient.getDefaultInstance().execute(request) { _, _ -> }
        }.onFailure { log.w("GENA NOTIFY 发送失败(${sub.callbackUrl}): ${it.message}") }
    }

    private fun initialEventBody(service: String): String = when (service) {
        SERVICE_RENDERING_CONTROL -> renderingControlEventBody()
        else -> avTransportEventBody()
    }

    /** AVTransport 事件：LastChange XML（整体作为字符串再转义一层） */
    private fun avTransportEventBody(): String {
        val lastChange = CastXml.escape(
            """<Event xmlns="urn:schemas-upnp-org:metadata-1-0/AVT/"><InstanceID val="0"><TransportState val="$transportState"/></InstanceID></Event>"""
        )
        return """
            <?xml version="1.0" encoding="utf-8"?>
            <e:propertyset xmlns:e="urn:schemas-upnp-org:event-1-0">
            <e:property><LastChange>$lastChange</LastChange></e:property>
            </e:propertyset>
        """.trimIndent()
    }

    private fun renderingControlEventBody() = """
        <?xml version="1.0" encoding="utf-8"?>
        <e:propertyset xmlns:e="urn:schemas-upnp-org:event-1-0">
        <e:property><Volume channel="Master">$volume</Volume></e:property>
        <e:property><Mute channel="Master">${if (mute) 1 else 0}</Mute></e:property>
        </e:propertyset>
    """.trimIndent()

    // ------------------------------------------------------------------
    // 描述与 SCPD
    // ------------------------------------------------------------------

    private fun ensureUdn(): String {
        val saved = SP.getString(UUID_SP_KEY, "")
        if (saved.isNotBlank()) return saved
        val udn = "uuid:${UUID.randomUUID()}"
        SP.putString(UUID_SP_KEY, udn)
        return udn
    }

    /** 设备描述 XML：MediaRenderer 1.0 + 三服务（friendlyName 跟随设置的设备名） */
    private fun descriptionXml(udn: String): String {
        val friendlyName = CastXml.escape(Mdns.deviceDisplayName())
        fun serviceXml(type: String, id: String) = """
            <service>
            <serviceType>$type</serviceType>
            <serviceId>$id</serviceId>
            <SCPDURL>/scpd/$id.xml</SCPDURL>
            <controlURL>/control/$id</controlURL>
            <eventSubURL>/event/$id</eventSubURL>
            </service>
        """.trimIndent()
        return """
            <?xml version="1.0" encoding="utf-8"?>
            <root xmlns="urn:schemas-upnp-org:device-1-0">
            <specVersion>
            <major>1</major>
            <minor>0</minor>
            </specVersion>
            <device>
            <deviceType>${Ssdp.NT_MEDIARENDERER}</deviceType>
            <friendlyName>$friendlyName</friendlyName>
            <manufacturer>mytv-android</manufacturer>
            <manufacturerURL>https://github.com/mytv-android</manufacturerURL>
            <modelName>mytv DLNA Renderer</modelName>
            <UDN>$udn</UDN>
            <serviceList>
            ${serviceXml(Ssdp.NT_AVTRANSPORT, SERVICE_AVTRANSPORT)}
            ${serviceXml(Ssdp.NT_RENDERING_CONTROL, SERVICE_RENDERING_CONTROL)}
            ${serviceXml(Ssdp.NT_CONNECTION_MANAGER, SERVICE_CONNECTION_MANAGER)}
            </serviceList>
            </device>
            </root>
        """.trimIndent()
    }

    /** AVTransport SCPD（最小可用：状态变量 + 动作） */
    private val SCPD_AVTRANSPORT = """
        <?xml version="1.0" encoding="utf-8"?>
        <scpd xmlns="urn:schemas-upnp-org:service-1-0">
        <specVersion>
        <major>1</major>
        <minor>0</minor>
        </specVersion>
        <actionList>
        <action>
        <name>SetAVTransportURI</name>
        <argumentList>
        <argument><name>InstanceID</name><direction>in</direction><relatedStateVariable>A_ARG_TYPE_InstanceID</relatedStateVariable></argument>
        <argument><name>CurrentURI</name><direction>in</direction><relatedStateVariable>AVTransportURI</relatedStateVariable></argument>
        <argument><name>CurrentURIMetaData</name><direction>in</direction><relatedStateVariable>AVTransportURIMetaData</relatedStateVariable></argument>
        </argumentList>
        </action>
        <action>
        <name>Play</name>
        <argumentList>
        <argument><name>InstanceID</name><direction>in</direction><relatedStateVariable>A_ARG_TYPE_InstanceID</relatedStateVariable></argument>
        <argument><name>Speed</name><direction>in</direction><relatedStateVariable>TransportPlaySpeed</relatedStateVariable></argument>
        </argumentList>
        </action>
        <action>
        <name>Pause</name>
        <argumentList>
        <argument><name>InstanceID</name><direction>in</direction><relatedStateVariable>A_ARG_TYPE_InstanceID</relatedStateVariable></argument>
        </argumentList>
        </action>
        <action>
        <name>Stop</name>
        <argumentList>
        <argument><name>InstanceID</name><direction>in</direction><relatedStateVariable>A_ARG_TYPE_InstanceID</relatedStateVariable></argument>
        </argumentList>
        </action>
        <action>
        <name>Seek</name>
        <argumentList>
        <argument><name>InstanceID</name><direction>in</direction><relatedStateVariable>A_ARG_TYPE_InstanceID</relatedStateVariable></argument>
        <argument><name>Unit</name><direction>in</direction><relatedStateVariable>A_ARG_TYPE_SeekMode</relatedStateVariable></argument>
        <argument><name>Target</name><direction>in</direction><relatedStateVariable>A_ARG_TYPE_SeekTarget</relatedStateVariable></argument>
        </argumentList>
        </action>
        <action>
        <name>GetPositionInfo</name>
        <argumentList>
        <argument><name>InstanceID</name><direction>in</direction><relatedStateVariable>A_ARG_TYPE_InstanceID</relatedStateVariable></argument>
        <argument><name>Track</name><direction>out</direction><relatedStateVariable>CurrentTrack</relatedStateVariable></argument>
        <argument><name>TrackDuration</name><direction>out</direction><relatedStateVariable>CurrentTrackDuration</relatedStateVariable></argument>
        <argument><name>TrackMetaData</name><direction>out</direction><relatedStateVariable>CurrentTrackMetaData</relatedStateVariable></argument>
        <argument><name>TrackURI</name><direction>out</direction><relatedStateVariable>AVTransportURI</relatedStateVariable></argument>
        <argument><name>RelTime</name><direction>out</direction><relatedStateVariable>RelativeTimePosition</relatedStateVariable></argument>
        <argument><name>AbsTime</name><direction>out</direction><relatedStateVariable>AbsoluteTimePosition</relatedStateVariable></argument>
        <argument><name>RelCount</name><direction>out</direction><relatedStateVariable>RelativeCounterPosition</relatedStateVariable></argument>
        <argument><name>AbsCount</name><direction>out</direction><relatedStateVariable>AbsoluteCounterPosition</relatedStateVariable></argument>
        </argumentList>
        </action>
        <action>
        <name>GetTransportInfo</name>
        <argumentList>
        <argument><name>InstanceID</name><direction>in</direction><relatedStateVariable>A_ARG_TYPE_InstanceID</relatedStateVariable></argument>
        <argument><name>CurrentTransportState</name><direction>out</direction><relatedStateVariable>TransportState</relatedStateVariable></argument>
        <argument><name>CurrentTransportStatus</name><direction>out</direction><relatedStateVariable>TransportStatus</relatedStateVariable></argument>
        <argument><name>CurrentSpeed</name><direction>out</direction><relatedStateVariable>TransportPlaySpeed</relatedStateVariable></argument>
        </argumentList>
        </action>
        </actionList>
        <serviceStateTable>
        <stateVariable sendEvents="yes"><name>LastChange</name><dataType>string</dataType></stateVariable>
        <stateVariable sendEvents="no"><name>TransportState</name><dataType>string</dataType>
        <allowedValueList>
        <allowedValue>STOPPED</allowedValue>
        <allowedValue>PLAYING</allowedValue>
        <allowedValue>TRANSITIONING</allowedValue>
        <allowedValue>PAUSED_PLAYBACK</allowedValue>
        </allowedValueList>
        </stateVariable>
        <stateVariable sendEvents="no"><name>TransportStatus</name><dataType>string</dataType></stateVariable>
        <stateVariable sendEvents="no"><name>TransportPlaySpeed</name><dataType>string</dataType></stateVariable>
        <stateVariable sendEvents="no"><name>AVTransportURI</name><dataType>string</dataType></stateVariable>
        <stateVariable sendEvents="no"><name>AVTransportURIMetaData</name><dataType>string</dataType></stateVariable>
        <stateVariable sendEvents="no"><name>CurrentTrack</name><dataType>ui4</dataType></stateVariable>
        <stateVariable sendEvents="no"><name>CurrentTrackDuration</name><dataType>string</dataType></stateVariable>
        <stateVariable sendEvents="no"><name>CurrentTrackMetaData</name><dataType>string</dataType></stateVariable>
        <stateVariable sendEvents="no"><name>RelativeTimePosition</name><dataType>string</dataType></stateVariable>
        <stateVariable sendEvents="no"><name>AbsoluteTimePosition</name><dataType>string</dataType></stateVariable>
        <stateVariable sendEvents="no"><name>RelativeCounterPosition</name><dataType>i4</dataType></stateVariable>
        <stateVariable sendEvents="no"><name>AbsoluteCounterPosition</name><dataType>i4</dataType></stateVariable>
        <stateVariable sendEvents="no"><name>A_ARG_TYPE_InstanceID</name><dataType>ui4</dataType></stateVariable>
        <stateVariable sendEvents="no"><name>A_ARG_TYPE_SeekMode</name><dataType>string</dataType></stateVariable>
        <stateVariable sendEvents="no"><name>A_ARG_TYPE_SeekTarget</name><dataType>string</dataType></stateVariable>
        </serviceStateTable>
        </scpd>
    """.trimIndent()

    /** RenderingControl SCPD（最小可用：音量/静音） */
    private val SCPD_RENDERING_CONTROL = """
        <?xml version="1.0" encoding="utf-8"?>
        <scpd xmlns="urn:schemas-upnp-org:service-1-0">
        <specVersion>
        <major>1</major>
        <minor>0</minor>
        </specVersion>
        <actionList>
        <action>
        <name>SetVolume</name>
        <argumentList>
        <argument><name>InstanceID</name><direction>in</direction><relatedStateVariable>A_ARG_TYPE_InstanceID</relatedStateVariable></argument>
        <argument><name>Channel</name><direction>in</direction><relatedStateVariable>A_ARG_TYPE_Channel</relatedStateVariable></argument>
        <argument><name>DesiredVolume</name><direction>in</direction><relatedStateVariable>Volume</relatedStateVariable></argument>
        </argumentList>
        </action>
        <action>
        <name>GetVolume</name>
        <argumentList>
        <argument><name>InstanceID</name><direction>in</direction><relatedStateVariable>A_ARG_TYPE_InstanceID</relatedStateVariable></argument>
        <argument><name>Channel</name><direction>in</direction><relatedStateVariable>A_ARG_TYPE_Channel</relatedStateVariable></argument>
        <argument><name>CurrentVolume</name><direction>out</direction><relatedStateVariable>Volume</relatedStateVariable></argument>
        </argumentList>
        </action>
        <action>
        <name>SetMute</name>
        <argumentList>
        <argument><name>InstanceID</name><direction>in</direction><relatedStateVariable>A_ARG_TYPE_InstanceID</relatedStateVariable></argument>
        <argument><name>Channel</name><direction>in</direction><relatedStateVariable>A_ARG_TYPE_Channel</relatedStateVariable></argument>
        <argument><name>DesiredMute</name><direction>in</direction><relatedStateVariable>Mute</relatedStateVariable></argument>
        </argumentList>
        </action>
        <action>
        <name>GetMute</name>
        <argumentList>
        <argument><name>InstanceID</name><direction>in</direction><relatedStateVariable>A_ARG_TYPE_InstanceID</relatedStateVariable></argument>
        <argument><name>Channel</name><direction>in</direction><relatedStateVariable>A_ARG_TYPE_Channel</relatedStateVariable></argument>
        <argument><name>CurrentMute</name><direction>out</direction><relatedStateVariable>Mute</relatedStateVariable></argument>
        </argumentList>
        </action>
        </actionList>
        <serviceStateTable>
        <stateVariable sendEvents="yes"><name>LastChange</name><dataType>string</dataType></stateVariable>
        <stateVariable sendEvents="yes"><name>Volume</name><dataType>ui2</dataType>
        <allowedValueRange><minimum>0</minimum><maximum>100</maximum><step>1</step></allowedValueRange>
        </stateVariable>
        <stateVariable sendEvents="yes"><name>Mute</name><dataType>boolean</dataType></stateVariable>
        <stateVariable sendEvents="no"><name>A_ARG_TYPE_InstanceID</name><dataType>ui4</dataType></stateVariable>
        <stateVariable sendEvents="no"><name>A_ARG_TYPE_Channel</name><dataType>string</dataType>
        <allowedValueList>
        <allowedValue>Master</allowedValue>
        </allowedValueList>
        </stateVariable>
        </serviceStateTable>
        </scpd>
    """.trimIndent()

    /** ConnectionManager SCPD（最小可用：GetProtocolInfo） */
    private val SCPD_CONNECTION_MANAGER = """
        <?xml version="1.0" encoding="utf-8"?>
        <scpd xmlns="urn:schemas-upnp-org:service-1-0">
        <specVersion>
        <major>1</major>
        <minor>0</minor>
        </specVersion>
        <actionList>
        <action>
        <name>GetProtocolInfo</name>
        <argumentList>
        <argument><name>Source</name><direction>out</direction><relatedStateVariable>SourceProtocolInfo</relatedStateVariable></argument>
        <argument><name>Sink</name><direction>out</direction><relatedStateVariable>SinkProtocolInfo</relatedStateVariable></argument>
        </argumentList>
        </action>
        </actionList>
        <serviceStateTable>
        <stateVariable sendEvents="yes"><name>SourceProtocolInfo</name><dataType>string</dataType></stateVariable>
        <stateVariable sendEvents="yes"><name>SinkProtocolInfo</name><dataType>string</dataType></stateVariable>
        <stateVariable sendEvents="yes"><name>CurrentConnectionIDs</name><dataType>string</dataType></stateVariable>
        <stateVariable sendEvents="no"><name>A_ARG_TYPE_ConnectionID</name><dataType>i4</dataType></stateVariable>
        </serviceStateTable>
        </scpd>
    """.trimIndent()

    // ------------------------------------------------------------------
    // 本机地址（与 HttpServer.getLocalIpAddress 相同策略：
    // 活动网络 → 接口枚举（优先非链路本地）→ 127.0.0.1）
    // ------------------------------------------------------------------

    /** 本机局域网 IPv4（原生 AirPlay 的 mDNS 通告复用） */
    fun localIpAddress(): String {
        activeNetworkIpv4()?.let { return it }
        val candidates = runCatching {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.toList() }
                .filterIsInstance<Inet4Address>()
                .filter { !it.isLoopbackAddress }
        }.getOrElse { emptyList() }
        return candidates.firstOrNull { !it.isLinkLocalAddress }?.hostAddress
            ?: candidates.firstOrNull()?.hostAddress
            ?: "127.0.0.1"
    }

    private fun activeNetworkIpv4(): String? = runCatching {
        val cm = Globals.context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return@runCatching null
        val network = cm.activeNetwork ?: return@runCatching null
        cm.getLinkProperties(network)?.linkAddresses
            ?.firstOrNull {
                val addr = it.address
                addr is Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress
            }
            ?.address
            ?.hostAddress
    }.getOrNull()
}
