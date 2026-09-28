package top.yogiczy.mytv.core.data.repositories.iptv

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.encodeToStream
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelListUnique
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSource
import top.yogiczy.mytv.core.data.network.DownloadProxy
import top.yogiczy.mytv.core.data.network.HttpException
import top.yogiczy.mytv.core.data.network.fetchRawText
import top.yogiczy.mytv.core.data.network.request
import top.yogiczy.mytv.core.data.network.resolveNetworkEndpoint
import top.yogiczy.mytv.core.data.repositories.FileCacheRepository
import okhttp3.ResponseBody
import top.yogiczy.mytv.core.data.repositories.iptv.parser.IptvParser
import top.yogiczy.mytv.core.data.repositories.iptv.parser.IptvParser.ChannelItem.Companion.toChannelGroupList
import top.yogiczy.mytv.core.data.repositories.iptv.parser.StalkerPortalJsonParser
import top.yogiczy.mytv.core.data.utils.Globals
import top.yogiczy.mytv.core.data.utils.Logger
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
import top.yogiczy.mytv.core.data.utils.JSEngine
import java.net.URLDecoder
import java.net.URLEncoder

private var stalkerPortalToken: String? = null // used to exchange data, for convenience

/**
 * 订阅源数据获取
 */
class IptvRepository(private val source: IptvSource) :
    FileCacheRepository(source.cacheFileName("json")) {

    private val log = Logger.create("IptvRepository")
    private val rawRepository = IptvRawRepository(source)

    private fun isExpired(lastModified: Long, cacheTime: Long): Boolean {
        val timeout =
            System.currentTimeMillis() - lastModified >= (if (source.sourceType == 1) Long.MAX_VALUE else cacheTime)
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
            val processedList = list.map { item ->
                var newItem = item
                if (newItem.httpUserAgent.isNullOrBlank() && !source.httpUserAgent.isNullOrBlank()) {
                    newItem = newItem.copy(httpUserAgent = source.httpUserAgent)
                }
                if (source.sourceType == 3) {
                    newItem = newItem.copy(httpReferrer = source.url, httpCookie = source.mac, httpOrigin = stalkerPortalToken)
                }
                newItem
            }
            withContext(Dispatchers.Default) {
                runCatching { transform(processedList) }
                    .getOrDefault(processedList)
                    .toChannelGroupList()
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

        val result = runCatching {
            JSEngine().executeJSString(scriptString) as String
        }
        return try {
            Globals.json.decodeFromString(result.getOrNull()!!)
        } catch (e: Exception) {
            log.e("解析转换结果异常: ${e.message}", e)
            channelList
        }
        }

    /**
     * 获取订阅源分组列表
     */
    suspend fun getChannelGroupList(cacheTime: Long): ChannelGroupList {
        try {
            val stream = try {
                getOrRefreshInputStream(
                    { lastModified, _ -> isExpired(lastModified, cacheTime) }
                ) {
                    refreshAsStream { transform(it) }
                }
            } catch (refreshEx: Exception) {
                // Fallback to existing cache if refresh fails (preserves old getOrRefresh behavior)
                val cached = getCacheInputStream()
                if (cached != null && getCacheFile().length() > 0L) {
                    log.w("刷新订阅源（${source.name}）失败，使用缓存", refreshEx)
                    cached
                } else {
                    throw refreshEx
                }
            }

            // 解码可能较大（频道与线路 JSON），固定放到 IO 线程，避免占用调用方主线程。
            // 不走 decodeFromStream：CharsetReader（p41）把 16K 词法器缓冲的尾片切片（arrayOffset≠0）
            // 喂给 ICU 解码器；Android 6.0.1 的 CharsetDecoderICU.setPosition 对切片多减一次
            // arrayOffset，抛 IllegalArgumentException: Bad position（-16138）。整读后一次性解码。
            return withContext(Dispatchers.IO) {
                stream.use { Globals.json.decodeFromString<ChannelGroupList>(String(it.readBytes(), Charsets.UTF_8)) }
            }.also { groupList ->
                log.i("加载订阅源（${source.name}）：${groupList.size}个分组，${groupList.channelListUnique.size}个频道")
            }
        } catch (ex: Exception) {
            log.e("加载订阅源（${source.name}）失败", ex)
            throw ex
        }
    }

    suspend fun getEpgUrls(): List<String> {
        return runCatching {
            val sourceData = rawRepository.getRaw(Long.MAX_VALUE)
            val parser = if(source.sourceType == 3) IptvParser.instances.first { it is StalkerPortalJsonParser }
                else IptvParser.instances.first { it.isSupport(source.url, sourceData) }
            parser.getEpgUrls(sourceData)
        }.getOrDefault(emptyList())
    }

    override suspend fun clearCache() {
        rawRepository.clearCache()
        super.clearCache()
    }

    companion object {
        suspend fun clearAllCache() = withContext(Dispatchers.IO) {
            IptvSource.cacheDir.deleteRecursively()
        }
    }
}

private class IptvRawRepository(private val source: IptvSource) : FileCacheRepository(
    if (source.sourceType == 1) source.url else source.cacheFileName("txt"),
    source.sourceType == 1,
) {

    private val log = Logger.create("IptvRawRepository")

    suspend fun getRaw(cacheTime: Long = 0): String {
        return getOrRefresh(if (source.sourceType == 1) Long.MAX_VALUE else cacheTime) {

            val xtreamEndpoint = if (source.sourceType == 2) resolveXtreamEndpoint(source) else null
            val url = when (source.sourceType) {
                0 -> source.url
                1 -> source.url // 本地文件直接使用url
                2 -> xtreamEndpoint?.baseUrl ?: source.url
                3 -> getStalkerPortalUrl(source)
                else -> throw IllegalArgumentException("不支持的订阅源类型: ${source.sourceType}")
            }

            // 与播放器一致的代理解析：规则列表 > 订阅源代理 > 全局代理
            val proxyUri = DownloadProxy.resolve(url, source.httpProxy).proxyUri
            val networkEndpoint = source.resolveNetworkEndpoint()

            stalkerPortalToken = if(source.sourceType == 3) getStalkerPortalToken(source, proxyUri) else ""
            log.d("获取订阅源: $source")

            try {
                val body = when {
                    // FTP/SMB/WebDAV 等网络协议源（代理仅 WebDAV 生效）
                    networkEndpoint != null -> networkEndpoint.fetchRawText(source, proxyUri)
                    source.sourceType == 2 -> fetchXtreamRaw(xtreamEndpoint!!, source, proxyUri)
                    source.sourceType == 3 -> {
                        var stalkerBody = url.request(Globals.context, { builder ->
                            val cookie = "mac=${source.mac};stb_lang=en;timezone=${java.util.TimeZone.getDefault().id}"
                            builder.addHeader("Cookie", cookie)
                            builder.addHeader("Authorization", "Bearer ${stalkerPortalToken}")
                            builder.addHeader("User-Agent", "Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3 (KHTML, like Gecko) MAG200 stbapp ver: 2 rev: 250 Safari/533.3")
                            builder.addHeader("Referer", "${source.url}/stalker_portal/c/index.html")
                            builder.addHeader("X-User-Agent", "Model: MAG250; Link: WiFi")
                            builder.addHeader("Host", java.net.URL(source.url).host)
                            builder
                        }, proxyUri) { responseBody -> readBodyText(responseBody, url) } ?: ""
                        val groupNameUrl = "${source.url}/portal.php?type=itv&action=get_genres"
                        val groupBody = groupNameUrl.request(Globals.context, { builder ->
                            val cookie = "mac=${source.mac};stb_lang=en;timezone=${java.util.TimeZone.getDefault().id}"
                            builder.addHeader("Cookie", cookie)
                            builder.addHeader("Authorization", "Bearer ${stalkerPortalToken}")
                            builder.addHeader("Host", java.net.URL(source.url).host)
                            builder
                        }, proxyUri) { responseBody -> readBodyText(responseBody, groupNameUrl) } ?: ""
                        stalkerBody = "{\"groupName\":${groupBody},\"channel\":${stalkerBody}}"
                        stalkerBody
                    }
                    else -> url.request(Globals.context, { builder ->
                        source.httpUserAgent?.let { builder.addHeader("User-Agent", it) }
                        builder
                    }, proxyUri) { responseBody -> readBodyText(responseBody, url) } ?: ""
                }
                body
            } catch (ex: Exception) {
                log.e("获取订阅源（${source.name}）失败", ex)
                val detail = ex.message?.takeIf { it.isNotBlank() }
                throw HttpException(
                    // Xtream 与网络协议源的具体失败原因反馈给用户，其余只提示检查网络
                    if ((source.sourceType == 2 || networkEndpoint != null) && detail != null) "获取订阅源失败：$detail"
                    else "获取订阅源失败，请检查网络连接",
                    ex,
                )
            }
        }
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
            val obj = xtreamHttpGet(apiBase + action, proxyUri, userAgent).let {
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
        }.getOrDefault(false)
    }
    if (!accountValid) throw IllegalStateException("player_api账号验证失败")

    val categoryNames = runCatching {
        parseXtreamCategories(xtreamHttpGet("$apiBase&action=get_live_categories", proxyUri, userAgent))
    }.getOrDefault(emptyMap())

    val streamsBody = xtreamHttpGet("$apiBase&action=get_live_streams", proxyUri, userAgent)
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
    return xtreamHttpGet(url, proxyUri, userAgent)
}

private suspend fun xtreamHttpGet(url: String, proxyUri: String?, userAgent: String): String {
    return url.request(Globals.context, { builder ->
        builder.addHeader("User-Agent", userAgent)
        builder.addHeader("Accept", "application/json")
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

private suspend fun getStalkerPortalToken(source: IptvSource, proxyUri: String? = null): String {
    try {
        val shakeUrl = "${source.url}/portal.php?type=stb&action=handshake"
        val cookie = "mac=${source.mac};stb_lang=en;timezone=${java.util.TimeZone.getDefault().id}"
        val tokenJson = shakeUrl.request(Globals.context, { builder ->
            builder.addHeader("User-Agent", "Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3 (KHTML, like Gecko) MAG200 stbapp ver: 2 rev: 250 Safari/533.3")
            builder.addHeader("Referer", "${source.url}/stalker_portal/c/index.html")
            builder.addHeader("X-User-Agent", "Model: MAG250; Link: WiFi")
            builder.addHeader("Host", java.net.URL(source.url).host)
            source.mac?.let { builder.addHeader("Cookie", cookie) }
            builder
        }, proxyUri) { body -> body.string() }
        val jsonElement = Globals.json.parseToJsonElement(tokenJson!!)
        val token = jsonElement.jsonObject["js"]?.jsonObject?.get("token")?.jsonPrimitive?.content
        return token!!
    } catch (ex: Exception) {
        throw HttpException("获取STALKER PORTAL订阅源失败，请检查网络连接", ex)
        return ""
    }
}

private fun getStalkerPortalUrl(source: IptvSource): String {
    return "${source.url}/portal.php?type=itv&action=get_all_channels"
}

private fun readBodyText(body: ResponseBody, url: String): String {
    val urlPath = url.split("?").first()
    val contentType = body.contentType()?.toString()
    val isGz = urlPath.endsWith(".gz", ignoreCase = true) ||
        contentType?.contains("gz", ignoreCase = true) == true
    if (!isGz) return body.string()
    return GZIPInputStream(BufferedInputStream(body.byteStream(), 8192)).use { it.readBytes().toString(Charsets.UTF_8) }
}