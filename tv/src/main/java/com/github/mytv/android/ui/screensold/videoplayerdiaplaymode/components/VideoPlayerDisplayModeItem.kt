package com.github.mytv.android.ui.screensold.videoplayerdiaplaymode.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.github.mytv.android.ui.screensold.components.OverlayListItem
import com.github.mytv.android.ui.screensold.videoplayer.VideoPlayerDisplayMode
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.focusOnLaunchedSaveable
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.ifElse

@Composable
fun VideoPlayerDisplayModeItem(
    modifier: Modifier = Modifier,
    displayModeProvider: () -> VideoPlayerDisplayMode = { VideoPlayerDisplayMode.ORIGINAL },
    isSelectedProvider: () -> Boolean = { false },
    onSelected: () -> Unit = {},
) {
    val displayMode = displayModeProvider()
    val isSelected = isSelectedProvider()

    OverlayListItem(
        modifier = modifier
            .ifElse(isSelected, Modifier.focusOnLaunchedSaveable())
            .handleKeyEvents(onSelect = onSelected),
        selected = isSelected,
        headline = displayMode.label,
    )
}

@Preview
@Composable
private fun VideoPlayerDisplayModeItemPreview() {
    MyTvTheme {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            VideoPlayerDisplayModeItem(
                displayModeProvider = { VideoPlayerDisplayMode.ORIGINAL },
                isSelectedProvider = { true },
            )

            VideoPlayerDisplayModeItem(
                displayModeProvider = { VideoPlayerDisplayMode.ORIGINAL },
            )
        }
    }
}