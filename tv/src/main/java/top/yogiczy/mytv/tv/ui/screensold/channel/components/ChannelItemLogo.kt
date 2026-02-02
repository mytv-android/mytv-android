package top.yogiczy.mytv.tv.ui.screensold.channel.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import coil3.compose.SubcomposeAsyncImage
import top.yogiczy.mytv.tv.ui.material.ProgressIndicator

@Composable
fun ChannelItemLogo(
    modifier: Modifier = Modifier,
    logoProvider: () -> String?,
) {
    SubcomposeAsyncImage(
        modifier = modifier,
        model = logoProvider(),
        contentDescription = null,
        loading = { ProgressIndicator() },
    )
}