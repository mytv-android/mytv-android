package com.github.mytv.android.ui.screensold.videotracks

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.material3.Text
import com.github.mytv.android.ui.material.Drawer
import com.github.mytv.android.ui.material.DrawerDefaults
import com.github.mytv.android.ui.material.DrawerPosition
import com.github.mytv.android.ui.screensold.components.rememberScreenAutoCloseState
import com.github.mytv.android.ui.screensold.videoplayer.player.VideoPlayer
import com.github.mytv.android.ui.screensold.videotracks.components.VideoTrackItemList
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.tooling.PreviewWithLayoutGrids
import com.github.mytv.android.ui.utils.backHandler
import com.github.mytv.android.R
import androidx.compose.ui.res.stringResource
import dev.chrisbanes.haze.HazeState

@Composable
fun VideoTracksScreen(
    modifier: Modifier = Modifier,
    trackListProvider: () -> List<VideoPlayer.Metadata.Video> = { emptyList() },
    onTrackChanged: (VideoPlayer.Metadata.Video?) -> Unit = {},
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
        header = { Text(stringResource(R.string.ui_channel_view_video_track)) },
    ) {
        VideoTrackItemList(
            modifier = Modifier.fillMaxWidth(),
            trackListProvider = trackListProvider,
            onSelected = onTrackChanged,
            onUserAction = { screenAutoCloseState.active() },
        )
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun VideoTracksScreenPreview() {
    MyTvTheme {
        PreviewWithLayoutGrids {
            VideoTracksScreen(
                trackListProvider = {
                    listOf(
                        VideoPlayer.Metadata.Video(
                            width = 1920,
                            height = 1080,
                            bitrate = 5_000_000,
                            frameRate = 50f,
                        ),
                        VideoPlayer.Metadata.Video(
                            width = 1280,
                            height = 720,
                            bitrate = 1_000_000,
                            isSelected = true,
                        )
                    )
                },
            )
        }
    }
}