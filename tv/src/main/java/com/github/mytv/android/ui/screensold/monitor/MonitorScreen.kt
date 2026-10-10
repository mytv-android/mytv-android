package com.github.mytv.android.ui.screensold.monitor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.ui.screensold.monitor.components.MonitorFps
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.tooling.PreviewWithLayoutGrids

@Composable
fun MonitorScreen(
    modifier: Modifier = Modifier,
) {
    val childPadding = rememberChildPadding()

    Box(modifier = modifier.fillMaxSize()) {
        MonitorFps(modifier = Modifier.padding(start = childPadding.start, top = childPadding.top))
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun MonitorScreenPreview() {
    MyTvTheme {
        PreviewWithLayoutGrids {
            MonitorScreen()
        }
    }
}