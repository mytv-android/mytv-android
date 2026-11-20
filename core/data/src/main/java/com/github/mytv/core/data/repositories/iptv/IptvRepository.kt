package com.github.mytv.core.data.repositories.iptv

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.encodeToStream
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelListUnique
import com.github.mytv.core.data.entities.iptvsource.IptvSource
import com.github.mytv.core.data.network.DownloadProxy
import com.github.mytv.core.data.network.HttpException
import com.github.mytv.core.data.network.fetchRawText
import com.github.mytv.core.data.network.request
import com.github.mytv.core.data.network.resolveNetworkEndpoint
import com.github.mytv.core.data.repositories.FileCacheRepository
import okhttp3.ResponseBody
import com.github.mytv.core.data.repositories.iptv.parser.IptvParser
import com.github.mytv.core.data.repositories.iptv.parser.IptvParser.ChannelItem.Companion.toChannelGroupList
import com.github.mytv.core.data.repositories.iptv.parser.StalkerPortalJsonParser
import com.github.mytv.core.data.utils.Globals
import com.github.mytv.core.data.utils.Logger
import java.io.BufferedInputStream
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.util.zip.GZIPInputStream
import kotlin.time.measureTimedValue
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import com.github.mytv.core.data.utils.JSEngine
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * 订阅源数据获取
 */
