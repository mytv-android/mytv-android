package com.github.mytv.android.mcp

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * MCP 与跨进程 RPC 共用的数据模型。
 *
 * 主进程（MCP 工具层）与 `:player` 进程（RemoteControlBridge）都按这里的 DTO 收发，
 * 线格式是 [GlobalsJson] 序列化后的 JSON 字符串，经 ContentProvider.call 的 Bundle 传递。
 */
object McpProtocol {
    const val METHOD_STATUS = "status"
    const val METHOD_CATALOG = "catalog"
    const val METHOD_EPG = "epg"
    const val METHOD_COMMAND = "command"

    /** Bundle 里放 JSON 字符串的键（入参与返回值共用） */
    const val KEY_JSON = "json"

    /** 命令超时：:player 侧最多等主线程这么久 */
    const val COMMAND_TIMEOUT_MS = 5_000L
}

/** 紧凑输出：不写默认值、不写 null，避免把 MCP 结果撑大 */
val McpJson: Json = Json {
    encodeDefaults = false
    explicitNulls = false
    ignoreUnknownKeys = true
    coerceInputValues = true
}

/** 跨进程请求：[payload] 按 [method] 各自解释 */
@Serializable
data class RemoteRequest(
    val method: String,
    val payload: JsonElement? = null,
)

/** 跨进程应答：业务失败用 [ok] = false + [error]（或 payload 里的 result 说明），协议失败由调用方转成 isError */
@Serializable
data class RemoteResponse(
    val ok: Boolean = true,
    val error: String? = null,
    val payload: JsonElement? = null,
)

// ------------------------------------------------------------------ 只读：状态

@Serializable
data class PlayerStatus(
    val now: String,
    val timezone: String,
    val app: AppStatus,
    val player: PlayerInfo? = null,
)

@Serializable
data class AppStatus(
    val version: String,
    /** player / home / none */
    val screen: String,
)

@Serializable
data class PlayerInfo(
    /** idle / loading / buffering / playing / paused / error */
    val state: String,
    /** live / timeshift / catchup / external */
    val mode: String,
    val error: String? = null,
    val channel: ChannelDetail? = null,
    val programme: NowNext? = null,
    val position: PositionInfo? = null,
    val speed: Float = 1f,
    val core: String? = null,
    val video: VideoStats? = null,
)

@Serializable
data class ChannelDetail(
    val name: String,
    val number: Int? = null,
    val group: String? = null,
    val line: LineInfo? = null,
    val catchup: Boolean = false,
)

@Serializable
data class LineInfo(
    val index: Int,
    val count: Int,
)

@Serializable
data class NowNext(
    val now: ProgrammeTime? = null,
    val next: ProgrammeTime? = null,
)

@Serializable
data class ProgrammeTime(
    val title: String,
    val start: String,
    val end: String,
)

/** 直播 / 时移 / 回看用 wallclock（[at] + [behindLiveSec]），点播用 media（[positionSec] / [durationSec]） */
@Serializable
data class PositionInfo(
    val kind: String,
    val at: String? = null,
    val behindLiveSec: Long? = null,
    val positionSec: Long? = null,
    val durationSec: Long? = null,
)

@Serializable
data class VideoStats(
    val width: Int? = null,
    val height: Int? = null,
    val fps: Float? = null,
    val bitrateKbps: Int? = null,
)

// ------------------------------------------------------------------ 只读：频道

@Serializable
data class CatalogQuery(
    /** groups / channels */
    val mode: String = "channels",
    /** all / favorites / history */
    val scope: String = "all",
    val query: String? = null,
    val group: String? = null,
    val offset: Int = 0,
    val limit: Int = 50,
)

@Serializable
data class CatalogResult(
    val total: Int = 0,
    val groups: List<GroupSummary> = emptyList(),
    val channels: List<ChannelSummary> = emptyList(),
)

@Serializable
data class GroupSummary(
    val name: String,
    val count: Int,
)

@Serializable
data class ChannelSummary(
    val name: String,
    val number: Int? = null,
    val group: String? = null,
    val favorite: Boolean = false,
    val catchup: Boolean = false,
    val now: ProgrammeSummary? = null,
    val next: ProgrammeSummary? = null,
)

@Serializable
data class ProgrammeSummary(
    val title: String,
    val start: String,
    val end: String,
)

// ------------------------------------------------------------------ 只读：节目单

