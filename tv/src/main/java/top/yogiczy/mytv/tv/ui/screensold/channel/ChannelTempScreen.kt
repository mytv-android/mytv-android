package top.yogiczy.mytv.tv.ui.screensold.channel

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.tooling.preview.Preview
import top.yogiczy.mytv.core.data.entities.channel.Channel
import top.yogiczy.mytv.core.data.entities.epg.EpgProgramme
import top.yogiczy.mytv.core.data.entities.epg.EpgProgrammeRecent
import top.yogiczy.mytv.tv.ui.rememberChildPadding
import top.yogiczy.mytv.tv.ui.screen.live.channels.components.LiveChannelsChannelInfo
import top.yogiczy.mytv.tv.ui.screensold.channel.components.ChannelNumber
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.VideoPlayer
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.tooling.PreviewWithLayoutGrids

@Composable
fun ChannelTempScreen(
    modifier: Modifier = Modifier,
    channelProvider: () -> Channel = { Channel() },
    channelLineIdxProvider: () -> Int = { 0 },
    recentEpgProgrammeProvider: () -> EpgProgrammeRecent? = { null },
    isInTimeShiftProvider: () -> Boolean = { false },
    currentPlaybackEpgProgrammeProvider: () -> EpgProgramme? = { null },
    playerMetadataProvider: () -> VideoPlayer.Metadata = { VideoPlayer.Metadata() },
) {
    val childPadding = rememberChildPadding()
    val offset = Offset(0f, 0f)
    val textStyle = LocalTextStyle.current.copy(
        color = MaterialTheme.colorScheme.onTertiaryContainer,
        shadow = Shadow(
            color = MaterialTheme.colorScheme.tertiaryContainer, offset = offset, blurRadius = 3f
        )
    )
    Box(modifier = modifier.fillMaxSize()) {
        ChannelNumber(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = childPadding.top, end = childPadding.end),
            channelNumberProvider = { channelProvider().no },
        )

        CompositionLocalProvider(LocalTextStyle provides textStyle) {
            LiveChannelsChannelInfo(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .background(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0f),// Color(0x00000000),
                            // MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.3f),
                            // MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.5f),
                            // MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.6f),
                            // MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
                            // MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.8f),
                            MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),// Color(0xB4000000),
                            MaterialTheme.colorScheme.tertiaryContainer,// Color(0xF3000000),
                        ),
                        // startY = Offset(0f, 0f),
                        // endY = Offset(0f, Float.POSITIVE_INFINITY),
                        )
                    )
                    .padding(childPadding.copy(top = childPadding.top * 2).paddingValues),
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

@Preview(device = "id:Android TV (720p)")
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