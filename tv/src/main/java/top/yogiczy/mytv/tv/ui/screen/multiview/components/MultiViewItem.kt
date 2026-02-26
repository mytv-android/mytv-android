package top.yogiczy.mytv.tv.ui.screen.multiview.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import top.yogiczy.mytv.tv.ui.material.Surface
import top.yogiczy.mytv.core.data.entities.channel.Channel
import top.yogiczy.mytv.core.data.entities.channel.ChannelLine
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList
import top.yogiczy.mytv.core.data.entities.epg.EpgList
import top.yogiczy.mytv.core.data.entities.epg.EpgList.Companion.recentProgramme
import top.yogiczy.mytv.core.data.utils.Constants
import top.yogiczy.mytv.core.util.utils.urlHost
import top.yogiczy.mytv.tv.ui.material.SimplePopup
import top.yogiczy.mytv.tv.ui.material.Visibility
import top.yogiczy.mytv.tv.ui.material.rememberDebounceState
import top.yogiczy.mytv.tv.ui.rememberChildPadding
import top.yogiczy.mytv.tv.ui.screen.channels.ChannelsScreen
import top.yogiczy.mytv.tv.ui.screen.search.SearchScreen
import top.yogiczy.mytv.tv.ui.screen.settings.settingsVM
import top.yogiczy.mytv.tv.ui.screensold.channel.ChannelTempScreen
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.VideoPlayerScreen
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.rememberVideoPlayerState
import top.yogiczy.mytv.tv.ui.screensold.webview.WebViewScreen
import top.yogiczy.mytv.tv.ui.screensold.webview.WebViewScreen_X5
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents
import top.yogiczy.mytv.core.designsystem.Icon.Filled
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
) {
    val channel = channelProvider()
    val line = remember(channel) {
        channel.lineList.firstOrNull { line ->
            Configs.iptvChannelLinePlayableUrlList.contains(line.url)
        } ?: channel.lineList.firstOrNull { line ->
            Configs.iptvChannelLinePlayableHostList.contains(line.url.urlHost())
        } ?: channel.lineList.first()
    }
    val isWebViewLine = remember(line) {
        line.hybridType == ChannelLine.HybridType.WebView
    }
        
    val childPadding = rememberChildPadding()

    var channelInfoVisible by remember { mutableStateOf(false) }
    var isFocused by remember { mutableStateOf(false) }
    var isMuted by remember { mutableStateOf(true) }
    val channelInfoHide =
        rememberDebounceState(Constants.UI_TEMP_CHANNEL_SCREEN_SHOW_DURATION) {
            channelInfoVisible = false
        }

    var actionsVisible by remember { mutableStateOf(false) }
    var moveVisible by remember { mutableStateOf(false) }
    var addChannelVisible by remember { mutableStateOf(false) }
    var searchAndAddChannelVisible by remember { mutableStateOf(false) }
    var changeChannelVisible by remember { mutableStateOf(false) }
    val epgSourceFollowIptv = settingsVM.epgSourceFollowIptv
    
    val player = rememberVideoPlayerState()
    player.onReady { channelInfoHide.send() }
    player.onIsBuffering { isBuffering ->
        if (isBuffering) channelInfoVisible = true
        channelInfoHide.send()
    }

    val isX5Available = com.tencent.smtt.sdk.QbSdk.canLoadX5(LocalContext.current)

    fun applyVolume() {
        player.volume = if (isMuted) 0f else 1f
    }

    LaunchedEffect(channel) {
        channelInfoVisible = true
        player.prepare(line)
        applyVolume()
    }

    LaunchedEffect(isFocused) {
        if (isFocused) channelInfoVisible = true
        channelInfoHide.send()
    }

    LaunchedEffect(isMuted) {
        applyVolume()
    }

    Surface(
        modifier = modifier
            .onFocusChanged { isFocused = it.isFocused || it.hasFocus }
            .handleKeyEvents(
                onSelect = { actionsVisible = true },
                onLongSelect = { moveVisible = true },
            ),
        isFocusable = true,
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
        focusedColor = MaterialTheme.colorScheme.primary,
        focusedContentColor = MaterialTheme.colorScheme.onPrimary,
        focusedBorder = BorderStroke(2.dp, MaterialTheme.colorScheme.onSurface),
        focusedShadowElevation = 8.dp,
    ) {
        if (isWebViewLine) {
            if (Configs.webViewCore == Configs.WebViewCore.X5 && isX5Available) {
                WebViewScreen_X5(
                    lineProvider = { line },
                    state = player,
                    closeTempChannelScreen = { channelInfoVisible = false },
                )
            } else {
                WebViewScreen(
                    lineProvider = { line },
                    state = player,
                    closeTempChannelScreen = { channelInfoVisible = false },
                )
            }
        } else {
            VideoPlayerScreen(state = player, forceTextureView = false)
        }

        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(childPadding.top),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (player.volume == 0f) {
                Icon(
                    Filled.VolumeOff,
                    contentDescription = null,
                    modifier = Modifier.size(50.dp),
                )
            }
        }

        Visibility({ channelInfoVisible }) {
            ChannelTempScreen(
                channelProvider = channelProvider,
                channelLineIdxProvider = { channel.lineList.indexOf(line) },
                recentEpgProgrammeProvider = { epgListProvider().recentProgramme(channel, epgSourceFollowIptv) },
                playerMetadataProvider = { player.metadata },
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
                onRemoveChannel(channel)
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
                player.prepare(line)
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
            onChannelSelected = {
                onAddChannel(it)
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
            onChannelSelected = {
                onChangeChannel(it)
                changeChannelVisible = false
            },
            epgListProvider = epgListProvider,
            onBackPressed = { changeChannelVisible = false },
        )
    }
}
