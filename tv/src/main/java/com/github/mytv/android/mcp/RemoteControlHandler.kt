package com.github.mytv.android.mcp

import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelGroup
import com.github.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelList
import com.github.mytv.core.data.entities.channel.ChannelList
import com.github.mytv.core.data.entities.epg.EpgList
import com.github.mytv.core.data.entities.epg.EpgList.Companion.match
import com.github.mytv.core.data.entities.epg.EpgList.Companion.recentProgramme
import com.github.mytv.core.data.utils.ChannelAlias
import com.github.mytv.core.data.utils.Globals
import com.github.mytv.core.data.utils.Logger
import com.github.mytv.android.BuildConfig
import com.github.mytv.android.R
import com.github.mytv.android.ui.material.Snackbar
import com.github.mytv.android.ui.material.SnackbarUIState
import com.github.mytv.android.ui.screensold.main.components.MainContentState
import com.github.mytv.android.ui.screensold.videoplayer.VideoPlayerSeekToMode
import com.github.mytv.android.ui.utils.ChannelChangeSource
import com.github.mytv.android.ui.utils.Configs
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.util.TimeZone

/**
 * `:player` 进程里把 [RemoteRequest] 落到既有的播放逻辑上。
 *
 * 所有方法都在 Compose 主线程执行（[RemoteControlBridge] 负责 post），
 * 只读 [MainContentState] / `VideoPlayerState`；写操作全部复用播放页已有入口
 * （changeCurrentChannel、遥控同款 seek 算法、经典选台同款切源），不新写播放逻辑。
 */
