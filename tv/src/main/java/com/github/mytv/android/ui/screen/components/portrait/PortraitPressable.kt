@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.github.mytv.android.ui.screen.components.portrait

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.github.mytv.android.ui.utils.DevicePerformance
import com.github.mytv.android.ui.utils.handleKeyEvents

/**
 * 四个角的圆角半径。用数值而不是 Shape，才能逐角做弹性动画（M3 Expressive 的 shape morph）。
 * 「全圆」请传组件高度的一半（例如 40dp 高传 20dp），不要传一个很大的数：
 * Compose 会把超出的圆角等比压缩，动画前半段就看不出变化。
 */
@Immutable
data class Corners(
    val topStart: Dp,
    val topEnd: Dp,
    val bottomEnd: Dp,
    val bottomStart: Dp,
) {
    companion object {
        fun all(radius: Dp) = Corners(radius, radius, radius, radius)
        fun vertical(top: Dp, bottom: Dp) = Corners(top, top, bottom, bottom)
        fun horizontal(start: Dp, end: Dp) = Corners(start, end, end, start)
    }
}

/** 分段列表规格（照 ListItemDefaults.segmentedShapes / ListTokens）：项间 2dp，组首尾外角 16dp，其余 4dp，按下与选中 16dp。 */
val SegmentedGap = 2.dp
val SegmentedSelectedCorners = Corners.all(16.dp)

fun segmentedCorners(index: Int, count: Int): Corners {
    val outer = 16.dp
    val inner = 4.dp
    return when {
        count <= 1 -> Corners.all(outer)
        index == 0 -> Corners.vertical(top = outer, bottom = inner)
        index == count - 1 -> Corners.vertical(top = inner, bottom = outer)
        else -> Corners.all(inner)
    }
}

/**
 * 竖屏容器色（列表项、磁贴、卡片）。竖屏页面底是主题背景：背景图，或 surfaceDim + 40% surfaceContainer 遮罩，
 * 与横屏 AppThemeWrapper 同一套画法。容器要比它亮一级才分得出层次：浅色取 surfaceContainerLowest，深色取 surfaceContainerHigh。
 */
@Composable
@ReadOnlyComposable
fun portraitContainerColor(): Color {
    val colors = MaterialTheme.colorScheme
    return if (colors.surface.luminance() > 0.5f) colors.surfaceContainerLowest else colors.surfaceContainerHigh
}

/** 容器里再嵌一层的小块（台标底、磁贴图标圆），与 [portraitContainerColor] 再拉开一级 */
@Composable
@ReadOnlyComposable
fun portraitInsetColor(): Color {
    val colors = MaterialTheme.colorScheme
    return if (colors.surface.luminance() > 0.5f) colors.surfaceContainer else colors.surfaceContainerHighest
}

/**
 * 强调字重。主题的 Typography 只定义了基线样式，MaterialTheme.typography.xxxEmphasized 会回落到系统默认字体，
 * 与周围的 HarmonyOS Sans 不是一个字族；竖屏一律在同一样式上加粗。
 */
fun TextStyle.emphasized(): TextStyle = copy(fontWeight = FontWeight.Bold)

/**
 * 竖屏所有可点组件的底座。
 * - 点击/长按/按键统一走项目的 handleKeyEvents（CLAUDE.md 第 8 条），并打开涟漪（clickableNoIndication = false）。
 * - 同一个 interactionSource 驱动按下时的圆角形变；圆角用主题的 fastSpatialSpec（expressive 方案自带回弹），
 *   颜色用 defaultEffectsSpec（不回弹）；低性能设备直接跳变。
 */
@Composable
fun PortraitPressable(
    modifier: Modifier = Modifier,
    corners: Corners,
    pressedCorners: Corners = corners,
    color: Color,
    contentColor: Color,
    border: BorderStroke? = null,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    contentAlignment: Alignment = Alignment.TopStart,
    content: @Composable BoxScope.() -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val target = if (isPressed) pressedCorners else corners
    val lowPerformance = DevicePerformance.isLowPerformance
    val spatialSpec: FiniteAnimationSpec<Dp> =
        if (lowPerformance) snap() else MaterialTheme.motionScheme.fastSpatialSpec()
    val effectsSpec: FiniteAnimationSpec<Color> =
        if (lowPerformance) snap() else MaterialTheme.motionScheme.defaultEffectsSpec()

    val topStart by animateDpAsState(targetValue = target.topStart, animationSpec = spatialSpec, label = "topStart")
    val topEnd by animateDpAsState(targetValue = target.topEnd, animationSpec = spatialSpec, label = "topEnd")
    val bottomEnd by animateDpAsState(targetValue = target.bottomEnd, animationSpec = spatialSpec, label = "bottomEnd")
    val bottomStart by animateDpAsState(targetValue = target.bottomStart, animationSpec = spatialSpec, label = "bottomStart")
    val animatedColor by animateColorAsState(targetValue = color, animationSpec = effectsSpec, label = "container")
    val animatedContentColor by animateColorAsState(targetValue = contentColor, animationSpec = effectsSpec, label = "content")
    val shape = RoundedCornerShape(topStart, topEnd, bottomEnd, bottomStart)

    CompositionLocalProvider(LocalContentColor provides animatedContentColor) {
        Box(
            modifier = modifier
                .clip(shape)
                .background(animatedColor)
                .then(if (border != null) Modifier.border(border, shape) else Modifier)
                .handleKeyEvents(
                    onSelect = onClick,
                    onLongSelect = onLongClick,
                    clickableNoIndication = false,
                    interactionSource = interactionSource,
                ),
            contentAlignment = contentAlignment,
            content = content,
        )
    }
}

/** 圆形图标按钮；按下时收成方圆（M3E 图标按钮的按压形变）。默认 48dp，满足触控目标。 */
@Composable
fun PortraitIconButton(
    imageVector: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    iconSize: Dp = 24.dp,
    color: Color = Color.Transparent,
    contentColor: Color = LocalContentColor.current,
    border: BorderStroke? = null,
    corners: Corners = Corners.all(size / 2),
    pressedCorners: Corners = Corners.all(size / 4),
) {
    PortraitPressable(
        modifier = modifier.size(size),
        corners = corners,
        pressedCorners = pressedCorners,
        color = color,
        contentColor = contentColor,
        border = border,
        onClick = onClick,
        contentAlignment = Alignment.Center,
    ) {
        Icon(imageVector, contentDescription = contentDescription, modifier = Modifier.size(iconSize))
    }
}