class IptvRepository(
    private val source: IptvSource,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val refreshChannelData: (suspend () -> InputStream)? = null,
    private val nowMillis: () -> Long = System::currentTimeMillis,
) : FileCacheRepository(source.cacheFileName("json"), ioDispatcher = ioDispatcher, versioned = true) {

    private val log = Logger.create("IptvRepository")
    private val rawRepository = IptvRawRepository(source, ioDispatcher)
    private val rawRevisionFile get() = File("${getCacheFile().absolutePath}.raw-revision")

    private fun isExpired(lastModified: Long, cacheTime: Long): Boolean {
        val timeout =
            nowMillis() - lastModified >= (if (source.sourceType == 1) Long.MAX_VALUE else cacheTime)
        val rawChanged = lastModified < rawRepository.lastModified()

        return timeout || rawChanged
    }

    @OptIn(ExperimentalSerializationApi::class)
    private suspend fun refreshAsStream(
        transform: suspend ((List<IptvParser.ChannelItem>) -> List<IptvParser.ChannelItem>) = { it -> it },
    ): InputStream {
        val raw = rawRepository.getRaw()
        val parser = if(source.sourceType == 3) IptvParser.instances.first { it is StalkerPortalJsonParser }
            else IptvParser.instances.first { it.isSupport(source.url, raw) }

        log.d("开始解析订阅源（${source.name}）...")
        val epgList = measureTimedValue {
            val list = parser.parse(raw)
            val sourceHeaders = source.resolvedHeaders()
            val processedList = list.map { item ->
                var newItem = item
                // 源级自定义请求头补齐频道缺项：频道/线路自己声明过的优先
                if (sourceHeaders.isNotEmpty()) {
                    newItem = newItem.copy(
                        httpUserAgent = newItem.httpUserAgent?.takeIf { it.isNotBlank() }
                            ?: sourceHeaders["User-Agent"]?.takeIf { it.isNotBlank() },
                        httpReferrer = newItem.httpReferrer?.takeIf { it.isNotBlank() }
                            ?: sourceHeaders["Referer"]?.takeIf { it.isNotBlank() },
                        httpOrigin = newItem.httpOrigin?.takeIf { it.isNotBlank() }
                            ?: sourceHeaders["Origin"]?.takeIf { it.isNotBlank() },
                        httpCookie = newItem.httpCookie?.takeIf { it.isNotBlank() }
                            ?: sourceHeaders["Cookie"]?.takeIf { it.isNotBlank() },
                    )
                }
                if (source.sourceType == 3) {
                    val session = rawRepository.stalkerSession
                    val endpoint = session?.endpoint
                        ?: StalkerPortalClient.buildEndpointCandidates(source.url).firstOrNull()
                        ?: source.url
                    val mac = session?.mac
                        ?: StalkerPortalClient.normalizeMac(source.mac)
                        ?: source.mac.orEmpty()
                    newItem = newItem.copy(
                        httpReferrer = endpoint,
                        httpCookie = mac,
                        httpOrigin = session?.token.orEmpty(),
                        logo = StalkerPortalClient.resolveLogo(endpoint, newItem.logo),
                    )
                }
                newItem
            }
            withContext(Dispatchers.Default) {
                val transformed = try {
                    transform(processedList)
                } catch (ex: CancellationException) {
                    throw ex
                } catch (_: Exception) {
                    processedList
                }
                currentCoroutineContext().ensureActive()
                transformed.toChannelGroupList()
            }
        }
        log.i("解析订阅源（${source.name}）完成", null, epgList.duration)

        val tempFile = File.createTempFile("iptv_", ".json", Globals.cacheDir)
        try {
            tempFile.outputStream().use { fos -> Globals.json.encodeToStream(epgList.value, fos) }
        } catch (ex: Exception) {
            tempFile.delete()
            throw ex
        }
        val fis = tempFile.inputStream()
        return object : FilterInputStream(fis) {
            override fun close() {
                try { super.close() } finally { tempFile.delete() }
            }
        }
    }

    private suspend fun transform(channelList: List<IptvParser.ChannelItem>): List<IptvParser.ChannelItem> {
        if (source.transformJs.isNullOrBlank()) return channelList
        val scriptString = """
                (function() {
                    var channelList = ${Globals.json.encodeToString(channelList)};
                    ${source.transformJs}
                    return JSON.stringify(main(channelList));
                })();
                """.trimIndent()

        return try {
            val result = JSEngine().executeJSString(scriptString)
            currentCoroutineContext().ensureActive()
            Globals.json.decodeFromString(result)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.e("解析转换结果异常: ${e.message}", e)
            channelList
        }
    }

    suspend fun getChannelGroupList(cacheTime: Long): ChannelGroupList =
        loadChannelGroupList(cacheTime, captureSnapshot = false).channels

    /** 在读取目录的锁内记录实际文件版本；失败回退只显示，不签发可复用快照。 */
    suspend fun loadChannelGroupList(
        cacheTime: Long,
        captureSnapshot: Boolean = true,
        decode: (String) -> ChannelGroupList = { Globals.json.decodeFromString<ChannelGroupList>(it) },
    ): IptvChannelLoad = withContext(ioDispatcher) {
        try {
            var refreshed = false
            var readStarted = false
            val result = try {
                readOrRefreshCache(
                    isExpired = { lastModified, _ -> isExpired(lastModified, cacheTime) },
                    refreshOp = {
                        refreshed = true
                        runCatching { rawRevisionFile.delete() }
                        refreshChannelData?.invoke() ?: refreshAsStream { transform(it) }
                    },
                    forceRefresh = cacheTime <= 0L,
                ) { stream, version ->
                    readStarted = true
                    stream.use {
                        // 保留 String 解码：Android 6.0.1 的切片 CharsetDecoder 不兼容 decodeFromStream。
                        currentCoroutineContext().ensureActive()
                        val bytes = it.readBytes()
                        currentCoroutineContext().ensureActive()
                        val channels = decode(String(bytes, Charsets.UTF_8))
                        currentCoroutineContext().ensureActive()
                        if (refreshed) {
                            runCatching {
                                val parsedRawVersion = rawRepository.lastLoadedVersion()
                                if (parsedRawVersion == null || version == null) rawRevisionFile.delete()
                                else rawRevisionFile.writeText(Globals.json.encodeToString(IptvCacheProvenance(version, parsedRawVersion, source)))
                            }.onFailure { runCatching { rawRevisionFile.delete() } }
                        }
                        // 本次新解析可能读取可变全局配置，仅对已有有效目录签发；未知来源/旧版缓存回退原路径。
                        val snapshot = if (captureSnapshot && !refreshed && IptvSourceSnapshot.supports(source) && cacheTime > 0L && version != null) {
                            try {
                                rawRepository.withVersion { rawVersion ->
                                    if (rawVersion != null && rawRevisionFile.isFile &&
                                        Globals.json.decodeFromString<IptvCacheProvenance>(rawRevisionFile.readText()) == IptvCacheProvenance(version, rawVersion, source) &&
                                        !isExpired(version.modifiedAt, cacheTime)
                                    ) IptvSourceSnapshot(source, cacheTime, version, rawVersion, channels)
                                    else null
                                }
                            } catch (ex: CancellationException) {
                                throw ex
                            } catch (_: Exception) {
                                null
                            }
                        } else null
                        IptvChannelLoad(channels, snapshot)
                    }
                }
            } catch (ex: CancellationException) {
                throw ex
            } catch (refreshEx: Exception) {
                if (readStarted) throw refreshEx
                withCacheLock {
                    val file = getCacheFile()
                    if (!file.isFile || file.length() == 0L) throw refreshEx
                    log.w("刷新订阅源（${source.name}）失败，使用缓存", refreshEx)
                    currentCoroutineContext().ensureActive()
                    val channels = decode(file.readText())
                    currentCoroutineContext().ensureActive()
                    IptvChannelLoad(channels)
                }
            }
            currentCoroutineContext().ensureActive()
            log.i("加载订阅源（${source.name}）：${result.channels.size}个分组，${result.channels.channelListUnique.size}个频道")
            result
        } catch (ex: CancellationException) {
            throw ex
        } catch (ex: Exception) {
            log.e("加载订阅源（${source.name}）失败", ex)
            throw ex
        }
    }

    /** 确认选源的生产入口；无效快照回退普通加载，不跳过调用方的展示处理。 */
    suspend fun loadForCommit(
        cacheTime: Long,
        snapshot: IptvSourceSnapshot?,
        decode: (String) -> ChannelGroupList = { Globals.json.decodeFromString<ChannelGroupList>(it) },
    ): ChannelGroupList = withContext(ioDispatcher) {
        val reused = if (snapshot == null) null else try {
            consumeSnapshot(snapshot, cacheTime)
        } catch (ex: CancellationException) {
            throw ex
        } catch (_: Exception) {
            null
        }
        reused ?: loadChannelGroupList(cacheTime, captureSnapshot = false, decode = decode).channels
    }

    /** 只消费一次；版本校验与可变线路隔离都在后台、同一把目录锁内完成。 */
    suspend fun consumeSnapshot(snapshot: IptvSourceSnapshot, cacheTime: Long): ChannelGroupList? = try {
        withCacheLock {
            if (!IptvSourceSnapshot.supports(source)) return@withCacheLock null
            rawRepository.withVersion { rawVersion ->
                currentCoroutineContext().ensureActive()
                snapshot.takeIfValid(source, cacheTime, cacheVersion(), rawVersion, nowMillis())
                    .also { currentCoroutineContext().ensureActive() }
            }
        }
    } finally {
        snapshot.discard()
    }

    suspend fun getEpgUrls(): List<String> {
        // Stalker 门户没有 XMLTV 地址，使用内置 EPG 批量接口
        if (source.sourceType == 3) return listOf("stalker://epg")
        return try {
            val sourceData = rawRepository.getRaw(Long.MAX_VALUE)
            val parser = IptvParser.instances.first { it.isSupport(source.url, sourceData) }
            parser.getEpgUrls(sourceData)
        } catch (ex: CancellationException) {
            throw ex
        } catch (_: Exception) {
            emptyList()
        }
    }

    override suspend fun clearCache() {
        // 不同时持有 raw→json 两把锁，顺序与加载的 json→raw 不冲突。
        super.clearCache()
        rawRepository.clearCache()
    }

    companion object {
        suspend fun clearAllCache() = withContext(Dispatchers.IO) {
            // 保留锁文件本身：unlink 正被其他进程持有的锁会让新旧锁失去互斥。
            val cacheDir = IptvSource.cacheDir
            cacheDir.listFiles().orEmpty().asSequence()
                .map { it.name.removeSuffix(".lock").removeSuffix(".raw-revision").removeSuffix(".revision") }
                .filter { it.endsWith(".json") || it.endsWith(".txt") }
                .distinct()
                .forEach { name ->
                    object : FileCacheRepository("${cacheDir.name}/$name", versioned = true) {}.clearCache()
                }
        }
    }
}

