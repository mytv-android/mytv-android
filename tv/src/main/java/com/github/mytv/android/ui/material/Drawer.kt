package com.github.mytv.android.ui.material

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.tooling.PreviewWithLayoutGrids
import com.github.mytv.android.ui.utils.clickableNoIndication
import com.github.mytv.android.ui.utils.isPortraitLayout

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun Drawer(
    modifier: Modifier = Modifier,
    showProvider: () -> Boolean = { true },
    onDismissRequest: (() -> Unit)? = null,
    position: DrawerPosition = DrawerPosition.End,
    outerPadding: Dp = 24.dp,
    contentPadding: Dp = 20.dp,
    backgroundAlpha: Float = 0.90f,
    header: @Composable (() -> Unit)? = null,
    content: @Composable () -> Unit = {},
) {
    if (!showProvider()) return

    val dynamicCinema = LocalDynamicCinemaTokens.current
    // 竖屏：除 Top 外一律按 M3 Bottom sheet 规格画成底部弹层。横屏完全保持原样。
    val asBottomSheet = isPortraitLayout() && position != DrawerPosition.Top
    val alignment = when (position) {
        DrawerPosition.Start -> Alignment.TopStart
        DrawerPosition.End -> Alignment.TopEnd
        DrawerPosition.Top -> Alignment.TopStart
        DrawerPosition.Bottom -> Alignment.BottomStart
        DrawerPosition.Center -> Alignment.Center
    }

    val positionModifier = when (position) {
        DrawerPosition.Start -> Modifier.fillMaxHeight()
        DrawerPosition.End -> Modifier.fillMaxHeight()
        DrawerPosition.Top -> Modifier.fillMaxWidth()
        DrawerPosition.Bottom -> Modifier.fillMaxWidth()
        DrawerPosition.Center -> Modifier
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            // Bottom sheet 遮罩：32% 黑色。横屏不加，保持原样。
            .then(if (asBottomSheet) Modifier.background(BottomSheetScrim) else Modifier)
            .padding(if (asBottomSheet) 0.dp else outerPadding)
            .clickableNoIndication { onDismissRequest?.invoke() },
    ) {
        val panelModifier = if (asBottomSheet) {
            // widthIn → fillMaxWidth 写在调用方 modifier 之前：调用方给的 width(…) 因此失效，
            // 弹层永远铺满宽度（最宽 640dp），最高 75% 屏高
            Modifier
                .align(Alignment.BottomCenter)
                .widthIn(max = 640.dp)
                .fillMaxWidth()
                .maxHeightFraction(0.75f)
                .then(modifier)
        } else {
            modifier
                .align(alignment)
                .then(positionModifier)
        }

        Box(
            modifier = panelModifier
                .background(
                    if (asBottomSheet) MaterialTheme.colorScheme.surfaceContainerLow
                    else dynamicCinema.surfaces.overlay.copy(backgroundAlpha),
                    if (asBottomSheet) BottomSheetShape else dynamicCinema.shapes.utility,
                )
                .clickableNoIndication { }
                .padding(
                    if (asBottomSheet) PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp)
                    else PaddingValues(contentPadding)
                ),
        ) {
            Column(
                horizontalAlignment = if (asBottomSheet) Alignment.CenterHorizontally else Alignment.Start,
            ) {
                if (asBottomSheet) {
                    // 拖拽条：32×4dp、onSurfaceVariant 40%，上下各 22dp（只做视觉，关闭靠点遮罩与返回键）
                    Box(
                        modifier = Modifier
                            .padding(vertical = 22.dp)
                            .size(width = 32.dp, height = 4.dp)
                            .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f), CircleShape),
                    )
                }

                header?.let { nnHeader ->
                    CompositionLocalProvider(
                        LocalContentColor provides if (asBottomSheet) MaterialTheme.colorScheme.onSurface
                        else dynamicCinema.surfaces.overlayContent,
                        // 弹层标题用主题字族的 titleLarge（已是粗体）；titleLargeEmphasized 会回落到系统字体
                        LocalTextStyle provides if (asBottomSheet) MaterialTheme.typography.titleLarge
                        else MaterialTheme.typography.titleLargeEmphasized
                    ) {
                        Box(
                            modifier = Modifier.padding(
                                top = if (asBottomSheet) 0.dp else 8.dp,
                                bottom = 16.dp,
                                start = 16.dp,
                                end = 16.dp
                            )
                        ) {
                            nnHeader()
                        }
                    }
                }

                if (asBottomSheet) FillWidthColumn(content) else content()
            }
        }
    }
}

