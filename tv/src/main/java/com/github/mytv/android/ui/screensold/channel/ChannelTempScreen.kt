package com.github.mytv.android.ui.screensold.channel

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.epg.EpgProgramme
import com.github.mytv.core.data.entities.epg.EpgProgrammeRecent
import com.github.mytv.android.ui.material.VideoOverlayEdge
import com.github.mytv.android.ui.material.VideoOverlayScrim
import com.github.mytv.android.ui.material.VideoOverlayScrimDefaults
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.ui.screen.live.channels.components.LiveChannelsChannelInfo
import com.github.mytv.android.ui.screensold.videoplayer.player.VideoPlayer
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.tooling.PreviewWithLayoutGrids
import dev.chrisbanes.haze.HazeState
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens

/**
 * 换台信息条：底部渐变（高度 = 内容 + VerticalExtent）+ 渐进 haze，信息直接放在渐变上。
 * 右上角不再重复显示频道号（那个位置只留给数字选台）。
 */
@Composable
fun ChannelTempScreen(
    modifier: Modifier = Modifier,
    hazeStateProvider: () -> HazeState = { HazeState() },
    channelProvider: () -> Channel = { Channel() },
    channelLineIdxProvider: () -> Int = { 0 },
    recentEpgProgrammeProvider: () -> EpgProgrammeRecent? = { null },
    isInTimeShiftProvider: () -> Boolean = { false },
    currentPlaybackEpgProgrammeProvider: () -> EpgProgramme? = { null },
    playerMetadataProvider: () -> VideoPlayer.Metadata = { VideoPlayer.Metadata() },
    realtimeBitrateProvider: () -> Int? = { null },
    isFavoriteProvider: () -> Boolean = { false },
    showProgrammeImage: Boolean = false,
) {
    val childPadding = rememberChildPadding()
    val dynamicCinema = LocalDynamicCinemaTokens.current

    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth(),
        ) {
            // 渐变只托住内容：内容上方再留 VerticalExtent 淡出
            VideoOverlayScrim(
                edge = VideoOverlayEdge.Bottom,
                hazeState = hazeStateProvider(),
                modifier = Modifier.matchParentSize(),
            )

            CompositionLocalProvider(LocalContentColor provides dynamicCinema.videoOverlay.content) {
                LiveChannelsChannelInfo(
                    modifier = Modifier.padding(
                        start = childPadding.start,
                        top = VideoOverlayScrimDefaults.VerticalExtent,
                        end = childPadding.end,
                        bottom = childPadding.bottom,
                    ),
                    channelProvider = channelProvider,
                    channelLineIdxProvider = channelLineIdxProvider,
                    recentEpgProgrammeProvider = recentEpgProgrammeProvider,
                    isInTimeShiftProvider = isInTimeShiftProvider,
                    currentPlaybackEpgProgrammeProvider = currentPlaybackEpgProgrammeProvider,
                    playerMetadataProvider = playerMetadataProvider,
                    realtimeBitrateProvider = realtimeBitrateProvider,
                    isFavoriteProvider = isFavoriteProvider,
                    showProgrammeImage = showProgrammeImage,
                )
            }
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun ChannelTempScreenPreview() {
    MyTvTheme {
        PreviewWithLayoutGrids {
            ChannelTempScreen(
                channelProvider = { Channel.EXAMPLE },
                recentEpgProgrammeProvider = { EpgProgrammeRecent.EXAMPLE },
            )
        }
    }
}
