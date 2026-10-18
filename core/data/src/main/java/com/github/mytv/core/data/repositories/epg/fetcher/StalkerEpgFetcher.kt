package com.github.mytv.core.data.repositories.epg.fetcher

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import com.github.mytv.core.data.entities.epg.Epg
import com.github.mytv.core.data.entities.epg.EpgList
import com.github.mytv.core.data.entities.epg.EpgProgramme
import com.github.mytv.core.data.entities.epg.EpgProgrammeList
import com.github.mytv.core.data.entities.epgsource.EpgSource
import com.github.mytv.core.data.network.DownloadProxy
import com.github.mytv.core.data.repositories.iptv.StalkerPortalClient
import com.github.mytv.core.data.utils.Globals
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Stalker / Ministra 门户内置 EPG。
 *
 * 批量接口 `get_epg_info&period=168` 一次返回门户内所有频道的节目，
 * 按频道 id 归档后直接生成 [EpgList]，不经过 XMLTV。
 *
 * 7 天节目量较大，主路径使用类型化反序列化（只保留需要的字段），
 * 避免为整份响应构建 JSON 树；未知形态再回退到通用树解析。
 */
object StalkerEpgFetcher {

    private const val PERIOD_HOURS = 168

    private val epgJson = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    suspend fun fetch(source: EpgSource): EpgList = withContext(Dispatchers.IO) {
        val portalUrl = source.stalkerPortalUrl?.takeIf { it.isNotBlank() }
            ?: return@withContext EpgList()

        val client = StalkerPortalClient(
            portalUrl = portalUrl,
            macAddress = source.stalkerMac,
            userName = source.stalkerUserName,
            password = source.stalkerPassword,
            proxyUri = DownloadProxy.resolve(portalUrl, source.stalkerProxy).proxyUri,
        )

        val programmes = parseBulkEpg(client.getEpgInfo(PERIOD_HOURS))
        if (programmes.isEmpty()) return@withContext EpgList()

        val channelMeta = try {
            parseChannelMeta(client.getAllChannels())
        } catch (ex: CancellationException) {
            throw ex
        } catch (ex: Exception) {
            emptyMap()
        }

        EpgList(
            programmes.map { (channelId, list) ->
                val meta = channelMeta[channelId]
                Epg(
                    id = channelId,
                    channelList = listOfNotNull(channelId, meta?.name, meta?.xmltvId).distinct(),
                    programmeList = EpgProgrammeList(
                        list.sortedBy { it.startAt }.distinctBy { it.startAt }
                    ),
                )
            }
        )
    }

    // ---------------------------------------------------------------- 频道元数据

    private data class ChannelMeta(val name: String?, val xmltvId: String?)

    @Serializable
    private data class ChannelDto(
        val id: JsonElement? = null,
        @SerialName("stream_id") val streamId: JsonElement? = null,
        val name: String? = null,
        val title: String? = null,
        @SerialName("xmltv_id") val xmltvId: JsonElement? = null,
    )

    @Serializable
    private data class ChannelEnvelope(val js: ChannelJs? = null)

    @Serializable
    private data class ChannelJs(val data: List<ChannelDto>? = null)

    private fun parseChannelMeta(body: String): Map<String, ChannelMeta> =
        decodeChannelMeta(body) ?: parseChannelMetaTree(body)

    /** 主路径：只保留 id/name/xmltv_id，避免为完整频道列表构建 JSON 树 */
    private fun decodeChannelMeta(body: String): Map<String, ChannelMeta>? =
        runCatching {
            val data = epgJson.decodeFromString<ChannelEnvelope>(body).js?.data
                ?: return@runCatching null
            val result = mutableMapOf<String, ChannelMeta>()
            data.forEach { dto ->
                val id = dto.id.textOrNull() ?: dto.streamId.textOrNull() ?: return@forEach
                result[id] = ChannelMeta(
                    name = dto.name?.takeIf { it.isNotBlank() }
                        ?: dto.title?.takeIf { it.isNotBlank() },
                    xmltvId = dto.xmltvId.textOrNull(),
                )
            }
            result
        }.getOrNull()

    private fun parseChannelMetaTree(body: String): Map<String, ChannelMeta> {
        val js = parseJs(body) ?: return emptyMap()
        val data = when (js) {
            is JsonArray -> js
            is JsonObject -> js["data"] as? JsonArray ?: return emptyMap()
            else -> return emptyMap()
        }
        val result = mutableMapOf<String, ChannelMeta>()
        data.forEach { element ->
            val obj = element as? JsonObject ?: return@forEach
            val id = obj.str("id") ?: obj.str("stream_id") ?: return@forEach
            result[id] = ChannelMeta(
                name = obj.str("name") ?: obj.str("title"),
                xmltvId = obj.str("xmltv_id"),
            )
        }
        return result
    }

    // ---------------------------------------------------------------- 批量节目

    @Serializable
    private data class ProgrammeDto(
        val name: String? = null,
        val title: String? = null,
        val descr: String? = null,
        val description: String? = null,
        @SerialName("start_timestamp") val startTimestamp: JsonElement? = null,
        @SerialName("stop_timestamp") val stopTimestamp: JsonElement? = null,
        val time: String? = null,
        @SerialName("time_to") val timeTo: String? = null,
        val duration: JsonElement? = null,
        @SerialName("ch_id") val chId: JsonElement? = null,
        @SerialName("channel_id") val channelId: JsonElement? = null,
    )

    @Serializable
    private data class ChannelMapEnvelope(val js: ChannelMapJs? = null)

