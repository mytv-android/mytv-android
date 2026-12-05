package com.github.mytv.android.utlis

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.koushikdutta.async.AsyncServer
import com.koushikdutta.async.http.body.JSONObjectBody
import com.koushikdutta.async.http.body.MultipartFormDataBody
import com.koushikdutta.async.http.body.StringBody
import com.koushikdutta.async.http.server.AsyncHttpRequestBodyProvider
import com.koushikdutta.async.http.server.AsyncHttpServer
import com.koushikdutta.async.http.server.HttpServerRequestCallback
import com.koushikdutta.async.http.server.AsyncHttpServerRequest
import com.koushikdutta.async.http.server.AsyncHttpServerResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.entities.epgsource.EpgSource
import com.github.mytv.core.data.entities.epgsource.EpgSourceList
import com.github.mytv.core.data.entities.iptvsource.IptvSource
import com.github.mytv.core.data.entities.iptvsource.IptvSourceList
import com.github.mytv.core.data.repositories.epg.EpgRepository
import com.github.mytv.core.data.repositories.iptv.IptvRepository
import com.github.mytv.core.data.utils.ChannelAlias
import com.github.mytv.core.data.utils.Constants
import com.github.mytv.core.data.utils.Globals
import com.github.mytv.core.data.utils.JSEngine
import com.github.mytv.core.data.utils.Loggable
import com.github.mytv.core.data.utils.Logger
import com.github.mytv.core.util.utils.ApkInstaller
import com.github.mytv.android.BuildConfig
import com.github.mytv.android.HttpServerService
import com.github.mytv.android.R
import com.github.mytv.android.python.PythonCheckResult
import com.github.mytv.android.python.PythonRuntimeManager
import com.github.mytv.android.python.PythonSelfTest
import com.github.mytv.android.python.PythonService
import com.github.mytv.android.python.PythonServiceList
import com.github.mytv.android.python.PythonServiceManager
import com.github.mytv.android.js.JsServiceManager
import com.github.mytv.android.mcp.McpEndpoint
import com.github.mytv.android.php.PhpExecutor
import com.github.mytv.android.php.PhpRuntimeManager
import com.github.mytv.android.php.PhpSelfTest
import com.github.mytv.android.php.PhpServiceManager
import com.github.mytv.android.services.ServiceRegistry
import com.github.mytv.android.services.ServiceEditor
import com.github.mytv.android.sync.CloudSync
import com.github.mytv.android.sync.CloudSyncData
import com.github.mytv.android.ui.material.Snackbar
import com.github.mytv.android.ui.material.SnackbarType
import com.github.mytv.android.ui.screen.main.MainUiState
import com.github.mytv.android.ui.screen.main.MainViewModel
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.FavoriteListOps
import com.github.mytv.android.ui.utils.IptvChannelProcessor
import com.github.mytv.android.ui.utils.IptvSourceLoader
import java.io.File
import java.io.IOException
import java.net.SocketException


object HttpServer : Loggable("HttpServer") {
    private var SERVER_PORT = 10591
    private var server: AsyncHttpServer? = null
    private val uploadedApkFile by lazy {
        File(Globals.cacheDir, "uploaded_apk.apk").apply { deleteOnExit() }
    }
    private val ku9DebugDir by lazy {
        File(Globals.cacheDir, "ku9_debug").apply { mkdirs() }
    }

    var serverUrl = "http://${getLocalIpAddress()}:${SERVER_PORT}"
    
    // 动态m3u8存储（只存储JS代码和数据，内容在请求时实时生成）
    private val dynamicM3u8InfoFile by lazy {
        File(Globals.cacheDir, "dynamic_m3u8.json")
    }

    /**
     * 设置动态m3u8的JS代码和数据
     */
    fun setDynamicM3u8JsInfo(jsCode: String?, jsData: String?) {
        dynamicM3u8InfoFile.writeText(
            Globals.json.encodeToString(
                DynamicM3u8Info(jsCode, jsData),
            ),
        )
    }

    /**
     * 获取动态m3u8的JS代码和数据
     */
    fun getDynamicM3u8JsInfo(): Pair<String?, String?> {
        val info = runCatching {
            Globals.json.decodeFromString<DynamicM3u8Info>(dynamicM3u8InfoFile.readText())
        }.getOrNull()
        return Pair(info?.jsCode, info?.jsData)
    }

    /**
     * 获取动态m3u8的URL
     */
    fun getDynamicM3u8Url(): String = "$serverUrl/api/local.m3u8"