/**
 * 竖屏弹层的内容区：子元素依次纵向排列，宽度约束钉成弹层宽度。
 * 电视端各弹层内容自带 width(268.dp) 这类固定宽度，普通 Column 下它们会缩在左边；
 * 宽度约束的最小值等于最大值时，width(…) 只能取这个值，于是一律铺满，无需逐个改调用方。
 */
@Composable
private fun FillWidthColumn(content: @Composable () -> Unit) {
    Layout(content = content) { measurables, constraints ->
        val width = constraints.maxWidth
        var remainingHeight = constraints.maxHeight
        val placeables = measurables.map { measurable ->
            measurable.measure(
                Constraints(
                    minWidth = width,
                    maxWidth = width,
                    minHeight = 0,
                    maxHeight = remainingHeight,
                )
            ).also { placeable ->
                if (remainingHeight != Constraints.Infinity) {
                    remainingHeight = (remainingHeight - placeable.height).coerceAtLeast(0)
                }
            }
        }
        layout(width, placeables.sumOf { it.height }.coerceAtMost(constraints.maxHeight)) {
            var y = 0
            placeables.forEach { placeable ->
                placeable.place(0, y)
                y += placeable.height
            }
        }
    }
}

private val BottomSheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
private val BottomSheetScrim = Color.Black.copy(alpha = 0.32f)

/** 把最大高度限制为父容器可用高度的 [fraction]，内容少时不撑满 */
private fun Modifier.maxHeightFraction(fraction: Float): Modifier = layout { measurable, constraints ->
    val maxHeight = if (constraints.hasBoundedHeight) {
        (constraints.maxHeight * fraction).toInt()
    } else {
        constraints.maxHeight
    }
    val placeable = measurable.measure(constraints.copy(minHeight = 0, maxHeight = maxHeight))
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
}

enum class DrawerPosition {
    Start, End, Top, Bottom, Center
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun DrawerPreviewStart() {
    MyTvTheme {
        PreviewWithLayoutGrids {
            Drawer(
                position = DrawerPosition.Start,
                header = { Text("Header") },
            )
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun DrawerPreviewEnd() {
    MyTvTheme {
        PreviewWithLayoutGrids {
            Drawer(
                position = DrawerPosition.End,
                header = { Text("Header") },
            )
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun DrawerPreviewTop() {
    MyTvTheme {
        PreviewWithLayoutGrids {
            Drawer(
                position = DrawerPosition.Top,
                header = { Text("Header") },
            )
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun DrawerPreviewBottom() {
    MyTvTheme {
        PreviewWithLayoutGrids {
            Drawer(
                position = DrawerPosition.Bottom,
                header = { Text("Header") },
            )
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun DrawerPreviewCenter() {
    MyTvTheme {
        PreviewWithLayoutGrids {
            Drawer(
                position = DrawerPosition.Center,
                header = { Text("Header") },
            )
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun DrawerPreviewBottomNoHeader() {
    MyTvTheme {
        PreviewWithLayoutGrids {
            Drawer(
                position = DrawerPosition.Bottom,
            ) {
                Text("Content")
            }
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun DrawerPreview() {
    MyTvTheme {
        AppScreen {
            Drawer(
                position = DrawerPosition.End,
                header = { Text("Header") },
            ) {
                Text("Content")
            }
        }
    }
}