package com.github.mytv.android.mcp

import com.github.mytv.android.BuildConfig
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.core.data.utils.Logger
import com.koushikdutta.async.AsyncServer
import com.koushikdutta.async.http.server.AsyncHttpServerRequest
import com.koushikdutta.async.http.server.AsyncHttpServerResponse
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * `POST /mcp`：手写的 MCP Streamable HTTP（无状态模式）端点。
 *
 * - 每次请求一条 JSON-RPC 消息，回 `application/json`，不开 SSE，不发会话 id。
 * - 协议版本新旧两套都支持：2025-03-26 / 2025-06-18 / 2025-11-25 走 initialize 握手，
 *   2026-07-28 起的无状态版本直接 tools/list、tools/call（见 server/discover）。
 * - 鉴权：Bearer 令牌 + Origin 校验，只对 `/mcp` 生效（面板的 `/api` 路径保持原样）。
 * - 响应在 IO 线程异步发送：换台要等起播（秒级），不能卡住 AndroidAsync 的单条反应线程。
 */
object McpEndpoint {
    private val log = Logger.create("McpEndpoint")

    private const val SUPPORTED_VERSIONS = "2025-11-25"
    private val KNOWN_VERSIONS = setOf("2025-03-26", "2025-06-18", "2025-11-25")
    private const val PROTOCOL_VERSION_HEADER = "MCP-Protocol-Version"

