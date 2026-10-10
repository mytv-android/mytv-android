package com.github.mytv.android.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Immutable
data class DynamicCinemaTokens(
    val surfaces: DynamicCinemaSurfaces = DynamicCinemaSurfaces(),
    val focus: DynamicCinemaFocus = DynamicCinemaFocus(),
    val shapes: DynamicCinemaShapes = DynamicCinemaShapes(),
    val spacing: DynamicCinemaSpacing = DynamicCinemaSpacing(),
    val motion: DynamicCinemaMotion = DynamicCinemaMotion(),
)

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

@Immutable
data class DynamicCinemaFocus(
    val container: Color = Color.Unspecified,
    val content: Color = Color.Unspecified,
    val border: Color = Color.Unspecified,
    val ringWidth: Dp = 2.dp,
    val scale: Float = 1.04f,
    val pressedScale: Float = 0.98f,
) {
    val borderStroke: BorderStroke
        get() = BorderStroke(ringWidth, border)
}

@Immutable
data class DynamicCinemaShapes(
    val hero: Shape = RoundedCornerShape(36.dp),
    val heroFocused: Shape = RoundedCornerShape(44.dp),
    val content: Shape = RoundedCornerShape(28.dp),
    val contentFocused: Shape = RoundedCornerShape(32.dp),
    val utility: Shape = RoundedCornerShape(18.dp),
    val utilityFocused: Shape = RoundedCornerShape(24.dp),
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
    val enableShapeMorph: Boolean = true,
)

val LocalDynamicCinemaTokens = staticCompositionLocalOf { DynamicCinemaTokens() }

fun dynamicCinemaTokens(
    colorScheme: ColorScheme,
    lowPerformance: Boolean,
): DynamicCinemaTokens {
    val motion = if (lowPerformance) {
        DynamicCinemaMotion(
            focusDurationMillis = 0,
            panelDurationMillis = 0,
            heroDurationMillis = 0,
            enableScale = false,
            enableShapeMorph = false,
        )
    } else {
        DynamicCinemaMotion()
    }

    val shapes = if (lowPerformance) {
        DynamicCinemaShapes(
            hero = RoundedCornerShape(8.dp),
            heroFocused = RoundedCornerShape(8.dp),
            content = RoundedCornerShape(6.dp),
            contentFocused = RoundedCornerShape(6.dp),
            utility = RoundedCornerShape(4.dp),
            utilityFocused = RoundedCornerShape(4.dp),
        )
    } else {
        DynamicCinemaShapes()
    }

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
        focus = DynamicCinemaFocus(
            container = colorScheme.primaryContainer,
            content = colorScheme.onPrimaryContainer,
            border = colorScheme.primary,
            scale = if (lowPerformance) 1f else 1.04f,
            pressedScale = if (lowPerformance) 1f else 0.98f,
        ),
        shapes = shapes,
        spacing = DynamicCinemaSpacing(),
        motion = motion,
    )
}
