package com.github.mytv.core.data.repositories.epg

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.encodeToStream
import com.github.mytv.core.data.entities.epg.EpgList
import com.github.mytv.core.data.entities.epg.EpgProgrammeList
import com.github.mytv.core.data.entities.epgsource.EpgSource
import com.github.mytv.core.data.entities.epgsource.EpgSourceType
import com.github.mytv.core.data.network.HttpException
import com.github.mytv.core.data.network.request
import com.github.mytv.core.data.repositories.FileCacheRepository
import com.github.mytv.core.data.repositories.epg.fetcher.EpgFetcher
import com.github.mytv.core.data.repositories.epg.fetcher.JsonTemplateEpgFetcher
import com.github.mytv.core.data.repositories.epg.fetcher.StalkerEpgFetcher
import com.github.mytv.core.data.utils.Globals
import com.github.mytv.core.data.utils.Logger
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
    FileCacheRepository(source.cacheFile("json").absolutePath, true) {

    private val log = Logger.create("EpgRepository")
    private val epgXmlRepository = EpgXmlRepository(source)

    /**
     * 缓存是否过期：
     * - [EpgSource.cacheHour] > 0：按该时段（小时）过期；
     * - [EpgSource.cacheHour] = 0：不缓存，每次都重新拉取；
     * - [EpgSource.cacheHour] < 0：跟随全局，按自然日过期。
     */
    private fun isExpired(lastModified: Long, noCache: Boolean): Boolean {
        if (noCache) return true
        val cacheHour = source.cacheHour
        if (cacheHour >= 0) {
            if (cacheHour == 0) return true
            return System.currentTimeMillis() - lastModified >= cacheHour * 3_600_000L
        }
        val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
        return dateFormat.format(System.currentTimeMillis()) != dateFormat.format(lastModified)
    }

    /**
     * 按 [EpgSource.timeZoneOffset] 平移节目起止时间，偏移为 0（默认时区）时保持原样。
     */
    private fun EpgList.shiftTimeZone(): EpgList {
        val offsetMillis = source.timeZoneOffset * 3_600_000L
        if (offsetMillis == 0L) return this
        return EpgList(map { epg ->
            epg.copy(
                programmeList = EpgProgrammeList(epg.programmeList.map { programme ->
                    programme.copy(
                        startAt = programme.startAt + offsetMillis,
                        endAt = if (programme.endAt > 0) programme.endAt + offsetMillis else programme.endAt,
                    )
                })
            )
        })
    }

    @OptIn(ExperimentalSerializationApi::class)
    private suspend fun refreshAsStream(): InputStream {
        val epgList = EpgParser.fromXml(epgXmlRepository.getXml()).shiftTimeZone()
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
     * DIYP/Lovetv/SPTV（每频道若干次请求）的抓取与聚合，产出 EpgList 并写入 JSON 缓存流。
     */
    @OptIn(ExperimentalSerializationApi::class)
    private suspend fun refreshAsStreamByChannelKeys(channelKeys: Set<String>): InputStream {
        val epgList = JsonTemplateEpgFetcher.fetch(source, channelKeys).shiftTimeZone()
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
     * Stalker 门户内置 EPG：批量 get_epg_info 后直接生成 EpgList。
     */
    @OptIn(ExperimentalSerializationApi::class)
    private suspend fun refreshAsStreamFromStalker(): InputStream {
        val epgList = StalkerEpgFetcher.fetch(source).shiftTimeZone()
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
     * @param channelKeys 频道名集合，仅对 DIYP/Lovetv/SPTV 类型源生效（每频道抓取）；XML 源忽略此参数。
     */
    suspend fun getEpgList(noCache: Boolean, channelKeys: Set<String>? = null): EpgList =
        withContext(Dispatchers.Default) {
            try {
                val stream = getOrRefreshInputStream(
                    { lastModified, _ -> isExpired(lastModified, noCache) },
                ) {
                    when {
                        source.type == EpgSourceType.STALKER -> refreshAsStreamFromStalker()
                        source.type in CHANNEL_BASED_TYPES ->
                            refreshAsStreamByChannelKeys(channelKeys ?: emptySet())
                        else -> refreshAsStream()
                    }
                }
                // 不走 decodeFromStream：CharsetReader（p41）把 16K 词法器缓冲的尾片切片（arrayOffset≠0）
                // 喂给 ICU 解码器；Android 6.0.1 的 CharsetDecoderICU.setPosition 对切片多减一次
                // arrayOffset，抛 IllegalArgumentException: Bad position（-16138）。整读后一次性解码。
                return@withContext stream.use {
                    Globals.json.decodeFromString<EpgList>(String(it.readBytes(), Charsets.UTF_8))
                }.also { epgList ->
                    log.i("加载节目单（${source.name}）：${epgList.size}个频道，${epgList.sumOf { it.programmeList.size }}个节目")
                }
            } catch (ex: Exception) {
                log.e("加载节目单（${source.name}）失败", ex)
                throw ex
            }
        }

    suspend fun getCachedEpgListOrNull(): EpgList? = withContext(Dispatchers.Default) {
        val stream = getCacheInputStream() ?: return@withContext null
        runCatching {
            stream.use {
                Globals.json.decodeFromString<EpgList>(String(it.readBytes(), Charsets.UTF_8))
            }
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
        /** 按频道逐次请求的节目单源类型（JSON 模板 / SPTV） */
        private val CHANNEL_BASED_TYPES = setOf(
            EpgSourceType.DIYP,
            EpgSourceType.SPTV,
            EpgSourceType.LOVETV,
        )

        suspend fun clearAllCache() = withContext(Dispatchers.IO) {
            EpgSource.clearAllCacheDir()
        }
    }
}

/**
 * 节目单xml获取
 */
private class EpgXmlRepository(private val source: EpgSource) :
    FileCacheRepository(source.cacheFile("xml").absolutePath, true) {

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
