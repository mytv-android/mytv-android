package com.github.mytv.android.mcp

import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelList
import com.github.mytv.core.data.entities.epgsource.EpgSource
import com.github.mytv.core.data.entities.epgsource.EpgSourceList
import com.github.mytv.core.data.entities.iptvsource.IptvSource
import com.github.mytv.core.data.entities.iptvsource.IptvSourceList
import com.github.mytv.core.data.utils.Globals
import com.github.mytv.core.data.utils.Logger
import com.github.mytv.android.BuildConfig
import com.github.mytv.android.ui.screen.main.MainUiState
import com.github.mytv.android.ui.screen.main.MainViewModel
import com.github.mytv.android.ui.utils.AppRefreshCoordinator
import com.github.mytv.android.ui.utils.Configs
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.util.TimeZone

/**
 * MCP 工具表：schema、权限级别、处理器。
 *
 * 只读工具优先问 `:player`（那是电视正在用的数据），其次用主进程的
 * [MainViewModel.instance]；控制类工具全部经 [PlayerRemoteClient] 落到播放页现有入口。
 */
object McpTools {
    private val log = Logger.create("McpTools")

    data class Tool(
        val name: String,
        val title: String,
        val description: String,
        val level: Configs.McpPermissionLevel,
        val inputSchema: JsonObject,
        val annotations: JsonObject,
        val handler: suspend (JsonObject) -> McpToolResult,
    )

    /** 工具结果：结构化数据，或一段给模型看的错误说明（客户端按 isError 处理） */
    sealed interface McpToolResult {
        data class Ok(val payload: JsonElement) : McpToolResult
        data class Fail(val message: String) : McpToolResult
    }

