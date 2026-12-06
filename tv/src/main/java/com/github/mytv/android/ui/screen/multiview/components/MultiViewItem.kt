package com.github.mytv.android.ui.screen.multiview.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import com.github.mytv.android.R
import com.github.mytv.android.ui.material.Surface
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelLine
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.entities.epg.Epg
import com.github.mytv.core.data.entities.epg.EpgList
import com.github.mytv.core.data.entities.epg.EpgList.Companion.match
import com.github.mytv.core.data.entities.epg.EpgList.Companion.recentProgramme
import com.github.mytv.core.data.entities.epg.EpgProgramme
import com.github.mytv.core.data.entities.epg.EpgProgrammeReserve
import com.github.mytv.core.data.entities.epg.EpgProgrammeReserveList
import com.github.mytv.core.data.utils.ChannelUtil
import com.github.mytv.core.data.utils.Constants
import com.github.mytv.core.data.utils.Globals
import com.github.mytv.core.util.utils.urlHost
import com.github.mytv.android.ui.material.ConfirmDialog
import com.github.mytv.android.ui.material.SimplePopup
import com.github.mytv.android.ui.material.Snackbar
import com.github.mytv.android.ui.material.Visibility
import com.github.mytv.android.ui.material.rememberDebounceState
import com.github.mytv.android.ui.screen.channels.ChannelsScreen
import com.github.mytv.android.ui.screen.search.SearchScreen
import com.github.mytv.android.ui.screen.settings.settingsVM
import com.github.mytv.android.ui.screensold.channel.ChannelTempScreen
import com.github.mytv.android.ui.screensold.channelline.ChannelLineScreen
import com.github.mytv.android.ui.screensold.epg.EpgScreen
import com.github.mytv.android.ui.screensold.main.components.resolveAvailableLineIdx
import com.github.mytv.android.ui.screensold.videoplayer.VideoPlayerScreen
import com.github.mytv.android.ui.screensold.videoplayer.rememberVideoPlayerState
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.core.designsystem.Icon.Filled
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Locale

