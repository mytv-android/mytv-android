package top.yogiczy.mytv.tv.ui.screensold.channel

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
import top.yogiczy.mytv.tv.ui.utils.Configs
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.HazeInputScale
import dev.chrisbanes.haze.HazeProgressive
import dev.chrisbanes.haze.materials.HazeMaterials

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
    val colorScheme = MaterialTheme.colorScheme
    val currentStyle = LocalTextStyle.current
    val textStyle = remember(colorScheme, currentStyle) {
        currentStyle.copy(
            color = colorScheme.onSurface,
            shadow = Shadow(
                color = colorScheme.surfaceContainerHighest, offset = offset, blurRadius = 3f
            )
        )
    }
    val hazeState = hazeStateProvider()
    val hazeStyle = HazeMaterials.thin(MaterialTheme.colorScheme.tertiary)
    val hazeStyleInfo = HazeMaterials.ultraThin(MaterialTheme.colorScheme.surfaceContainerHighest)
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
        Modifier.hazeEffect(hazeState, hazeStyleInfo) {
            inputScale = if(android.os.Build.VERSION.SDK_INT == android.os.Build.VERSION_CODES.TIRAMISU) HazeInputScale.None else HazeInputScale.Auto
            progressive = HazeProgressive.verticalGradient(startIntensity = 0f, endIntensity = 1f)
        }
    }
    Box(modifier = modifier.fillMaxSize()) {
        ChannelNumber(
            modifier = Modifier
                .padding(top = childPadding.top, end = childPadding.end)
                .clip(MaterialTheme.shapes.medium)
                .hazeEffect(state = hazeState, style = hazeStyle){
                    inputScale = if(android.os.Build.VERSION.SDK_INT == android.os.Build.VERSION_CODES.TIRAMISU) HazeInputScale.None else HazeInputScale.Auto
                }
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