    @Serializable
    private data class ChannelMapJs(val data: Map<String, List<ProgrammeDto>>? = null)

    @Serializable
    private data class ProgrammeArrayEnvelope(val js: ProgrammeArrayJs? = null)

    @Serializable
    private data class ProgrammeArrayJs(val data: List<ProgrammeDto>? = null)

    private fun parseBulkEpg(body: String): Map<String, List<EpgProgramme>> =
        decodeChannelMap(body) ?: decodeProgrammeArray(body) ?: parseBulkEpgTree(body)

    /** 主形态：`js.data` 按频道 id 归档 */
    private fun decodeChannelMap(body: String): Map<String, List<EpgProgramme>>? =
        runCatching {
            val data = epgJson.decodeFromString<ChannelMapEnvelope>(body).js?.data
                ?: return@runCatching null
            data.mapValues { (_, list) -> list.mapNotNull(::toProgramme) }
                .filterValues { it.isNotEmpty() }
        }.getOrNull()

    /** 兼容形态：`js.data` 为节目数组，每条带 ch_id */
    private fun decodeProgrammeArray(body: String): Map<String, List<EpgProgramme>>? =
        runCatching {
            val list = epgJson.decodeFromString<ProgrammeArrayEnvelope>(body).js?.data
                ?: return@runCatching null
            val result = mutableMapOf<String, MutableList<EpgProgramme>>()
            list.forEach { dto ->
                val channelId = dto.channelIdText() ?: return@forEach
                toProgramme(dto)?.let { result.getOrPut(channelId) { mutableListOf() } += it }
            }
            result
        }.getOrNull()

    /** 罕见形态兜底：`js` 直接按频道 id 归档或其它非标结构 */
    private fun parseBulkEpgTree(body: String): Map<String, List<EpgProgramme>> {
        val js = parseJs(body) ?: return emptyMap()
        val result = mutableMapOf<String, MutableList<EpgProgramme>>()

        fun add(channelId: String, obj: JsonObject) {
            val programme = parseProgramme(obj) ?: return
            result.getOrPut(channelId) { mutableListOf() } += programme
        }

        fun addChannelMap(map: JsonObject) {
            map.forEach { (channelId, value) ->
                (value as? JsonArray)?.forEach { element ->
                    (element as? JsonObject)?.let { add(channelId, it) }
                }
            }
        }

        fun addProgrammeArray(array: JsonArray) {
            array.forEach { element ->
                val obj = element as? JsonObject ?: return@forEach
                val channelId = obj.str("ch_id") ?: obj.str("channel_id") ?: return@forEach
                add(channelId, obj)
            }
        }

        when (js) {
            is JsonObject -> when (val data = js["data"]) {
                is JsonObject -> addChannelMap(data)
                is JsonArray -> addProgrammeArray(data)
                else -> addChannelMap(js)
            }
            is JsonArray -> addProgrammeArray(js)
            else -> Unit
        }
        return result
    }

    // ---------------------------------------------------------------- 节目字段

    private fun toProgramme(dto: ProgrammeDto): EpgProgramme? {
        val title = dto.name?.takeIf { it.isNotBlank() }
            ?: dto.title?.takeIf { it.isNotBlank() }
            ?: return null
        val startAt = timestampMillis(dto.startTimestamp.textOrNull())
            ?: parseDateTime(dto.time)
            ?: return null
        val durationSeconds = dto.duration.textOrNull()?.toLongOrNull()
        val endAt = timestampMillis(dto.stopTimestamp.textOrNull())
            ?: parseDateTime(dto.timeTo)
            ?: durationSeconds?.takeIf { it > 0 }?.let { startAt + it * 1000 }
            ?: (startAt + 60_000)
        if (endAt <= startAt) return null
        return EpgProgramme(
            startAt = startAt,
            endAt = endAt,
            title = title,
            description = dto.descr?.takeIf { it.isNotBlank() }
                ?: dto.description?.takeIf { it.isNotBlank() },
        )
    }

    private fun parseProgramme(obj: JsonObject): EpgProgramme? {
        val title = obj.str("name") ?: obj.str("title") ?: return null
        val startAt = timestampMillis(obj.str("start_timestamp"))
            ?: parseDateTime(obj.str("time"))
            ?: return null
        val durationSeconds = obj.str("duration")?.toLongOrNull()
        val endAt = timestampMillis(obj.str("stop_timestamp"))
            ?: parseDateTime(obj.str("time_to"))
            ?: durationSeconds?.takeIf { it > 0 }?.let { startAt + it * 1000 }
            ?: (startAt + 60_000)
        if (endAt <= startAt) return null
        return EpgProgramme(
            startAt = startAt,
            endAt = endAt,
            title = title,
            description = obj.str("descr") ?: obj.str("description"),
        )
    }

    private fun ProgrammeDto.channelIdText(): String? =
        chId.textOrNull() ?: channelId.textOrNull()

    private fun timestampMillis(value: String?): Long? {
        val raw = value?.toLongOrNull() ?: return null
        if (raw <= 0) return null
        return if (raw > 1_000_000_000_000L) raw else raw * 1000
    }

    private fun parseDateTime(value: String?): Long? {
        val text = value?.takeIf { it.isNotEmpty() } ?: return null
        return runCatching {
            SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).parse(text)?.time
        }.getOrNull()
    }

    private fun parseJs(body: String): JsonElement? =
        runCatching { Globals.json.parseToJsonElement(body).jsonObject["js"] }.getOrNull()

    private fun JsonElement?.textOrNull(): String? =
        (this as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
}
