package com.github.mytv.android.ui.screensold.channel.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.theme.MyTvTheme

/**
 * 频道号：视频浮层上的等宽数字，直接放在角落渐变上，不画色块。
 * 默认是右上角状态里的样式（titleLarge 常规字重、次要色）；数字选台由调用方传大号字与主色。
 */
@Composable
fun ChannelNumber(
    modifier: Modifier = Modifier,
    channelNumberProvider: () -> String = { "" },
    style: TextStyle = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Medium),
    color: Color = LocalDynamicCinemaTokens.current.videoOverlay.contentVariant,
) {
    val channelNumber = channelNumberProvider()
    if (channelNumber.isNotEmpty()) {
        Text(
            text = channelNumber,
            modifier = modifier,
            style = style.copy(fontFeatureSettings = "tnum"),
            color = color,
            maxLines = 1,
        )
    }
}

@Preview
@Composable
private fun ChannelNumberPreview() {
    MyTvTheme {
        ChannelNumber(channelNumberProvider = { "01" })
    }
}
