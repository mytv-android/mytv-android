package top.yogiczy.mytv.core.data.repositories.iptv

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelListUnique
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSource
import top.yogiczy.mytv.core.data.network.DownloadProxy
import top.yogiczy.mytv.core.data.network.HttpException
import top.yogiczy.mytv.core.data.network.request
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
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import top.yogiczy.mytv.core.data.utils.JSEngine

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
    @OptIn(ExperimentalSerializationApi::class)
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

            return stream.use { Globals.json.decodeFromStream<ChannelGroupList>(it) }.also { groupList ->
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

            val url = when (source.sourceType) {
                0 -> source.url
                1 -> source.url // 本地文件直接使用url
                2 -> getXtreamUrl(source)
                3 -> getStalkerPortalUrl(source)
                else -> throw IllegalArgumentException("不支持的订阅源类型: ${source.sourceType}")
            }

            // 与播放器一致的代理解析：规则列表 > 订阅源代理 > 全局代理
            val proxyUri = DownloadProxy.resolve(url, source.httpProxy).proxyUri

            stalkerPortalToken = if(source.sourceType == 3) getStalkerPortalToken(source, proxyUri) else ""
            log.d("获取订阅源: $source")

            try {
                var body = url.request(Globals.context, { builder ->
                    if (source.sourceType != 3){
                        source.httpUserAgent?.let { builder.addHeader("User-Agent", it) }
                    }
                    if (source.sourceType == 3){
                        val cookie = "mac=${source.mac};stb_lang=en;timezone=${java.util.TimeZone.getDefault().id}"
                        builder.addHeader("Cookie", cookie)
                        builder.addHeader("Authorization", "Bearer ${stalkerPortalToken}")
                        builder.addHeader("User-Agent", "Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3 (KHTML, like Gecko) MAG200 stbapp ver: 2 rev: 250 Safari/533.3")
                        builder.addHeader("Referer", "${source.url}/stalker_portal/c/index.html")
                        builder.addHeader("X-User-Agent", "Model: MAG250; Link: WiFi")
                        builder.addHeader("Host", java.net.URL(source.url).host)
                    }
                    builder
                }, proxyUri) { responseBody -> readBodyText(responseBody, url) } ?: ""
                if(source.sourceType == 3){
                    val groupNameUrl = "${source.url}/portal.php?type=itv&action=get_genres"
                    val groupBody = groupNameUrl.request(Globals.context, { builder ->
                        val cookie = "mac=${source.mac};stb_lang=en;timezone=${java.util.TimeZone.getDefault().id}"
                        builder.addHeader("Cookie", cookie)
                        builder.addHeader("Authorization", "Bearer ${stalkerPortalToken}")
                        builder.addHeader("Host", java.net.URL(source.url).host)
                        builder
                    }, proxyUri) { responseBody -> readBodyText(responseBody, groupNameUrl) } ?: ""
                    body = "{\"groupName\":${groupBody},\"channel\":${body}}"
                }
                body
            } catch (ex: Exception) {
                log.e("获取订阅源（${source.name}）失败", ex)
                throw HttpException("获取订阅源失败，请检查网络连接", ex)
            }
        }
    }


    override suspend fun clearCache() {
        if (source.sourceType == 1) return
        super.clearCache()
    }
}

private fun getXtreamUrl(source: IptvSource): String {
    return "${source.url}/get.php?username=${source.userName}&password=${source.password}" + if (source.format.isNullOrBlank()) "" else "&type=${source.format}"
        .also { Logger.create("IptvRepository").d("获取xtream订阅源URL: $it") }
}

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