/**
 * 解析源级自定义请求头 JSON，如 {"User-Agent":"x","Referer":"y"}；
 * 非法 JSON 与空键空值忽略。与分组级参数 HEADERS 同格式。
 */
internal fun parseSourceHeaders(text: String?): Map<String, String> {
    val content = text?.trim()?.takeIf { it.isNotEmpty() } ?: return emptyMap()
    return runCatching { Globals.json.decodeFromString<Map<String, String>>(content) }
        .getOrElse { emptyMap() }
        .filterKeys { it.isNotBlank() }
        .filterValues { it.isNotBlank() }
}

/**
 * 源级最终请求头：自定义请求头叠加专用 UA 字段（UA 字段优先）。
 * 既用于拉取该源，也用于给源下频道补缺请求头。
 */
internal fun IptvSource.resolvedHeaders(): Map<String, String> {
    val map = LinkedHashMap<String, String>()
    map.putAll(parseSourceHeaders(httpHeaders))
    httpUserAgent?.takeIf { it.isNotBlank() }?.let { map["User-Agent"] = it }
    return map
}

private class IptvRawRepository(
    private val source: IptvSource,
    ioDispatcher: CoroutineDispatcher,
) : FileCacheRepository(
    if (source.sourceType == 1) source.url else source.cacheFileName("txt"),
    source.sourceType == 1,
    ioDispatcher,
    versioned = true,
) {
    fun lastLoadedVersion(): CacheVersion? = lastReadVersion

    suspend fun <T> withVersion(block: suspend (CacheVersion?) -> T): T =
        withCacheLock { block(cacheVersion()) }


    private val log = Logger.create("IptvRawRepository")

    /** 最近一次抓取建立的 Stalker 会话（端点/MAC/token），供频道线路持久化 */
    @Volatile
    var stalkerSession: StalkerSession? = null
        private set

    @Volatile
    private var stalkerRefreshAttempted = false

    @Volatile
    private var lastStalkerError: Exception? = null

    suspend fun getRaw(cacheTime: Long = 0): String {
        val data = getOrRefresh(if (source.sourceType == 1) Long.MAX_VALUE else cacheTime) {

            val xtreamEndpoint = if (source.sourceType == 2) resolveXtreamEndpoint(source) else null
            val url = when (source.sourceType) {
                0 -> source.url
                1 -> source.url // 本地文件直接使用url
                2 -> xtreamEndpoint?.baseUrl ?: source.url
                3 -> "" // Stalker 端点由 StalkerPortalClient 探测
                else -> throw IllegalArgumentException("不支持的订阅源类型: ${source.sourceType}")
            }

            // 与播放器一致的代理解析：规则列表 > 订阅源代理 > 全局代理
            val proxyUri = DownloadProxy.resolve(url.ifBlank { source.url }, source.httpProxy).proxyUri
            val networkEndpoint = source.resolveNetworkEndpoint()

            log.d("获取订阅源: $source")

            try {
                val body = when {
                    source.sourceType == 3 -> {
                        stalkerRefreshAttempted = true
                        lastStalkerError = null
                        stalkerSession = null
                        val client = StalkerPortalClient(source, proxyUri)
                        val session = client.connect()
                        stalkerSession = session
                        val genres = try {
                            client.getGenres()
                        } catch (ex: kotlinx.coroutines.CancellationException) {
                            throw ex
                        } catch (ex: Exception) {
                            log.w("获取 Stalker Portal 分组失败: ${ex.message}", ex)
                            "{\"js\":[]}"
                        }
                        val channels = client.getChannels()
                        stalkerSession = client.currentSession ?: session
                        "{\"groupName\":$genres,\"channel\":$channels}"
                    }
                    // FTP/SMB/WebDAV 等网络协议源（代理仅 WebDAV 生效）
                    networkEndpoint != null -> networkEndpoint.fetchRawText(source, proxyUri)
                    source.sourceType == 2 -> fetchXtreamRaw(xtreamEndpoint!!, source, proxyUri)
                    else -> {
                        val headers = source.resolvedHeaders()
                        url.request(Globals.context, { builder ->
                            headers.forEach { (key, value) -> builder.header(key, value) }
                            builder
                        }, proxyUri) { responseBody -> readBodyText(responseBody, url) } ?: ""
                    }
                }
                body
            } catch (ex: kotlinx.coroutines.CancellationException) {
                throw ex
            } catch (ex: Exception) {
                lastStalkerError = ex
                log.e("获取订阅源（${source.name}）失败", ex)
                val detail = ex.message?.takeIf { it.isNotBlank() }
                throw HttpException(
                    // Xtream / 网络协议 / Stalker 的具体失败原因反馈给用户，其余只提示检查网络
                    if ((source.sourceType == 2 || source.sourceType == 3 || networkEndpoint != null) && detail != null) {
                        "获取订阅源失败：$detail"
                    } else {
                        "获取订阅源失败，请检查网络连接"
                    },
                    ex,
                )
            }
        }

        // Stalker 抓取失败时 getOrRefresh 会静默回退旧 raw；此时不能用猜测的端点
        // 和空 token 覆盖已解析缓存（那会丢掉已发现的端点和会话），让上层改用解析缓存。
        if (source.sourceType == 3 && stalkerRefreshAttempted && stalkerSession == null) {
            throw lastStalkerError ?: HttpException("获取订阅源失败，请检查网络连接", null)
        }
        return data
    }


    override suspend fun clearCache() {
        if (source.sourceType == 1) return
        super.clearCache()
    }
}

