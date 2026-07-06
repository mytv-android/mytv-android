package top.yogiczy.mytv.core.data.repositories.epg.fetcher

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import top.yogiczy.mytv.core.data.entities.epg.Epg
import top.yogiczy.mytv.core.data.entities.epg.EpgList
import top.yogiczy.mytv.core.data.entities.epg.EpgProgramme
import top.yogiczy.mytv.core.data.entities.epg.EpgProgrammeList
import top.yogiczy.mytv.core.data.entities.epgsource.EpgSource
import top.yogiczy.mytv.core.data.entities.epgsource.EpgSourceType
import top.yogiczy.mytv.core.data.network.request
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * DIYP / Lovetv（超级直播）节目单抓取。
 *
 * 两者均为"每频道每日期一次请求"的 JSON 源，URL 是带 {name}/{date} 占位符的模板：
 * - DIYP：diyp://{host}/{name}/{date}，返回 {date, epg_data:[{start,end,title,desc?}]}，
 *   start/end 为 "HH:mm"，需与当天日期拼成 "yyyy-MM-dd HH:mm"。
 * - Lovetv：lovetv://{host}/{name}/{date}，返回 {频道:{program:[{st秒,et秒,t标题}]}}。
 *
 * 多天策略：previous=-6 / next=+1，并发抓取后聚合成 EpgList。
 * 自定义 scheme（diyp:// / lovetv://）在请求前替换为 http://。
 */
object JsonTemplateEpgFetcher {

    private const val PREVIOUS_DAYS = -6
    private const val NEXT_DAYS = 1
    private val concurrency = Semaphore(8)

    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    private val dateFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.ROOT)

    suspend fun fetch(source: EpgSource, channelKeys: Set<String>): EpgList =
        withContext(Dispatchers.IO) {
            if (channelKeys.isEmpty()) return@withContext EpgList()

            val days = (PREVIOUS_DAYS..NEXT_DAYS).map { offset ->
                LocalDate.now().plusDays(offset.toLong()).format(dateFormatter)
            }

            coroutineScope {
                channelKeys.map { channel ->
                    async {
                        runCatching { fetchChannel(source, channel, days) }
                            .getOrNull()
                    }
                }.awaitAll().filterNotNull().let { EpgList(it) }
            }
        }

    private suspend fun fetchChannel(source: EpgSource, channel: String, days: List<String>): Epg? {
        val programmes = days.map { date ->
            concurrency.withPermit {
                runCatching { fetchDay(source, channel, date) }.getOrDefault(emptyList())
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

    private suspend fun fetchDay(source: EpgSource, channel: String, date: String): List<EpgProgramme> {
        val httpUrl = source.url
            .replace("diyp://", "http://")
            .replace("lovetv://", "http://")
            .replace("{name}", channel)
            .replace("{date}", date)

        val body = httpUrl.request { response, _ -> response.body?.string() } ?: return emptyList()

        return when (source.type) {
            EpgSourceType.DIYP -> parseDiyp(body, date)
            EpgSourceType.LOVETV -> parseLovetv(body, channel)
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
}
