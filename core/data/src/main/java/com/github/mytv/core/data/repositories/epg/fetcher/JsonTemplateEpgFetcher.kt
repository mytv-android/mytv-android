package com.github.mytv.core.data.repositories.epg.fetcher

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import com.github.mytv.core.data.entities.epg.Epg
import com.github.mytv.core.data.entities.epg.EpgList
import com.github.mytv.core.data.entities.epg.EpgProgramme
import com.github.mytv.core.data.entities.epg.EpgProgrammeList
import com.github.mytv.core.data.entities.epgsource.EpgSource
import com.github.mytv.core.data.entities.epgsource.EpgSourceType
import com.github.mytv.core.data.network.request
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale

/**
 * DIYP / Lovetv / SPTV（超级直播）节目单抓取。
 *
 * 均为"每频道若干次请求"的 JSON 源，区别在于请求次数与返回格式：
 * - DIYP：diyp://{host}/{name}/{date}，返回 {date, epg_data:[{start,end,title,desc?}]}，
 *   start/end 为 "HH:mm"，需与当天日期拼成 "yyyy-MM-dd HH:mm"。
 * - Lovetv：lovetv://{host}/{name}/{date}，返回 {频道:{program:[{st秒,et秒,t标题}]}}，
 *   st/et 为当日零时起的秒偏移。
 * - SPTV：sptv://{host}/{name}（无日期占位符），每频道每天一次请求，
 *   返回 {频道:{program:[{st秒,et秒,t标题,desc简介?}]}}；URL 带 {date} 时与 DIYP 一样按日期抓取。
 *
 * 多天策略：带 {date} 占位符的源（DIYP/Lovetv/SPTV）按 previous=-6 / next=+1 抓取，
 * SPTV 若无日期占位符则每频道只抓当天，并发抓取后聚合成 EpgList。
 * 自定义 scheme（diyp:// / lovetv:// / sptv://）在请求前替换为 http://。
 */
object JsonTemplateEpgFetcher {

    private const val PREVIOUS_DAYS = -6
    private const val NEXT_DAYS = 1
    private val concurrency = Semaphore(8)

    /** 一天、一小时的毫秒数 */
    private const val DAY_MILLIS = 24 * 3_600_000L
    private const val HOUR_MILLIS = 3_600_000L

    /** 超过该值即视为时间戳（秒）而非当日零时起的秒偏移 */
    private const val EPOCH_SECONDS_THRESHOLD = 1_000_000_000L

