package com.github.mytv.android.js

import android.util.Base64
import android.util.Log
import com.github.mytv.core.data.utils.Globals
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URLDecoder
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

@kotlinx.serialization.Serializable
private data class JsServiceStateFile(
    val ready: Boolean,
    val address: List<String>? = null,
    val error: String? = null,
)

/**
 * 单个 JS 服务的监听器，把 nanoService 脚本包装成本地 m3u 订阅服务：
 *   GET /            与 /all.m3u 相同，频道清单（含 catchup-source 回看模板）
 *   GET /live/<id>   解析并返回改写后的上游 m3u8（回看带 start/end 参数）
 *   GET /media?u=&s= 按会话请求头透传上游分片/密钥/清单
 *
 * 与 PhpHttpServer 一样手写 ServerSocket 循环；播放器会并发请求分片，
 * 因此用线程池处理连接而非逐个串行。脚本调用（resolve/refresh）经
 * NanoScriptHost 排队到 JS 线程，媒体字节流不经过 JS。
 */
class JsHttpServer(
    private val serviceId: String,
    private val port: Int,
    private val lanShare: Boolean,
    private val host: NanoScriptHost,
    private val log: (String) -> Unit,
) {
    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var acceptThread: Thread? = null

    private val pool = ThreadPoolExecutor(
        4,
        32,
        30L,
        TimeUnit.SECONDS,
        SynchronousQueue(),
    ) { runnable -> Thread(runnable, "js-http-$serviceId-${workerSeq.incrementAndGet()}").apply { isDaemon = true } }

    @Volatile
    var lastError: String? = null
        private set

    private val closed = java.util.concurrent.atomic.AtomicBoolean(false)
    private val activeConnections = AtomicInteger(0)

    val isAlive: Boolean get() = acceptThread?.isAlive == true

    /** 绑定端口并开始监听；失败返回 false（[lastError] 带原因） */
    fun start(): Boolean {
        val bindAddr = if (lanShare) "0.0.0.0" else "127.0.0.1"
        return try {
            val socket = ServerSocket()
            socket.reuseAddress = true
            socket.bind(InetSocketAddress(bindAddr, port), 32)
            serverSocket = socket
            lastError = null
            closed.set(false)
            host.mediaProxy.setProxyBase("http://127.0.0.1:$port")
            acceptThread = thread(name = "js-accept-$serviceId", isDaemon = true) { acceptLoop(socket) }
            writeState(ready = true, bindAddr = bindAddr)
            true
        } catch (e: Exception) {
            lastError = e.message ?: "bind failed"
            writeState(ready = false, error = "端口 $port 无法监听：${e.message}")
            Log.e(TAG, "start($serviceId) failed on port $port: ${e.message}")
            false
        }
    }

    fun stop() {
        closed.set(true)
        val socket = serverSocket
        serverSocket = null
        runCatching { socket?.close() }
        acceptThread?.let { runCatching { it.join(3000) } }
        acceptThread = null
        pool.shutdownNow()
        writeState(ready = false)
    }

    private fun acceptLoop(socket: ServerSocket) {
        while (!closed.get()) {
            val client = try {
                socket.accept()
            } catch (_: Exception) {
                break
            }
            try {
                pool.execute { handleClient(client) }
            } catch (_: Exception) {
                runCatching { client.close() }
            }
        }
        runCatching { socket.close() }
    }

    private fun handleClient(client: Socket) {
        activeConnections.incrementAndGet()
        try {
            client.soTimeout = 30_000
            client.tcpNoDelay = true
            val input = BufferedInputStream(client.getInputStream())
            val output = BufferedOutputStream(client.getOutputStream())
            val request = parseRequest(input) ?: run {
                writeTextResponse(output, 400, "text/plain; charset=utf-8", "请求格式错误")
                return
            }
            try {
                route(request, output)
            } catch (e: IOException) {
                log("请求处理异常 ${request.path}: ${e.message}")
            }
        } catch (_: SocketTimeoutException) {
        } catch (e: Exception) {
            log("连接处理异常: ${e.message}")
        } finally {
            activeConnections.decrementAndGet()
            runCatching { client.close() }
        }
    }

    private class Request(
        val method: String,
        val path: String,
        val query: Map<String, String>,
        val hostHeader: String,
    )

    private fun parseRequest(input: BufferedInputStream): Request? {
        val requestLine = readLine(input) ?: return null
        val parts = requestLine.split(" ")
        if (parts.size < 2) return null
        val method = parts[0].uppercase()
        var hostHeader = "127.0.0.1:$port"
        var headersDone = false
        while (!headersDone) {
            val line = readLine(input) ?: break
            if (line.isEmpty()) headersDone = true
            val colon = line.indexOf(':')
            if (colon > 0 && line.substring(0, colon).trim().equals("Host", ignoreCase = true)) {
                hostHeader = line.substring(colon + 1).trim()
            }
        }
        val rawTarget = parts[1]
        val queryIndex = rawTarget.indexOf('?')
        val path = if (queryIndex >= 0) rawTarget.substring(0, queryIndex) else rawTarget
        val query = if (queryIndex >= 0) {
            rawTarget.substring(queryIndex + 1).split("&")
                .filter { it.contains('=') }
                .associate {
                    val kv = it.split("=", limit = 2)
                    URLDecoder.decode(kv[0], "UTF-8") to URLDecoder.decode(kv[1], "UTF-8")
                }
        } else {
            emptyMap()
        }
        return Request(method, path, query, hostHeader)
    }

    private fun readLine(input: BufferedInputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val b = input.read()
            if (b == -1) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) {
                if (sb.isNotEmpty() && sb.last() == '\r') sb.setLength(sb.length - 1)
                return sb.toString()
            }
            sb.append(b.toChar())
            if (sb.length > 8192) return null
        }
    }

    // ==================== 路由 ====================

    private fun route(request: Request, output: BufferedOutputStream) {
        if (request.method != "GET") {
            writeTextResponse(output, 405, "text/plain; charset=utf-8", "仅支持 GET")
            return
        }
        when {
            request.path == "/" || request.path == "/all.m3u" -> handlePlaylist(request, output)
            request.path.startsWith("/live/") -> handleLive(request, output)
            // 分片代理地址带扩展名（/media.ts?u=…），见 JsMediaProxy.wrapMediaURL
            request.path == "/media" || request.path.startsWith(MEDIA_PATH_PREFIX) -> handleMedia(request, output)
            else -> writeTextResponse(output, 404, "text/plain; charset=utf-8", "未找到 ${request.path}")
        }
    }

    private fun handlePlaylist(request: Request, output: BufferedOutputStream) {
        val channelsJSON = host.channels() ?: run {
            writeTextResponse(output, 503, "text/plain; charset=utf-8", "脚本未就绪或 channels 调用失败")
            return
        }
        val channels = try {
            Globals.json.parseToJsonElement(channelsJSON).jsonArray
        } catch (e: Exception) {
            log("channels 结果解析失败: ${e.message}")
            writeTextResponse(output, 500, "text/plain; charset=utf-8", "频道数据解析失败")
            return
        }
        val base = "http://${request.hostHeader}"
        val epgURL = host.externalEpgURL
        val sb = StringBuilder()
        sb.append("#EXTM3U")
        if (!epgURL.isNullOrBlank()) sb.append(" x-tvg-url=\"${escapeAttr(epgURL)}\"")
        sb.append("\n")
        for (channel in channels) {
            val obj = channel as? JsonObject ?: continue
            fun str(key: String): String = (obj[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
            val id = str("id")
            if (id.isBlank()) continue
            val name = str("name").ifBlank { id }
            val hasCatchup = (obj["catchup"] as? JsonPrimitive)?.booleanOrNull == true
            sb.append(
                "#EXTINF:-1" +
                    " tvg-id=\"${escapeAttr(str("tvgID"))}\"" +
                    " tvg-name=\"${escapeAttr(name)}\"" +
                    (if (str("logo").isNotBlank()) " tvg-logo=\"${escapeAttr(str("logo"))}\"" else "") +
                    " group-title=\"${escapeAttr(str("group").ifBlank { "其他" })}\"" +
                    (if (hasCatchup) {
                        " catchup=\"default\"" +
                            " catchup-source=\"$base/live/${escapeAttr(id)}?start=\${(b)yyyyMMddHHmmss}&end=\${(e)yyyyMMddHHmmss}\""
                    } else "") +
                    ",${escapeAttr(name)}" +
                    "\n",
            )
            // /live 路由固定输出改写后的 m3u8（见 JsMediaProxy.rewriteManifest）。声明容器类型，
            // 播放器首次打开就按 HLS 解析，不必先按渐进式解一遍 m3u8 文本再靠换容器重试。
            sb.append("#KODIPROP:inputstream.adaptive.manifest_type=hls\n")
            sb.append("$base/live/$id\n")
        }
        writeTextResponse(output, 200, "audio/x-mpegurl; charset=utf-8", sb.toString())
    }

    private fun handleLive(request: Request, output: BufferedOutputStream) {
        val channelID = request.path.removePrefix("/live/").trim()
        if (channelID.isEmpty() || !SAFE_ID.matches(channelID)) {
            writeTextResponse(output, 400, "text/plain; charset=utf-8", "频道 id 不合法")
            return
        }
        val query = buildMap {
            // 回看时间窗：透传给脚本（支持 epoch 秒/14 位紧凑格式）
            request.query["start"]?.takeIf { it.matches(SAFE_TIME) }?.let { put("start", it) }
            request.query["end"]?.takeIf { it.matches(SAFE_TIME) }?.let { put("end", it) }
        }
        val requestJSON = buildString {
            append("{\"channelID\":")
            append(JsonPrimitive(channelID).toString())
            if (query.isNotEmpty()) {
                append(",\"query\":{")
                query.entries.forEachIndexed { index, (key, value) ->
                    if (index > 0) append(",")
                    append(JsonPrimitive(key).toString())
                    append(":")
                    append(JsonPrimitive(value).toString())
                }
                append("}")
            }
            append("}")
        }
        val resultJSON = host.resolve(requestJSON) ?: run {
            writeTextResponse(output, 502, "text/plain; charset=utf-8", "解析失败：JS 调用超时或服务已停止")
            return
        }
        val session = try {
            val result = Globals.json.parseToJsonElement(resultJSON).jsonObject
            val error = (result["__error"] as? JsonPrimitive)?.contentOrNull
            if (error != null) {
                writeTextResponse(output, 502, "text/plain; charset=utf-8", "解析失败：$error")
                return
            }
            val sessionID = (result["sessionID"] as? JsonPrimitive)?.contentOrNull
            if (sessionID.isNullOrBlank()) {
                writeTextResponse(output, 502, "text/plain; charset=utf-8", "解析结果缺少媒体会话")
                return
            }
            host.mediaProxy.session(sessionID)
        } catch (e: Exception) {
            log("resolve 结果解析失败: ${e.message}")
            writeTextResponse(output, 500, "text/plain; charset=utf-8", "解析结果异常")
            return
        }
        if (session == null) {
            writeTextResponse(output, 502, "text/plain; charset=utf-8", "媒体会话不存在（可能已回收）")
            return
        }
        serveManifest(session, output)
    }

    private fun handleMedia(request: Request, output: BufferedOutputStream) {
        val encodedURL = request.query["u"].orEmpty()
        val sessionID = request.query["s"].orEmpty()
        if (encodedURL.isEmpty() || sessionID.isEmpty()) {
            writeTextResponse(output, 400, "text/plain; charset=utf-8", "缺少 u/s 参数")
            return
        }
        val session = host.mediaProxy.session(sessionID) ?: run {
            writeTextResponse(output, 404, "text/plain; charset=utf-8", "会话不存在（可能已回收）")
            return
        }
        val upstreamURL = try {
            String(Base64.decode(encodedURL, Base64.URL_SAFE), Charsets.UTF_8)
        } catch (_: Exception) {
            writeTextResponse(output, 400, "text/plain; charset=utf-8", "u 参数不合法")
            return
        }
        if (!upstreamURL.startsWith("http://") && !upstreamURL.startsWith("https://")) {
            writeTextResponse(output, 400, "text/plain; charset=utf-8", "仅支持 http/https")
            return
        }
        // 播放器周期性重新加载清单：回到清单路径以走 refresh 逻辑
        if (upstreamURL == session.manifestURL) {
            serveManifest(session, output)
            return
        }
        try {
            val (contentType, contentLength, stream) = host.mediaProxy.fetchMedia(session, upstreamURL)
            stream.use {
                writeResponseHead(
                    output,
                    200,
                    "$contentType; charset=utf-8".takeIf { contentType.startsWith("text/") } ?: contentType,
                    contentLength,
                )
                val buffer = ByteArray(32 * 1024)
                while (true) {
                    val n = it.read(buffer)
                    if (n < 0) break
                    output.write(buffer, 0, n)
                }
                output.flush()
            }
        } catch (e: JsMediaProxy.UpstreamStatusException) {
            // 分片被上游拒绝：refresh 后清单地址未变则改发清单；地址变了让播放器重载清单
            //（validateFirstSegment 会重新选候选），避免把清单当分片喂给播放器
            if ((e.code == 401 || e.code == 403 || e.code == 410) && host.mediaProxy.refreshSession(session)) {
                if (upstreamURL == session.manifestURL) {
                    serveManifest(session, output)
                } else {
                    writeTextResponse(output, 502, "text/plain; charset=utf-8", "媒体地址已更新，请重试")
                }
            } else {
                writeTextResponse(output, 502, "text/plain; charset=utf-8", e.message ?: "媒体请求失败")
            }
        } catch (e: IOException) {
            writeTextResponse(output, 502, "text/plain; charset=utf-8", "媒体请求失败: ${e.message}")
        }
    }

    private fun serveManifest(session: MediaSession, output: BufferedOutputStream) {
        try {
            val (text, contentType) = host.mediaProxy.fetchManifest(session)
            writeTextResponse(output, 200, contentType, text)
        } catch (e: IOException) {
            log("清单获取失败(${session.channelID}): ${e.message}")
            writeTextResponse(output, 502, "text/plain; charset=utf-8", "清单获取失败: ${e.message}")
        }
    }

    // ==================== HTTP 输出 ====================

    private fun writeResponseHead(output: BufferedOutputStream, code: Int, contentType: String, contentLength: Long?) {
        val status = when {
            code == 200 -> "OK"
            code == 400 -> "Bad Request"
            code == 404 -> "Not Found"
            code == 405 -> "Method Not Allowed"
            code == 502 -> "Bad Gateway"
            code == 503 -> "Service Unavailable"
            else -> "Error"
        }
        val head = buildString {
            append("HTTP/1.1 $code $status\r\n")
            append("Content-Type: $contentType\r\n")
            append("Cache-Control: no-store\r\n")
            // Connection: close 下无 Content-Length 时由断连界定响应体（流式透传用）
            if (contentLength != null) {
                append("Content-Length: $contentLength\r\n")
                append("Connection: close\r\n")
            } else {
                append("Connection: close\r\n")
            }
            append("\r\n")
        }
        output.write(head.toByteArray(Charsets.UTF_8))
        output.flush()
    }

    private fun writeTextResponse(output: BufferedOutputStream, code: Int, contentType: String, text: String) {
        val bytes = text.toByteArray(Charsets.UTF_8)
        writeResponseHead(output, code, contentType, bytes.size.toLong())
        output.write(bytes)
        output.flush()
    }

    // ==================== 状态文件 ====================

    private fun writeState(ready: Boolean, bindAddr: String? = null, error: String? = null) {
        runCatching {
            val file = JsRuntimeManager.serviceStateFile(serviceId)
            file.parentFile?.mkdirs()
            file.writeText(
                Globals.json.encodeToString(
                    JsServiceStateFile.serializer(),
                    JsServiceStateFile(
                        ready = ready,
                        address = bindAddr?.let { listOf(it, port.toString()) },
                        error = error,
                    ),
                ),
            )
        }
    }

    private fun escapeAttr(value: String): String =
        value.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;")

    companion object {
        private const val TAG = "JsHttpServer"
        private val SAFE_ID = Regex("[A-Za-z0-9_\\-]+")
        private val SAFE_TIME = Regex("[0-9]{9,14}")
        private val workerSeq = AtomicInteger(0)
        /** 分片代理路径前缀；request.path 不含查询串 */
        private const val MEDIA_PATH_PREFIX = "/media."
    }
}
