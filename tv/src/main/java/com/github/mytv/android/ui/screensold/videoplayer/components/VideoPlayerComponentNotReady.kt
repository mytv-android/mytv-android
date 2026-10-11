package com.github.mytv.android.ui.screensold.videoplayer.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.github.mytv.android.ui.screensold.videoplayer.player.NativeComponent
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.core.designsystem.Icon.Filled

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun VideoPlayerComponentNotReady(
    modifier: Modifier = Modifier,
    component: NativeComponent,
) {
    val videoOverlay = LocalDynamicCinemaTokens.current.videoOverlay

    // 与播放失败同一套：中心渐变托底，不画卡片
    VideoPlayerCenterOverlay(modifier = modifier) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                painter = painterResource(Filled.ErrorRes),
                contentDescription = null,
                modifier = Modifier.size(36.dp),
                tint = MaterialTheme.colorScheme.error,
            )

            Text(
                text = "${component.displayName}未就绪",
                style = MaterialTheme.typography.headlineSmallEmphasized,
                color = videoOverlay.content,
            )

            Text(
                text = "请前往设置下载${component.displayName}",
                style = MaterialTheme.typography.bodyMedium,
                color = videoOverlay.contentVariant,
            )
        }
    }
}
