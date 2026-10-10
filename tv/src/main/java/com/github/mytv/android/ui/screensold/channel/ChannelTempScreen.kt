package com.github.mytv.android.ui.screensold.channel

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.tooling.preview.Preview
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.epg.EpgProgramme
import com.github.mytv.core.data.entities.epg.EpgProgrammeRecent
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.ui.screen.live.channels.components.LiveChannelsChannelInfo
import com.github.mytv.android.ui.screensold.channel.components.ChannelNumber
import com.github.mytv.android.ui.screensold.videoplayer.player.VideoPlayer
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.tooling.PreviewWithLayoutGrids
import dev.chrisbanes.haze.HazeState
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens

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
) {
    val childPadding = rememberChildPadding()
    val offset = Offset(0f, 0f)
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val currentStyle = LocalTextStyle.current
    val textStyle = remember(dynamicCinema, currentStyle) {
        currentStyle.copy(
            color = dynamicCinema.surfaces.overlayContent,
            shadow = Shadow(
                color = dynamicCinema.surfaces.overlay, offset = offset, blurRadius = 3f
            )
        )
    }
    val columnModifier = Modifier
        .background(
            brush = Brush.verticalGradient(
                colors = listOf(
                    dynamicCinema.surfaces.overlay.copy(alpha = 0f),
                    dynamicCinema.surfaces.overlay.copy(alpha = 0.7f),
                    dynamicCinema.surfaces.overlay,
                ),
            )
        )
    Box(modifier = modifier.fillMaxSize()) {
        ChannelNumber(
            modifier = Modifier
                .padding(top = childPadding.top, end = childPadding.end)
                .clip(MaterialTheme.shapes.medium)
                .background(dynamicCinema.surfaces.content)
                .align(Alignment.TopEnd),
            channelNumberProvider = { channelProvider().no },
        )

        CompositionLocalProvider(LocalTextStyle provides textStyle) {
            LiveChannelsChannelInfo(
                modifier = columnModifier
                    .align(Alignment.BottomStart)
                    .padding(childPadding.copy(bottom = childPadding.bottom / 4).paddingValues),
                channelProvider = channelProvider,
                channelLineIdxProvider = channelLineIdxProvider,
                recentEpgProgrammeProvider = recentEpgProgrammeProvider,
                isInTimeShiftProvider = isInTimeShiftProvider,
                currentPlaybackEpgProgrammeProvider = currentPlaybackEpgProgrammeProvider,
                playerMetadataProvider = playerMetadataProvider,
            )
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