@Composable
fun MultiViewItem(
    modifier: Modifier = Modifier,
    channelGroupListProvider: () -> ChannelGroupList = { ChannelGroupList() },
    epgListProvider: () -> EpgList = { EpgList() },
    channelProvider: () -> Channel = { Channel() },
    viewIndexProvider: () -> Int = { 0 },
    viewCountProvider: () -> Int = { 0 },
    zoomInIndexProvider: () -> Int? = { null },
    onAddChannel: (Channel) -> Unit = {},
    onRemoveChannel: (Channel) -> Unit = {},
    onChangeChannel: (Channel) -> Unit = {},
    onZoomIn: () -> Unit = {},
    onZoomOut: () -> Unit = {},
    onMoveTo: (Int) -> Unit = {},
    onSaveScheme: () -> Unit = {},
    onSaveSchemeWithName: () -> Unit = {},
    onOpenSchemeList: () -> Unit = {},
    onApplyRecentFourChannels: () -> Unit = {},
) {
    val channel = channelProvider()
    val epgSourceFollowIptv = Configs.epgSourceFollowIptv
    val settings = settingsVM


    var channelInfoVisible by remember { mutableStateOf(false) }
    var isFocused by remember { mutableStateOf(false) }
    var isMuted by remember { mutableStateOf(true) }
    val channelInfoHide =
        rememberDebounceState(Constants.UI_TEMP_CHANNEL_SCREEN_SHOW_DURATION) {
            channelInfoVisible = false
        }

    var currentLineIdx by remember(channel) {
        mutableStateOf(
            resolveAvailableLineIdx(
                lineList = channel.lineList,
                playableUrlList = Configs.iptvChannelLinePlayableUrlList,
                playableHostList = Configs.iptvChannelLinePlayableHostList,
                disabledUrlList = Configs.iptvChannelLineDisabledUrlList,
            )
        )
    }
    var currentPlaybackEpgProgramme by remember { mutableStateOf<EpgProgramme?>(null) }

    val line = remember(channel, currentLineIdx) {
        channel.lineList.getOrNull(currentLineIdx)
    }
    val isWebViewLine = remember(line) {
        line?.hybridType == ChannelLine.HybridType.WebView
    }

    val supportPlayback = remember(line) { line?.supportPlayback == true }

    var actionsVisible by remember { mutableStateOf(false) }
    var moveVisible by remember { mutableStateOf(false) }
    // 删除分屏的二次确认：入口是播放画面上的单次 OK，容易误触
    var removeConfirmVisible by remember { mutableStateOf(false) }
    var addChannelVisible by remember { mutableStateOf(false) }
    var searchAndAddChannelVisible by remember { mutableStateOf(false) }
    var changeChannelVisible by remember { mutableStateOf(false) }
    var channelLineScreenVisible by remember { mutableStateOf(false) }
    var epgScreenVisible by remember { mutableStateOf(false) }

    val player = rememberVideoPlayerState(
        hybridTypeProvider = { if (isWebViewLine) ChannelLine.HybridType.WebView else ChannelLine.HybridType.None },
    )
    val onReady by rememberUpdatedState<() -> Unit> { channelInfoHide.send() }
    val onIsBuffering by rememberUpdatedState<(Boolean) -> Unit> { isBuffering ->
        if (isBuffering) channelInfoVisible = true
        channelInfoHide.send()
    }
    // 回调随频道/线路更新，但同一个播放器只订阅一次。
    val onError by rememberUpdatedState<() -> Unit> {
        val currentLine = line ?: return@rememberUpdatedState
        if (currentPlaybackEpgProgramme == null) {
            Configs.iptvChannelLinePlayableUrlList -= currentLine.url
            Configs.iptvChannelLinePlayableHostList -= currentLine.url.urlHost()
            val disabledUrls = Configs.iptvChannelLineDisabledUrlList
            val nextLineIdx = (currentLineIdx + 1 until channel.lineList.size)
                .firstOrNull { channel.lineList[it].url !in disabledUrls }
                ?: (0 until currentLineIdx)
                    .firstOrNull { channel.lineList[it].url !in disabledUrls }
            if (nextLineIdx != null) {
                currentLineIdx = nextLineIdx
            } else if (channel.lineList.all { it.url in disabledUrls }) {
                Snackbar.show(Globals.context.getString(R.string.ui_channel_all_lines_disabled))
            }
        }
    }
    DisposableEffect(player) {
        val readyListener: () -> Unit = { onReady() }
        val bufferingListener: (Boolean) -> Unit = { onIsBuffering(it) }
        val errorListener: () -> Unit = { onError() }
        player.onReady(readyListener)
        player.onIsBuffering(bufferingListener)
        player.onError(errorListener)
        onDispose {
            player.removeOnReadyListener(readyListener)
            player.removeOnIsBufferingListener(bufferingListener)
            player.removeOnErrorListener(errorListener)
        }
    }

    fun applyVolume() {
        // 静音压到 0，取消后回到设置里的播放器音量
        player.muted = isMuted
    }

    LaunchedEffect(channel, currentLineIdx) {
        currentPlaybackEpgProgramme = null
        channelInfoVisible = true
        channelInfoHide.send()
        val targetLine = line
        if (targetLine == null) {
            player.stop()
            if (channel.lineList.isNotEmpty()) {
                Snackbar.show(Globals.context.getString(R.string.ui_channel_all_lines_disabled))
            }
        } else {
            targetLine.proceedUrl = null
            player.prepare(targetLine)
        }
        applyVolume()
    }

    LaunchedEffect(isFocused) {
        if (isFocused) channelInfoVisible = true
        channelInfoHide.send()
    }

    LaunchedEffect(isMuted) {
        applyVolume()
    }

    val dynamicCinema = LocalDynamicCinemaTokens.current

    Surface(
        modifier = modifier
            .onFocusChanged { isFocused = it.isFocused || it.hasFocus }
            .handleKeyEvents(
                onSelect = { actionsVisible = true },
                onLongSelect = { moveVisible = true },
            ),
        isFocusable = true,
        // 格子按卡片规格：12dp、聚焦 1.04 缩放；画面盖住了底色，聚焦另画 2dp 反色描边（方案 B 用它自己的描边）
        color = dynamicCinema.pageCard,
        contentColor = MaterialTheme.colorScheme.onSurface,
        focusedBorder = dynamicCinema.focus.borderStroke ?: BorderStroke(2.dp, dynamicCinema.focus.container),
        shape = dynamicCinema.shapes.item,
        focusedScale = dynamicCinema.focus.scale,
    ) {
        if (line != null) {
            VideoPlayerScreen(
                state = player,
                forceTextureView = false,
                lineProvider = { line },
                closeTempChannelScreen = { channelInfoVisible = false },
                onSelect = { actionsVisible = true },
                onLongSelect = { moveVisible = true },
            )
        }

        // 静音角标：半透明黑底小标签，图标 + 文字「静音」
        if (player.volume == 0f) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(12.dp)
                    .height(28.dp)
                    .background(Color.Black.copy(alpha = 0.55f), dynamicCinema.shapes.tag)
                    .padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Filled.VolumeOff,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = Color.White,
                )
                Text(
                    text = stringResource(R.string.ui_multiview_action_mute),
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White,
                )
            }
        }

        Visibility({ channelInfoVisible && line != null }) {
            ChannelTempScreen(
                channelProvider = channelProvider,
                channelLineIdxProvider = { currentLineIdx },
                recentEpgProgrammeProvider = { epgListProvider().recentProgramme(channel, epgSourceFollowIptv) },
                playerMetadataProvider = { player.metadata },
                realtimeBitrateProvider = { player.realtimeBitrate },
            )
        }
    }


    SimplePopup(
        visibleProvider = { actionsVisible },
        onDismissRequest = { actionsVisible = false },
    ) {
        MultiViewItemActions(
            onDismissRequest = { actionsVisible = false },
            viewIndexProvider = viewIndexProvider,
            viewCountProvider = viewCountProvider,
            isZoomInProvider = { zoomInIndexProvider() == viewIndexProvider() },
            isPlayingProvider = { player.isPlaying },
            isMutedProvider = { isMuted },
            onAddChannel = {
                addChannelVisible = true
                actionsVisible = false
            },
            onSearchAndAddChannel = {
                searchAndAddChannelVisible = true
                actionsVisible = false
            },
            onChangeChannel = {
                changeChannelVisible = true
                actionsVisible = false
            },
            onRemoveChannel = {
                removeConfirmVisible = true
                actionsVisible = false
            },
            onViewZoomIn = {
                onZoomIn()
                actionsVisible = false
            },
            onViewZoomOut = {
                onZoomOut()
                actionsVisible = false
            },
            onVideoPlayerPlay = {
                player.play()
                actionsVisible = false
            },
            onVideoPlayerPause = {
                player.pause()
                actionsVisible = false
            },
            onVideoPlayerMute = {
                isMuted = true
                actionsVisible = false
            },
            onVideoPlayerUnMute = {
                isMuted = false
                actionsVisible = false
            },
            onVideoPlayerReload = {
                line?.let { player.prepare(it) }
                actionsVisible = false
            },
            onSwitchLine = {
                channelLineScreenVisible = true
                actionsVisible = false
            },
            onEpg = {
                epgScreenVisible = true
                actionsVisible = false
            },
            onSaveScheme = {
                onSaveScheme()
                actionsVisible = false
            },
            onSaveSchemeWithName = {
                onSaveSchemeWithName()
                actionsVisible = false
            },
            onOpenSchemeList = {
                onOpenSchemeList()
                actionsVisible = false
            },
            onApplyRecentFourChannels = {
                onApplyRecentFourChannels()
                actionsVisible = false
            },
        )
    }

    if (removeConfirmVisible) {
        ConfirmDialog(
            title = "删除分屏",
            text = "确定从多画面中删除「${channel.name}」所在的分屏？",
            confirmText = stringResource(R.string.ui_multiview_action_delete),
            onConfirm = { onRemoveChannel(channel) },
            onDismissRequest = { removeConfirmVisible = false },
        )
    }

    SimplePopup(
        visibleProvider = { moveVisible },
        onDismissRequest = { moveVisible = false },
    ) {
        MultiViewItemMove(
            onDismissRequest = { moveVisible = false },
            viewCountProvider = viewCountProvider,
            viewIndexProvider = viewIndexProvider,
            zoomInIndexProvider = zoomInIndexProvider,
            onMoveTo = {
                onMoveTo(it)
                moveVisible = false
            },
        )
    }

    SimplePopup(
        visibleProvider = { addChannelVisible },
        onDismissRequest = { addChannelVisible = false },
    ) {
        ChannelsScreen(
            channelGroupListProvider = channelGroupListProvider,
            onChannelSelected = { channel, _ ->
                onAddChannel(channel)
                addChannelVisible = false
            },
            epgListProvider = epgListProvider,
            onBackPressed = { addChannelVisible = false },
        )
    }

    SimplePopup(
        visibleProvider = { searchAndAddChannelVisible },
        onDismissRequest = { searchAndAddChannelVisible = false },
    ) {
        SearchScreen(
            channelGroupListProvider = channelGroupListProvider,
            onChannelSelected = {
                onAddChannel(it)
                searchAndAddChannelVisible = false
            },
            epgListProvider = epgListProvider,
            onBackPressed = { searchAndAddChannelVisible = false },
        )
    }

    SimplePopup(
        visibleProvider = { changeChannelVisible },
        onDismissRequest = { changeChannelVisible = false },
    ) {
        ChannelsScreen(
            channelGroupListProvider = channelGroupListProvider,
            onChannelSelected = { channel, _ ->
                onChangeChannel(channel)
                changeChannelVisible = false
            },
            epgListProvider = epgListProvider,
            onBackPressed = { changeChannelVisible = false },
        )
    }

    SimplePopup(
        visibleProvider = { channelLineScreenVisible },
        onDismissRequest = { channelLineScreenVisible = false },
    ) {
        ChannelLineScreen(
            channelProvider = { channel },
            currentLineProvider = { line ?: ChannelLine() },
            onLineSelected = { selectedLine ->
                channelLineScreenVisible = false
                currentLineIdx = channel.lineList.indexOf(selectedLine).coerceAtLeast(0)
            },
            onLineLongPressed = { selectedLine ->
                val disabledUrls = settings.iptvChannelLineDisabledUrlList
                settings.iptvChannelLineDisabledUrlList = if (selectedLine.url in disabledUrls) {
                    disabledUrls - selectedLine.url
                } else {
                    disabledUrls + selectedLine.url
                }
            },
            onClose = { channelLineScreenVisible = false },
        )
    }

    SimplePopup(
        visibleProvider = { epgScreenVisible },
        onDismissRequest = { epgScreenVisible = false },
    ) {
        EpgScreen(
            epgProvider = {
                epgListProvider().match(channel, epgSourceFollowIptv) ?: Epg.empty(channel)
            },
            epgProgrammeReserveListProvider = {
                EpgProgrammeReserveList(settings.epgChannelReserveList.filter {
                    it.channel == channel.name
                })
            },
            supportPlaybackProvider = { supportPlayback },
            currentPlaybackEpgProgrammeProvider = { currentPlaybackEpgProgramme },
            onEpgProgrammePlayback = { programme ->
                epgScreenVisible = false
                currentPlaybackEpgProgramme = programme
                val playbackLine = line
                if (playbackLine != null) {
                    playbackLine.proceedUrl = buildPlaybackUrl(playbackLine.url, playbackLine, programme)
                    player.prepare(playbackLine)
                }
            },
            onEpgProgrammeReserve = { programme ->
                val reserve = settings.epgChannelReserveList.firstOrNull { it.test(channel, programme) }
                if (reserve != null) {
                    settings.epgChannelReserveList =
                        EpgProgrammeReserveList(settings.epgChannelReserveList - reserve)
                } else {
                    settings.epgChannelReserveList =
                        EpgProgrammeReserveList(
                            settings.epgChannelReserveList + EpgProgrammeReserve(
                                channel = channel.name,
                                programme = programme.title,
                                startAt = programme.startAt,
                                endAt = programme.endAt,
                            )
                        )
                }
            },
            onEpgProgrammeLive = {
                epgScreenVisible = false
                currentPlaybackEpgProgramme = null
                line?.proceedUrl = null
                line?.let { player.prepare(it) }
            },
            onClose = { epgScreenVisible = false },
        )
    }
}

