package com.github.mytv.android.ui.screensold.videoplayer.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.github.mytv.android.ui.material.Surface
import com.github.mytv.android.ui.screensold.videoplayer.player.NativeComponent
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens

@Composable
fun VideoPlayerComponentNotReady(
    modifier: Modifier = Modifier,
    component: NativeComponent,
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current

    Surface(
        modifier = modifier,
        color = dynamicCinema.surfaces.overlay,
        contentColor = dynamicCinema.surfaces.overlayContent,
        shape = dynamicCinema.shapes.utility,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "${component.displayName}未就绪",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.error,
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "请前往设置下载${component.displayName}",
                style = MaterialTheme.typography.bodyMedium,
                color = dynamicCinema.surfaces.overlayContent.copy(alpha = 0.8f),
            )
        }
    }
}