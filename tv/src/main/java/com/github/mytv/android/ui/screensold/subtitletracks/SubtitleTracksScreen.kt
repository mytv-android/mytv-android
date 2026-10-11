package com.github.mytv.android.ui.screensold.subtitletracks

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.material3.Text
import com.github.mytv.android.ui.material.Drawer
import com.github.mytv.android.ui.material.DrawerDefaults
import com.github.mytv.android.ui.material.DrawerPosition
import com.github.mytv.android.ui.screensold.components.rememberScreenAutoCloseState
import com.github.mytv.android.ui.screensold.subtitletracks.components.SubtitleTrackItemList
import com.github.mytv.android.ui.screensold.videoplayer.player.VideoPlayer
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.tooling.PreviewWithLayoutGrids
import com.github.mytv.android.ui.utils.backHandler
import com.github.mytv.android.R
import androidx.compose.ui.res.stringResource
import dev.chrisbanes.haze.HazeState

@Composable
fun SubtitleTracksScreen(
    modifier: Modifier = Modifier,
    trackListProvider: () -> List<VideoPlayer.Metadata.Subtitle> = { emptyList() },
    onTrackChanged: (VideoPlayer.Metadata.Subtitle?) -> Unit = {},
    hazeState: HazeState? = null,
    onClose: () -> Unit = {},
) {
    val screenAutoCloseState = rememberScreenAutoCloseState(onTimeout = onClose)

    Drawer(
        modifier = modifier.backHandler { onClose() },
        onDismissRequest = onClose,
        position = DrawerPosition.End,
        contentWidth = DrawerDefaults.NarrowContentWidth,
        hazeState = hazeState,
        header = { Text(stringResource(R.string.ui_channel_view_subtitle)) },
    ) {
        SubtitleTrackItemList(
            modifier = Modifier.fillMaxWidth(),
            trackListProvider = trackListProvider,
            onSelected = onTrackChanged,
            onUserAction = { screenAutoCloseState.active() },
        )
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SubtitleTracksScreenPreview() {
    MyTvTheme {
        PreviewWithLayoutGrids {
            SubtitleTracksScreen(
                trackListProvider = {
                    listOf(
                        VideoPlayer.Metadata.Subtitle(
                            bitrate = 10000,
                            language = "zh",
                        ),
                        VideoPlayer.Metadata.Subtitle(
                            bitrate = 10000,
                            language = "en",
                            isSelected = true,
                        )
                    )
                },
            )
        }
    }
}