/**
 * Xtream请求统一UA（对齐IPTVnator）：部分面板会拦截通用HTTP客户端（如okhttp）的UA，只放行成熟播放器
 */
private const val XTREAM_CLIENT_USER_AGENT = "VLC/3.0.18 LibVLC/3.0.18"

private class XtreamEndpoint(val baseUrl: String, val userName: String, val password: String)

/**
 * 规范化Xtream服务器地址（对齐IPTVnator的normalizeXtreamServerUrl/extractXtreamCredentialsFromUrl）：
 * 无协议时补http、去尾部斜杠、剥离粘贴整链时附带的get.php/player_api.php/panel_api.php端点，
 * 账号密码为空时尝试从URL查询参数中提取
 */
private fun resolveXtreamEndpoint(source: IptvSource): XtreamEndpoint {
    val raw = source.url.trim()
    val hasScheme = raw.startsWith("http://", true) || raw.startsWith("https://", true)
    val withScheme = if (hasScheme) raw else "http://$raw"
    val query = withScheme.substringAfter("?", "")
    val baseUrl = withScheme.substringBefore("?").trimEnd('/')
        .replace(Regex("/(?:get|player_api|panel_api)\\.php$"), "")

    val urlParams = if (query.isEmpty()) emptyMap() else query.split("&").mapNotNull {
        val idx = it.indexOf('=')
        if (idx <= 0) return@mapNotNull null
        runCatching {
            URLDecoder.decode(it.substring(0, idx), "UTF-8") to
                URLDecoder.decode(it.substring(idx + 1), "UTF-8")
        }.getOrNull()
    }.toMap()

    val userName =
        source.userName?.trim().takeUnless { it.isNullOrEmpty() } ?: urlParams["username"].orEmpty().trim()
    val password =
        source.password?.trim().takeUnless { it.isNullOrEmpty() } ?: urlParams["password"].orEmpty().trim()
    return XtreamEndpoint(baseUrl, userName, password)
}

