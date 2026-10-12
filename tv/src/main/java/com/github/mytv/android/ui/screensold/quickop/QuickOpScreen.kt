package com.github.mytv.android.ui.screensold.quickop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelList
import com.github.mytv.core.data.entities.epg.EpgList
import com.github.mytv.core.data.entities.epg.EpgList.Companion.recentProgramme
import com.github.mytv.core.data.entities.epg.EpgProgramme
import com.github.mytv.android.ui.material.VideoOverlayEdge
import com.github.mytv.android.ui.material.VideoOverlayScrim
import com.github.mytv.android.ui.material.VideoOverlayScrimDefaults
import com.github.mytv.android.ui.screen.live.channels.components.LiveChannelsChannelInfo
import com.github.mytv.android.ui.screen.settings.SettingsSubCategories
import com.github.mytv.android.ui.screensold.channel.ChannelScreenTopRight
import com.github.mytv.android.ui.screensold.components.rememberScreenAutoCloseState
import com.github.mytv.android.ui.screensold.quickop.components.QuickOpBtnList
import com.github.mytv.android.ui.screensold.videoplayer.player.VideoPlayer
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.tooling.PreviewWithLayoutGrids
import com.github.mytv.android.ui.utils.backHandler
import com.github.mytv.android.ui.utils.Configs
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import dev.chrisbanes.haze.HazeState
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens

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
    onShowVideoPlayerSuperResolution: () -> Unit = {},
    onShowVideoPlayerFrameInterpolation: () -> Unit = {},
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
            onShowVideoPlayerSuperResolution = onShowVideoPlayerSuperResolution,
            onShowVideoPlayerFrameInterpolation = onShowVideoPlayerFrameInterpolation,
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
private fun QuickOpScreenTop(
    modifier: Modifier = Modifier,
    hazeStateProvider: () -> HazeState = { HazeState() },
    channelNumberProvider: () -> String = { "" },
) {
    ChannelScreenTopRight(
        modifier = modifier,
        channelNumberProvider = channelNumberProvider,
        hazeState = hazeStateProvider(),
    )
}

/**
 * 底部渐变托住信息与按钮两行（高度 = 内容 + VerticalExtent）：信息与换台信息条同一套排版（标签保留），
 * 只少了简介与下一档；按钮在下，只有图标与文字。
 */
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
    onShowVideoPlayerSuperResolution: () -> Unit = {},
    onShowVideoPlayerFrameInterpolation: () -> Unit = {},
    onShowVideoTracks: () -> Unit = {},
    onShowAudioTracks: () -> Unit = {},
    onShowSubtitleTracks: () -> Unit = {},
    onShowMoreSettings: () -> Unit = {},
    onShowDashboardScreen: () -> Unit = {},
    onClearCache: () -> Unit = {},
    onUserAction: () -> Unit = {},
) {
    val epgSourceFollowIptv = Configs.epgSourceFollowIptv
    val childPadding = rememberChildPadding()
    val dynamicCinema = LocalDynamicCinemaTokens.current
    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth(),
        ) {
            VideoOverlayScrim(
                edge = VideoOverlayEdge.Bottom,
                hazeState = hazeStateProvider(),
                modifier = Modifier.matchParentSize(),
            )

            // 操作按钮贴近屏幕底边，只留 12dp（与改版前一致），不再垫整段安全区边距
            Column(
                modifier = Modifier.padding(top = VideoOverlayScrimDefaults.VerticalExtent, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                CompositionLocalProvider(LocalContentColor provides dynamicCinema.videoOverlay.content) {
                    LiveChannelsChannelInfo(
                        modifier = Modifier.padding(start = childPadding.start, end = childPadding.end),
                        channelProvider = currentChannelProvider,
                        channelLineIdxProvider = currentChannelLineIdxProvider,
                        recentEpgProgrammeProvider = {
                            epgListProvider().recentProgramme(currentChannelProvider(), epgSourceFollowIptv)
                        },
                        isInTimeShiftProvider = isInTimeShiftProvider,
                        currentPlaybackEpgProgrammeProvider = currentPlaybackEpgProgrammeProvider,
                        playerMetadataProvider = videoPlayerMetadataProvider,
                        showProgrammeDetail = false,
                    )
                }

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
                    onShowVideoPlayerSuperResolution = onShowVideoPlayerSuperResolution,
                    onShowVideoPlayerFrameInterpolation = onShowVideoPlayerFrameInterpolation,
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
}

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
