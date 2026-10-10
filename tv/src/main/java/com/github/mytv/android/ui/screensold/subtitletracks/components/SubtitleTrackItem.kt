package com.github.mytv.android.ui.screensold.subtitletracks.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.github.mytv.android.ui.material.ListItem
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import com.github.mytv.android.ui.screensold.videoplayer.player.VideoPlayer
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.focusOnLaunchedSaveable
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.ifElse

@Composable
fun SubtitleTrackItem(
    modifier: Modifier = Modifier,
    trackProvider: () -> VideoPlayer.Metadata.Subtitle = { VideoPlayer.Metadata.Subtitle() },
    onSelected: () -> Unit = {},
) {
    val track = trackProvider()

    ListItem(
        modifier = modifier
            .ifElse(track.isSelected == true, Modifier.focusOnLaunchedSaveable())
            .handleKeyEvents(onSelect = onSelected),
        selected = track.isSelected == true,
        headlineContent = { Text(track.shortLabel) },
        trailingContent = {
            RadioButton(selected = track.isSelected == true, onClick = {})
        },
    )
}

@Preview
@Composable
private fun SubtitleTrackItemPreview() {
    MyTvTheme {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            SubtitleTrackItem(
                trackProvider = {
                    VideoPlayer.Metadata.Subtitle(
                        bitrate = 10000,
                        language = "zh",
                    )
                },
            )

            SubtitleTrackItem(
                trackProvider = {
                    VideoPlayer.Metadata.Subtitle(
                        bitrate = 10000,
                        language = "en",
                        isSelected = true,
                    )
                },
            )
        }
    }
}