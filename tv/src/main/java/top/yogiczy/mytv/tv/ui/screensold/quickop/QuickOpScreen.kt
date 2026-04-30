package top.yogiczy.mytv.tv.ui.screensold.quickop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.toShape
import top.yogiczy.mytv.core.data.entities.channel.Channel
import top.yogiczy.mytv.core.data.entities.channel.ChannelList
import top.yogiczy.mytv.core.data.entities.epg.EpgList
import top.yogiczy.mytv.core.data.entities.epg.EpgList.Companion.recentProgramme
import top.yogiczy.mytv.core.data.entities.epg.EpgProgramme
import top.yogiczy.mytv.tv.ui.rememberChildPadding
import top.yogiczy.mytv.tv.ui.screen.live.channels.components.LiveChannelsChannelInfo
import top.yogiczy.mytv.tv.ui.screen.settings.SettingsSubCategories
import top.yogiczy.mytv.tv.ui.screen.settings.settingsVM
import top.yogiczy.mytv.tv.ui.screensold.channel.components.ChannelNumber
import top.yogiczy.mytv.tv.ui.screensold.components.rememberScreenAutoCloseState
import top.yogiczy.mytv.tv.ui.screensold.datetime.components.DateTimeDetail
import top.yogiczy.mytv.tv.ui.screensold.quickop.components.QuickOpBtnList
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.VideoPlayer
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.tooling.PreviewWithLayoutGrids
import top.yogiczy.mytv.tv.ui.utils.backHandler
import top.yogiczy.mytv.tv.ui.utils.Configs
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.HazeInputScale
import dev.chrisbanes.haze.HazeProgressive
import dev.chrisbanes.haze.materials.HazeMaterials

@androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
@Composable
fun QuickOpScreen(
    modifier: Modifier = Modifier,
    hazeStateProvider: () -> HazeState = { HazeState() },
    currentChannelProvider: () -> Channel = { Channel() },
    currentChannelLineIdxProvider: () -> Int = { 0 },
    currentChannelNumberProvider: () -> String = { "" },
    epgListProvider: () -> EpgList = { EpgList() },
    isInTimeShiftProvider: () -> Boolean = { false },
    currentPlaybackEpgProgrammeProvider: () -> EpgProgramme? = { null },
    videoPlayerMetadataProvider: () -> VideoPlayer.Metadata = { VideoPlayer.Metadata() },
    videoPlayerIndicatorProvider:()-> Boolean = { true },
    onShowIptvSource: () -> Unit = {},
    onShowEpg: () -> Unit = {},
    onShowChannelLine: () -> Unit = {},
    onShowVideoPlayerController: () -> Unit = {},
    onShowVideoPlayerDisplayMode: () -> Unit = {},
    onShowVideoPlayerCore: () -> Unit = {},
    onVideoPlayerForceSoftDecodeModified: () -> Unit = {},
    onShowVideoTracks: () -> Unit = {},
    onShowAudioTracks: () -> Unit = {},
    onShowSubtitleTracks: () -> Unit = {},
    onClearCache: () -> Unit = {},
    toSettingsScreen: (SettingsSubCategories?) -> Unit = {},
    toDashboardScreen: () -> Unit = {},
    onClose: () -> Unit = {},
) {
    val screenAutoCloseState = rememberScreenAutoCloseState(onTimeout = onClose)

    Box(
        modifier = modifier
            .backHandler { onClose() }
            .pointerInput(Unit) { detectTapGestures { onClose() } }
            .fillMaxSize(),
            // .background(MaterialTheme.colorScheme.background.copy(alpha = 0.2f)),
    ) {
        QuickOpScreenTop(
            modifier = Modifier.align(Alignment.TopEnd),
            hazeStateProvider = hazeStateProvider,
            channelNumberProvider = {
                currentChannelNumberProvider().padStart(2, '0')
            },
        )

        QuickOpScreenBottom(
            hazeStateProvider = hazeStateProvider,
            currentChannelProvider = currentChannelProvider,
            currentChannelLineIdxProvider = currentChannelLineIdxProvider,
            epgListProvider = epgListProvider,
            isInTimeShiftProvider = isInTimeShiftProvider,
            currentPlaybackEpgProgrammeProvider = currentPlaybackEpgProgrammeProvider,
            videoPlayerMetadataProvider = videoPlayerMetadataProvider,
            videoPlayerIndicatorProvider = videoPlayerIndicatorProvider,
            onShowIptvSource = onShowIptvSource,
            onShowEpg = onShowEpg,
            onShowChannelLine = onShowChannelLine,
            onShowVideoPlayerController = onShowVideoPlayerController,
            onShowVideoPlayerDisplayMode = onShowVideoPlayerDisplayMode,
            onShowVideoPlayerCore = onShowVideoPlayerCore,
            onVideoPlayerForceSoftDecodeModified = onVideoPlayerForceSoftDecodeModified,
            onShowVideoTracks = onShowVideoTracks,
            onShowAudioTracks = onShowAudioTracks,
            onShowSubtitleTracks = onShowSubtitleTracks,
            onShowMoreSettings = { toSettingsScreen(null) },
            onShowDashboardScreen = toDashboardScreen,
            onClearCache = onClearCache,
            onUserAction = { screenAutoCloseState.active() },
        )
    }
}

