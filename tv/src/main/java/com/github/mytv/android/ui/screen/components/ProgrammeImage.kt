package com.github.mytv.android.ui.screen.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.github.mytv.android.ui.utils.DevicePerformance

/**
 * 节目图位（节目指南信息区、详情弹窗、网格缩略图、换台信息条共用）。
 * 底板颜色同 [ChannelLogo]：浅色主题 inverseSurface，深色主题 surfaceContainerLowest；
 * 图整张居中放进底板、不裁切：16:9 剧照正好铺满，竖版海报左右留底板，透明底的白色图标压在深色底上也看得清。
 * 尺寸由调用方用固定尺寸的 modifier 给出，Coil 按图位像素下采样解码，4K 原图不会整张解码。
 * 只用 AsyncImage（不用 SubcomposeAsyncImage）；加载中只显示底板，150ms 淡入，低性能档不淡入。
 * 加载失败时回调 [onError]，由调用方把图位整块收起（调用方用 remember(url) 记失败状态）。
 */
@Composable
fun ProgrammeImage(
    url: String,
    shape: Shape,
    modifier: Modifier = Modifier,
    onError: () -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    val isLight = colors.surface.luminance() > 0.5f
    val context = LocalContext.current
    val request = remember(context, url) {
        ImageRequest.Builder(context)
            .data(url)
            // 全局 ImageLoader 关了淡入，这里单独打开；低性能档保持不淡入
            .crossfade(if (DevicePerformance.isLowPerformance) 0 else 150)
            .build()
    }

    Box(
        modifier = modifier
            .clip(shape)
            .background(if (isLight) colors.inverseSurface else colors.surfaceContainerLowest),
    ) {
        AsyncImage(
            model = request,
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Fit,
            onError = { onError() },
        )
    }
}