    fun stop() {
        try {
            server?.stop()
            server = null
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun start(context: Context) {
        stop()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                SERVER_PORT = 10591
                server = AsyncHttpServer()
                val server = server!!

                server.addAction("OPTIONS", ".+") { _, response ->
                    wrapResponse(response)
                    response.send("ok")
                }

                try {
                    SERVER_PORT = server.listen(AsyncServer.getDefault(), SERVER_PORT).getLocalPort()
                    serverUrl = "http://${getLocalIpAddress()}:${SERVER_PORT}"
                } catch (e: Exception) {
                    if (SERVER_PORT != 0) {
                        SERVER_PORT = 0
                        SERVER_PORT = server.listen(AsyncServer.getDefault(), SERVER_PORT).getLocalPort()
                        serverUrl = "http://${getLocalIpAddress()}:${SERVER_PORT}"
                    } else {
                        throw e
                    }
                }

                server.get("/") { _, response ->
                    handleAssets(response, context, "text/html", "panel/index.html")
                }

                // AI 助手（MCP）：与面板同端口，独立令牌与 Origin 校验；无 SSE、无会话。
                // 必须注册在面板静态资源路由之前：`/[^.]*` 会把 /mcp 当成面板页面接走。
                // 显式指定 StringBody：客户端常见的 Content-Type 不带 charset 时走 onUnknownBody，
                // 那里得到的是 Void 请求体，getBody<StringBody>() 会 ClassCastException。
                server.addAction(
                    "POST",
                    "/mcp",
                    object : HttpServerRequestCallback {
                        override fun onRequest(
                            request: AsyncHttpServerRequest,
                            response: AsyncHttpServerResponse,
                        ) = handleMcpPost(request, response)
                    },
                    AsyncHttpRequestBodyProvider { StringBody() },
                )

                server.get("/mcp") { _, response ->
                    McpEndpoint.handleNotAllowed(response, "MCP has no server-initiated stream (GET not supported)")
                }

                server.addAction("DELETE", "/mcp") { _, response ->
                    McpEndpoint.handleNotAllowed(response, "MCP has no session to delete")
                }

                server.get("/(?!api)[^.]*") { request, response ->
                    val page = "panel/" + request.path.removePrefix("/") + "/index.html"
                    // 没有预渲染页（旧地址重定向等）时回落到客户端渲染入口，由面板路由跳转
                    val exists = runCatching { context.assets.open(page).close() }.isSuccess
                    handleAssets(response, context, "text/html", if (exists) page else "panel/index.csr.html")
                }

                server.get("/(?!api).*") { request, response ->
                    val contentType = when (request.path.split(".").last()) {
                        "css" -> "text/css"
                        "js" -> "text/javascript"
                        "html" -> "text/html"
                        "json" -> "application/json"
                        "svg" -> "image/svg+xml"
                        "png" -> "image/png"
                        "ico" -> "image/x-icon"
                        else -> "text/plain"
                    }

                    handleAssets(response, context, contentType, "panel/" + request.path.removePrefix("/"))
                }

                server.get("/ku9/js/.*") { request, response ->
                    handleKu9ScriptGet(request, response)
                }

                server.post("/ku9/js/debug") { request, response ->
                    handleKu9Debug(request, response)
                }

                server.get("/api/info") { _, response ->
                    handleGetInfo(response)
                }

                server.post("/api/iptv-source/push") { request, response ->
                    handleIptvSourcePush(request, response)
                }

                server.post("/api/epg-source/push") { request, response ->
                    handleEpgSourcePush(request, response)
                }

                server.get("/api/channel-alias") { _, response ->
                    handleGetChannelAlias(response)
                }

                server.post("/api/channel-alias") { request, response ->
                    handleUpdateChannelAlias(request, response)
                }

                server.get("/api/configs") { _, response ->
                    handleConfigsGet(response)
                }

                server.post("/api/configs") { request, response ->
                    handleConfigsPush(request, response)
                }

                server.get("/api/favorites/replaceable") { _, response ->
                    handleFavoritesReplaceableGet(response)
                }

                server.post("/api/favorites/replace-line") { request, response ->
                    handleFavoritesReplaceLinePost(request, response)
                }

                server.post("/api/upload/apk") { request, response ->
                    handleUploadApk(request, response, context)
                }

                server.get("/api/cloud-sync/data") { _, response ->
                    handleCloudSyncDataGet(response)
                }

                server.post("/api/cloud-sync/data") { request, response ->
                    handleCloudSyncDataPost(request, response)
                }

                server.get("/api/about") { _, response ->
                    handleAboutGet(response)
                }

                server.get("/api/logs") { _, response ->
                    handleLogsGet(response)
                }

                server.get("/api/logcat") { _, response ->
                    handleLogcatGet(response, context)
                }

                server.get("/api/file-picker/roots") { _, response ->
                    handleFilePickerRootsGet(response)
                }

                server.get("/api/file-picker/list") { request, response ->
                    handleFilePickerListGet(request, response)
                }

                server.get("/api/file-picker/select") { request, response ->
                    handleFilePickerSelectGet(request, response)
                }

                server.get("/api/file/content") { request, response ->
                    handleFileContentGet(request, response)
                }

                server.post("/api/file/content") { request, response ->
                    handleFileContentPost(request, response)
                }

                server.post("/api/file/content-with-dir") { request, response ->
                    handleFileContentWithDirPost(request, response)
                }

                server.get("/api/file/list") { request, response ->
                    handleFileListGet(request, response)
                }

                server.post("/api/file/mkdir") { request, response ->
                    handleFileMkdirPost(request, response)
                }

                server.post("/api/file/rename") { request, response ->
                    handleFileRenamePost(request, response)
                }

                server.post("/api/file/delete") { request, response ->
                    handleFileDeletePost(request, response)
                }

                server.post("/api/file/upload") { request, response ->
                    handleFileUploadPost(request, response)
                }

                server.get("/api/backup/list") { _, response ->
                    handleBackupListGet(response)
                }

                server.post("/api/backup/create") { request, response ->
                    handleBackupCreatePost(request, response)
                }

                server.post("/api/backup/restore") { request, response ->
                    handleBackupRestorePost(request, response)
                }

                server.post("/api/backup/delete") { request, response ->
                    handleBackupDeletePost(request, response)
                }

                // 动态m3u8 API
                server.get("/api/local.m3u8") { _, response ->
                    handleDynamicM3u8Get(response)
                }

                // Python 服务 API
                server.get("/api/python/status") { _, response ->
                    handlePythonStatusGet(response)
                }

                server.post("/api/python/runtime/download") { _, response ->
                    PythonRuntimeManager.download {
                        ServiceRegistry.startEnabled(Configs.pythonServiceList)
                    }
                    responseSuccess(response)
                }

                server.post("/api/python/runtime/delete") { _, response ->
                    runBlocking { PythonRuntimeManager.delete() }
                    responseSuccess(response)
                }

                server.post("/api/python/fetch-code") { request, response ->
                    handlePythonFetchCode(request, response)
                }

                server.post("/api/python/check") { request, response ->
                    handlePythonCheck(request, response)
                }

                server.post("/api/python/selftest") { _, response ->
                    handlePythonSelfTest(response)
                }

                server.post("/api/python/service/save") { request, response ->
                    handlePythonServiceSave(request, response)
                }

                server.post("/api/python/service/refresh") { request, response ->
                    handlePythonServiceRefresh(request, response)
                }

                server.post("/api/python/service/delete") { request, response ->
                    handlePythonServiceDelete(request, response)
                }

                server.post("/api/python/service/start") { request, response ->
                    handlePythonServiceStart(request, response)
                }

                server.post("/api/python/service/stop") { request, response ->
                    handlePythonServiceStop(request, response)
                }

                server.get("/api/python/service/log") { request, response ->
                    handlePythonServiceLog(request, response)
                }

                server.get("/api/python/service/code") { request, response ->
                    handlePythonServiceCodeGet(request, response)
                }

                // PHP 服务 API（服务 CRUD 复用上面的 /api/python/service/*，按 language 分发）
                server.post("/api/php/runtime/download") { _, response ->
                    PhpRuntimeManager.download {
                        ServiceRegistry.startEnabled(Configs.pythonServiceList)
                    }
                    responseSuccess(response)
                }

                server.post("/api/php/runtime/delete") { _, response ->
                    runBlocking { PhpRuntimeManager.delete() }
                    responseSuccess(response)
                }

                server.post("/api/php/selftest") { _, response ->
                    handlePhpSelfTest(response)
                }

                // server.post("/api/upload/allinone") { request, response ->
                //     handleUploadAllInOne(request, response)
                // }

                log.i("设置服务已启动: $serverUrl")
            } catch (ex: Exception) {
                log.e("设置服务启动失败: ${ex.message}", ex)
                launch(Dispatchers.Main) {
                    Snackbar.show("设置服务启动失败", type = SnackbarType.ERROR)
                }
            }
        }
    }