    /** 控制类命令串行执行，防止模型并发发出两个换台 */
    private val commandMutex = Mutex()
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, e ->
            // 这里挂掉只是这一次请求没回包，别让它变成未捕获异常
            log.e("MCP 请求处理失败: ${e.message}", e)
        }
    )

    /** 只读查询：等 `:player` 起播时不该按这里算，正常都在 1 秒内 */
    private const val READ_TIMEOUT_MS = 20_000L

    /** 控制类：wait=true 时命令自己最多等 12 秒，再给换台本身留余量 */
    private const val COMMAND_TIMEOUT_MS = 25_000L

    /** HTTP GET/DELETE 没有服务端推送与会话，按规范回 405 */
    fun handleNotAllowed(response: AsyncHttpServerResponse, message: String = "Method Not Allowed") {
        response.code(405)
        response.setContentType("application/json")
        response.send(jsonRpcError(null, -32600, message))
    }

    /** 入口：[body] 已经由 HttpServer 读好（字符串），回包在本对象里自己做 */
    fun handlePost(request: AsyncHttpServerRequest, response: AsyncHttpServerResponse, body: String) {
        if (!Configs.mcpEnable) {
            sendPlain(response, 404, "MCP disabled")
            return
        }

        val authError = checkAuth(request)
        if (authError != null) {
            sendPlain(response, authError.first, authError.second)
            return
        }

        val headerVersion = request.headers[PROTOCOL_VERSION_HEADER]
        if (headerVersion != null && headerVersion !in KNOWN_VERSIONS) {
            sendPlain(response, 400, "Unsupported MCP-Protocol-Version: $headerVersion")
            return
        }

        val parsed = runCatching { McpJson.parseToJsonElement(body) }.getOrElse {
            response.code(400)
            response.setContentType("application/json")
            response.send(jsonRpcError(null, -32700, "Parse error"))
            return
        }

        // 批处理：逐个处理，空数组按规范回 Invalid Request
        val requests: List<JsonElement> = if (parsed is JsonArray) parsed else listOf(parsed)
        if (requests.isEmpty()) {
            response.code(400)
            response.setContentType("application/json")
            response.send(jsonRpcError(null, -32600, "Invalid Request"))
            return
        }

        // 请求体已经读完，计算在 IO 线程做，回包统一 post 回 AndroidAsync 反应线程，
        // 避免跨线程写 AsyncHttpServerResponse 导致 NIO 线程竞态卡死或崩溃。
        scope.launch {
            try {
                val responses = mutableListOf<JsonElement>()
                for (element in requests) {
                    val message = element as? JsonObject
                    if (message == null) {
                        responses += McpJson.parseToJsonElement(jsonRpcError(null, -32600, "Invalid Request"))
                        continue
                    }
                    val single = handleMessage(message)
                    if (single != null) responses += single
                }

                if (responses.isEmpty()) {
                    // 只有通知：202 无正文
                    sendEmpty(response, 202)
                    return@launch
                }

                val payload = if (parsed is JsonArray) JsonArray(responses) else responses.first()
                sendJson(response, 200, payload.toString())
            } catch (e: Throwable) {
                log.e("MCP 请求处理异常: ${e.message}", e)
                sendJson(response, 500, jsonRpcError(null, -32603, "Internal error: ${e.message ?: "unknown"}"))
            }
        }
    }

    // ------------------------------------------------------------------ 鉴权

    /** 返回 (status, message) 表示拒绝 */
    private fun checkAuth(request: AsyncHttpServerRequest): Pair<Int, String>? {
        val expected = Configs.mcpToken.trim()
        if (expected.isEmpty()) return 401 to "MCP token not configured"

        val header = request.headers["Authorization"]?.trim().orEmpty()
        val provided = header.removePrefix("Bearer ").trim().takeIf { header.startsWith("Bearer ") }
        if (provided == null || !constantTimeEquals(provided, expected)) {
            return 401 to "Unauthorized"
        }

        // DNS rebinding 防护：浏览器跨站请求一定带 Origin，且不是面板自身地址
        val origin = request.headers["Origin"]?.trim()
        if (!origin.isNullOrEmpty() && !isSameOrigin(origin)) {
            return 403 to "Origin not allowed"
        }
        return null
    }

    private fun isSameOrigin(origin: String): Boolean {
        val host = runCatching { java.net.URI(origin).host }.getOrNull() ?: return false
        val localHosts = setOf("localhost", "127.0.0.1", com.github.mytv.android.utlis.LanIp.get())
        return host in localHosts
    }

    private fun constantTimeEquals(a: String, b: String): Boolean {
        if (a.length != b.length) return false
        var diff = 0
        for (i in a.indices) diff = diff or (a[i].code xor b[i].code)
        return diff == 0
    }

    // ------------------------------------------------------------------ JSON-RPC 分发

    private suspend fun handleMessage(message: JsonObject): JsonElement? {
        val id = message["id"]
        val method = (message["method"] as? JsonPrimitive)?.contentOrNull
        val params = message["params"] as? JsonObject ?: JsonObject(emptyMap())

        if (method == null) {
            // 没有 method 的 id 消息是客户端对我们请求的应答；本服务不发起请求，忽略
            return if (id == null) null else McpJson.parseToJsonElement(
                jsonRpcError(id, -32600, "Invalid Request")
            )
        }

        // 通知（没有 id）：初始化确认不需要回包
        if (id == null) {
            return null
        }

        return when (method) {
            "initialize" -> rpcResult(id, initializeResult(params))
            "server/discover" -> rpcResult(id, discoverResult())
            "ping" -> rpcResult(id, buildJsonObject { })
            "tools/list" -> rpcResult(id, toolsList())
            "tools/call" -> toolsCall(id, params)
            "resources/list", "resources/templates/list", "prompts/list" -> rpcResult(id, buildJsonObject {
                putJsonArray("resources") { }
                putJsonArray("resourceTemplates") { }
                putJsonArray("prompts") { }
            })
            else -> McpJson.parseToJsonElement(jsonRpcError(id, -32601, "Method not found: $method"))
        }
    }

    private fun initializeResult(params: JsonObject): JsonObject {
        val requested = (params["protocolVersion"] as? JsonPrimitive)?.contentOrNull
        val negotiated = if (requested != null && requested in KNOWN_VERSIONS) requested else SUPPORTED_VERSIONS
        return buildJsonObject {
            put("protocolVersion", negotiated)
            putJsonObject("capabilities") {
                putJsonObject("tools") { put("listChanged", false) }
            }
            putJsonObject("serverInfo") {
                put("name", "mytv")
                put("version", BuildConfig.VERSION_NAME)
            }
            put("instructions", INSTRUCTIONS)
        }
    }

    private fun discoverResult(): JsonObject = buildJsonObject {
        putJsonArray("supportedVersions") {
            KNOWN_VERSIONS.forEach { add(JsonPrimitive(it)) }
            add(JsonPrimitive(SUPPORTED_VERSIONS))
        }
        putJsonObject("capabilities") {
            putJsonObject("tools") { put("listChanged", false) }
        }
        putJsonObject("serverInfo") {
            put("name", "mytv")
            put("version", BuildConfig.VERSION_NAME)
        }
        put("instructions", INSTRUCTIONS)
    }

    private fun toolsList(): JsonObject {
        val level = Configs.mcpPermissionLevel
        return buildJsonObject {
            putJsonArray("tools") {
                McpTools.visible(level).forEach { tool ->
                    add(buildJsonObject {
                        put("name", tool.name)
                        put("title", tool.title)
                        put("description", tool.description)
                        put("inputSchema", tool.inputSchema)
                        put("annotations", tool.annotations)
                    })
                }
            }
            put("ttlMs", 60_000)
            put("cacheScope", "private")
        }
    }

    private suspend fun toolsCall(id: JsonElement?, params: JsonObject): JsonElement {
        val name = (params["name"] as? JsonPrimitive)?.contentOrNull
            ?: return McpJson.parseToJsonElement(jsonRpcError(id, -32602, "Missing tool name"))
        val tool = McpTools.find(name)
            ?: return McpJson.parseToJsonElement(jsonRpcError(id, -32602, "Unknown tool: $name"))

        val level = Configs.mcpPermissionLevel
        if (tool.level.value > level.value) {
            return rpcResult(id, toolError("当前权限级别（${level.label}）不能使用 $name，请在电视端设置里调高权限级别"))
        }

        val arguments = params["arguments"] as? JsonObject ?: JsonObject(emptyMap())
        // 只读工具并发没关系；控制类串行，防止同时发出两个换台。
        // 超时按单个工具计算：wait 类命令自己最多等 12 秒，再留出换台本身的余量。
        val timeoutMs = if (tool.level.value >= Configs.McpPermissionLevel.CONTROL.value) {
            COMMAND_TIMEOUT_MS
        } else {
            READ_TIMEOUT_MS
        }
        val outcome = withTimeoutOrNull(timeoutMs) {
            if (tool.level.value >= Configs.McpPermissionLevel.CONTROL.value) {
                commandMutex.withLock { tool.handler(arguments) }
            } else {
                tool.handler(arguments)
            }
        }

        if (outcome == null) {
            return rpcResult(id, toolError("操作超时（${timeoutMs / 1000} 秒），电视端可能忙，稍后重试"))
        }

        return when (outcome) {
            is McpTools.McpToolResult.Fail -> rpcResult(id, toolError(outcome.message))
            is McpTools.McpToolResult.Ok -> rpcResult(id, toolSuccess(outcome.payload))
        }
    }

    private fun toolSuccess(payload: JsonElement): JsonObject = buildJsonObject {
        put("resultType", "complete")
        put("isError", false)
        putJsonArray("content") {
            add(buildJsonObject {
                put("type", "text")
                put("text", payload.toString())
            })
        }
        put("structuredContent", payload)
    }

    private fun toolError(message: String): JsonObject = buildJsonObject {
        put("resultType", "complete")
        put("isError", true)
        putJsonArray("content") {
            add(buildJsonObject {
                put("type", "text")
                put("text", message)
            })
        }
    }

    // ------------------------------------------------------------------ 回包

    private fun rpcResult(id: JsonElement?, result: JsonObject): JsonElement =
        McpJson.parseToJsonElement(buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", id ?: JsonNull)
            put("result", result)
        }.toString())

    private fun jsonRpcError(id: JsonElement?, code: Int, message: String): String = buildJsonObject {
        put("jsonrpc", "2.0")
        put("id", id ?: JsonNull)
        putJsonObject("error") {
            put("code", code)
            put("message", message)
        }
    }.toString()

    private fun onServerThread(action: () -> Unit) {
        val server = AsyncServer.getDefault()
        if (Thread.currentThread() === server.affinity) {
            runCatching(action).onFailure { log.w("MCP 回包失败: ${it.message}") }
        } else {
            server.post {
                runCatching(action).onFailure { log.w("MCP 回包失败: ${it.message}") }
            }
        }
    }

    private fun sendEmpty(response: AsyncHttpServerResponse, code: Int) {
        onServerThread {
            response.code(code)
            response.headers.remove("Access-Control-Allow-Origin")
            response.end()
        }
    }

    private fun sendJson(response: AsyncHttpServerResponse, code: Int, body: String) {
        onServerThread {
            response.code(code)
            response.setContentType("application/json")
            // 面板的 /api/* 允许 *，MCP 不回 CORS：浏览器跨站脚本拿不到响应
            response.headers.remove("Access-Control-Allow-Origin")
            response.send(body)
        }
    }

    private fun sendPlain(response: AsyncHttpServerResponse, code: Int, body: String) {
        onServerThread {
            response.code(code)
            response.setContentType("text/plain")
            response.headers.remove("Access-Control-Allow-Origin")
            response.send(body)
        }
    }

    private const val INSTRUCTIONS =
        "这是局域网电视 App 的控制端点。先用 get_player_status 看电视当前在播什么（now 字段是电视的时间）；" +
            "不确定频道名时先 search_channels；换台用 change_channel；" +
            "问「放什么」用 get_epg（默认当前频道，从正在播的节目开始）；" +
            "回看用 play_programme（start 取自 get_epg），回到直播用 back_to_live；" +
            "直播时移后退用 seek 的 offset_sec（负数）。播放失败时可以 switch_line 换线路再试。"
}