class RemoteControlHandler(
    private val state: MainContentState,
    private val channelGroupListProvider: () -> ChannelGroupList,
    private val favoriteChannelListProvider: () -> ChannelList,
    private val historyChannelListProvider: () -> ChannelList,
    private val epgListProvider: () -> EpgList,
    /** 与遥控快进/快退同一个函数（MainContent.seekByKey） */
    private val onSeekByDelta: (Long) -> Boolean,
    /** 与经典选台面板切源同一入口，返回是否找到并切成功 */
    private val onSwitchSource: (String) -> Boolean,
) {
    private val log = Logger.create("RemoteControl")

    private val videoState get() = state.videoPlayerState

    fun handle(request: RemoteRequest): RemoteResponse = try {
        when (request.method) {
            McpProtocol.METHOD_STATUS -> RemoteResponse(payload = encode(status()))

            McpProtocol.METHOD_CATALOG -> {
                val query = request.payload?.decode<CatalogQuery>() ?: CatalogQuery()
                RemoteResponse(payload = encode(catalog(query)))
            }

            McpProtocol.METHOD_EPG -> {
                val query = request.payload?.decode<EpgQuery>() ?: EpgQuery()
                RemoteResponse(payload = encode(epg(query)))
            }

            McpProtocol.METHOD_COMMAND -> {
                val command = request.payload?.decode<RemoteCommand>()
                if (command == null) {
                    RemoteResponse(ok = false, error = "bad_request|缺少命令参数")
                } else {
                    val result = command(command)
                    val ok = result.result == "playing" || result.result == "done"
                    RemoteResponse(
                        ok = ok,
                        error = if (ok) null else "${result.result}|${result.message.orEmpty()}",
                        payload = encode(result),
                    )
                }
            }

            else -> RemoteResponse(ok = false, error = "bad_request|未知方法 ${request.method}")
        }
    } catch (e: Exception) {
        log.e("处理远程请求失败(${request.method}): ${e.message}", e)
        RemoteResponse(ok = false, error = "internal|${e.message}")
    }

    // ---------------------------------------------------------------- 只读

    private fun status() = PlayerStatus(
        now = McpTime.format(System.currentTimeMillis()),
        timezone = TimeZone.getDefault().id,
        app = AppStatus(version = BuildConfig.VERSION_NAME, screen = "player"),
        player = playerInfo(),
    )

    private fun playerInfo(): PlayerInfo {
        val channel = state.currentChannel
        val recent = epgListProvider().recentProgramme(channel, Configs.epgSourceFollowIptv)
        val video = videoState.metadata.video

        val hasChannel = channel != Channel.EMPTY && channel.name.isNotBlank()

        return PlayerInfo(
            state = playerState(hasChannel),
            mode = playbackMode(),
            error = videoState.error?.let { err ->
                videoState.errorDetail?.takeIf { it.isNotBlank() }?.let { "$err: $it" } ?: err
            },
            channel = if (!hasChannel) null else ChannelDetail(
                name = channel.name,
                number = channelNumber(channel),
                group = channelGroupListProvider().channelGroup(channel).name,
                line = LineInfo(index = state.currentChannelLineIdx, count = channel.lineList.size),
                catchup = state.supportPlayback,
            ),
            programme = recent?.let {
                with(McpReadModel) { NowNext(now = it.now?.toTime(), next = it.next?.toTime()) }
            },
            position = positionOf(),
            speed = videoState.currentSpeed,
            core = Configs.videoPlayerCore.name.lowercase(),
            video = VideoStats(
                width = video?.width,
                height = video?.height,
                fps = video?.frameRate,
                bitrateKbps = video?.bitrate?.takeIf { it > 0 }?.div(1000),
            ),
        )
    }

    private fun playerState(hasChannel: Boolean): String = when {
        videoState.error != null -> "error"
        videoState.componentNotReady != null -> "error"
        videoState.isBuffering -> "buffering"
        videoState.isPlaying -> "playing"
        videoState.userPaused -> "paused"
        !hasChannel -> "idle"
        else -> "loading"
    }

    private fun playbackMode(): String = when {
        state.isExternalPlayback -> "external"
        state.isInTimeShift -> "timeshift"
        state.currentPlaybackEpgProgramme?.isVirtual == false -> "catchup"
        else -> "live"
    }

    private fun isWallclockMode(): Boolean =
        Configs.videoPlayerSeekToMode == VideoPlayerSeekToMode.RELOAD_URL &&
            (state.supportPlayback || state.videoPlayerStartPosOnReloadMode >= 0L ||
                state.currentPlaybackEpgProgramme != null)

    private fun positionOf(): PositionInfo {
        if (!isWallclockMode()) {
            return PositionInfo(
                kind = "media",
                positionSec = videoState.currentPosition / 1000,
                durationSec = videoState.duration.takeIf { it > 0 }?.div(1000),
            )
        }
        val at = currentPositionMs()
        return PositionInfo(
            kind = "wallclock",
            at = at?.let { McpTime.format(it) },
            behindLiveSec = at?.let { ((System.currentTimeMillis() - it) / 1000).coerceAtLeast(0) },
        )
    }

    /** 与播放控制面板同一坐标（reloadPlaybackControllerPosition 的算法）：时移/回看是节目时间轴上的绝对位置 */
    private fun currentPositionMs(): Long? {
        val playback = state.currentPlaybackEpgProgramme
        return playbackControllerPosition(
            playbackStartAt = playback?.startAt ?: 0L,
            isVirtualPlayback = playback?.isVirtual == true,
            reloadStartAt = state.videoPlayerStartPosOnReloadMode,
            playerPosition = videoState.currentPosition,
            isPlaying = videoState.isPlaying,
            now = System.currentTimeMillis(),
            epochAnchorMs = state.videoPlayerEpochAnchorMs,
        )
    }

    private fun catalog(query: CatalogQuery): CatalogResult = McpReadModel.catalog(
        query = query,
        groupList = channelGroupListProvider(),
        favorites = favoriteChannelListProvider(),
        history = historyChannelListProvider(),
        epgList = epgListProvider(),
        epgSourceFollowIptv = Configs.epgSourceFollowIptv,
    )

    private fun epg(query: EpgQuery): EpgResult = McpReadModel.epg(
        query = query,
        epgList = epgListProvider(),
        defaultChannel = state.currentChannel,
        reserveList = Configs.epgChannelReserveList,
        epgSourceFollowIptv = Configs.epgSourceFollowIptv,
        resolveChannel = ::matchChannel,
    )

    private fun summaryOf(channel: Channel): ChannelSummary = McpReadModel.summaryOf(
        channel = channel,
        groupList = channelGroupListProvider(),
        favorites = favoriteChannelListProvider(),
        epgList = epgListProvider(),
        epgSourceFollowIptv = Configs.epgSourceFollowIptv,
    )

    // ---------------------------------------------------------------- 写

    private fun command(command: RemoteCommand): CommandResult = when (command.kind) {
        "change_channel" -> changeChannel(command)
        "change_line" -> changeLine(command)
        "seek" -> seek(command)
        "play_programme" -> playProgramme(command)
        "back_to_live" -> backToLive()
        "playback" -> playbackCommand(command)
        "switch_source" -> switchSource(command)
        else -> CommandResult(result = "unsupported", message = "不支持的命令: ${command.kind}")
    }

    private fun changeChannel(command: RemoteCommand): CommandResult {
        val groupList = channelGroupListProvider()
        if (groupList.channelList.isEmpty()) {
            return CommandResult(result = "not_ready", message = "频道表加载中，稍后重试")
        }

        if (command.direction != null) {
            val before = state.currentChannel
            when (command.direction) {
                "next" -> state.changeCurrentChannelToNext()
                "prev" -> state.changeCurrentChannelToPrev()
                else -> return CommandResult(result = "bad_request", message = "direction 只能是 next 或 prev")
            }
            if (state.currentChannel != before) notify("已切换到 ${state.currentChannel.name}")
            return CommandResult(result = "playing", status = status())
        }

        val raw = command.channel?.trim()
        if (raw.isNullOrEmpty()) {
            return CommandResult(result = "bad_request", message = "请提供 channel 或 direction")
        }

        return when (val resolution = resolveChannel(raw, groupList)) {
            is ChannelResolver.Resolution.Found -> {
                val targetChannel = resolution.channel
                if (command.line == null && targetChannel.lineList.isNotEmpty() &&
                    targetChannel.lineList.all { it.url in Configs.iptvChannelLineDisabledUrlList }
                ) {
                    val message = Globals.context.getString(R.string.ui_channel_all_lines_disabled)
                    Snackbar.show(message)
                    return CommandResult(result = "unsupported", message = message)
                }
                Configs.setChannelChangeScope(ChannelChangeSource.Auto)
                state.changeCurrentChannel(targetChannel, command.line)
                notify("已切换到 ${targetChannel.name}")
                CommandResult(result = "playing", status = status())
            }

            is ChannelResolver.Resolution.Ambiguous -> CommandResult(
                result = "ambiguous",
                message = "「$raw」匹配到多个频道，请指定其一：${
                    resolution.candidates.joinToString("、") { "${it.name}(${channelNumber(it) ?: "-"})" }
                }",
                candidates = resolution.candidates.map { summaryOf(it) },
            )

            ChannelResolver.Resolution.NotFound -> CommandResult(
                result = "not_found",
                message = "未找到频道「$raw」，可先调用 search_channels 确认名称",
            )
        }
    }

    private fun changeLine(command: RemoteCommand): CommandResult {
        val channel = state.currentChannel
        val lineCount = channel.lineList.size
        if (lineCount == 0) {
            return CommandResult(result = "unsupported", message = "${channel.name} 没有可用线路")
        }

        val disabledUrls = Configs.iptvChannelLineDisabledUrlList
        if (lineCount == 1 && command.index == null) {
            val message = if (channel.lineList[0].url in disabledUrls) {
                Globals.context.getString(R.string.ui_channel_all_lines_disabled)
            } else {
                "${channel.name} 只有一条线路"
            }
            return CommandResult(result = "unsupported", message = message)
        }
        val targetIdx = when {
            command.direction == "next" -> (0 until lineCount)
                .map { (state.currentChannelLineIdx + 1 + it) % lineCount }
                .firstOrNull { channel.lineList[it].url !in disabledUrls }
            command.direction == "prev" -> (0 until lineCount)
                .map { (state.currentChannelLineIdx - 1 - it + lineCount) % lineCount }
                .firstOrNull { channel.lineList[it].url !in disabledUrls }
            command.index != null -> command.index
            else -> return CommandResult(result = "bad_request", message = "请提供 index 或 direction")
        }
        if (targetIdx == null) {
            val message = if (channel.lineList.all { it.url in disabledUrls }) {
                Globals.context.getString(R.string.ui_channel_all_lines_disabled)
            } else {
                "没有更多可用线路"
            }
            return CommandResult(result = "unsupported", message = message)
        }
        if (targetIdx !in 0 until lineCount) {
            return CommandResult(result = "bad_request", message = "线路序号超出范围（0..${lineCount - 1}）")
        }
        state.changeCurrentChannel(channel, targetIdx)
        notify("已切换到第 ${targetIdx + 1} 条线路")
        return CommandResult(result = "playing", status = status())
    }

    private fun seek(command: RemoteCommand): CommandResult {
        val now = System.currentTimeMillis()
        val wallclock = isWallclockMode()

        if (command.positionSec != null) {
            if (wallclock) {
                return CommandResult(
                    result = "unsupported",
                    message = "当前在直播时移 / 回看，请用 offset_sec 或 time",
                )
            }
            videoState.seekTo((command.positionSec * 1000).coerceAtLeast(0))
            return CommandResult(result = "done", status = status())
        }

        val deltaMs: Long = when {
            command.offsetSec != null -> command.offsetSec * 1000

            command.time != null -> {
                if (!wallclock) {
                    return CommandResult(
                        result = "unsupported",
                        message = "当前不是直播时移 / 回看，请用 offset_sec 或 position_sec",
                    )
                }
                val targetMs = McpTime.parse(command.time, now)
                    ?: return CommandResult(result = "bad_request", message = "无法解析 time: ${command.time}")
                val currentMs = currentPositionMs()
                    ?: return CommandResult(result = "unsupported", message = "无法确定当前播放位置")
                targetMs - currentMs
            }

            else -> return CommandResult(
                result = "bad_request",
                message = "请提供 offset_sec、position_sec 或 time 之一",
            )
        }

        if (deltaMs == 0L) return CommandResult(result = "done", status = status())

        val playback = state.currentPlaybackEpgProgramme
        // 回看：目标必须落在当前节目区间内
        if (playback != null && !playback.isVirtual) {
            val currentMs = currentPositionMs()
                ?: return CommandResult(result = "unsupported", message = "无法确定当前播放位置")
            val target = currentMs + deltaMs
            if (target < playback.startAt || target > playback.endAt) {
                return CommandResult(
                    result = "unsupported",
                    message = "目标时间不在该节目区间内，可用 play_programme 换一个节目",
                )
            }
        }

        // 直播时移：向前越过了当前时刻就回直播
        if (wallclock && playback == null && deltaMs > 0) {
            val currentMs = currentPositionMs()
            if (currentMs != null && currentMs + deltaMs > now) return backToLive()
        }

        return if (onSeekByDelta(deltaMs)) {
            CommandResult(result = "done", status = status())
        } else {
            CommandResult(result = "unsupported", message = "当前线路不支持时移，或已到可跳转的边界")
        }
    }

    private fun playProgramme(command: RemoteCommand): CommandResult {
        val raw = command.channel?.trim()
        if (raw.isNullOrEmpty()) {
            return CommandResult(result = "bad_request", message = "请提供 channel")
        }
        val startRaw = command.start?.trim()
        if (startRaw.isNullOrEmpty()) {
            return CommandResult(result = "bad_request", message = "请提供节目开始时间 start")
        }

        val channel = when (val resolution = resolveChannel(raw, channelGroupListProvider())) {
            is ChannelResolver.Resolution.Found -> resolution.channel
            is ChannelResolver.Resolution.Ambiguous -> return CommandResult(
                result = "ambiguous",
                message = "「$raw」匹配到多个频道：${resolution.candidates.joinToString("、") { it.name }}",
                candidates = resolution.candidates.map { summaryOf(it) },
            )

            ChannelResolver.Resolution.NotFound -> return CommandResult(
                result = "not_found",
                message = "未找到频道「$raw」",
            )
        }

        val disabledUrls = Configs.iptvChannelLineDisabledUrlList
        if (channel.lineList.isNotEmpty() && channel.lineList.all { it.url in disabledUrls }) {
            val message = Globals.context.getString(R.string.ui_channel_all_lines_disabled)
            Snackbar.show(message)
            return CommandResult(result = "unsupported", message = message)
        }
        if (channel.lineList.none { it.url !in disabledUrls && it.supportPlayback }) {
            return CommandResult(result = "unsupported", message = "${channel.name} 的线路不支持回看")
        }

        val startMs = McpTime.parse(startRaw)
            ?: return CommandResult(result = "bad_request", message = "无法解析 start: $startRaw")
        val programme = epgListProvider()
            .match(channel, Configs.epgSourceFollowIptv)
            ?.programmeList
            ?.firstOrNull { kotlin.math.abs(it.startAt - startMs) < 60_000 }
            ?: return CommandResult(result = "not_found", message = "节目单里没有从 $startRaw 开始的节目")

        // 与节目指南点选回看同一入口
        Configs.setChannelChangeScope(ChannelChangeSource.Auto)
        state.changeCurrentChannel(channel, null, programme)
        notify("回看 ${channel.name}：${programme.title}")
        return CommandResult(result = "playing", status = status())
    }

    private fun backToLive(): CommandResult {
        state.playbackEndBackToLive()
        notify("已回到直播")
        return CommandResult(result = "playing", status = status())
    }

    private fun playbackCommand(command: RemoteCommand): CommandResult {
        when (command.action) {
            "play" -> videoState.play()
            "pause" -> videoState.pause()
            "toggle" -> if (videoState.isPlaying) videoState.pause() else videoState.play()
            null -> Unit
            else -> return CommandResult(result = "bad_request", message = "action 只能是 play/pause/toggle")
        }
        // 倍速只在点播和回看时生效，直播下传给内核也会被忽略
        command.speed?.let { videoState.setSpeed(it) }
        return CommandResult(result = "done", status = status())
    }

    private fun switchSource(command: RemoteCommand): CommandResult {
        val name = command.source?.trim()?.takeIf { it.isNotEmpty() }
            ?: command.index?.let { idx -> Configs.iptvSourceList.getOrNull(idx)?.name }
            ?: return CommandResult(result = "bad_request", message = "请提供 source 或 index")

        return if (onSwitchSource(name)) {
            notify("已切换订阅源：$name")
            CommandResult(result = "done", status = status())
        } else {
            CommandResult(result = "not_found", message = "未找到订阅源「$name」，可用 list_sources 查看")
        }
    }

    /**
     * 电视端提示：家里人看着看着台被换了，得知道是谁换的。
     * 只在播放页可见（Snackbar 宿主已建立）时弹，并受设置里的开关控制。
     */
    private fun notify(message: String) {
        if (!Configs.mcpShowNotice) return
        if (!SnackbarUIState.isInitialized()) return
        Snackbar.show("AI 助手：$message", id = "mcp_notice")
    }

    // ---------------------------------------------------------------- 频道解析

    private fun resolveChannel(raw: String, groupList: ChannelGroupList): ChannelResolver.Resolution =
        ChannelResolver.resolve(
            raw = raw,
            channels = groupList.channelList,
            standardName = { ChannelAlias.standardChannelName(it) },
        )

    private fun channelNumber(channel: Channel): Int? = ChannelResolver.numberOf(channel)

    private fun matchChannel(raw: String): Channel? =
        (resolveChannel(raw, channelGroupListProvider()) as? ChannelResolver.Resolution.Found)?.channel


    private inline fun <reified T> JsonElement.decode(): T =
        McpJson.decodeFromJsonElement(kotlinx.serialization.serializer<T>(), this)

    private fun encode(value: Any): JsonElement = when (value) {
        is PlayerStatus -> McpJson.encodeToJsonElement(PlayerStatus.serializer(), value)
        is CatalogResult -> McpJson.encodeToJsonElement(CatalogResult.serializer(), value)
        is EpgResult -> McpJson.encodeToJsonElement(EpgResult.serializer(), value)
        is CommandResult -> McpJson.encodeToJsonElement(CommandResult.serializer(), value)
        else -> JsonObject(emptyMap())
    }

    companion object {
        /** 播放控制面板 reloadPlaybackControllerPosition 的等价实现（MainContent.kt 那份） */
        fun playbackControllerPosition(
            playbackStartAt: Long,
            isVirtualPlayback: Boolean,
            reloadStartAt: Long,
            playerPosition: Long,
            isPlaying: Boolean,
            now: Long,
            epochAnchorMs: Long,
        ): Long {
            val normalized = normalizeEpoch(playerPosition, epochAnchorMs)
            if (reloadStartAt >= 0L) return reloadStartAt + normalized
            if (!isVirtualPlayback) return playbackStartAt + normalized
            if (isPlaying) return now
            return if (playerPosition >= playbackStartAt) playerPosition else now
        }

        private fun normalizeEpoch(playerPosition: Long, epochAnchorMs: Long): Long =
            if (playerPosition >= 1_000_000_000_000L && epochAnchorMs >= 1_000_000_000_000L) {
                (playerPosition - epochAnchorMs).coerceAtLeast(0L)
            } else {
                playerPosition
            }
    }
}
