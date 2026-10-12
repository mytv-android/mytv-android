package com.github.mytv.android.ui.screen.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.android.ui.screen.channels.components.ChannelsChannelItemLogo
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.utils.ifElse

/**
 * 横竖屏共用的台标位：16:9 深色底板，真实台标优先，频道号只在没有台标（关闭台标显示、加载失败）时兜底。
 * 台标源（默认 myTVlogo）多是透明底 + 白字的横版图（2:1、5:3），照电视的深色背景设计，放在浅色底上会看不见，
 * 所以不论深浅色主题一律垫深色底：浅色主题取 inverseSurface，深色主题取 surfaceContainerLowest，都带主题色调。
 * 宽度由调用方给（例如 Modifier.width(64.dp)），高度按 16:9 推出。
 * 圆角跟共享令牌的低性能规则走：低性能下令牌把小圆角统一收成 4dp（分组外角 segOuter 也变成 4），这里以它封顶。
 * 视频浮层上（换台信息条）台标直接放在渐变上、不加底板，那里直接用 ChannelsChannelItemLogo。
 * [plate] = false 时去掉底板（台标压在视频预览帧上时用），尺寸不变；兜底的频道号用白字，和台标一样照画面设计。
 */
@Composable
fun ChannelLogo(
    channelProvider: () -> Channel,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 8.dp,
    numberStyle: TextStyle = MaterialTheme.typography.labelLarge,
    plate: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    val isLight = colors.surface.luminance() > 0.5f
    val radius = cornerRadius.coerceAtMost(LocalDynamicCinemaTokens.current.shapes.segOuter)

    Box(
        modifier = modifier
            .aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(radius))
            .ifElse(plate, Modifier.background(if (isLight) colors.inverseSurface else colors.surfaceContainerLowest))
            .padding(horizontal = 6.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        ChannelsChannelItemLogo(modifier = Modifier.fillMaxSize(), channelProvider = channelProvider) {
            Text(
                text = channelProvider().no,
                style = numberStyle.copy(fontWeight = FontWeight.Bold),
                color = when {
                    !plate -> Color.White
                    isLight -> colors.inverseOnSurface
                    else -> colors.onSurface
                },
                maxLines = 1,
            )
        }
    }
}
