package com.github.mytv.core.data.repositories.epg

import android.content.pm.ApplicationInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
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
import com.github.mytv.core.data.rust.RustCore
import com.github.mytv.core.data.repositories.epg.fetcher.JsonTemplateEpgFetcher
import com.github.mytv.core.data.repositories.epg.fetcher.resolveEpgProxy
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
     * XML 源优先走 Rust 解析生成的 `.epgb` 缓存：库不可用、解析失败或校验不通过时返回 null，
     * 由调用方回退原 JSON 路径。
     */
    private suspend fun loadXmlEpgByRust(noCache: Boolean): EpgList? {
        if (!RustCore.isAvailable) return null
        val cache = object : FileCacheRepository(source.cacheFile("epgb").absolutePath, true) {
            // 格式版本不符（升级前的 v1）当作过期，直接由 Rust 重新生成，不走一次 Kotlin 回退。
            suspend fun open(refresh: suspend () -> InputStream): InputStream =
                getOrRefreshInputStream(
                    { lastModified, data -> isExpired(lastModified, noCache) || !EpgBinary.isCurrentVersion(data) },
                    refresh,
                )

            fun cachedFile(): File = getCacheFile()
        }
        return try {
            val t = measureTimedValue {
                cache.open { generateEpgb() }.use { EpgBinary.read(it) }
            }
            val epgList = t.value
            if (epgList.isEmpty()) throw Exception("获取节目单为空")
            log.i(
                "加载节目单（${source.name}）：${epgList.size}个频道，${epgList.sumOf { it.programmeList.size }}个节目（Rust）",
                null,
                t.duration,
            )
            if (isDebuggable) verifyWithKotlinParser(epgList)
            epgList
        } catch (ex: Throwable) {
            currentCoroutineContext().ensureActive()
            if (ex is CancellationException) throw ex
            log.e("Rust 解析节目单（${source.name}）失败，回退 Kotlin", ex)
            runCatching { cache.cachedFile().delete() }
            null
        }
    }

    /** Rust 需要文件路径；xml 缓存由 [EpgXmlRepository] 负责刷新与原子落盘。 */
    private suspend fun generateEpgb(): InputStream {
        val xmlFile = epgXmlRepository.getXmlFile()
        val tempFile = File.createTempFile("epg_", ".epgb", Globals.cacheDir)
        try {
            val counts = RustCore.convert(
                xml = xmlFile,
                out = tempFile,
                preferredLanguage = EpgParser.preferredLanguage(),
                timeZoneOffsetHours = source.timeZoneOffset,
            )
            if (counts[0] <= 0) throw Exception("获取节目单为空")
        } catch (ex: Throwable) {
            tempFile.delete()
            throw ex
        }
        return object : FilterInputStream(tempFile.inputStream()) {
            override fun close() {
                try { super.close() } finally { tempFile.delete() }
            }
        }
    }

    private val isDebuggable: Boolean by lazy {
        Globals.context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
    }

    /** 影子对比：debug 构建额外跑一遍 Kotlin 解析，只比摘要，不一致写日志。 */
    private suspend fun verifyWithKotlinParser(rust: EpgList) {
        runCatching {
            val kotlin = EpgParser.fromXml(epgXmlRepository.cachedFile().inputStream()).shiftTimeZone()
            val rustSummary = epgSummary(rust)
            val kotlinSummary = epgSummary(kotlin)
            if (rustSummary == kotlinSummary) {
                log.d("节目单解析影子对比一致：$rustSummary")
            } else {
                log.e("节目单解析影子对比不一致：rust=$rustSummary kotlin=$kotlinSummary")
            }
        }.onFailure { log.e("节目单解析影子对比失败", it) }
    }

    private fun epgSummary(epgList: EpgList): String {
        var channelHash = 0L
        var programmeHash = 0L
        var programmeCount = 0
        for (epg in epgList) {
            channelHash = channelHash * 31 + epg.id.hashCode()
            for (name in epg.channelList) channelHash = channelHash * 31 + name.hashCode()
            for (programme in epg.programmeList) {
                programmeHash = programmeHash * 31 + programme.startAt + programme.endAt * 7 +
                    programme.title.hashCode() + (programme.description?.hashCode() ?: 0)
                programmeCount++
            }
        }
        return "${epgList.size}/$programmeCount/$channelHash/$programmeHash"
    }

    /**
     * 获取节目单列表
     *
     * @param channelKeys 频道名集合，仅对 DIYP/Lovetv/SPTV 类型源生效（每频道抓取）；XML 源忽略此参数。
     */
    suspend fun getEpgList(noCache: Boolean, channelKeys: Set<String>? = null): EpgList =
        withContext(Dispatchers.Default) {
            try {
                if (source.type in BINARY_CACHE_TYPES) {
                    loadXmlEpgByRust(noCache)?.let { return@withContext it }
                }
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
        if (source.type in BINARY_CACHE_TYPES && RustCore.isAvailable) {
            val binaryFile = source.cacheFile("epgb")
            if (binaryFile.isFile && !binaryFile.inputStream().use { EpgBinary.isCurrentVersion(it) }) {
                rebuildEpgbFromCachedXml(binaryFile)
            }
            if (binaryFile.isFile && binaryFile.length() > 0L) {
                runCatching { binaryFile.inputStream().use { EpgBinary.read(it) } }
                    .onSuccess { epgList ->
                        log.i("加载节目单缓存（${source.name}）：${epgList.size}个频道，${epgList.sumOf { it.programmeList.size }}个节目")
                        return@withContext epgList
                    }
                    .onFailure { log.e("加载节目单缓存（${source.name}）失败", it) }
            }
        }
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

    /**
     * 升级前的旧版 `.epgb` 在只读缓存时段（未到刷新时间）也要能用：只拿已落盘的 xml 原地重建，不联网。
     * 沿用旧文件的修改时间，过期判断不受影响；xml 不在或转换失败时保持原样。
     */
    private suspend fun rebuildEpgbFromCachedXml(binaryFile: File) {
        val xmlFile = epgXmlRepository.cachedFile()
        if (!xmlFile.isFile || xmlFile.length() <= 0L) return
        val tempFile = File(binaryFile.parentFile, "${binaryFile.name}.tmp")
        try {
            val counts = RustCore.convert(
                xml = xmlFile,
                out = tempFile,
                preferredLanguage = EpgParser.preferredLanguage(),
                timeZoneOffsetHours = source.timeZoneOffset,
            )
            tempFile.setLastModified(binaryFile.lastModified())
            if (counts[0] > 0 && tempFile.renameTo(binaryFile)) {
                log.i("旧版节目单缓存已用本地 xml 重建（${source.name}）")
            }
        } catch (ex: Throwable) {
            currentCoroutineContext().ensureActive()
            if (ex is CancellationException) throw ex
            log.e("用本地 xml 重建节目单缓存（${source.name}）失败", ex)
        } finally {
            tempFile.delete()
        }
    }

    override suspend fun clearCache() {
        epgXmlRepository.clearCache()
        source.cacheFile("epgb").delete()
        super.clearCache()
    }

    companion object {
        /** 走 Rust `.epgb` 缓存的节目单源类型；其余源保持 JSON 缓存。 */
        private val BINARY_CACHE_TYPES = setOf(EpgSourceType.XML, EpgSourceType.XML_GZ)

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
 * 交给 fetcher 判定的内容类型。
 *
 * 原先只放行 gz / xml，其余一律置 null：URL 不带 .xml 时 fetcher 落到 [DefaultEpgFetcher]，
 * 它返回硬编码的空 XML 声明，真实响应体被整体丢弃（合法 XMLTV 被标成 text/plain、
 * text/html 时节目单直接为空，就是这个原因）。现在补放行 text。
 *
 * gz 单独优先一遍：压缩包的线索可能只在 content-disposition 的文件名里。
 */
internal fun epgContentTypeForFetcher(contentType: String?, contentDisposition: String?): String? {
    listOfNotNull(contentType, contentDisposition)
        .firstOrNull { it.contains("gz", ignoreCase = true) }
        ?.let { return it }
    listOfNotNull(contentType, contentDisposition)
        .firstOrNull {
            it.contains("xml", ignoreCase = true) || it.contains("text", ignoreCase = true)
        }
        ?.let { return it }
    return contentType
}

/**
 * 节目单xml获取
 */
private class EpgXmlRepository(private val source: EpgSource) :
    FileCacheRepository(source.cacheFile("xml").absolutePath, true) {

    private val log = Logger.create("EpgXmlRepository")

    /** 确保 xml 已刷新并落盘后返回缓存文件：Rust 解析需要文件路径。 */
    suspend fun getXmlFile(): File {
        getXml().use { }
        return getCacheFile()
    }

    /** 已落盘的 xml 缓存，不触发刷新；供影子对比使用。 */
    fun cachedFile(): File = getCacheFile()

    suspend fun getXml(): InputStream {
        return getOrRefreshInputStream(0) {
            log.i("开始获取节目单（${source.name}）xml: ${source.url}")

            try {
                val t = measureTimedValue {
                    source.url.request(
                        proxyUri = resolveEpgProxy(source.url, source),
                    ) { response, request ->
                        // val contentEncoding = response.header("content-encoding")
                        val contentType = response.body?.contentType()?.toString()
                        val contentDisposition = response.header("content-disposition")
                        val detectedContentType = epgContentTypeForFetcher(contentType, contentDisposition)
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
                // 内容不符时原因在 ex.message 里（如「不是 XMLTV」），别一律提示检查网络
                throw HttpException("获取节目单xml失败：${ex.message ?: "请检查网络连接"}", ex)
            }
        }
    }
}
