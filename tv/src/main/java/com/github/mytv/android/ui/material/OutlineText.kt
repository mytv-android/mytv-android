package com.github.mytv.android.ui.material

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 描边文字：底层画一圈描边、上层正文压在上面，直接躺在视频画面上也不糊。
 * 左下角回看标、播放页右上角时钟共用。
 *
 * @param outlineColor 描边颜色，默认与正文同色但半透明，一圈描边把字形从画面里衬出来
 */
@Composable
fun OutlineText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color,
    outlineColor: Color = color.copy(alpha = 0.6f),
    outlineWidth: Dp = 1.dp,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
) {
    val strokeWidth = with(LocalDensity.current) { outlineWidth.toPx() }
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Text(
            text = text,
            style = style.copy(drawStyle = Stroke(width = strokeWidth, join = StrokeJoin.Round)),
            color = outlineColor,
            maxLines = maxLines,
            overflow = overflow,
        )
        Text(
            text = text,
            style = style,
            color = color,
            maxLines = maxLines,
            overflow = overflow,
        )
    }
}