    /** 超过该值即视为时间戳（毫秒） */
    private const val EPOCH_MILLIS_THRESHOLD = 1_000_000_000_000L

    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    private val dateFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.ROOT)

    suspend fun fetch(source: EpgSource, channelKeys: Set<String>): EpgList =
        withContext(Dispatchers.IO) {
            if (channelKeys.isEmpty()) return@withContext EpgList()

            // 代理每次抓取只解析一次，避免每频道每天重复走正则匹配
            val proxyUri = resolveEpgProxy(source.url, source)

            // SPTV 无日期占位符时每频道只抓当天，带 {date} 时与 DIYP/Lovetv 一样按多天窗口抓取
            if (source.type == EpgSourceType.SPTV && !hasDatePlaceholder(source.url)) {
                return@withContext fetchSptv(source, channelKeys, proxyUri)
            }

            val days = (PREVIOUS_DAYS..NEXT_DAYS).map { offset ->
                LocalDate.now().plusDays(offset.toLong()).format(dateFormatter)
            }

            coroutineScope {
                channelKeys.map { channel ->
                    async {
                        runCatching { fetchChannel(source, channel, days, proxyUri) }
                            .getOrNull()
                    }
                }.awaitAll().filterNotNull().let { EpgList(it) }
            }
        }

    private suspend fun fetchChannel(
        source: EpgSource,
        channel: String,
        days: List<String>,
        proxyUri: String?,
    ): Epg? {
        val programmes = days.map { date ->
            concurrency.withPermit {
                runCatching { fetchDay(source, channel, date, proxyUri) }.getOrDefault(emptyList())
            }
        }.flatten()

        if (programmes.isEmpty()) return null
        return Epg(
            id = channel,
            channelList = listOf(channel),
            logo = null,
            programmeList = EpgProgrammeList(programmes.sortedBy { it.startAt }),
        )
    }

    private suspend fun fetchDay(
        source: EpgSource,
        channel: String,
        date: String,
        proxyUri: String?,
    ): List<EpgProgramme> {
        val httpUrl = source.url
            .replace("diyp://", "http://")
            .replace("lovetv://", "http://")
            .replace("sptv://", "http://")
            .replace("{name}", channel)
            .replace("{date}", date)

        val body = httpUrl.request(
            proxyUri = proxyUri,
        ) { response, _ -> response.body?.string() } ?: return emptyList()

        return when (source.type) {
            EpgSourceType.DIYP -> parseDiyp(body, date)
            EpgSourceType.LOVETV -> parseLovetv(body, channel)
            // SPTV 带 {date} 占位符时按该日期的零时折算秒偏移
            EpgSourceType.SPTV -> parseSptv(body, channel, dayStartMillis(date))
            else -> emptyList()
        }
    }

    // DIYP: { "date":"yyyy-MM-dd", "epg_data":[ {"start":"HH:mm","end":"HH:mm","title":"...","desc":"...?"} ] }
    private fun parseDiyp(body: String, date: String): List<EpgProgramme> {
        val root = runCatching { json.decodeFromString<DiypRoot>(body) }.getOrNull() ?: return emptyList()
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT)
        return root.epgData.mapNotNull { item ->
            val start = fmt.parse("$date ${item.start}")?.time ?: return@mapNotNull null
            val end = fmt.parse("$date ${item.end}")?.time ?: return@mapNotNull null
            EpgProgramme(startAt = start, endAt = end, title = item.title, description = item.desc)
        }
    }

    // Lovetv: { "<频道>": { "program":[ {"st":秒,"et":秒,"t":"标题"} ] } }
    private fun parseLovetv(body: String, channel: String): List<EpgProgramme> {
        val root = runCatching { json.decodeFromString<Map<String, LovetvChannel>>(body) }.getOrNull() ?: return emptyList()
        val ch = root[channel] ?: root.values.firstOrNull() ?: return emptyList()
        return ch.program.map { p ->
            EpgProgramme(startAt = p.st * 1000L, endAt = p.et * 1000L, title = p.t, description = null)
        }
    }

    /**
     * SPTV：每频道每天一次请求（URL 无日期占位符），并发上限同多天抓取。
     */
    private suspend fun fetchSptv(
        source: EpgSource,
        channelKeys: Set<String>,
        proxyUri: String?,
    ): EpgList =
        coroutineScope {
            channelKeys.map { channel ->
                async {
                    concurrency.withPermit {
                        runCatching { fetchSptvChannel(source, channel, proxyUri) }.getOrNull()
                    }
                }
            }.awaitAll().filterNotNull().let { EpgList(it) }
        }

    private suspend fun fetchSptvChannel(source: EpgSource, channel: String, proxyUri: String?): Epg? {
        val httpUrl = source.url
            .replace("sptv://", "http://")
            .replace("{name}", channel)

        val body = httpUrl.request(
            proxyUri = proxyUri,
        ) { response, _ -> response.body?.string() } ?: return null

        val programmes = parseSptv(body, channel, todayStartMillis())
        if (programmes.isEmpty()) return null
        return Epg(
            id = channel,
            channelList = listOf(channel),
            logo = null,
            programmeList = EpgProgrammeList(programmes.sortedBy { it.startAt }),
        )
    }

    /**
     * 当天零时（本地时区）时间戳
     */
    fun todayStartMillis(): Long =
        dayStartMillis(SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date()))

    /**
     * 指定日期（yyyy-MM-dd）零时（本地时区）时间戳，无法解析时回退当天零时
     */
    fun dayStartMillis(date: String): Long = runCatching {
        SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).parse(date)?.time
    }.getOrNull() ?: todayStartMillis()

    /**
     * URL 是否带 {date} 日期占位符
     */
    fun hasDatePlaceholder(url: String): Boolean = url.contains("{date}")

    // SPTV: { "<频道>": { "program":[ {"st":秒,"et":秒,"t":"标题","desc":"简介"?} ] } }
    //
    // st/et 为当日零时起的秒偏移（非时间戳）：et 大于等于 st 时按当天零时折算；
    // et 小于 st 时视为跨天，加 24 小时；值大于等于 86400 时按整数天折到后续天数。
    // 容错：et 缺失时借用下一条节目的开始时间（没有下一条则按 1 小时计）；
    // desc 缺失时简介为 null；st/et 疑似时间戳（>= 10^9）时按时间戳处理（秒转毫秒）。
    fun parseSptv(body: String, channel: String, dayStartMillis: Long): List<EpgProgramme> {
        val root = runCatching { json.decodeFromString<Map<String, SptvChannel>>(body) }.getOrNull()
            ?: return emptyList()
        val ch = root[channel] ?: root.values.firstOrNull() ?: return emptyList()
        val items = ch.program.filter { it.st.asLongOrNull() != null }
        if (items.isEmpty()) return emptyList()

        return items.mapIndexed { index, item ->
            val start = item.st.toMillis(dayStartMillis)
            val endRaw = item.et.toMillisOrNull(dayStartMillis)
            val end = when {
                // et 小于 st：视为跨天
                endRaw != null && endRaw > start -> endRaw
                endRaw != null -> endRaw + DAY_MILLIS
                else -> items.getOrNull(index + 1)?.st?.toMillisOrNull(dayStartMillis)
                    ?.takeIf { it > start } ?: (start + HOUR_MILLIS)
            }
            EpgProgramme(startAt = start, endAt = end, title = item.t, description = item.desc)
        }
    }

    private fun JsonPrimitive?.asLongOrNull(): Long? =
        this?.content?.trim()?.toDoubleOrNull()?.toLong()

    private fun JsonPrimitive?.toMillisOrNull(dayStartMillis: Long): Long? =
        asLongOrNull()?.let { value ->
            when {
                value >= EPOCH_MILLIS_THRESHOLD -> value
                value >= EPOCH_SECONDS_THRESHOLD -> value * 1000
                else -> dayStartMillis + value * 1000
            }
        }

    private fun JsonPrimitive?.toMillis(dayStartMillis: Long): Long =
        toMillisOrNull(dayStartMillis) ?: dayStartMillis

    @Serializable
    private data class DiypRoot(
        val date: String = "",
        @kotlinx.serialization.SerialName("epg_data") val epgData: List<DiypItem> = emptyList(),
    )

    @Serializable
    private data class DiypItem(
        val start: String = "",
        val end: String = "",
        val title: String = "",
        val desc: String? = null,
    )

    @Serializable
    private data class LovetvChannel(val program: List<LovetvItem> = emptyList())

    @Serializable
    private data class LovetvItem(val st: Long = 0, val et: Long = 0, val t: String = "")

    @Serializable
    private data class SptvChannel(val program: List<SptvItem> = emptyList())

    @Serializable
    private data class SptvItem(
        val st: JsonPrimitive? = null,
        val et: JsonPrimitive? = null,
        val t: String = "",
        val desc: String? = null,
    )
}
