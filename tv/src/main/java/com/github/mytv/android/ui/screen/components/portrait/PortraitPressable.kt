@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.github.mytv.android.ui.screen.components.portrait

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.utils.DevicePerformance
import com.github.mytv.android.ui.utils.handleKeyEvents

/**
 * 四个角的圆角半径。圆角固定，任何状态（按下、选中）都不改形状。
 * 「全圆」请传组件高度的一半（例如 40dp 高传 20dp）。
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

/** 分段列表规格（照 ListItemDefaults.segmentedShapes / ListTokens）：项间 2dp，组首尾外角 16dp，其余 4dp；按下与选中不改圆角。 */
val SegmentedGap = 2.dp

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
 * 与电视同源：读共享令牌 state.card（电视页面上再叠 72% 透明度）。
 */
@Composable
@ReadOnlyComposable
fun portraitContainerColor(): Color = LocalDynamicCinemaTokens.current.state.card

/** 容器里再嵌一层的小块（台标底、磁贴图标圆），与 [portraitContainerColor] 再拉开一级 */
@Composable
@ReadOnlyComposable
fun portraitInsetColor(): Color {
    val colors = MaterialTheme.colorScheme
    return if (colors.surface.luminance() > 0.5f) colors.surfaceContainer else colors.surfaceContainerHighest
}

/**
 * 强调字重：在同一样式上加粗（HarmonyOS Sans Bold）。主题 Typography 已补齐 15 个 xxxEmphasized（同样是 Bold），
 * 新代码可直接用 MaterialTheme.typography.xxxEmphasized，效果相同。
 */
fun TextStyle.emphasized(): TextStyle = copy(fontWeight = FontWeight.Bold)

/**
 * 竖屏所有可点组件的底座。
 * - 点击/长按/按键统一走项目的 handleKeyEvents（CLAUDE.md 第 8 条），并打开涟漪（clickableNoIndication = false）：
 *   按下只有涟漪与状态叠层，圆角固定不形变。
 * - 颜色变化用 defaultEffectsSpec（不回弹）；低性能设备直接跳变。
 */
@Composable
fun PortraitPressable(
    modifier: Modifier = Modifier,
    corners: Corners,
    color: Color,
    contentColor: Color,
    border: BorderStroke? = null,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    contentAlignment: Alignment = Alignment.TopStart,
    content: @Composable BoxScope.() -> Unit,
) {
    // interactionSource 交给 handleKeyEvents：驱动涟漪与按下 / 聚焦时的触感反馈
    val interactionSource = remember { MutableInteractionSource() }
    val effectsSpec: FiniteAnimationSpec<Color> =
        if (DevicePerformance.isLowPerformance) snap() else MaterialTheme.motionScheme.defaultEffectsSpec()

    val animatedColor by animateColorAsState(targetValue = color, animationSpec = effectsSpec, label = "container")
    val animatedContentColor by animateColorAsState(targetValue = contentColor, animationSpec = effectsSpec, label = "content")
    val shape = remember(corners) {
        RoundedCornerShape(corners.topStart, corners.topEnd, corners.bottomEnd, corners.bottomStart)
    }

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

/** 圆形图标按钮，默认 48dp，满足触控目标。圆角固定，按下只有涟漪。 */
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
) {
    PortraitPressable(
        modifier = modifier.size(size),
        corners = corners,
        color = color,
        contentColor = contentColor,
        border = border,
        onClick = onClick,
        contentAlignment = Alignment.Center,
    ) {
        Icon(imageVector, contentDescription = contentDescription, modifier = Modifier.size(iconSize))
    }
}