@Composable
@androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
private fun QuickOpScreenTop(
    modifier: Modifier = Modifier,
    hazeStateProvider: () -> HazeState = { HazeState() },
    channelNumberProvider: () -> String = { "" },
) {
    val childPadding = rememberChildPadding()
    val hazeState = hazeStateProvider()
    val hazeStyle = HazeMaterials.thin(MaterialTheme.colorScheme.tertiaryContainer)
    Box(modifier = modifier){
        Row(
            modifier = Modifier
                .padding(top = childPadding.top, end = childPadding.end)
                .clip(MaterialTheme.shapes.extraLarge)
                .hazeEffect(state = hazeState, style = hazeStyle) {
                    inputScale = if(android.os.Build.VERSION.SDK_INT == android.os.Build.VERSION_CODES.TIRAMISU) HazeInputScale.None else HazeInputScale.Auto
                }
                .padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChannelNumber(channelNumberProvider = channelNumberProvider)
            Box(
                modifier = Modifier
                    .clip(MaterialTheme.shapes.extraLarge)
                    .background(MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.8f))
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                DateTimeDetail()
            }
        }
    }
}

@Composable
private fun QuickOpScreenBottom(
    modifier: Modifier = Modifier,
    hazeStateProvider: () -> HazeState = { HazeState() },
    currentChannelProvider: () -> Channel = { Channel() },
    currentChannelLineIdxProvider: () -> Int = { 0 },
    epgListProvider: () -> EpgList = { EpgList() },
    isInTimeShiftProvider: () -> Boolean = { false },
    currentPlaybackEpgProgrammeProvider: () -> EpgProgramme? = { null },
    videoPlayerMetadataProvider: () -> VideoPlayer.Metadata = { VideoPlayer.Metadata() },
    videoPlayerIndicatorProvider:()-> Boolean = { true },
    onShowIptvSource: () -> Unit = {},
    onShowEpg: () -> Unit = {},
    onShowChannelLine: () -> Unit = {},
    onShowVideoPlayerController: () -> Unit = {},
    onShowVideoPlayerDisplayMode: () -> Unit = {},
    onShowVideoPlayerCore: () -> Unit = {},
    onVideoPlayerForceSoftDecodeModified: () -> Unit = {},
    onShowVideoTracks: () -> Unit = {},
    onShowAudioTracks: () -> Unit = {},
    onShowSubtitleTracks: () -> Unit = {},
    onShowMoreSettings: () -> Unit = {},
    onShowDashboardScreen: () -> Unit = {},
    onClearCache: () -> Unit = {},
    onUserAction: () -> Unit = {},
) {
    val childPadding = rememberChildPadding()
    val epgSourceFollowIptv = settingsVM.epgSourceFollowIptv
    val colorScheme = MaterialTheme.colorScheme
    val currentStyle = LocalTextStyle.current
    val textStyle = remember(colorScheme, currentStyle) { 
        currentStyle.copy(
            color = colorScheme.onSurface,
            shadow = Shadow(
                color = colorScheme.surfaceContainerHighest, offset = Offset(0f, 0f), blurRadius = 3f
            )
        ) 
    }
    val hazeState = hazeStateProvider()
    val hazeStyle = HazeMaterials.ultraThin(MaterialTheme.colorScheme.surfaceContainerHighest)
    val columnModifier = if(Configs.videoPlayerRenderMode == Configs.VideoPlayerRenderMode.SURFACE_VIEW) {
        Modifier.background(
            brush = Brush.verticalGradient(
                colors = listOf(
                    MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0f),// Color(0x00000000),
                    MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.7f),// Color(0xB4000000),
                    MaterialTheme.colorScheme.surfaceContainerHighest,// Color(0xF3000000),
                ),
                // start = Offset(0f, 0f),
                // end = Offset(0f, Float.POSITIVE_INFINITY),
            )
        )
    } else {
        Modifier.hazeEffect(hazeState, hazeStyle) {
            inputScale = if(android.os.Build.VERSION.SDK_INT == android.os.Build.VERSION_CODES.TIRAMISU) HazeInputScale.None else HazeInputScale.Auto
            progressive = HazeProgressive.verticalGradient(startIntensity = 0f, endIntensity = 1f)
        }
    }
    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = columnModifier
                .align(Alignment.BottomStart)
                .padding(bottom = childPadding.end / 4),
            // verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            LiveChannelsChannelInfo(
                modifier = Modifier.padding(start = childPadding.start, end = childPadding.end / 4),
                channelProvider = currentChannelProvider,
                channelLineIdxProvider = currentChannelLineIdxProvider,
                recentEpgProgrammeProvider = {
                    epgListProvider().recentProgramme(currentChannelProvider(), epgSourceFollowIptv)
                },
                isInTimeShiftProvider = isInTimeShiftProvider,
                currentPlaybackEpgProgrammeProvider = currentPlaybackEpgProgrammeProvider,
                playerMetadataProvider = videoPlayerMetadataProvider,
            )

            QuickOpBtnList(
                channelProvider = currentChannelProvider,
                channelLineIdxProvider = currentChannelLineIdxProvider,
                playerMetadataProvider = videoPlayerMetadataProvider,
                videoPlayerIndicatorProvider = videoPlayerIndicatorProvider,
                onShowIptvSource = onShowIptvSource,
                onShowEpg = onShowEpg,
                onShowChannelLine = onShowChannelLine,
                onShowVideoPlayerController = onShowVideoPlayerController,
                onShowVideoPlayerDisplayMode = onShowVideoPlayerDisplayMode,
                onShowVideoPlayerCore = onShowVideoPlayerCore,
                onVideoPlayerForceSoftDecodeModified = onVideoPlayerForceSoftDecodeModified,
                onShowMoreSettings = onShowMoreSettings,
                onShowVideoTracks = onShowVideoTracks,
                onShowAudioTracks = onShowAudioTracks,
                onShowDashboardScreen = onShowDashboardScreen,
                onShowSubtitleTracks = onShowSubtitleTracks,
                onClearCache = onClearCache,
                onUserAction = onUserAction,
            )
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun QuickOpScreenPreview() {
    MyTvTheme {
        PreviewWithLayoutGrids {
            QuickOpScreen(
                currentChannelProvider = { Channel.EXAMPLE },
                currentChannelNumberProvider = { "1" },
                epgListProvider = {
                    EpgList.example(ChannelList(listOf(Channel.EXAMPLE)))
                },
            )
        }
    }
}