    private fun wrapResponse(response: AsyncHttpServerResponse) = response.apply {
        headers.set("Access-Control-Allow-Methods", "POST, GET, DELETE, PUT, OPTIONS")
        headers.set("Access-Control-Allow-Origin", "*")
        headers.set("Access-Control-Allow-Headers", "Origin, Content-Type, X-Auth-Token")
    }

    private fun responseSuccess(response: AsyncHttpServerResponse) {
        wrapResponse(response).apply {
            setContentType("application/json")
            send("{\"code\": 0}")
        }
    }

    private fun handleRawResource(
        response: AsyncHttpServerResponse,
        context: Context,
        contentType: String,
        id: Int,
    ) {
        wrapResponse(response).apply {
            setContentType(contentType)
            send(context.resources.openRawResource(id).readBytes().decodeToString())
        }
    }

    private fun handleAssets(
        response: AsyncHttpServerResponse,
        context: Context,
        contentType: String,
        filename: String,
    ) {
        wrapResponse(response).apply {
            setContentType(contentType)
            send(context.assets.open(filename).reader().readText())
        }
    }

    /**
     * `/mcp` 的请求体由这里读出后交给 [McpEndpoint]：
     * 不用 JSONObjectBody，客户端可能发 batch 数组或非对象 JSON。
     */
    private fun handleMcpPost(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse,
    ) {
        val body = runCatching {
            request.getBody<StringBody>().get()
        }.getOrNull()
        if (body.isNullOrBlank()) {
            response.code(400).send("Empty body")
            return
        }
        McpEndpoint.handlePost(request, response, body)
    }

    private fun handleGetInfo(response: AsyncHttpServerResponse) {
        wrapResponse(response).apply {
            setContentType("application/json")
            send(
                Globals.json.encodeToString(
                    AppInfo(
                        appTitle = Constants.APP_TITLE,
                        appRepo = Constants.APP_REPO,
                        logHistory = Logger.history,
                    )
                )
            )
        }
    }

    private fun handleKu9ScriptGet(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse,
    ) {
        if (!Configs.debugDeveloperMode) {
            wrapResponse(response).code(403).send("Ku9 debug is disabled")
            return
        }

        val scriptId = normalizeKu9ScriptId(request.path.removePrefix("/ku9/js/"))
        if (scriptId.isBlank() || scriptId == "debug") {
            wrapResponse(response).code(400).send("Invalid script id")
            return
        }

        val scriptFile = ku9ScriptFile(scriptId)
        if (!scriptFile.exists()) {
            wrapResponse(response).code(404).send("Script not found")
            return
        }

        wrapResponse(response).apply {
            setContentType("text/javascript")
            send(scriptFile.readText())
        }
    }

    private fun handleKu9Debug(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse,
    ) {
        if (!Configs.debugDeveloperMode) {
            wrapResponse(response).code(403).send("Ku9 debug is disabled")
            return
        }

        val rawId = request.query.getString("id")
        val scriptId = normalizeKu9ScriptId(rawId)
        if (scriptId.isBlank()) {
            wrapResponse(response).code(400).send("Missing id")
            return
        }

        val scriptFile = ku9ScriptFile(scriptId)
        val requestBody = request.getBody<StringBody>().get().orEmpty()
        val scriptContent = requestBody.ifBlank {
            scriptFile.takeIf { it.exists() }?.readText().orEmpty()
        }
        if (scriptContent.isBlank()) {
            wrapResponse(response).code(400).send("JS content is empty")
            return
        }

        scriptFile.parentFile?.mkdirs()
        scriptFile.writeText(scriptContent)

        val data = request.query.getString("data") ?: ""
        val result = runCatching {
            runBlocking {
                JSEngine().executeJSString(scriptContent, data)
            }
        }.getOrElse {
            log.e("Ku9 debug failed: ${it.message}", it as? Exception ?: Exception(it))
            wrapResponse(response).code(500).send(it.message ?: "Ku9 debug failed")
            return
        }

        wrapResponse(response).apply {
            setContentType("text/plain")
            send(result)
        }
    }

    private fun handleIptvSourcePush(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse,
    ) {
        val body = request.getBody<JSONObjectBody>().get()
        val name = body.get("name").toString()
        val type = body.get("type").toString()
        val url = body.get("url").toString()
        val filePath = body.get("filePath").toString()
        val content = body.get("content").toString()
        val httpUserAgent = body.opt("httpUserAgent")?.toString()
        val httpHeaders = body.opt("httpHeaders")?.toString()
        val httpProxy = body.opt("httpProxy")?.toString()
        // 网络协议源（FTP/SMB/WebDAV）：协议与端口可选，未传时按 url scheme 识别
        val protocol = body.opt("protocol")?.toString()
        val port = body.opt("port")?.toString()?.toIntOrNull()

        var newIptvSource: IptvSource? = null

        when (type) {
            "url" -> {
                newIptvSource = IptvSource(name = name, url = url, sourceType = 0, httpUserAgent = httpUserAgent, httpHeaders = httpHeaders, httpProxy = httpProxy, protocol = protocol, port = port)
            }

            "file" -> {
                newIptvSource = IptvSource(name = name, url = filePath, sourceType = 1, httpUserAgent = httpUserAgent, httpHeaders = httpHeaders, httpProxy = httpProxy, protocol = protocol, port = port)
            }

            "content" -> {
                val file =
                    File(Globals.fileDir, "iptv_source_local_${System.currentTimeMillis()}.txt")
                file.writeText(content)
                newIptvSource = IptvSource(name = name, url = file.path, sourceType = 1, httpUserAgent = httpUserAgent, httpHeaders = httpHeaders, httpProxy = httpProxy)
            }

            "xtream" -> {
                val userName = body.get("userName").toString()
                val password = body.get("password").toString()
                val format = body.get("format").toString()
                newIptvSource = IptvSource(
                    name = name,
                    url = url,
                    sourceType = 2,
                    userName = userName,
                    password = password,
                    format = format,
                    httpUserAgent = httpUserAgent,
                    httpHeaders = httpHeaders,
                    httpProxy = httpProxy
                )
            }

            "stalker" -> {
                val mac = body.get("mac").toString()
                newIptvSource = IptvSource(
                    name = name,
                    url = url.trimEnd('/'),
                    sourceType = 3,
                    mac = mac,
                    httpUserAgent = httpUserAgent,
                    httpHeaders = httpHeaders,
                    httpProxy = httpProxy
                )
            }

            else -> {
                return response.code(400).send("Invalid type")
            }
        }

        newIptvSource?.let {
            Configs.iptvSourceList = IptvSourceList(Configs.iptvSourceList + it)
            Configs.iptvSourceCurrentIdx = Configs.iptvSourceList.indexOf(it)
        }

        responseSuccess(response)
    }

