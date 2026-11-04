package com.github.mytv.android.ui.material

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.TextUnitType
import androidx.compose.ui.unit.dp
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.contentColorFor
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.ifElse

@Composable
fun Tag(
    text: String,
    modifier: Modifier = Modifier,
    outline: Boolean = false,
    size: TagSize = TagSize.Default,
    colors: TagColors = TagDefaults.colors(),
) {
    val tagShape = LocalDynamicCinemaTokens.current.shapes.tag
    Box(
        modifier = modifier
            .height(size.height)
            .ifElse(
                outline,
                Modifier.border(1.dp, colors.containerColor, tagShape),
                Modifier.background(colors.containerColor, tagShape),
            )
            .padding(horizontal = if (size == TagSize.Small) 6.dp else 8.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            modifier = Modifier.align(Alignment.Center),
            style = when (size) {
                TagSize.Small -> MaterialTheme.typography.labelSmall
                TagSize.Default -> MaterialTheme.typography.labelMedium
                TagSize.Large -> MaterialTheme.typography.labelLarge
            },
            color = colors.contentColor,
        )
    }
}

@Composable
fun Tag(
    imageVector: ImageVector,
    modifier: Modifier = Modifier,
    outline: Boolean = false,
    size: TagSize = TagSize.Default,
    colors: TagColors = TagDefaults.colors(),
    text: String? = null,
    contentDescription: String? = null,
) = Tag(
    painter = rememberVectorPainter(imageVector),
    modifier = modifier,
    outline = outline,
    size = size,
    colors = colors,
    text = text,
    contentDescription = contentDescription,
)

@Composable
fun Tag(
    painter: Painter,
    modifier: Modifier = Modifier,
    outline: Boolean = false,
    size: TagSize = TagSize.Default,
    colors: TagColors = TagDefaults.colors(),
    text: String? = null,
    contentDescription: String? = null,
) {
    val tagShape = LocalDynamicCinemaTokens.current.shapes.tag
    Box(
        modifier = modifier
            .height(size.height)
            .ifElse(
                outline,
                Modifier.border(1.dp, colors.containerColor, tagShape),
                Modifier.background(colors.containerColor, tagShape),
            )
            .padding(horizontal = 4.dp, vertical = 1.dp),
    ) {
        Row(
            modifier = Modifier.align(Alignment.Center),
            horizontalArrangement = Arrangement.spacedBy(if (text == null) 0.dp else 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(
                painter = painter,
                contentDescription = if (text == null) contentDescription else null,
                colorFilter = ColorFilter.tint(colors.contentColor),
            )
            text?.let { label ->
                Text(
                    text = label,
                    style = when (size) {
                        TagSize.Small -> MaterialTheme.typography.labelSmall
                        TagSize.Default -> MaterialTheme.typography.labelMedium
                        TagSize.Large -> MaterialTheme.typography.labelLarge
                    },
                    color = colors.contentColor,
                )
            }
        }
    }
}

/** 标签高度：Small 20（设置行标题后的推荐 / Beta / 条件标签），Default 22，Large 24 */
enum class TagSize(val height: Dp) {
    Small(20.dp), Default(22.dp), Large(24.dp)
}

data class TagColors(
    val containerColor: Color,
    val contentColor: Color,
)

/**
 * 标签规格：6dp 圆角；Default 高 22，Large 高 24（换台信息条、快捷操作上的播放信息标签用 Large）。
 * 默认中性底：当前内容色 10%，文字跟随内容色（页面上即 onSurface 10%，聚焦行与视频浮层里自动跟着变）。
 * 当前线路等“已选”标签传 state.selected / state.onSelected；播放信息标签沿用调用方传入的
 * secondaryContainer / tertiaryContainer 两组配色。
 */
object TagDefaults {
    @Composable
    fun colors(
        containerColor: Color = LocalContentColor.current.copy(alpha = 0.1f),
        contentColor: Color = contentColorFor(containerColor),
    ): TagColors = TagColors(containerColor, contentColor)
}

@Preview
@Composable
private fun TagPreview() {
    MyTvTheme {
        Row(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Tag("中 文")
            Tag("Label")
            Tag("中 文", size = TagSize.Large)
            Tag("Label", size = TagSize.Large)
            Tag("Label", outline = true)
            Tag("Label", outline = true, size = TagSize.Large)
        }
    }
}