    private val noArgsSchema = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") { }
    }

    private fun readOnlyAnnotations() = buildJsonObject {
        put("readOnlyHint", true)
        put("destructiveHint", false)
        put("idempotentHint", true)
        put("openWorldHint", false)
    }

    private fun controlAnnotations(idempotent: Boolean = false) = buildJsonObject {
        put("readOnlyHint", false)
        put("destructiveHint", false)
        put("idempotentHint", idempotent)
        put("openWorldHint", false)
    }

    private fun adminAnnotations(destructive: Boolean) = buildJsonObject {
        put("readOnlyHint", false)
        put("destructiveHint", destructive)
        put("idempotentHint", false)
        put("openWorldHint", false)
    }

    val all: List<Tool> = listOf(
        statusTool(),
        groupsTool(),
        searchChannelsTool(),
        epgTool(),
        sourcesTool(),
        changeChannelTool(),
        switchLineTool(),
        switchSourceTool(),
        seekTool(),
        playProgrammeTool(),
        backToLiveTool(),
        playbackTool(),
        settingsTool(),
        updateSettingsTool(),
        addSourceTool(),
        refreshTool(),
        logsTool(),
    )

    fun visible(level: Configs.McpPermissionLevel): List<Tool> = all.filter { it.level.value <= level.value }

    fun find(name: String): Tool? = all.firstOrNull { it.name == name }

    // ------------------------------------------------------------------ P1 只读

    private fun statusTool() = Tool(
        name = "get_player_status",
        title = "播放状态",
        description = "读取电视当前播放状态：正在播放的频道、当前/下一档节目、播放位置（直播时移 / 回看 / 点播）、" +
            "实测分辨率与码率、播放器内核。返回的 now 是电视当前时间，回答「现在放什么」前先看它。" +
            "播放器没启动时 player 为 null。",
        level = Configs.McpPermissionLevel.READ_ONLY,
        inputSchema = noArgsSchema,
        annotations = readOnlyAnnotations(),
        handler = { McpToolResult.Ok(statusPayload()) },
    )

    private fun groupsTool() = Tool(
        name = "list_channel_groups",
        title = "频道分组",
        description = "列出订阅源的频道分组及每组频道数量，用来决定 search_channels 的 group 参数。",
        level = Configs.McpPermissionLevel.READ_ONLY,
        inputSchema = noArgsSchema,
        annotations = readOnlyAnnotations(),
        handler = { readRemote(RemoteRequest(McpProtocol.METHOD_CATALOG, encode(CatalogQuery(mode = "groups")))) },
    )

    private fun searchChannelsTool() = Tool(
        name = "search_channels",
        title = "搜索频道",
        description = "按名称/频道号搜索频道，或列出收藏、最近观看。每条结果带当前和下一档节目。" +
            "不确定频道全名时先用它确认，再调 change_channel。",
        level = Configs.McpPermissionLevel.READ_ONLY,
        inputSchema = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("query") {
                    put("type", "string")
                    put("description", "频道名称或频道号片段，如「体育」「CCTV」「5」")
                }
                putJsonObject("group") {
                    put("type", "string")
                    put("description", "只搜索该分组，分组名取自 list_channel_groups")
                }
                putJsonObject("scope") {
                    put("type", "string")
                    put("enum", JsonArray(listOf(JsonPrimitive("all"), JsonPrimitive("favorites"), JsonPrimitive("history"))))
                    put("description", "搜索范围：全部频道 / 收藏 / 最近观看")
                }
                putJsonObject("offset") { put("type", "integer"); put("minimum", 0) }
                putJsonObject("limit") { put("type", "integer"); put("minimum", 1); put("maximum", 100) }
            }
        },
        annotations = readOnlyAnnotations(),
        handler = { payload ->
            readRemote(
                RemoteRequest(
                    McpProtocol.METHOD_CATALOG,
                    encode(
                        CatalogQuery(
                            mode = "channels",
                            scope = payload.string("scope") ?: "all",
                            query = payload.string("query"),
                            group = payload.string("group"),
                            offset = payload.int("offset") ?: 0,
                            limit = payload.int("limit") ?: 50,
                        )
                    ),
                )
            )
        },
    )

    private fun epgTool() = Tool(
        name = "get_epg",
        title = "节目单",
        description = "读取频道节目单。channel 默认当前频道；不传日期时从正在播的节目开始。" +
            "每条结果带 status（past/live/future）、catchup（能否回看）与 reserved（是否已预约）。" +
            "回看时把该节目的 start 传给 play_programme。",
        level = Configs.McpPermissionLevel.READ_ONLY,
        inputSchema = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("channel") {
                    put("type", "string")
                    put("description", "频道名称/别名/频道号，缺省为当前频道")
                }
                putJsonObject("date") {
                    put("type", "string")
                    put("description", "日期 yyyy-MM-dd，按电视时区")
                }
                putJsonObject("from") {
                    put("type", "string")
                    put("description", "起始时间（ISO 8601 或 HH:mm），与 date 二选一")
                }
                putJsonObject("to") {
                    put("type", "string")
                    put("description", "结束时间（ISO 8601 或 HH:mm）")
                }
                putJsonObject("offset") { put("type", "integer"); put("minimum", 0) }
                putJsonObject("limit") { put("type", "integer"); put("minimum", 1); put("maximum", 100) }
            }
        },
        annotations = readOnlyAnnotations(),
        handler = { payload ->
            readRemote(
                RemoteRequest(
                    McpProtocol.METHOD_EPG,
                    encode(
                        EpgQuery(
                            channel = payload.string("channel"),
                            date = payload.string("date"),
                            from = payload.string("from"),
                            to = payload.string("to"),
                            offset = payload.int("offset") ?: 0,
                            limit = payload.int("limit") ?: 50,
                        )
                    ),
                )
            )
        },
    )

    private fun sourcesTool() = Tool(
        name = "list_sources",
        title = "订阅源列表",
        description = "列出已配置的订阅源（名称、类型、序号）与当前源。不含 URL 与凭据。",
        level = Configs.McpPermissionLevel.READ_ONLY,
        inputSchema = noArgsSchema,
        annotations = readOnlyAnnotations(),
        handler = {
            val currentIdx = Configs.iptvSourceCurrentIdx
            McpToolResult.Ok(buildJsonObject {
                put("current", Configs.iptvSourceCurrent.name)
                putJsonArray("sources") {
                    Configs.iptvSourceList.forEachIndexed { index, source ->
                        add(buildJsonObject {
                            put("index", index)
                            put("name", source.name)
                            put("type", sourceTypeName(source.sourceType))
                            put("current", index == currentIdx)
                        })
                    }
                }
            })
        },
    )

    // ------------------------------------------------------------------ P1 控制

    private fun changeChannelTool() = Tool(
        name = "change_channel",
        title = "换台",
        description = "切换电视正在播放的频道。channel 可填名称、别名或频道号；不确定名称时先调 search_channels。" +
            "也可以用 direction 按列表顺序换到下一个/上一个频道。返回切换后的播放状态。",
        level = Configs.McpPermissionLevel.CONTROL,
        inputSchema = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("channel") {
                    put("type", "string")
                    put("description", "频道名称/别名/频道号，与 direction 二选一")
                }
                putJsonObject("direction") {
                    put("type", "string")
                    put("enum", JsonArray(listOf(JsonPrimitive("next"), JsonPrimitive("prev"))))
                    put("description", "按列表顺序换到下一个/上一个频道，与 channel 二选一")
                }
                putJsonObject("line") {
                    put("type", "integer")
                    put("minimum", 0)
                    put("description", "线路序号（从 0 开始），缺省用上次可用线路")
                }
                putJsonObject("wait") {
                    put("type", "boolean")
                    put("default", true)
                    put("description", "是否等到开始播放或报错再返回")
                }
            }
        },
        annotations = controlAnnotations(idempotent = true),
        handler = { payload ->
            sendCommand(
                RemoteCommand(
                    kind = "change_channel",
                    channel = payload.string("channel"),
                    direction = payload.string("direction"),
                    line = payload.int("line"),
                ),
                wait = payload.boolean("wait") ?: true,
            )
        },
    )

    private fun switchLineTool() = Tool(
        name = "switch_line",
        title = "换线路",
        description = "切换当前频道的线路（与遥控换线同一套逻辑）。一条线路播不了时换下一条再试。",
        level = Configs.McpPermissionLevel.CONTROL,
        inputSchema = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("index") {
                    put("type", "integer")
                    put("minimum", 0)
                    put("description", "线路序号（从 0 开始），与 direction 二选一")
                }
                putJsonObject("direction") {
                    put("type", "string")
                    put("enum", JsonArray(listOf(JsonPrimitive("next"), JsonPrimitive("prev"))))
                }
                putJsonObject("wait") { put("type", "boolean"); put("default", true) }
            }
        },
        annotations = controlAnnotations(idempotent = true),
        handler = { payload ->
            sendCommand(
                RemoteCommand(
                    kind = "change_line",
                    index = payload.int("index"),
                    direction = payload.string("direction"),
                ),
                wait = payload.boolean("wait") ?: true,
            )
        },
    )

    private fun switchSourceTool() = Tool(
        name = "switch_source",
        title = "切换订阅源",
        description = "切换订阅源（与经典选台面板里换源同一入口）。source 填名称，或用 index 指定 list_sources 里的序号。" +
            "切换后频道表会重新加载。",
        level = Configs.McpPermissionLevel.CONTROL,
        inputSchema = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("source") {
                    put("type", "string")
                    put("description", "订阅源名称，与 index 二选一")
                }
                putJsonObject("index") {
                    put("type", "integer")
                    put("minimum", 0)
                    put("description", "订阅源序号（从 0 开始）")
                }
                putJsonObject("wait") { put("type", "boolean"); put("default", true) }
            }
        },
        annotations = controlAnnotations(),
        handler = { payload ->
            sendCommand(
                RemoteCommand(
                    kind = "switch_source",
                    source = payload.string("source"),
                    index = payload.int("index"),
                ),
                wait = payload.boolean("wait") ?: true,
            )
        },
    )

    private fun seekTool() = Tool(
        name = "seek",
        title = "播放进度跳转",
        description = "跳转播放进度，三种参数三选一：offset_sec 相对当前位置（负数后退，直播时移常用）、" +
            "position_sec 点播内的绝对秒数、time 墙钟时间（直播时移 / 回看）。" +
            "直播时移里向前越过当前时刻会回到直播。返回跳转后的位置。",
        level = Configs.McpPermissionLevel.CONTROL,
        inputSchema = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("offset_sec") {
                    put("type", "integer")
                    put("description", "相对当前位置的秒数，负数表示后退")
                }
                putJsonObject("position_sec") {
                    put("type", "integer")
                    put("minimum", 0)
                    put("description", "点播内的绝对位置（秒）")
                }
                putJsonObject("time") {
                    put("type", "string")
                    put("description", "目标墙钟时间（ISO 8601 或 HH:mm），用于直播时移 / 回看")
                }
            }
        },
        annotations = controlAnnotations(idempotent = true),
        handler = { payload ->
            sendCommand(
                RemoteCommand(
                    kind = "seek",
                    offsetSec = payload.long("offset_sec"),
                    positionSec = payload.long("position_sec"),
                    time = payload.string("time"),
                ),
                wait = false,
            )
        },
    )

    private fun playProgrammeTool() = Tool(
        name = "play_programme",
        title = "回看节目",
        description = "播放某个频道的往期节目（回看）。channel 填频道，start 填 get_epg 结果里该节目的 start。" +
            "频道线路不支持回看时返回错误。",
        level = Configs.McpPermissionLevel.CONTROL,
        inputSchema = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("channel") {
                    put("type", "string")
                    put("description", "频道名称/别名/频道号")
                }
                putJsonObject("start") {
                    put("type", "string")
                    put("description", "节目开始时间，取自 get_epg 的 start")
                }
                putJsonObject("wait") { put("type", "boolean"); put("default", true) }
            }
            put("required", JsonArray(listOf(JsonPrimitive("channel"), JsonPrimitive("start"))))
        },
        annotations = controlAnnotations(idempotent = true),
        handler = { payload ->
            sendCommand(
                RemoteCommand(
                    kind = "play_programme",
                    channel = payload.string("channel"),
                    start = payload.string("start"),
                ),
                wait = payload.boolean("wait") ?: true,
            )
        },
    )

    private fun backToLiveTool() = Tool(
        name = "back_to_live",
        title = "回到直播",
        description = "从时移或回看回到当前频道的直播（与「播放结束回直播」同一逻辑）。",
        level = Configs.McpPermissionLevel.CONTROL,
        inputSchema = noArgsSchema,
        annotations = controlAnnotations(idempotent = true),
        handler = { sendCommand(RemoteCommand(kind = "back_to_live"), wait = true) },
    )

    private fun playbackTool() = Tool(
        name = "playback_control",
        title = "播放/暂停",
        description = "播放、暂停或切换播放状态，可选倍速。倍速只在点播和回看时生效。",
        level = Configs.McpPermissionLevel.CONTROL,
        inputSchema = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("action") {
                    put("type", "string")
                    put("enum", JsonArray(listOf(JsonPrimitive("play"), JsonPrimitive("pause"), JsonPrimitive("toggle"))))
                }
                putJsonObject("speed") {
                    put("type", "number")
                    put("minimum", 0.25)
                    put("maximum", 4)
                    put("description", "播放倍速，如 1.5")
                }
                putJsonObject("wait") { put("type", "boolean"); put("default", false) }
            }
        },
        annotations = controlAnnotations(),
        handler = { payload ->
            sendCommand(
                RemoteCommand(
                    kind = "playback",
                    action = payload.string("action"),
                    speed = payload.double("speed")?.toFloat(),
                ),
                wait = payload.boolean("wait") ?: false,
            )
        },
    )

    // ------------------------------------------------------------------ P3 管理级

    private fun settingsTool() = Tool(
        name = "get_settings",
        title = "读取设置",
        description = "读取应用设置。keys 可指定若干键（Configs 字段名），缺省返回常用播放/显示类设置。" +
            "凭据类字段（密码、令牌、cookie、云同步）一律脱敏。",
        level = Configs.McpPermissionLevel.ADMIN,
        inputSchema = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("keys") {
                    put("type", "array")
                    put("items", buildJsonObject { put("type", "string") })
                    put("description", "要读取的设置键名，缺省返回常用设置")
                }
            }
        },
        annotations = readOnlyAnnotations(),
        handler = { payload ->
            val all = currentSettingsJson()
            val keys = payload.stringArray("keys")
            val filtered = if (keys.isNullOrEmpty()) {
                all.filterKeys { it in DEFAULT_SETTING_KEYS }
            } else {
                all.filterKeys { it in keys }
            }
            if (keys != null && keys.isNotEmpty() && filtered.isEmpty()) {
                McpToolResult.Fail("没有匹配的设置键：${keys.joinToString("、")}")
            } else {
                McpToolResult.Ok(JsonObject(filtered.mapValues { redact(it.key, it.value) }))
            }
        },
    )

    private fun updateSettingsTool() = Tool(
        name = "update_settings",
        title = "修改设置",
        description = "修改应用设置。patch 是键值对象，只接受播放 / 显示 / 节目单类白名单键；" +
            "凭据、远程配置和服务类键会被拒绝。改完返回实际生效的值。",
        level = Configs.McpPermissionLevel.ADMIN,
        inputSchema = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("patch") {
                    put("type", "object")
                    put("description", "要修改的键值，如 {\"videoPlayerCore\":0,\"epgEnable\":true}")
                }
            }
            put("required", JsonArray(listOf(JsonPrimitive("patch"))))
        },
        annotations = adminAnnotations(destructive = true),
        handler = { payload ->
            val patch = payload["patch"] as? JsonObject
                ?: return@Tool McpToolResult.Fail("请提供 patch 对象")
            val rejected = patch.keys.filter { it !in WRITABLE_SETTING_KEYS }
            if (rejected.isNotEmpty()) {
                return@Tool McpToolResult.Fail("以下设置不允许经 AI 助手修改：${rejected.joinToString("、")}")
            }
            if (patch.isEmpty()) return@Tool McpToolResult.Fail("patch 不能为空")

            val merged = currentSettingsJson().toMutableMap().apply { putAll(patch) }
            val partial = runCatching {
                Globals.json.decodeFromString(Configs.Partial.serializer(), JsonObject(merged).toString())
            }.getOrElse { error ->
                return@Tool McpToolResult.Fail("设置值不合法：${error.message}")
            }
            Configs.fromPartial(partial)

            val after = currentSettingsJson()
            McpToolResult.Ok(buildJsonObject {
                putJsonArray("updated") { patch.keys.forEach { add(JsonPrimitive(it)) } }
                putJsonObject("settings") {
                    patch.keys.forEach { key -> after[key]?.let { put(key, it) } }
                }
            })
        },
    )

    private fun addSourceTool() = Tool(
        name = "add_source",
        title = "添加订阅源",
        description = "添加订阅源。type=iptv 需要 url（网络 m3u/txt）；type=epg 需要 name 与 url。" +
            "本地文件、直接粘贴内容、账号密码类来源不支持经 AI 助手添加。",
        level = Configs.McpPermissionLevel.ADMIN,
        inputSchema = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("type") {
                    put("type", "string")
                    put("enum", JsonArray(listOf(JsonPrimitive("iptv"), JsonPrimitive("epg"))))
                }
                putJsonObject("name") { put("type", "string"); put("description", "名称，缺省取 URL 主机名") }
                putJsonObject("url") { put("type", "string") }
            }
            put("required", JsonArray(listOf(JsonPrimitive("type"), JsonPrimitive("url"))))
        },
        annotations = adminAnnotations(destructive = true),
        handler = { payload ->
            val type = payload.string("type")
            val url = payload.string("url")?.trim().orEmpty()
            if (url.isEmpty() || !url.startsWith("http")) {
                return@Tool McpToolResult.Fail("请提供 http(s) 链接形式的 url")
            }
            val name = payload.string("name")?.trim()?.takeIf { it.isNotEmpty() }
                ?: runCatching { java.net.URI(url).host }.getOrNull()
                ?: url

            when (type) {
                "iptv" -> {
                    val source = IptvSource(name = name, url = url, sourceType = 0)
                    Configs.iptvSourceList = IptvSourceList(Configs.iptvSourceList + source)
                    McpToolResult.Ok(buildJsonObject { put("result", "done"); put("name", name) })
                }
                "epg" -> {
                    val source = EpgSource(name, url)
                    Configs.epgSourceList = EpgSourceList(Configs.epgSourceList + source)
                    McpToolResult.Ok(buildJsonObject { put("result", "done"); put("name", name) })
                }
                else -> McpToolResult.Fail("type 只能是 iptv 或 epg")
            }
        },
    )

    private fun refreshTool() = Tool(
        name = "refresh_data",
        title = "刷新数据",
        description = "刷新频道表或节目单。target=channels 重新拉取当前订阅源（会打断播放页）；" +
            "target=epg 只刷新节目单，后台执行。",
        level = Configs.McpPermissionLevel.ADMIN,
        inputSchema = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("target") {
                    put("type", "string")
                    put("enum", JsonArray(listOf(JsonPrimitive("channels"), JsonPrimitive("epg"))))
                }
            }
            put("required", JsonArray(listOf(JsonPrimitive("target"))))
        },
        annotations = adminAnnotations(destructive = false),
        handler = { payload ->
            val mainViewModel = MainViewModel.instance
            when (payload.string("target")) {
                "channels" -> {
                    if (mainViewModel == null) {
                        McpToolResult.Fail("主界面未在运行，暂不能刷新频道表")
                    } else {
                        AppRefreshCoordinator.requestInit(mainViewModel, AppRefreshCoordinator.Reason.UserReload)
                        McpToolResult.Ok(buildJsonObject { put("result", "done"); put("target", "channels") })
                    }
                }
                "epg" -> {
                    if (mainViewModel == null) {
                        McpToolResult.Fail("主界面未在运行，暂不能刷新节目单")
                    } else {
                        mainViewModel.checkEpgRollover()
                        McpToolResult.Ok(buildJsonObject {
                            put("result", "done")
                            put("target", "epg")
                            put("note", "节目单在后台刷新，稍后用 get_epg 确认")
                        })
                    }
                }
                else -> McpToolResult.Fail("target 只能是 channels 或 epg")
            }
        },
    )

    private fun logsTool() = Tool(
        name = "get_logs",
        title = "运行日志",
        description = "读取应用内置的运行日志（不含 logcat 原文）。level 可过滤 debug/info/warn/error。",
        level = Configs.McpPermissionLevel.ADMIN,
        inputSchema = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("limit") { put("type", "integer"); put("minimum", 1); put("maximum", 500) }
                putJsonObject("level") {
                    put("type", "string")
                    put(
                        "enum",
                        JsonArray(
                            listOf(
                                JsonPrimitive("debug"),
                                JsonPrimitive("info"),
                                JsonPrimitive("warn"),
                                JsonPrimitive("error"),
                            )
                        )
                    )
                }
            }
        },
        annotations = readOnlyAnnotations(),
        handler = { payload ->
            val limit = (payload.int("limit") ?: 100).coerceIn(1, 500)
            val level = payload.string("level")?.lowercase()
            val items = Logger.history
                .filter { level == null || it.level.name.lowercase() == level }
                .takeLast(limit)
            McpToolResult.Ok(buildJsonArray {
                items.forEach { item ->
                    add(buildJsonObject {
                        put("time", McpTime.format(item.time))
                        put("level", item.level.name.lowercase())
                        put("tag", item.tag)
                        put("message", item.message)
                        item.cause?.let { put("cause", it) }
                    })
                }
            })
        },
    )

    // ------------------------------------------------------------------ 读取与命令

    /** 播放器在跑就用它的状态；否则只给 app 信息（player = null） */
    private suspend fun statusPayload(): JsonElement {
        val remote = PlayerRemoteClient.call(RemoteRequest(McpProtocol.METHOD_STATUS))
        val fromPlayer = remote?.payload?.let {
            runCatching { McpJson.decodeFromJsonElement(PlayerStatus.serializer(), it) }.getOrNull()
        }
        if (remote?.ok == true && fromPlayer != null) {
            return McpJson.encodeToJsonElement(PlayerStatus.serializer(), fromPlayer)
        }

        val homeReady = MainViewModel.instance?.uiState?.value is MainUiState.Ready
        return McpJson.encodeToJsonElement(
            PlayerStatus.serializer(),
            PlayerStatus(
                now = McpTime.format(System.currentTimeMillis()),
                timezone = TimeZone.getDefault().id,
                app = AppStatus(
                    version = BuildConfig.VERSION_NAME,
                    screen = if (homeReady) "home" else "none",
                ),
                player = null,
            ),
        )
    }

    /** 只读列表：`:player` 优先，其次主进程自己那份，都没有就回明确提示 */
    private suspend fun readRemote(request: RemoteRequest): McpToolResult {
        val remote = PlayerRemoteClient.call(request)
        if (remote != null) {
            if (remote.ok) {
                remote.payload?.let { return McpToolResult.Ok(it) }
            }
            return McpToolResult.Fail(remoteErrorText(remote))
        }

        localFallback(request)?.let { return McpToolResult.Ok(it) }
        return McpToolResult.Fail("电视端未在直播页，可先调用 change_channel 打开播放器")
    }

    /** 主进程那份频道表与节目单（首页 / 设置页在跑时才有）：播放器没起来时用它兜底 */
    private fun localFallback(request: RemoteRequest): JsonElement? {
        val ready = MainViewModel.instance?.uiState?.value as? MainUiState.Ready ?: return null
        val groupList = ready.filteredChannelGroupList
        val favorites = Configs.iptvChannelFavoriteList.map { it.channel }
        return when (request.method) {
            McpProtocol.METHOD_CATALOG -> {
                val query = request.payload?.let {
                    runCatching { McpJson.decodeFromJsonElement(CatalogQuery.serializer(), it) }.getOrNull()
                } ?: CatalogQuery()
                McpJson.encodeToJsonElement(
                    CatalogResult.serializer(),
                    McpReadModel.catalog(
                        query = query,
                        groupList = groupList,
                        favorites = favorites,
                        history = Configs.iptvChannelHistoryList,
                        epgList = ready.epgList,
                        epgSourceFollowIptv = Configs.epgSourceFollowIptv,
                    ),
                )
            }

            McpProtocol.METHOD_EPG -> {
                val query = request.payload?.let {
                    runCatching { McpJson.decodeFromJsonElement(EpgQuery.serializer(), it) }.getOrNull()
                } ?: EpgQuery()
                // 播放器没在跑，默认频道退回上次播放的那个
                val defaultChannel = Configs.iptvChannelLastPlay
                    .takeIf { it != Channel.EMPTY && it.name.isNotBlank() }
                    ?: return null
                McpJson.encodeToJsonElement(
                    EpgResult.serializer(),
                    McpReadModel.epg(
                        query = query,
                        epgList = ready.epgList,
                        defaultChannel = defaultChannel,
                        reserveList = Configs.epgChannelReserveList,
                        epgSourceFollowIptv = Configs.epgSourceFollowIptv,
                        resolveChannel = { raw ->
                            (ChannelResolver.resolve(raw, groupList.channelList) as? ChannelResolver.Resolution.Found)
                                ?.channel
                        },
                    ),
                )
            }

            else -> null
        }
    }

    /**
     * 控制类命令：播放器活着直接 call；没活着就冷启动并轮询。
     * [wait] = true 时等到 playing/paused/error 再返回，让模型能直接解释结果。
     */
    private suspend fun sendCommand(command: RemoteCommand, wait: Boolean): McpToolResult {
        val request = RemoteRequest(McpProtocol.METHOD_COMMAND, encode(command))
        val remote = PlayerRemoteClient.call(request)

        if (remote == null) {
            if (!PlayerRemoteClient.coldStart(request)) {
                return McpToolResult.Fail(
                    "无法启动电视端播放器。请确认已授予「显示在其他应用上层」权限，或在电视上手动打开播放页",
                )
            }
            if (!wait) {
                return McpToolResult.Ok(buildJsonObject {
                    put("result", "done")
                    put("message", "已启动播放器并下发命令")
                })
            }
            val status = PlayerRemoteClient.awaitStatus(12_000L) { PlayerRemoteClient.isSettled(it) }
            return status?.let { statusResult(it) }
                ?: McpToolResult.Fail("已启动电视端播放器，但 12 秒内没有就绪。请检查「显示在其他应用上层」权限后重试")
        }

        val result = remote.payload?.let {
            runCatching { McpJson.decodeFromJsonElement(CommandResult.serializer(), it) }.getOrNull()
        }

        if (!remote.ok) {
            // 播放页还没起来（后台播放服务占着进程 / 频道表加载中）：
            // 把命令改成 Intent 信道递过去，再由 MainContent 就绪后消费
            if (remote.error?.startsWith("not_ready") == true) {
                if (!PlayerRemoteClient.deliverCommand(request)) {
                    return McpToolResult.Fail(
                        "无法启动电视端播放器。请确认已授予「显示在其他应用上层」权限，或在电视上手动打开播放页",
                    )
                }
                if (!wait) {
                    return McpToolResult.Ok(buildJsonObject {
                        put("result", "done")
                        put("message", "已下发命令，播放器就绪后执行")
                    })
                }
                val status = PlayerRemoteClient.awaitStatus(12_000L) { PlayerRemoteClient.isSettled(it) }
                return status?.let { statusResult(it) }
                    ?: McpToolResult.Fail("电视端加载超时，稍后重试")
            }
            return McpToolResult.Fail(result?.message ?: remoteErrorText(remote))
        }

        if (!wait || result == null) {
            return McpToolResult.Ok(result?.let { encode(it) } ?: buildJsonObject { put("result", "done") })
        }

        // 等播放真正开始：命令自带的快照可能还是切换前的状态
        var status = result.status
        val deadline = System.currentTimeMillis() + 12_000L
        while (System.currentTimeMillis() < deadline) {
            val state = status?.player?.state
            if (state == "playing" || state == "error" || state == "paused") break
            delay(400)
            status = PlayerRemoteClient.call(RemoteRequest(McpProtocol.METHOD_STATUS))
                ?.payload
                ?.let { runCatching { McpJson.decodeFromJsonElement(PlayerStatus.serializer(), it) }.getOrNull() }
                ?: status
        }
        return statusResult(status)
    }

    private fun statusResult(status: PlayerStatus?): McpToolResult {
        if (status == null) return McpToolResult.Fail("未拿到播放状态，稍后重试")

        val player = status.player
        player?.error?.let { error ->
            return McpToolResult.Fail("播放失败：$error（可尝试 switch_line 换线路）")
        }

        return McpToolResult.Ok(buildJsonObject {
            put("result", player?.state ?: "done")
            player?.channel?.let { channel ->
                putJsonObject("channel") {
                    put("name", channel.name)
                    channel.number?.let { put("number", it) }
                }
            }
            player?.programme?.now?.let { now ->
                putJsonObject("programme") {
                    put("title", now.title)
                    put("end", now.end)
                }
            }
            put("status", McpJson.encodeToJsonElement(PlayerStatus.serializer(), status))
        })
    }

    /** 线格式是 "结果类型|说明"；给模型看的是后半段 */
    private fun remoteErrorText(response: RemoteResponse): String {
        val raw = response.error ?: "调用失败"
        return raw.substringAfter('|', raw).ifBlank { "调用失败" }
    }

    private fun currentSettingsJson(): Map<String, JsonElement> {
        val partial = Configs.toPartial()
        val json = Globals.json.encodeToString(Configs.Partial.serializer(), partial)
        return runCatching { McpJson.parseToJsonElement(json) as JsonObject }.getOrElse {
            log.e("生成设置快照失败: ${it.message}", it)
            JsonObject(emptyMap())
        }
    }

    private fun encode(command: RemoteCommand): JsonElement =
        McpJson.encodeToJsonElement(RemoteCommand.serializer(), command)

    private fun encode(query: CatalogQuery): JsonElement =
        McpJson.encodeToJsonElement(CatalogQuery.serializer(), query)

    private fun encode(query: EpgQuery): JsonElement =
        McpJson.encodeToJsonElement(EpgQuery.serializer(), query)

    private fun encode(result: CommandResult): JsonElement =
        McpJson.encodeToJsonElement(CommandResult.serializer(), result)

    // ------------------------------------------------------------------ 参数与脱敏

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull

    private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull

    private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull

    private fun JsonObject.double(key: String): Double? = (this[key] as? JsonPrimitive)?.doubleOrNull

    private fun JsonObject.boolean(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull

    private fun JsonObject.stringArray(key: String): List<String>? =
        (this[key] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }

    private fun sourceTypeName(sourceType: Int): String = when (sourceType) {
        0 -> "url"
        1 -> "file"
        2 -> "xtream"
        3 -> "stalker"
        4 -> "aggregate"
        else -> "unknown"
    }

    /** 凭据类字段一律脱敏：管理级也不回传 */
    private fun redact(key: String, value: JsonElement): JsonElement {
        val sensitive = key.contains("password", true) ||
            key.contains("token", true) ||
            key.contains("cookie", true) ||
            key.contains("secret", true) ||
            key.contains("userName", true) ||
            key.startsWith("cloudSync")
        return if (sensitive) JsonPrimitive("***") else value
    }

    private val DEFAULT_SETTING_KEYS = setOf(
        "videoPlayerCore",
        "videoPlayerSeekToMode",
        "videoPlayerBufferTime",
        "videoPlayerDisplayMode",
        "epgEnable",
        "epgSourceFollowIptv",
        "iptvSourceCurrentIdx",
        "uiShowChannelLogo",
        "themeMode",
    )

    /** 管理级允许写入的键：播放 / 显示 / 节目单类；凭据、远程配置、服务类一律拒绝 */
    private val WRITABLE_SETTING_KEYS = setOf(
        "videoPlayerCore",
        "globalVideoPlayerCore",
        "videoPlayerSeekToMode",
        "videoPlayerBufferTime",
        "videoPlayerDisplayMode",
        "videoPlayerForceSoftDecode",
        "videoPlayerVolumeNormalization",
        "videoPlayerVolumeBalanceLevel",
        "videoPlayerVolume",
        "videoPlayerFitFrameRate",
        "videoPlayerFrameRateFallback",
        "videoPlayerApplyBetterDetection",
        "epgEnable",
        "epgSourceFollowIptv",
        "epgSourceLoadAll",
        "epgRefreshTimeThreshold",
        "uiShowChannelLogo",
        "uiShowChannelPreview",
        "uiShowEpgProgrammeProgress",
        "uiShowReplayBadge",
        "uiTimeShowMode",
        "iptvChannelChangeListLoop",
        "iptvChannelChangeCrossGroup",
        "iptvSimilarChannelMerge",
        "networkRetryCount",
        "networkRetryInterval",
    )
}