@Serializable
data class EpgQuery(
    /** null = 当前播放频道 */
    val channel: String? = null,
    /** yyyy-MM-dd */
    val date: String? = null,
    val from: String? = null,
    val to: String? = null,
    val offset: Int = 0,
    val limit: Int = 50,
)

@Serializable
data class EpgResult(
    val now: String,
    val channel: ChannelSummary? = null,
    val total: Int = 0,
    val programmes: List<ProgrammeItem> = emptyList(),
)

@Serializable
data class ProgrammeItem(
    val title: String,
    val start: String,
    val end: String,
    /** past / live / future */
    val status: String,
    /** 该节目能否回看（频道线路支持回看且节目未结束） */
    val catchup: Boolean = false,
    val reserved: Boolean = false,
    val description: String? = null,
)

// ------------------------------------------------------------------ 写：命令

@Serializable
data class RemoteCommand(
    /** change_channel / change_line / seek / play_programme / back_to_live / playback / switch_source */
    val kind: String,
    val channel: String? = null,
    /** next / prev */
    val direction: String? = null,
    val line: Int? = null,
    val offsetSec: Long? = null,
    val positionSec: Long? = null,
    /** 墙钟时间，ISO 8601 或 HH:mm */
    val time: String? = null,
    /** 回看节目开始时间，ISO 8601 或 HH:mm */
    val start: String? = null,
    /** play / pause / toggle */
    val action: String? = null,
    val speed: Float? = null,
    /** 订阅源名称或序号 */
    val source: String? = null,
    /** 线路 / 订阅源序号（从 0 开始） */
    val index: Int? = null,
)

@Serializable
data class CommandResult(
    /** playing / done / error / ambiguous / not_found / unsupported / not_ready */
    val result: String,
    val message: String? = null,
    val candidates: List<ChannelSummary> = emptyList(),
    val status: PlayerStatus? = null,
)

// ------------------------------------------------------------------ 时间

/** 时间戳 ↔ ISO 8601（带时区偏移）；SimpleDateFormat 的 XXX 在低版本不可用，用 Z 再补冒号 */
object McpTime {
    private const val PATTERN = "yyyy-MM-dd'T'HH:mm:ssZ"

    fun format(epochMs: Long, timeZone: TimeZone = TimeZone.getDefault()): String {
        val text = SimpleDateFormat(PATTERN, Locale.US)
            .apply { this.timeZone = timeZone }
            .format(Date(epochMs))
        // +0800 -> +08:00
        val offsetAt = text.length - 5
        if (offsetAt > 0 && (text[offsetAt] == '+' || text[offsetAt] == '-')) {
            return text.substring(0, offsetAt) + text.substring(offsetAt, offsetAt + 3) +
                ":" + text.substring(offsetAt + 3)
        }
        return text
    }

    /**
     * 解析 ISO 8601（±HH:MM / ±HHMM / Z）或当天 HH:mm / HH:mm:ss。
     * 返回 null 表示无法解析。
     */
    fun parse(raw: String?, nowMs: Long = System.currentTimeMillis()): Long? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null

        toEpoch(text)?.let { return it }

        val match = Regex("^(\\d{1,2}):(\\d{2})(?::(\\d{2}))?$").matchEntire(text) ?: return null
        val hour = match.groupValues[1].toIntOrNull() ?: return null
        val minute = match.groupValues[2].toIntOrNull() ?: return null
        val second = match.groupValues.getOrNull(3)?.toIntOrNull() ?: 0
        if (hour > 23 || minute > 59 || second > 59) return null

        // 按基准时刻所在的本地日期解释「当天」
        val calendar = java.util.Calendar.getInstance()
        calendar.timeInMillis = nowMs
        calendar.set(java.util.Calendar.HOUR_OF_DAY, hour)
        calendar.set(java.util.Calendar.MINUTE, minute)
        calendar.set(java.util.Calendar.SECOND, second)
        calendar.set(java.util.Calendar.MILLISECOND, 0)
        return calendar.timeInMillis
    }

    private fun toEpoch(text: String): Long? {
        val normalizeOffset = Regex("([+-]\\d{2}):(\\d{2})$").replace(text) { match ->
            match.groupValues[1] + match.groupValues[2]
        }
        val normalized = if (normalizeOffset.endsWith("Z")) {
            normalizeOffset.dropLast(1) + "+0000"
        } else {
            normalizeOffset
        }
        return runCatching {
            SimpleDateFormat(PATTERN, Locale.US)
                .apply { isLenient = false }
                .parse(normalized)
                ?.time
        }.getOrNull()
    }
}