private suspend fun fetchXtreamRaw(endpoint: XtreamEndpoint, source: IptvSource, proxyUri: String?): String {
    val log = Logger.create("IptvRepository")
    try {
        return fetchXtreamFromPlayerApi(endpoint, source, proxyUri)
    } catch (ex: CancellationException) {
        throw ex
    } catch (ex: Exception) {
        log.w("Xtream player_api获取失败，回退get.php（${endpoint.baseUrl}）: ${ex.message}", ex)
        return fetchXtreamFromGetPhp(endpoint, source, proxyUri)
    }
}

/**
 * 通过player_api.php JSON接口获取直播列表并生成m3u（对齐IPTVnator的Xtream请求方式）
 */
private suspend fun fetchXtreamFromPlayerApi(
    endpoint: XtreamEndpoint,
    source: IptvSource,
    proxyUri: String?,
): String {
    val userAgent = source.httpUserAgent?.takeIf { it.isNotBlank() } ?: XTREAM_CLIENT_USER_AGENT
    val apiBase = "${endpoint.baseUrl}/player_api.php?username=${xtreamQuery(endpoint.userName)}&password=${xtreamQuery(endpoint.password)}"

    // 账号验证：依次尝试无action/get_account_info/get_profile，取首个含user_info的响应
    var allowedOutputFormats = emptyList<String>()
    val accountValid = listOf("", "&action=get_account_info", "&action=get_profile").any { action ->
        runCatching {
            val obj = xtreamHttpGet(apiBase + action, proxyUri, userAgent, source).let {
                Globals.json.parseToJsonElement(it)
            }.jsonObject
            if (obj["user_info"] !is JsonObject) return@runCatching false
            if (action.isEmpty()) {
                allowedOutputFormats = obj["server_info"]?.jsonObject?.get("allowed_output_formats")
                    ?.let { el -> el as? JsonArray }
                    ?.mapNotNull { (it as? JsonPrimitive)?.content?.trim()?.lowercase() }
                    ?.filter { it.isNotEmpty() }
                    ?: emptyList()
            }
            true
        }.onFailure { if (it is CancellationException) throw it }.getOrDefault(false)
    }
    if (!accountValid) throw IllegalStateException("player_api账号验证失败")

    val categoryNames = runCatching {
        parseXtreamCategories(xtreamHttpGet("$apiBase&action=get_live_categories", proxyUri, userAgent, source))
    }.onFailure { if (it is CancellationException) throw it }.getOrDefault(emptyMap())

    val streamsBody = xtreamHttpGet("$apiBase&action=get_live_streams", proxyUri, userAgent, source)
    val m3u = buildXtreamLiveM3u(
        endpoint,
        streamsBody,
        categoryNames,
        resolveXtreamLiveExtension(source, allowedOutputFormats),
    )
    if (!m3u.contains("\n#EXTINF:")) throw IllegalStateException("player_api未返回直播频道")
    Logger.create("IptvRepository").d("Xtream player_api获取成功（${endpoint.baseUrl}）：${categoryNames.size}个分类")
    return m3u
}

