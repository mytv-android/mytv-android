package com.github.mytv.android.ui.material

import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.tooling.PreviewWithLayoutGrids
import com.github.mytv.android.ui.utils.DevicePerformance
import com.github.mytv.android.ui.utils.clickableNoIndication
import com.github.mytv.android.ui.utils.isPortraitLayout
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.blur.materials.HazeMaterials
import kotlinx.coroutines.launch

/**
 * 横屏：Start / End / Top / Bottom 是视频浮层——从该边缘升起、颜色跟随主题的渐变 + 渐进 haze（[VideoOverlayScrim]），
 * 不画面板底色与圆角边框，内容直接放在渐变上（文字用 videoOverlay.content）；渐变只比内容多 VideoOverlayScrimDefaults 的外延（侧边 / 上下）。
 * Center 是对话框：card 实底、20dp 圆角。
 * 竖屏：除 Top 外一律画成底部弹层（顶角 24）；传了 [hazeState] 时弹层用 haze，否则实底。
 * 进场：向内位移 16dp + 淡入（主题 motionScheme）；低性能 / API < 29 不做动画。
 * 退场没有动画：PopupContent 不可见时直接移除 Drawer，焦点交接时序不变。
 *
 * @param contentWidth 内容列宽（标题与内容共用），横屏选择面板用 [DrawerDefaults.NarrowContentWidth] /
 *   [DrawerDefaults.WideContentWidth]；不传时由内容自己决定宽度。竖屏弹层忽略此值，一律铺满。
 * @param backgroundAlpha 只作用于 Center 对话框的实底。
 * @param hazeState 播放页的 hazeState（MainContent 的 hazeSource）。不传或低性能时只画渐变 / 实底。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun Drawer(
    modifier: Modifier = Modifier,
    showProvider: () -> Boolean = { true },
    onDismissRequest: (() -> Unit)? = null,
    position: DrawerPosition = DrawerPosition.End,
    outerPadding: Dp = 24.dp,
    contentPadding: Dp = 20.dp,
    backgroundAlpha: Float = LocalDynamicCinemaTokens.current.alpha.panel,
    contentWidth: Dp = Dp.Unspecified,
    hazeState: HazeState? = null,
    header: @Composable (() -> Unit)? = null,
    content: @Composable () -> Unit = {},
) {
    if (!showProvider()) return

    val dynamicCinema = LocalDynamicCinemaTokens.current
    // 竖屏：除 Top 外一律按 M3 Bottom sheet 规格画成底部弹层。
    val asBottomSheet = isPortraitLayout() && position != DrawerPosition.Top
    val lowPerformance = DevicePerformance.isLowPerformance
    val animate = !lowPerformance && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    val motionScheme = MaterialTheme.motionScheme
    val enterAlpha = remember { Animatable(if (animate) 0f else 1f) }
    val enterOffset = remember { Animatable(if (animate) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (animate) {
            launch { enterAlpha.animateTo(1f, motionScheme.defaultEffectsSpec()) }
            launch { enterOffset.animateTo(0f, motionScheme.defaultSpatialSpec()) }
        }
    }
    // 从所在边缘向内滑入：(x, y) 方向
    val (slideX, slideY) = when (if (asBottomSheet) DrawerPosition.Bottom else position) {
        DrawerPosition.Start -> (if (rtl) 1f else -1f) to 0f
        DrawerPosition.End -> (if (rtl) -1f else 1f) to 0f
        DrawerPosition.Top -> 0f to -1f
        DrawerPosition.Bottom, DrawerPosition.Center -> 0f to 1f
    }
    val fadeInModifier = Modifier.graphicsLayer { alpha = enterAlpha.value }
    val slideInModifier = Modifier.graphicsLayer {
        val distance = enterOffset.value * DrawerSlideDistance.toPx()
        translationX = slideX * distance
        translationY = slideY * distance
    }

    val headerSlot: @Composable () -> Unit = {
        header?.let { nnHeader ->
            CompositionLocalProvider(
                // 弹层标题用 titleLarge（已是粗体），横屏面板用 titleLargeEmphasized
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
    }

    if (asBottomSheet) {
        val sheetShape = dynamicCinema.shapes.sheet
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(fadeInModifier)
                // Bottom sheet 遮罩：32% 黑色
                .background(BottomSheetScrim)
                .clickableNoIndication { onDismissRequest?.invoke() },
        ) {
            // widthIn → fillMaxWidth 写在调用方 modifier 之前：调用方给的 width(…) 因此失效，
            // 弹层永远铺满宽度（最宽 640dp），最高 75% 屏高
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
                    .maxHeightFraction(0.75f)
                    .then(modifier)
                    .then(slideInModifier)
                    .then(
                        if (hazeState != null && !lowPerformance) {
                            Modifier
                                .clip(sheetShape)
                                .hazeBlur(
                                    input = HazeInput.Backdrop(hazeState),
                                    style = HazeMaterials.thin(MaterialTheme.colorScheme.surfaceContainerHighest),
                                )
                        } else {
                            Modifier.background(MaterialTheme.colorScheme.surfaceContainerLow, sheetShape)
                        }
                    )
                    .clickableNoIndication { }
                    .padding(PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp)),
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    // 拖拽条：32×4dp、onSurfaceVariant 40%，上下各 22dp（只做视觉，关闭靠点遮罩与返回键）
                    Box(
                        modifier = Modifier
                            .padding(vertical = 22.dp)
                            .size(width = 32.dp, height = 4.dp)
                            .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f), CircleShape),
                    )

                    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
                        // 居中只给拖拽条：标题铺满宽度、左对齐
                        Box(modifier = Modifier.fillMaxWidth()) {
                            headerSlot()
                        }
                    }

                    FillWidthColumn(content)
                }
            }
        }
        return
    }

    val edge = when (position) {
        DrawerPosition.Start -> VideoOverlayEdge.Start
        DrawerPosition.End -> VideoOverlayEdge.End
        DrawerPosition.Top -> VideoOverlayEdge.Top
        DrawerPosition.Bottom -> VideoOverlayEdge.Bottom
        DrawerPosition.Center -> null
    }
    val positionModifier = when (position) {
        DrawerPosition.Start -> Modifier.fillMaxHeight()
        DrawerPosition.End -> Modifier.fillMaxHeight()
        DrawerPosition.Top -> Modifier.fillMaxWidth()
        DrawerPosition.Bottom -> Modifier.fillMaxWidth()
        DrawerPosition.Center -> Modifier
    }

    Layout(
        modifier = Modifier
            .fillMaxSize()
            .then(fadeInModifier)
            .clickableNoIndication { onDismissRequest?.invoke() },
        content = {
            if (edge != null) {
                VideoOverlayScrim(edge = edge, hazeState = hazeState)
            }

            Box(
                modifier = modifier
                    .then(positionModifier)
                    .then(slideInModifier)
                    .then(
                        if (edge == null) {
                            Modifier.background(
                                dynamicCinema.state.card.copy(alpha = backgroundAlpha),
                                dynamicCinema.shapes.panel,
                            )
                        } else {
                            Modifier
                        }
                    )
                    .clickableNoIndication { }
                    .padding(contentPadding),
            ) {
                CompositionLocalProvider(
                    LocalContentColor provides if (edge != null) dynamicCinema.videoOverlay.content
                    else dynamicCinema.surfaces.overlayContent,
                ) {
                    Column(
                        modifier = if (contentWidth.isSpecified) Modifier.width(contentWidth) else Modifier,
                    ) {
                        headerSlot()
                        content()
                    }
                }
            }
        },
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val outer = outerPadding.roundToPx()
        val panel = measurables.last().measure(
            Constraints(
                maxWidth = (width - outer * 2).coerceAtLeast(0),
                maxHeight = (height - outer * 2).coerceAtLeast(0),
            )
        )
        val panelX = when (position) {
            DrawerPosition.End -> width - outer - panel.width
            DrawerPosition.Center -> (width - panel.width) / 2
            else -> outer
        }
        val panelY = when (position) {
            DrawerPosition.Bottom -> height - outer - panel.height
            DrawerPosition.Center -> (height - panel.height) / 2
            else -> outer
        }
        // 渐变只托住内容，从屏幕边缘算起：侧边 = 内容列 + SideExtent，上下 = 内容 + VerticalExtent
        val scrim = if (edge != null) {
            val scrimConstraints = when (position) {
                DrawerPosition.Start, DrawerPosition.End -> Constraints.fixed(
                    width = (outer + panel.width + VideoOverlayScrimDefaults.SideExtent.roundToPx()).coerceAtMost(width),
                    height = height,
                )

                else -> Constraints.fixed(
                    width = width,
                    height = (outer + panel.height + VideoOverlayScrimDefaults.VerticalExtent.roundToPx()).coerceAtMost(height),
                )
            }
            measurables.first().measure(scrimConstraints)
        } else {
            null
        }

        layout(width, height) {
            if (scrim != null) {
                scrim.placeRelative(
                    x = if (position == DrawerPosition.End) width - scrim.width else 0,
                    y = if (position == DrawerPosition.Bottom) height - scrim.height else 0,
                )
            }
            panel.placeRelative(panelX, panelY)
        }
    }
}

object DrawerDefaults {
    /** 横屏选择面板内容列：窄档（画面比例、内核、视频 / 音频 / 字幕轨道，都是短标签） */
    val NarrowContentWidth = 240.dp

    /** 横屏选择面板内容列：宽档（线路、订阅源、超分 / 补帧、多屏操作，带链接或说明） */
    val WideContentWidth = 320.dp
}

private val DrawerSlideDistance = 16.dp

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