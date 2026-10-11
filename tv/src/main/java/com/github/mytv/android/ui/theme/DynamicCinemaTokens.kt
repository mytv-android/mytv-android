package com.github.mytv.android.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Immutable
data class DynamicCinemaTokens(
    val surfaces: DynamicCinemaSurfaces = DynamicCinemaSurfaces(),
    val focus: DynamicCinemaFocus = DynamicCinemaFocus(),
    val state: DynamicCinemaState = DynamicCinemaState(),
    val videoOverlay: DynamicCinemaVideoOverlay = DynamicCinemaVideoOverlay(),
    val shapes: DynamicCinemaShapes = DynamicCinemaShapes(),
    val alpha: DynamicCinemaAlpha = DynamicCinemaAlpha(),
    val spacing: DynamicCinemaSpacing = DynamicCinemaSpacing(),
    val motion: DynamicCinemaMotion = DynamicCinemaMotion(),
) {
    /** 电视页面容器（卡片、列表行静止态）：card 72%，透出主题背景。竖屏用不透明的 [DynamicCinemaState.card]。 */
    val pageCard: Color
        get() = state.card.copy(alpha = alpha.page)
}

@Immutable
data class DynamicCinemaSurfaces(
    val background: Color = Color.Unspecified,
    val content: Color = Color.Unspecified,
    val contentHigh: Color = Color.Unspecified,
    val overlay: Color = Color.Unspecified,
    val overlayContent: Color = Color.Unspecified,
    val hero: Color = Color.Unspecified,
    val heroContent: Color = Color.Unspecified,
)

/**
 * 电视焦点。方案 A（反色聚光）：inverseSurface / inverseOnSurface，强调 inversePrimary，无描边；
 * 方案 B（主题色容器）：primaryContainer / onPrimaryContainer，强调 primary，2dp primary 描边。
 * 切换方案只改本文件的 [TV_FOCUS_SCHEME]。聚焦永远盖过已选，任何组件不要用焦点色表达“选中”。
 */
@Immutable
data class DynamicCinemaFocus(
    val container: Color = Color.Unspecified,
    val content: Color = Color.Unspecified,
    val accent: Color = Color.Unspecified,
    val border: Color = Color.Unspecified,
    val ringWidth: Dp = 2.dp,
    /** 只给卡片与磁贴用（1.04）；低性能为 1 */
    val scale: Float = 1.04f,
    val pressedScale: Float = 0.98f,
) {
    /** 方案 A 返回 null（不画描边），方案 B 返回 2dp 描边 */
    val borderStroke: BorderStroke?
        get() = if (border.isSpecified && border.alpha > 0f) BorderStroke(ringWidth, border) else null
}

/** 已选 / 状态色，与焦点彻底分开 */
@Immutable
data class DynamicCinemaState(
    /** 卡片、列表行容器：深色 surfaceContainerHigh，浅色 surfaceContainerLowest（不透明） */
    val card: Color = Color.Unspecified,
    /** 已选：secondaryContainer */
    val selected: Color = Color.Unspecified,
    /** 已选内容：onSecondaryContainer */
    val onSelected: Color = Color.Unspecified,
    /** 直播、进度、正在播放：primary */
    val live: Color = Color.Unspecified,
)

/**
 * 视频上的浮层（电视播放页所有面板、信息条、工具栏、时钟、提示条）。
 * 浮层固定深色，不随浅色主题变白：文字、强调色、焦点胶囊都按深色底取值。
 */
@Immutable
data class DynamicCinemaVideoOverlay(
    /** 边缘渐变的深色（不透明值，渐变自己带透明度）：深色主题 surfaceContainerLowest，浅色主题由 inverseSurface 压暗 */
    val scrim: Color = Color.Unspecified,
    /** 主文字 */
    val content: Color = Color.Unspecified,
    /** 次要文字（content 74%） */
    val contentVariant: Color = Color.Unspecified,
    /** 已选 / 正在播放 / 进度 / 直播：深色主题 primary，浅色主题 inversePrimary */
    val accent: Color = Color.Unspecified,
    /** 进度轨道、分隔线（content 22%） */
    val track: Color = Color.Unspecified,
    /** 浮层里的焦点胶囊（浅色底深色字）；方案 B 时为 primaryContainer + 描边 */
    val focus: DynamicCinemaFocus = DynamicCinemaFocus(),
)

/** 固定形状：任何状态都不改形状（不再有 *Focused 变体）。低性能统一收成 4（面板 / 弹层 8）。 */
@Immutable
data class DynamicCinemaShapes(
    /** 对话框 20 */
    val panel: Shape = RoundedCornerShape(20.dp),
    /** 竖屏底部弹层，顶角 24 */
    val sheet: Shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    /** 英雄卡、正在播放卡 20 */
    val hero: Shape = RoundedCornerShape(20.dp),
    /** 卡片、列表行、磁贴、提示条、播放控制区按钮 12 */
    val item: Shape = RoundedCornerShape(12.dp),
    /** 分组列表外角 16 */
    val segOuter: Dp = 16.dp,
    /** 分组列表内角 4 */
    val segInner: Dp = 4.dp,
    /** 筛选 Chip、取值胶囊、节目指南节目块 8 */
    val chip: Shape = RoundedCornerShape(8.dp),
    /** 标签 6 */
    val tag: Shape = RoundedCornerShape(6.dp),
    /** 全圆：按钮、视频浮层里的焦点胶囊 */
    val pill: Shape = RoundedCornerShape(50),
)