/**
 * 旧版get.php m3u输出，作为player_api失败时的兜底（部分面板仅开放m3u输出）
 */
private suspend fun fetchXtreamFromGetPhp(endpoint: XtreamEndpoint, source: IptvSource, proxyUri: String?): String {
    val url = "${endpoint.baseUrl}/get.php?username=${xtreamQuery(endpoint.userName)}&password=${xtreamQuery(endpoint.password)}" +
        if (source.format.isNullOrBlank()) "" else "&type=${source.format}"
    val userAgent = source.httpUserAgent?.takeIf { it.isNotBlank() } ?: XTREAM_CLIENT_USER_AGENT
    return xtreamHttpGet(url, proxyUri, userAgent, source)
}

private suspend fun xtreamHttpGet(url: String, proxyUri: String?, userAgent: String, source: IptvSource): String {
    return url.request(Globals.context, { builder ->
        source.resolvedHeaders().forEach { (key, value) -> builder.header(key, value) }
        builder.header("User-Agent", userAgent)
        builder.header("Accept", "application/json")
        builder
    }, proxyUri) { responseBody -> readBodyText(responseBody, url) } ?: ""
}

/**
 * 直播流容器扩展名：显式配置优先，其次按面板allowed_output_formats优先m3u8、再次ts（对齐IPTVnator），缺省m3u8
 */
