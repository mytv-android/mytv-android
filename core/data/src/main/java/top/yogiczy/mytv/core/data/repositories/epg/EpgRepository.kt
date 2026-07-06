package top.yogiczy.mytv.core.data.repositories.epg

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import top.yogiczy.mytv.core.data.entities.epg.EpgList
import top.yogiczy.mytv.core.data.entities.epgsource.EpgSource
import top.yogiczy.mytv.core.data.entities.epgsource.EpgSourceType
import top.yogiczy.mytv.core.data.network.HttpException
import top.yogiczy.mytv.core.data.network.request
import top.yogiczy.mytv.core.data.repositories.FileCacheRepository
import top.yogiczy.mytv.core.data.repositories.epg.fetcher.EpgFetcher
import top.yogiczy.mytv.core.data.repositories.epg.fetcher.JsonTemplateEpgFetcher
import top.yogiczy.mytv.core.data.utils.Globals
import top.yogiczy.mytv.core.data.utils.Logger
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.time.measureTimedValue

/**
 * 节目单获取
 */
class EpgRepository(private val source: EpgSource) :
    FileCacheRepository(source.cacheFileName("json")) {

    private val log = Logger.create("EpgRepository")
    private val epgXmlRepository = EpgXmlRepository(source)

    private fun isExpired(lastModified: Long, noCache: Boolean): Boolean {
        if (noCache) return true
        val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
        return dateFormat.format(System.currentTimeMillis()) != dateFormat.format(lastModified)
    }

    @OptIn(ExperimentalSerializationApi::class)
    private suspend fun refreshAsStream(): InputStream {
        val epgList = EpgParser.fromXml(epgXmlRepository.getXml())
        if (epgList.isEmpty()) throw Exception("获取节目单为空")
        // 写入临时文件后返回流，避免 ByteArrayOutputStream 将完整 JSON 驻留堆内存。
        val tempFile = File.createTempFile("epg_", ".json", Globals.cacheDir)
        try {
            tempFile.outputStream().use { fos -> Globals.json.encodeToStream(epgList, fos) }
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

    /**
     * DIYP/Lovetv（每频道每日期一次请求）的抓取与聚合，产出 EpgList 并写入 JSON 缓存流。
     */
    @OptIn(ExperimentalSerializationApi::class)
    private suspend fun refreshAsStreamByChannelKeys(channelKeys: Set<String>): InputStream {
        val epgList = JsonTemplateEpgFetcher.fetch(source, channelKeys)
        if (epgList.isEmpty()) throw Exception("获取节目单为空")
        val tempFile = File.createTempFile("epg_", ".json", Globals.cacheDir)
        try {
            tempFile.outputStream().use { fos -> Globals.json.encodeToStream(epgList, fos) }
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

    /**
     * 获取节目单列表
     *
     * @param channelKeys 频道名集合，仅对 DIYP/Lovetv 类型源生效（每频道抓取）；XML 源忽略此参数。
     */
    @OptIn(ExperimentalSerializationApi::class)
    suspend fun getEpgList(noCache: Boolean, channelKeys: Set<String>? = null): EpgList =
        withContext(Dispatchers.Default) {
            try {
                val stream = getOrRefreshInputStream(
                    { lastModified, _ -> isExpired(lastModified, noCache) },
                ) {
                    if (source.type == EpgSourceType.DIYP || source.type == EpgSourceType.LOVETV) {
                        refreshAsStreamByChannelKeys(channelKeys ?: emptySet())
                    } else {
                        refreshAsStream()
                    }
                }
                return@withContext stream.use { Globals.json.decodeFromStream<EpgList>(it) }
                    .also { epgList ->
                        log.i("加载节目单（${source.name}）：${epgList.size}个频道，${epgList.sumOf { it.programmeList.size }}个节目")
                    }
            } catch (ex: Exception) {
                log.e("加载节目单（${source.name}）失败", ex)
                throw ex
            }
        }

    @OptIn(ExperimentalSerializationApi::class)
    suspend fun getCachedEpgListOrNull(): EpgList? = withContext(Dispatchers.Default) {
        val stream = getCacheInputStream() ?: return@withContext null
        runCatching {
            stream.use { Globals.json.decodeFromStream<EpgList>(it) }
        }.onSuccess { epgList ->
            log.i("加载节目单缓存（${source.name}）：${epgList.size}个频道，${epgList.sumOf { it.programmeList.size }}个节目")
        }.onFailure { ex ->
            if (ex is CancellationException) throw ex
            log.e("加载节目单缓存（${source.name}）失败", ex)
        }.getOrNull()
    }

    override suspend fun clearCache() {
        epgXmlRepository.clearCache()
        super.clearCache()
    }

    companion object {
        suspend fun clearAllCache() = withContext(Dispatchers.IO) {
            EpgSource.cacheDir.deleteRecursively()
        }
    }
}

/**
 * 节目单xml获取
 */
private class EpgXmlRepository(private val source: EpgSource) :
    FileCacheRepository(source.cacheFileName("xml")) {

    private val log = Logger.create("EpgXmlRepository")

    suspend fun getXml(): InputStream {
        return getOrRefreshInputStream(0) {
            log.i("开始获取节目单（${source.name}）xml: ${source.url}")

            try {
                val t = measureTimedValue {
                    source.url.request { response, request ->
                        // val contentEncoding = response.header("content-encoding")
                        val contentType = response.body?.contentType()?.toString()
                        val contentDisposition = response.header("content-disposition")
                        val detectedContentType = sequenceOf(
                            // contentEncoding,
                            contentType,
                            contentDisposition
                        ).firstOrNull { header ->
                            header?.contains("gz", ignoreCase = true) == true ||
                                header?.contains("xml", ignoreCase = true) == true
                        }
                        val fetcher = EpgFetcher.instances.first {
                            it.isSupport(request.url.toString(), detectedContentType)
                        }
                        log.i("使用节目单获取器：${fetcher::class.java.simpleName}")
                        fetcher.fetch(response.body!!)
                    }
                }
                log.i("获取节目单（${source.name}）xml成功", null, t.duration)

                t.value
            } catch (ex: Exception) {
                log.e("获取节目单（${source.name}）xml失败", ex)
                throw HttpException("获取节目单xml失败，请检查网络连接", ex)
            }
        }
    }
}
