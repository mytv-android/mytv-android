package com.github.mytv.android.ui.screensold.channel.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import com.github.mytv.android.ui.material.ProgressIndicator

@Composable
fun ChannelItemLogo(
    modifier: Modifier = Modifier,
    logoProvider: () -> String?,
) {
    // SubcomposeAsyncImage 在列表里很贵；改用 AsyncImage + onState 追踪加载状态，
    // 没有子组合开销，loading 时显示 ProgressIndicator，行为与原版一致。
    var state by remember {
        mutableStateOf<AsyncImagePainter.State>(AsyncImagePainter.State.Empty)
    }
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        if (state is AsyncImagePainter.State.Empty || state is AsyncImagePainter.State.Loading) {
            ProgressIndicator()
        }
        AsyncImage(
            model = logoProvider(),
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            onState = { state = it },
        )
    }
}