    private fun handleEpgSourcePush(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse,
    ) {
        val body = request.getBody<JSONObjectBody>().get()
        val name = body.get("name").toString()
        val url = body.get("url").toString()

        EpgSource(name, url).let {
            Configs.epgSourceList = EpgSourceList(Configs.epgSourceList + it)
            Configs.epgSourceCurrent = it
        }

        responseSuccess(response)
    }

    private fun handleGetChannelAlias(response: AsyncHttpServerResponse) {
        wrapResponse(response).apply {
            send(Configs.iptvChannelNameAlias)
        }
    }

    private fun handleUpdateChannelAlias(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse,
    ) {
        val alias = request.getBody<StringBody>().get()

        Configs.iptvChannelNameAlias = alias
        ChannelAlias.configuredDefaultAlias = alias
        runBlocking {
            ChannelAlias.refresh()
            IptvRepository.clearAllCache()
            EpgRepository.clearAllCache()
        }

        responseSuccess(response)
    }

    private fun handleConfigsGet(response: AsyncHttpServerResponse) {
        wrapResponse(response).apply {
            setContentType("application/json")
            send(Globals.json.encodeToString(Configs.toPartial()))
        }
    }

    private fun handleConfigsPush(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse,
    ) {
        val body = request.getBody<JSONObjectBody>().get()
        // 解码/应用失败返回 400 而非抛异常：面板整包回传配置，任一字段类型不符都会
        // 导致整包失败，必须把错误暴露给调用方，否则面板静默丢配置
        val configs = runCatching {
            Globals.json.decodeFromString<Configs.Partial>(body.toString())
        }.getOrElse {
            log.e("配置推送解析失败", it as? Exception ?: Exception(it))
            wrapResponse(response).code(400).send("configs parse failed: ${it.message}")
            return
        }
        Configs.fromPartial(configs)
        applyChannelAliasConfig()

        responseSuccess(response)
    }

    private fun applyChannelAliasConfig() {
        val alias = Configs.iptvChannelNameAlias
        ChannelAlias.configuredDefaultAlias = alias
        runBlocking { ChannelAlias.refresh() }
    }

    /**
     * 当前订阅源的目录，和主界面跨订阅收藏起播用的是同一份（过滤后的）目录：
     * 主界面已就绪就用内存里的，否则按当前订阅源加载并走同一套显示处理。
     */
    private fun currentSourceCatalog(): ChannelGroupList {
        (MainViewModel.instance?.uiState?.value as? MainUiState.Ready)
            ?.let { return it.filteredChannelGroupList }
        return runBlocking(Dispatchers.IO) {
            IptvChannelProcessor.processForDisplay(
                IptvSourceLoader.loadChannelGroupList(Configs.iptvSourceCurrent, Configs.iptvSourceCacheTime)
            )
        }
    }

    /** 能「换成当前源的线路」的收藏（台名） */
    private fun handleFavoritesReplaceableGet(response: AsyncHttpServerResponse) {
        val currentSourceName = Configs.iptvSourceCurrent.name
        val names = runCatching {
            val catalog = currentSourceCatalog()
            val favoriteList = Configs.iptvChannelFavoriteList
            favoriteList
                .filter { FavoriteListOps.replacementFor(it, favoriteList, currentSourceName, catalog) != null }
                .map { it.channel.name }
        }.getOrElse {
            log.e("读取可换线路的收藏失败: ${it.message}", it)
            emptyList()
        }

        wrapResponse(response).apply {
            setContentType("application/json")
            send(Globals.json.encodeToString(FavoriteReplaceable(currentSource = currentSourceName, names = names)))
        }
    }

    /** 把指定的收藏（台名）原地换成当前源的线路，只换能换的，一次写回 */
    private fun handleFavoritesReplaceLinePost(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse,
    ) {
        val names = runCatching {
            Globals.json.decodeFromString<FavoriteNames>(request.getBody<JSONObjectBody>().get().toString()).names
        }.getOrElse {
            return responseError(response, 400, "请求体格式错误：${it.message}")
        }

        val replaced = runCatching {
            val currentSourceName = Configs.iptvSourceCurrent.name
            val catalog = currentSourceCatalog()
            var favoriteList = Configs.iptvChannelFavoriteList
            var count = 0
            names.distinct().forEach { name ->
                val favorite = favoriteList.firstOrNull { it.channel.name == name } ?: return@forEach
                val next = FavoriteListOps.replaceWithCurrent(
                    favoriteList, favorite, currentSourceName, catalog, FavoriteListOps::favoriteLogo,
                )
                if (next !== favoriteList) {
                    favoriteList = next
                    count++
                }
            }
            if (count > 0) Configs.iptvChannelFavoriteList = favoriteList
            count
        }.getOrElse {
            log.e("收藏换成当前源的线路失败: ${it.message}", it)
            0
        }

        wrapResponse(response).apply {
            setContentType("application/json")
            send(Globals.json.encodeToString(FavoriteReplaced(replaced = replaced)))
        }
    }


    private fun handleUploadApk(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse,
        context: Context,
    ) {
        val body = request.getBody<MultipartFormDataBody>()

        val os = uploadedApkFile.outputStream()
        val contentLength = request.headers["Content-Length"]?.toLong() ?: 1
        var hasReceived = 0L

        body.setMultipartCallback { part ->
            if (part.isFile) {
                body.setDataCallback { _, bb ->
                    val byteArray = bb.allByteArray
                    hasReceived += byteArray.size
                    Snackbar.show(
                        "正在接收文件: ${(hasReceived * 100f / contentLength).toInt()}%",
                        leadingLoading = true,
                        id = "uploading_apk",
                    )
                    os.write(byteArray)
                }
            }
        }

        body.setEndCallback {
            Snackbar.show("正在准备安装，请稍后...", leadingLoading = true, duration = 10_000)
            body.dataEmitter.close()
            os.flush()
            os.close()
            when (val result = ApkInstaller.installApk(context, uploadedApkFile.path, allowAnyPackage = true)) {
                ApkInstaller.InstallStartResult.Started -> {
                    Snackbar.show("正在安装，请稍候", leadingLoading = true, duration = 10_000)
                }

                ApkInstaller.InstallStartResult.PermissionRequired -> {
                    Snackbar.show("请先允许本应用安装未知应用", type = SnackbarType.ERROR)
                    ApkInstaller.requestInstallPermission(context, uploadedApkFile.path)
                }

                is ApkInstaller.InstallStartResult.Failed -> {
                    Snackbar.show(result.message, type = SnackbarType.ERROR)
                }
            }
        }

        responseSuccess(response)
    }