/** 透明度三档 */
@Immutable
data class DynamicCinemaAlpha(
    /** 电视页面容器（card）0.72 */
    val page: Float = 0.72f,
    /** 实底面板（低性能时代替 haze）0.92 */
    val panel: Float = 0.92f,
    /** 弹窗遮罩（scrim）0.6 */
    val scrim: Float = 0.6f,
)

@Immutable
data class DynamicCinemaSpacing(
    val screenHorizontal: Dp = SAFE_AREA_HORIZONTAL_PADDING.dp,
    val screenVertical: Dp = SAFE_AREA_VERTICAL_PADDING.dp,
    val grid: Dp = LAYOUT_GRID_SPACING.dp,
    val section: Dp = 24.dp,
    val card: Dp = 16.dp,
    val compact: Dp = 8.dp,
)

@Immutable
data class DynamicCinemaMotion(
    val focusDurationMillis: Int = 200,
    val panelDurationMillis: Int = 150,
    val heroDurationMillis: Int = 360,
    val enableScale: Boolean = true,
)

val LocalDynamicCinemaTokens = staticCompositionLocalOf { DynamicCinemaTokens() }

private enum class FocusScheme {
    /** 方案 A：反色聚光 */
    Inverse,

    /** 方案 B：主题色容器 + 2dp primary 描边 */
    PrimaryContainer,
}

/** 电视焦点方案，一处切换 */
private val TV_FOCUS_SCHEME = FocusScheme.Inverse

fun dynamicCinemaTokens(
    colorScheme: ColorScheme,
    lowPerformance: Boolean,
): DynamicCinemaTokens {
    val isLight = colorScheme.surface.luminance() > 0.5f

    val motion = if (lowPerformance) {
        DynamicCinemaMotion(
            focusDurationMillis = 0,
            panelDurationMillis = 0,
            heroDurationMillis = 0,
            enableScale = false,
        )
    } else {
        DynamicCinemaMotion()
    }

    val shapes = if (lowPerformance) {
        val small = RoundedCornerShape(4.dp)
        DynamicCinemaShapes(
            panel = RoundedCornerShape(8.dp),
            sheet = RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp),
            hero = small,
            item = small,
            segOuter = 4.dp,
            segInner = 4.dp,
            chip = small,
            tag = small,
            pill = small,
        )
    } else {
        DynamicCinemaShapes()
    }

    val scale = if (lowPerformance) 1f else 1.04f
    val pressedScale = if (lowPerformance) 1f else 0.98f

    val focus = when (TV_FOCUS_SCHEME) {
        FocusScheme.Inverse -> DynamicCinemaFocus(
            container = colorScheme.inverseSurface,
            content = colorScheme.inverseOnSurface,
            accent = colorScheme.inversePrimary,
            border = Color.Transparent,
            scale = scale,
            pressedScale = pressedScale,
        )

        FocusScheme.PrimaryContainer -> DynamicCinemaFocus(
            container = colorScheme.primaryContainer,
            content = colorScheme.onPrimaryContainer,
            accent = colorScheme.primary,
            border = colorScheme.primary,
            scale = scale,
            pressedScale = pressedScale,
        )
    }

    // 视频浮层固定深色：深色主题里反色本来就是浅色胶囊；浅色主题的反色是深色，压在深色渐变上看不见，改用浅色容器
    val overlayFocus = when (TV_FOCUS_SCHEME) {
        FocusScheme.Inverse -> if (isLight) {
            DynamicCinemaFocus(
                container = colorScheme.surfaceContainerHigh,
                content = colorScheme.onSurface,
                accent = colorScheme.primary,
                border = Color.Transparent,
                scale = scale,
                pressedScale = pressedScale,
            )
        } else {
            focus
        }

        FocusScheme.PrimaryContainer -> DynamicCinemaFocus(
            container = colorScheme.primaryContainer,
            content = colorScheme.onPrimaryContainer,
            accent = colorScheme.onPrimaryContainer,
            border = colorScheme.primary,
            scale = scale,
            pressedScale = pressedScale,
        )
    }
    val overlayContent = if (isLight) colorScheme.inverseOnSurface else colorScheme.onSurface

    return DynamicCinemaTokens(
        surfaces = DynamicCinemaSurfaces(
            background = colorScheme.surfaceDim,
            content = colorScheme.surfaceContainer,
            contentHigh = colorScheme.surfaceContainerHigh,
            overlay = colorScheme.surfaceContainerHighest,
            overlayContent = colorScheme.onSurface,
            hero = colorScheme.primaryContainer,
            heroContent = colorScheme.onPrimaryContainer,
        ),
        focus = focus,
        state = DynamicCinemaState(
            card = if (isLight) colorScheme.surfaceContainerLowest else colorScheme.surfaceContainerHigh,
            selected = colorScheme.secondaryContainer,
            onSelected = colorScheme.onSecondaryContainer,
            live = colorScheme.primary,
        ),
        videoOverlay = DynamicCinemaVideoOverlay(
            scrim = if (isLight) lerp(colorScheme.inverseSurface, Color.Black, 0.6f)
            else colorScheme.surfaceContainerLowest,
            content = overlayContent,
            contentVariant = overlayContent.copy(alpha = 0.74f),
            accent = if (isLight) colorScheme.inversePrimary else colorScheme.primary,
            track = overlayContent.copy(alpha = 0.22f),
            focus = overlayFocus,
        ),
        shapes = shapes,
        alpha = DynamicCinemaAlpha(),
        spacing = DynamicCinemaSpacing(),
        motion = motion,
    )
}