private fun buildPlaybackUrl(originalUrl: String, line: ChannelLine, programme: EpgProgramme): String {
    var url = originalUrl
    val playbackType = line.playbackType

    if (playbackType != null) {
        var playbackFormat = line.playbackFormat ?: ""
        if (playbackType <= 2) {
            if (playbackType == 2) {
                playbackFormat = "?utc={utc}&lutc={lutc}"
            }
            if (playbackType > 0) {
                if (URI(url).query.isNullOrBlank()) {
                    if (playbackFormat.startsWith("&")) {
                        playbackFormat = playbackFormat.replaceFirst("&", "?")
                    }
                } else {
                    if (playbackFormat.startsWith("?")) {
                        playbackFormat = playbackFormat.replaceFirst("?", "&")
                    }
                }
            }
        } else if (playbackType == 3) {
            try {
                val flussonicRegex = Regex(
                    "^(http[s]?://[^/]+)/([^/]+)/([^/]*)(mpegts|\\.m3u8)(\\?.+=.+)?$",
                    RegexOption.IGNORE_CASE,
                )
                val matchResult = flussonicRegex.matchEntire(url)
                    ?: throw IllegalArgumentException("Invalid Flussonic URL format: $url")
                val (host, channelId, listType, streamType, urlAppend) = matchResult.destructured
                val append = urlAppend
                val isCatchupTsStream = streamType.equals("mpegts", ignoreCase = true)
                playbackFormat = if (isCatchupTsStream) {
                    "$host/$channelId/timeshift_abs-\${start}.ts$append"
                } else {
                    val suffix = if (listType == "index") {
                        "timeshift_rel-{offset:1}.m3u8"
                    } else {
                        "$listType-timeshift_rel-{offset:1}.m3u8"
                    }
                    "$host/$channelId/$suffix$append"
                }
            } catch (_: Exception) {
                playbackFormat = url
            }
        } else if (playbackType == 4) {
            try {
                val xcRegex = Regex(
                    "^(http[s]?://[^/]+)/(?:live/)?([^/]+)/([^/]+)/([^/\\.]+)(\\.m3u[8]?)?$",
                    RegexOption.IGNORE_CASE,
                )
                val match = xcRegex.matchEntire(url)
                    ?: throw IllegalArgumentException("Invalid Xtream Codes URL format: $url")
                val host = match.groupValues[1]
                val username = match.groupValues[2]
                val password = match.groupValues[3]
                val channelId = match.groupValues[4]
                var extension = match.groupValues[5]
                if (extension.isBlank()) {
                    extension = ".ts"
                }
                playbackFormat =
                    "$host/timeshift/$username/$password/{duration:60}/{Y}-{m}-{d}:{H}-{M}/$channelId$extension"
            } catch (_: Exception) {
                playbackFormat = url
            }
        }
        val nowTime = System.currentTimeMillis()
        playbackFormat =
            ChannelUtil.replacePlaybackFormat(playbackFormat, programme.startAt, nowTime, programme.endAt) ?: ""
        url = when (playbackType) {
            0 -> playbackFormat
            1 -> "$url$playbackFormat"
            2 -> "$url$playbackFormat"
            3 -> playbackFormat
            4 -> playbackFormat
            else -> url
        }
    } else {
        val timeFormat = SimpleDateFormat("yyyyMMddHHmmss", Locale.getDefault())
        val query = listOf(
            "playseek=",
            timeFormat.format(programme.startAt),
            "-",
            timeFormat.format(programme.endAt),
        ).joinToString("")
        url = if (URI(url).query.isNullOrBlank()) "$url?$query" else "$url&$query"
        if (Configs.iptvPLTVToTVOD) {
            url = ChannelUtil.urlToCanPlayback(url)
        }
    }

    return url
}