    // private fun handleUploadAllInOne(
    //     request: AsyncHttpServerRequest,
    //     response: AsyncHttpServerResponse,
    // ) {
    //     val body = request.getBody<MultipartFormDataBody>()

    //     val contentLength = request.headers["Content-Length"]?.toLong() ?: 1
    //     var hasReceived = 0L

    //     val allinoneFile = File(Globals.fileDir, "uploads/allinone").apply { parentFile?.mkdirs() }

    //     body.setMultipartCallback { part ->
    //         if (part.isFile) {
    //             with(allinoneFile.outputStream()) {

    //                 body.setDataCallback { _, bb ->
    //                     val byteArray = bb.allByteArray
    //                     hasReceived += byteArray.size
    //                     Snackbar.show(
    //                         "正在接收文件: ${(hasReceived * 100f / contentLength).toInt()}%",
    //                         leadingLoading = true,
    //                         id = "uploading_file",
    //                     )
    //                     write(byteArray)
    //                 }
    //             }
    //         }
    //     }

    //     body.setEndCallback {
    //         body.dataEmitter.close()
    //         Configs.feiyangAllInOneFilePath = allinoneFile.absolutePath
    //         Snackbar.show("文件接收完成", id = "uploading_file")
    //     }

    //     responseSuccess(response)
    // }

    private fun handleCloudSyncDataGet(response: AsyncHttpServerResponse) {
        wrapResponse(response).apply {
            setContentType("application/json")
            send(Globals.json.encodeToString(runBlocking { CloudSync.getData() }))
        }
    }

    private fun handleCloudSyncDataPost(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse
    ) {
        val body = request.getBody<JSONObjectBody>().get()
        val data = Globals.json.decodeFromString<CloudSyncData>(body.toString())
        runBlocking { data.apply() }

        responseSuccess(response)
    }

    private fun handleAboutGet(response: AsyncHttpServerResponse) {
        wrapResponse(response).apply {
            setContentType("application/json")
            send(
                Globals.json.encodeToString(
                    AppAbout(
                        applicationId = BuildConfig.APPLICATION_ID,
                        flavor = BuildConfig.FLAVOR,
                        buildType = BuildConfig.BUILD_TYPE,
                        versionCode = BuildConfig.VERSION_CODE,
                        versionName = BuildConfig.VERSION_NAME,
                        deviceName = Globals.deviceName,
                    )
                )
            )
        }
    }

    private fun handleLogsGet(response: AsyncHttpServerResponse) {
        wrapResponse(response).apply {
            setContentType("application/json")
            send(Globals.json.encodeToString(Logger.history))
        }
    }

    private fun handleLogcatGet(
        response: AsyncHttpServerResponse,
        context: Context
    ) {
        val logcat = runCatching {
            val process = Runtime.getRuntime().exec("logcat -t 10000 -v threadtime")
            process.inputStream.bufferedReader().readText()
        }.getOrElse {
            log.e("获取Logcat失败: ${it.message}", it)
            "error when fetching logcat: ${it.message}"
        }

        wrapResponse(response).apply {
            setContentType("text/plain")
            send(logcat)
        }
    }

    private fun handleFileContentGet(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse
    ) {
        val path = request.query.getString("path")

        val file = File(path).takeIf { it.exists() } ?: run {
            return response.code(404).send("File not found")
        }

        wrapResponse(response).send(file.readText())
    }

    private fun handleFileContentPost(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse
    ) {
        val body = request.getBody<JSONObjectBody>().get()
        val path = body.get("path").toString()
        val content = body.get("content").toString()

        val file = File(path)

        if (file.exists()) {
            file.writeText(content)
        } else {
            file.parentFile?.mkdirs()
            file.writeText(content)
        }

        responseSuccess(response)
    }

    private fun handleFileContentWithDirPost(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse
    ) {
        val body = request.getBody<JSONObjectBody>().get()
        val dir = body.get("dir").toString()
        val filename = body.get("filename").toString()
        val content = body.get("content").toString()

        val file = when (dir) {
            "cache" -> File(Globals.cacheDir, filename)
            "file" -> File(Globals.fileDir, filename)
            else -> return response.code(400).send("Invalid dir")
        }

        if (file.exists()) {
            file.writeText(content)
        } else {
            file.parentFile?.mkdirs()
            file.writeText(content)
        }

        wrapResponse(response).send(file.path)
    }

    /**
     * 错误响应
     *
     * 面板统一读取 error.message，因此错误体必须是含 message 字段的 JSON
     */
    private fun responseError(response: AsyncHttpServerResponse, code: Int, message: String) {
        wrapResponse(response).apply {
            this.code(code)
            setContentType("application/json")
            send(Globals.json.encodeToString(ApiError(message = message)))
        }
    }

    private fun handleFilePickerRootsGet(response: AsyncHttpServerResponse) {
        try {
            val data = runBlocking { DeviceFileBrowser.roots() }
            wrapResponse(response).apply {
                setContentType("application/json")
                send(Globals.json.encodeToString(FilePickerRoots(code = 0, data = data)))
            }
        } catch (e: Exception) {
            responseError(response, 500, "读取存储根目录失败：${e.message}")
        }
    }

    private fun handleFilePickerListGet(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse,
    ) {
        val path = request.query.getString("path")
        if (path.isNullOrBlank()) return responseError(response, 400, "缺少目录路径")

        try {
            val data = runBlocking { DeviceFileBrowser.list(path) }
            wrapResponse(response).apply {
                setContentType("application/json")
                send(Globals.json.encodeToString(FileList(code = 0, data = data)))
            }
        } catch (e: DeviceFileBrowserException) {
            when (e.error) {
                DeviceFileError.INVALID_PATH -> responseError(response, 400, "非法路径")
                DeviceFileError.NOT_DIRECTORY -> responseError(response, 404, "目录不存在或不可读")
            }
        } catch (e: Exception) {
            responseError(response, 500, "读取目录失败：${e.message}")
        }
    }

    private fun handleFilePickerSelectGet(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse,
    ) {
        val invalidMessage = "文件或目录不存在、不可读或路径非法"
        val path = request.query.getString("path")
        if (path.isNullOrBlank()) return responseError(response, 400, invalidMessage)

        try {
            val selection = runBlocking { DeviceFileBrowser.select(path) }
                ?: return responseError(response, 400, invalidMessage)
            wrapResponse(response).apply {
                setContentType("application/json")
                send(Globals.json.encodeToString(FilePickerSelection(code = 0, data = selection)))
            }
        } catch (e: Exception) {
            responseError(response, 500, "校验选择路径失败：${e.message}")
        }
    }

