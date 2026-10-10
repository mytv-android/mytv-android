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
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.TextUnitType
import androidx.compose.ui.unit.dp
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
    val tagShape = LocalDynamicCinemaTokens.current.shapes.utility
    Box(
        modifier = modifier
            .ifElse(
                size == TagSize.Default,
                Modifier.height(22.dp),
                Modifier.height(24.dp),
            )
            .ifElse(
                outline,
                Modifier.border(1.dp, colors.containerColor, tagShape),
                Modifier.background(colors.containerColor, tagShape),
            )
            .padding(horizontal = 8.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            modifier = Modifier.align(Alignment.Center),
            style = when (size) {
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
    val tagShape = LocalDynamicCinemaTokens.current.shapes.utility
    Box(
        modifier = modifier
            .ifElse(
                size == TagSize.Default,
                Modifier.height(22.dp),
                Modifier.height(24.dp),
            )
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
                        TagSize.Default -> MaterialTheme.typography.labelMedium
                        TagSize.Large -> MaterialTheme.typography.labelLarge
                    },
                    color = colors.contentColor,
                )
            }
        }
    }
}

@Composable
fun Tag(
    tag: Any,
    isApplyAny: Boolean, // no actual use, just to distinguish from other Tag functions
    modifier: Modifier = Modifier,
    outline: Boolean = false,
    size: TagSize = TagSize.Default,
    colors: TagColors = TagDefaults.colors(),
) {
    when (tag) {
        is String -> Tag(
            text = tag as String,
            modifier = modifier,
            outline = outline,
            size = size,
            colors = colors,
        )

        is ImageVector -> Tag(
            imageVector = tag as ImageVector,
            modifier = modifier,
            outline = outline,
            size = size,
            colors = colors,
        )

        else -> {}
    }
}

enum class TagSize {
    Default, Large
}

data class TagColors(
    val containerColor: Color,
    val contentColor: Color,
)

object TagDefaults {
    @Composable
    fun colors(
        containerColor: Color = LocalDynamicCinemaTokens.current.surfaces.content,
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