private fun resolveXtreamLiveExtension(source: IptvSource, allowedOutputFormats: List<String>): String {
    when (source.format?.trim()?.lowercase()) {
        "ts", "mpegts" -> return "ts"
        "m3u8", "hls" -> return "m3u8"
    }
    return when {
        allowedOutputFormats.any { it.contains("m3u8") || it.contains("hls") } -> "m3u8"
        allowedOutputFormats.any { it.contains("ts") } -> "ts"
        else -> "m3u8"
    }
}

private fun parseXtreamCategories(body: String): Map<String, String> {
    val arr = (runCatching { Globals.json.parseToJsonElement(body) }.getOrNull() as? JsonArray)
        ?: return emptyMap()
    return arr.mapNotNull { element ->
        val obj = element as? JsonObject ?: return@mapNotNull null
        val id = obj["category_id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
        val name = obj["category_name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
        if (id.isEmpty() || name.isEmpty()) null else id to name
    }.toMap()
}

private fun buildXtreamLiveM3u(
    endpoint: XtreamEndpoint,
    streamsBody: String,
    categoryNames: Map<String, String>,
    extension: String,
): String {
    val streams = runCatching { Globals.json.parseToJsonElement(streamsBody) }.getOrNull() as? JsonArray
        ?: throw IllegalStateException("player_api直播频道列表解析失败")
    val epgUrl =
        "${endpoint.baseUrl}/xmltv.php?username=${xtreamQuery(endpoint.userName)}&password=${xtreamQuery(endpoint.password)}"
    val sb = StringBuilder("#EXTM3U x-tvg-url=\"").append(epgUrl).append("\"\n")
    streams.forEach { element ->
        val obj = element as? JsonObject ?: return@forEach
        val streamId = obj["stream_id"]?.jsonPrimitive?.contentOrNull ?: return@forEach
        if (streamId.isBlank()) return@forEach
        val name = obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty().replace("\r", " ").replace("\n", " ")
        val epgId = obj["epg_channel_id"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val logo = obj["stream_icon"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val num = obj["num"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val group = categoryNames[obj["category_id"]?.jsonPrimitive?.contentOrNull.orEmpty()] ?: "其他"
        // tv_archive=1的频道标记xtream codes回放，播放端会从/live/地址推导timeshift地址
        val catchup = if (obj["tv_archive"]?.jsonPrimitive?.contentOrNull == "1") " catchup=\"xtream codes\"" else ""
        sb.append("#EXTINF:-1")
            .append(" tvg-id=\"").append(xtreamAttr(epgId)).append('"')
            .append(" tvg-name=\"").append(xtreamAttr(name)).append('"')
            .append(" tvg-chno=\"").append(xtreamAttr(num)).append('"')
            .append(" tvg-logo=\"").append(xtreamAttr(logo)).append('"')
            .append(" group-title=\"").append(xtreamAttr(group)).append('"')
            .append(catchup)
            .append(',').append(name).append('\n')
            .append("${endpoint.baseUrl}/live/${xtreamPath(endpoint.userName)}/${xtreamPath(endpoint.password)}/$streamId.$extension")
            .append('\n')
    }
    return sb.toString()
}

private fun xtreamAttr(value: String) = value.trim().replace("\"", "'")

private fun xtreamQuery(value: String) = URLEncoder.encode(value, "UTF-8")

private fun xtreamPath(value: String) = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

internal fun readBodyText(body: ResponseBody, url: String): String {
    val urlPath = url.split("?").first()
    val contentType = body.contentType()?.toString()
    val isGz = urlPath.endsWith(".gz", ignoreCase = true) ||
        contentType?.contains("gz", ignoreCase = true) == true
    if (!isGz) return body.string()
    return GZIPInputStream(BufferedInputStream(body.byteStream(), 8192)).use { it.readBytes().toString(Charsets.UTF_8) }
}