    private fun handleFileListGet(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse
    ) {
        val dir = FileSandbox.resolve(request.query.getString("path"))
            ?: return responseError(response, 400, "非法路径")

        if (!dir.isDirectory) {
            return responseError(response, 404, "目录不存在")
        }

        // 目录在前，同类按名称排序
        val entries = dir.listFiles()
            ?.sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name })
            ?.map { FileEntry(name = it.name, isDir = it.isDirectory, size = it.length(), mtime = it.lastModified()) }
            ?: emptyList()

        wrapResponse(response).apply {
            setContentType("application/json")
            send(
                Globals.json.encodeToString(
                    FileList(
                        code = 0,
                        data = FileListData(
                            path = dir.path,
                            parent = FileSandbox.parentOf(dir),
                            entries = entries,
                        ),
                    )
                )
            )
        }
    }

    private fun handleFileMkdirPost(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse
    ) {
        val body = request.getBody<JSONObjectBody>().get()
        val dir = FileSandbox.resolve(body.optString("path", ""))
            ?: return responseError(response, 400, "非法路径")

        if (dir.exists()) {
            return responseError(response, 400, "目标已存在")
        }

        if (!dir.mkdirs()) {
            return responseError(response, 500, "创建目录失败")
        }

        responseSuccess(response)
    }

    private fun handleFileRenamePost(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse
    ) {
        val body = request.getBody<JSONObjectBody>().get()
        val file = FileSandbox.resolve(body.optString("path", ""))
            ?: return responseError(response, 400, "非法路径")

        if (FileSandbox.isRoot(file)) {
            return responseError(response, 400, "沙箱根目录不可操作")
        }

        if (!file.exists()) {
            return responseError(response, 404, "文件不存在")
        }

        val newName = body.optString("newName", "").trim()
        if (newName.isBlank() || newName == "." || newName == ".." ||
            newName.contains('/') || newName.contains('\\')
        ) {
            return responseError(response, 400, "新名称不合法")
        }

        val target = FileSandbox.resolve(File(file.parentFile, newName).path)
            ?: return responseError(response, 400, "非法路径")

        if (target.exists()) {
            return responseError(response, 400, "同名文件已存在")
        }

        if (!file.renameTo(target)) {
            return responseError(response, 500, "重命名失败")
        }

        responseSuccess(response)
    }

    private fun handleFileDeletePost(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse
    ) {
        val body = request.getBody<JSONObjectBody>().get()
        val file = FileSandbox.resolve(body.optString("path", ""))
            ?: return responseError(response, 400, "非法路径")

        if (FileSandbox.isRoot(file)) {
            return responseError(response, 400, "沙箱根目录不可删除")
        }

        if (!file.exists()) {
            return responseError(response, 404, "文件不存在")
        }

        if (!file.deleteRecursively()) {
            return responseError(response, 500, "删除失败")
        }

        responseSuccess(response)
    }

    private fun handleFileUploadPost(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse
    ) {
        val target = FileSandbox.resolve(request.query.getString("path"))
            ?: return responseError(response, 400, "非法路径")

        if (FileSandbox.isRoot(target) || target.isDirectory) {
            return responseError(response, 400, "上传目标不是文件")
        }

        target.parentFile?.mkdirs()
        val targetExisted = target.exists()
        // 已加载过的 .so 是只读态（Android 17 的 Safer DCL 要求），直接开会失败；先删再重建
        if (targetExisted) runCatching { target.delete() }
        val os = try {
            target.outputStream()
        } catch (e: IOException) {
            return responseError(response, 500, "无法写入目标文件：${e.message}")
        }
        val body = request.getBody<MultipartFormDataBody>()
        var received = false

        body.setMultipartCallback { part ->
            if (part.isFile && !received) {
                received = true
                body.setDataCallback { _, bb -> os.write(bb.allByteArray) }
            }
        }

        // 替换原始回调后需继续向下传递，否则请求不会正常结束
        val originalEndCallback = body.endCallback
        body.setEndCallback { ex ->
            runCatching { os.flush() }
            runCatching { os.close() }

            val failed = when {
                ex != null -> "上传失败"
                !received -> "未收到文件内容"
                else -> null
            }

            if (failed != null) {
                // 上传失败时只清理本次新建的文件，避免误删原有文件
                if (!targetExisted) runCatching { target.delete() }
                responseError(response, 500, failed)
            } else {
                responseSuccess(response)
            }

            originalEndCallback?.onCompleted(ex)
        }
    }

    private fun handleBackupListGet(response: AsyncHttpServerResponse) {
        wrapResponse(response).apply {
            setContentType("application/json")
            send(Globals.json.encodeToString(BackupList(code = 0, data = BackupManager.list())))
        }
    }

    private fun handleBackupCreatePost(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse
    ) {
        val body = request.getBody<JSONObjectBody>().get()

        try {
            BackupManager.create(body.optString("name", "").trim())
        } catch (e: BackupException) {
            return responseError(response, 400, e.message ?: "创建备份失败")
        } catch (e: Exception) {
            log.e("创建备份失败: ${e.message}", e)
            return responseError(response, 500, "创建备份失败")
        }

        responseSuccess(response)
    }

    private fun handleBackupRestorePost(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse
    ) {
        val body = request.getBody<JSONObjectBody>().get()

        try {
            BackupManager.restore(body.optString("name", "").trim())
        } catch (e: BackupException) {
            return responseError(response, 400, e.message ?: "恢复备份失败")
        } catch (e: Exception) {
            log.e("恢复备份失败: ${e.message}", e)
            return responseError(response, 500, "恢复备份失败")
        }

        responseSuccess(response)
    }

    private fun handleBackupDeletePost(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse
    ) {
        val body = request.getBody<JSONObjectBody>().get()

        try {
            BackupManager.delete(body.optString("name", "").trim())
        } catch (e: BackupException) {
            return responseError(response, 400, e.message ?: "删除备份失败")
        } catch (e: Exception) {
            log.e("删除备份失败: ${e.message}", e)
            return responseError(response, 500, "删除备份失败")
        }

        responseSuccess(response)
    }

    // ==================== Python 服务 ====================

    private fun handlePythonStatusGet(response: AsyncHttpServerResponse) {
        val services = Configs.pythonServiceList
        val pythonServices = services.filter {
            it.language != PythonService.LANGUAGE_PHP && it.language != PythonService.LANGUAGE_JS
        }
        val phpServices = services.filter { it.language == PythonService.LANGUAGE_PHP }
        val jsServices = services.filter { it.language == PythonService.LANGUAGE_JS }
        PythonServiceManager.refreshStatuses(pythonServices)
        PhpServiceManager.refreshStatuses(phpServices)
        JsServiceManager.refreshStatuses(jsServices)
        val pythonStatus = PythonServiceManager.status(pythonServices)
        val phpStatus = PhpServiceManager.status(phpServices)
        val jsStatus = JsServiceManager.status(jsServices)
        wrapResponse(response).apply {
            setContentType("application/json")
            send(
                Globals.json.encodeToString(
                    PythonStatusResponse(
                        data = PythonStatusData(
                            runtime = pythonStatus.runtime,
                            phpRuntime = phpStatus.runtime,
                            jsRuntime = jsStatus.runtime,
                            services = pythonStatus.services + phpStatus.services + jsStatus.services,
                        )
                    )
                )
            )
        }
    }

    private fun handlePythonFetchCode(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse,
    ) {
        val body = request.getBody<JSONObjectBody>().get()
        val url = body.optString("url", "").trim()
        if (url.isBlank()) {
            return responseError(response, 400, "缺少 url")
        }
        val userAgent = body.optString("httpUserAgent", "")
        val proxy = body.optString("httpProxy", "")

        runBlocking { PythonServiceManager.fetchCode(url, userAgent, proxy) }
            .onSuccess { content ->
                wrapResponse(response).apply {
                    setContentType("application/json")
                    send(
                        Globals.json.encodeToString(
                            PythonCodeResponse(data = PythonCodeData(url = url, content = content))
                        )
                    )
                }
            }
            .onFailure { responseError(response, 500, it.message ?: "加载代码失败") }
    }

    private fun handlePythonCheck(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse,
    ) {
        val body = request.getBody<JSONObjectBody>().get()
        val id = body.optString("id", "").trim()
        val code = body.optString("code", "")
        if (id.isBlank() && code.isBlank()) {
            return responseError(response, 400, "缺少服务 id 或代码内容")
        }

        runBlocking {
            PythonServiceManager.checkCode(
                code = code.takeIf { it.isNotBlank() },
                serviceId = id.takeIf { it.isNotBlank() },
            )
        }
            .onSuccess { result ->
                wrapResponse(response).apply {
                    setContentType("application/json")
                    send(Globals.json.encodeToString(PythonCheckResponse(data = result)))
                }
            }
            .onFailure { responseError(response, 500, it.message ?: "检查代码失败") }
    }

    private fun handlePythonSelfTest(response: AsyncHttpServerResponse) {
        runBlocking { PythonServiceManager.selfTest() }
            .onSuccess { result ->
                wrapResponse(response).apply {
                    setContentType("application/json")
                    send(Globals.json.encodeToString(PythonSelfTestResponse(data = result)))
                }
            }
            .onFailure { responseError(response, 500, it.message ?: "自检失败") }
    }

    private fun handlePhpSelfTest(response: AsyncHttpServerResponse) {
        runBlocking { PhpExecutor.selfTest() }
            .onSuccess { result ->
                wrapResponse(response).apply {
                    setContentType("application/json")
                    send(Globals.json.encodeToString(PhpSelfTestResponse(data = result)))
                }
            }
            .onFailure { responseError(response, 500, it.message ?: "自检失败") }
    }

    private fun handlePythonServiceSave(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse,
    ) {
        val body = request.getBody<JSONObjectBody>().get()
        // 请求里没带的字段传 null，由 ServiceEditor 沿用已保存的值（与应用内编辑共用同一套保存逻辑）
        val saveRequest = ServiceEditor.Request(
            id = body.optString("id", ""),
            name = body.optString("name", ""),
            language = if (body.has("language")) body.optString("language", "") else null,
            port = if (body.has("port")) body.optInt("port", Int.MIN_VALUE).takeIf { it != Int.MIN_VALUE } else null,
            enabled = if (body.has("enabled")) body.optBoolean("enabled") else null,
            lanShare = if (body.has("lanShare")) body.optBoolean("lanShare") else null,
            codeSource = if (body.has("codeSource")) {
                body.optInt("codeSource", PythonService.CODE_SOURCE_URL)
            } else {
                null
            },
            codeUrl = if (body.has("codeUrl")) body.optString("codeUrl", "") else null,
            code = body.optString("code", ""),
            httpUserAgent = if (body.has("httpUserAgent")) body.optString("httpUserAgent", "") else null,
            httpProxy = if (body.has("httpProxy")) body.optString("httpProxy", "") else null,
            refreshIntervalHours = if (body.has("refreshIntervalHours")) {
                body.optInt("refreshIntervalHours", PythonService.DEFAULT_REFRESH_HOURS)
            } else {
                null
            },
            extraArgs = if (body.has("extraArgs")) body.optString("extraArgs", "") else null,
            envVars = if (body.has("envVars")) body.optString("envVars", "") else null,
            autoRestart = if (body.has("autoRestart")) body.optBoolean("autoRestart") else null,
        )

        val id = try {
            runBlocking { ServiceEditor.save(saveRequest) }
        } catch (e: ServiceEditor.SaveException) {
            return responseError(response, 400, e.message ?: "保存服务失败")
        }

        wrapResponse(response).apply {
            setContentType("application/json")
            send(Globals.json.encodeToString(PythonSaveResponse(data = PythonServiceSaved(id = id))))
        }
    }

    /** 立即拉取/同步脚本（不受更新间隔限制），脚本有变化且服务在运行时自动重启 */
    private fun handlePythonServiceRefresh(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse,
    ) {
        val service = findPythonService(request, response) ?: return
        if (!service.isUploadCode && service.codeUrl.isBlank()) {
            return responseError(response, 400, "该服务未配置代码来源")
        }

        runBlocking { ServiceEditor.refresh(service) }
            .onSuccess {
                wrapResponse(response).apply {
                    setContentType("application/json")
                    send(Globals.json.encodeToString(PythonSaveResponse(data = PythonServiceSaved(id = service.id))))
                }
            }
            .onFailure { responseError(response, 500, "更新脚本失败：${it.message}") }
    }

    private fun handlePythonServiceDelete(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse,
    ) {
        val body = request.getBody<JSONObjectBody>().get()
        val id = body.optString("id", "").trim()
        if (id.isBlank()) {
            return responseError(response, 400, "缺少服务 id")
        }

        ServiceRegistry.remove(id)
        Configs.pythonServiceList = PythonServiceList(Configs.pythonServiceList.filter { it.id != id })
        responseSuccess(response)
    }

    private fun handlePythonServiceStart(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse,
    ) {
        val service = findPythonService(request, response) ?: return
        ServiceRegistry.start(service)
        responseSuccess(response)
    }

    private fun handlePythonServiceStop(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse,
    ) {
        val service = findPythonService(request, response) ?: return
        ServiceRegistry.stop(service.id)
        responseSuccess(response)
    }

    private fun handlePythonServiceLog(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse,
    ) {
        val id = request.query.getString("id")?.trim().orEmpty()
        if (id.isBlank()) {
            return responseError(response, 400, "缺少服务 id")
        }

        wrapResponse(response).apply {
            setContentType("text/plain; charset=utf-8")
            send(ServiceRegistry.readLogTail(id))
        }
    }

    private fun handlePythonServiceCodeGet(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse,
    ) {
        val id = request.query.getString("id")?.trim().orEmpty()
        if (id.isBlank()) {
            return responseError(response, 400, "缺少服务 id")
        }

        val code = ServiceRegistry.readScript(id)
        if (code == null) {
            return responseError(response, 404, "脚本文件不存在")
        }

        wrapResponse(response).apply {
            setContentType("text/plain; charset=utf-8")
            send(code)
        }
    }

    private fun findPythonService(
        request: AsyncHttpServerRequest,
        response: AsyncHttpServerResponse,
    ): PythonService? {
        val body = request.getBody<JSONObjectBody>().get()
        val id = body.optString("id", "").trim()
        if (id.isBlank()) {
            responseError(response, 400, "缺少服务 id")
            return null
        }
        val service = Configs.pythonServiceList.firstOrNull { it.id == id }
        if (service == null) {
            responseError(response, 404, "服务不存在")
            return null
        }
        return service
    }

    private fun ku9ScriptFile(id: String): File {
        return File(ku9DebugDir, normalizeKu9ScriptId(id) + ".js")
    }

    private fun normalizeKu9ScriptId(rawId: String?): String {
        if (rawId.isNullOrBlank()) {
            return ""
        }
        return rawId
            .removeSuffix(".js")
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
    }

    /**
     * 处理动态m3u8请求 - 实时执行JS生成内容
     */
    private fun handleDynamicM3u8Get(response: AsyncHttpServerResponse) {
        val (jsCode, jsData) = getDynamicM3u8JsInfo()
        
        log.i("收到动态m3u8请求")
        
        if (jsCode.isNullOrBlank() || jsData.isNullOrBlank()) {
            log.e("动态m3u8 JS代码或数据为空，返回404错误")
            wrapResponse(response).code(404).send("No dynamic m3u8 JS info available")
            return
        }
        
        // 实时执行JS生成m3u8内容
        try {
            val jsonStr = runBlocking { JSEngine().executeJSString(jsCode, jsData) }.trim()
            val json = Globals.json.parseToJsonElement(jsonStr).jsonObject
            // m3u8 为 JSON null 时 content 会得到字符串 "null"，被当成有效播放列表；
            // contentOrNull 对 JsonNull 返回 null
            val m3u8Content = json["m3u8"]?.jsonPrimitive?.contentOrNull
            
            if (m3u8Content.isNullOrBlank()) {
                log.e("JS返回结果缺少m3u8字段")
                wrapResponse(response).code(500).send("JS execution returned empty m3u8")
                return
            }
            
            log.i("实时生成m3u8内容成功，长度: ${m3u8Content.length}")
            log.i("m3u8内容前100字符: ${m3u8Content.take(100)}")
            
            wrapResponse(response).apply {
                setContentType("application/vnd.apple.mpegurl")
                headers.set("Cache-Control", "no-cache")
                headers.set("Access-Control-Allow-Origin", "*")
                headers.set("Content-Length", m3u8Content.length.toString())
                send(m3u8Content)
            }
        } catch (e: Exception) {
            log.e("实时生成m3u8内容失败: ${e.message}", e)
            wrapResponse(response).code(500).send("JS execution failed: ${e.message}")
        }
    }

    /**
     * 面板给手机用的地址：Wi-Fi / 以太网优先，其余网卡只作兜底（见 [LanIp]）
     */
    private fun getLocalIpAddress(): String = LanIp.get()

    fun startService(context: Context) {
        runCatching {
            // 前台服务在 Android 8+ 需用 startForegroundService 启动；
            // 开机广播等后台场景直接 startService 会抛 IllegalStateException。
            ContextCompat.startForegroundService(context, Intent(context, HttpServerService::class.java))
        }.onFailure { it.printStackTrace() }
    }

    fun stopService(context: Context) {
        runCatching {
            context.stopService(Intent(context, HttpServerService::class.java))
        }.onFailure { it.printStackTrace() }
    }
}

