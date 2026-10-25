@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.github.mytv.android.ui.screen.components.portrait

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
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
 * 四个角的圆角半径。用数值而不是 Shape，才能逐角做过渡动画（M3 Expressive 的 shape morph）。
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
 * 强调字重：在同一样式上加粗（Google Sans Flex Bold）。主题 Typography 已补齐 15 个 xxxEmphasized（同样是 Bold），
 * 新代码可直接用 MaterialTheme.typography.xxxEmphasized，效果相同。
 */
fun TextStyle.emphasized(): TextStyle = copy(fontWeight = FontWeight.Bold)

/**
 * 竖屏所有可点组件的底座。
 * - 点击/长按/按键统一走项目的 handleKeyEvents（CLAUDE.md 第 8 条），并打开涟漪（clickableNoIndication = false）。
 * - 同一个 interactionSource 驱动涟漪与按下时向 [pressedCorners] 的圆角形变；[corners] 随状态（选中、播放 / 暂停、开关）
 *   变化时也一并过渡，调用方传静态目标值即可。圆角走 [animatedCorners]（主题 fastSpatialSpec），颜色用 defaultEffectsSpec（不回弹）。
 * - 低性能设备不做按压形变（保持静止圆角），状态圆角与颜色直接跳变。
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
    // interactionSource 交给 handleKeyEvents：驱动涟漪与按下 / 聚焦时的触感反馈，这里再读按下态做圆角形变
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val lowPerformance = DevicePerformance.isLowPerformance
    val shapeProvider = animatedCorners(if (!lowPerformance && isPressed) pressedCorners else corners)
    val borderShape = remember(shapeProvider) {
        object : Shape {
            override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
                shapeProvider().createOutline(size, layoutDirection, density)
        }
    }
    val effectsSpec: FiniteAnimationSpec<Color> =
        if (lowPerformance) snap() else MaterialTheme.motionScheme.defaultEffectsSpec()

    val animatedColor by animateColorAsState(targetValue = color, animationSpec = effectsSpec, label = "container")
    val animatedContentColor by animateColorAsState(targetValue = contentColor, animationSpec = effectsSpec, label = "content")

    CompositionLocalProvider(LocalContentColor provides animatedContentColor) {
        Box(
            modifier = modifier
                .graphicsLayer {
                    shape = shapeProvider()
                    clip = true
                }
                .drawBehind { drawRect(animatedColor) }
                .then(if (border != null) Modifier.border(border, borderShape) else Modifier)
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