@Serializable
private data class DynamicM3u8Info(
    val jsCode: String?,
    val jsData: String?,
)

@Serializable
private data class ApiError(
    val code: Int = 1,
    val message: String,
)

@Serializable
private data class FilePickerRoots(
    val code: Int,
    val data: DeviceFileRoots,
)

@Serializable
private data class FilePickerSelection(
    val code: Int,
    val data: DeviceFileSelection,
)

@Serializable
private data class FileList(
    val code: Int,
    val data: FileListData,
)

@Serializable
private data class BackupList(
    val code: Int,
    val data: List<BackupItem>,
)

@Serializable
private data class AppInfo(
    val appTitle: String,
    val appRepo: String,
    val logHistory: List<Logger.HistoryItem>,
)

@Serializable
private data class AppAbout(
    val applicationId: String,
    val flavor: String,
    val buildType: String,
    val versionCode: Int,
    val versionName: String,
    val deviceName: String,
)

@Serializable
private data class PythonStatusData(
    val runtime: PythonServiceManager.RuntimeInfo,
    /** PHP 运行环境状态；services 为各语言服务混排，按条目 language 字段区分 */
    val phpRuntime: PythonServiceManager.RuntimeInfo,
    /** JS 运行环境状态（内置 QuickJS，恒为 ready）；旧面板不识别时忽略 */
    val jsRuntime: PythonServiceManager.RuntimeInfo? = null,
    val services: List<PythonServiceManager.ServiceInfo>,
)

@Serializable
private data class PythonStatusResponse(
    val code: Int = 0,
    val data: PythonStatusData,
)

@Serializable
private data class PythonCodeData(
    val url: String,
    val content: String,
)

@Serializable
private data class PythonCodeResponse(
    val code: Int = 0,
    val data: PythonCodeData,
)

@Serializable
private data class PythonCheckResponse(
    val code: Int = 0,
    val data: PythonCheckResult,
)

@Serializable
private data class PythonSelfTestResponse(
    val code: Int = 0,
    val data: PythonSelfTest,
)

@Serializable
private data class PhpSelfTestResponse(
    val code: Int = 0,
    val data: PhpSelfTest,
)

@Serializable
private data class PythonServiceSaved(
    val id: String,
)

@Serializable
private data class PythonSaveResponse(
    val code: Int = 0,
    val data: PythonServiceSaved,
)

@Serializable
private data class FavoriteReplaceable(
    val currentSource: String,
    val names: List<String>,
)

@Serializable
private data class FavoriteNames(
    val names: List<String> = emptyList(),
)

@Serializable
private data class FavoriteReplaced(
    val replaced: Int,
)