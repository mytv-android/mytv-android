package com.github.mytv.android.ui.screensold.fusioncalibration

import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntRect
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** dp 坐标的矩形（以播放页根容器左上角为原点，不随从右到左镜像） */
internal data class CalibRect(val x: Float, val y: Float, val width: Float, val height: Float) {
    val bottom: Float get() = y + height

    fun toPx(density: Float): IntRect = IntRect(
        left = (x * density).roundToInt(),
        top = (y * density).roundToInt(),
        right = ((x + width) * density).roundToInt(),
        bottom = ((y + height) * density).roundToInt(),
    )
}

/** 电视（横屏）：预览窗、对照窗左右并排，下面依次是两条波形、偏移、按钮行 */
internal data class TvCalibGeometry(
    val preview: CalibRect,
    val compare: CalibRect,
    /** 顶栏、波形、偏移与按钮的左右边距 */
    val sidePadding: Float,
    val wavesTop: Float,
    val controlsTop: Float,
)

/** 竖屏：预览窗、对照窗上下排、与屏幕同宽；[preview] 为 null 时预览窗留在大屏分栏的第一栏 */
internal data class PortraitCalibGeometry(
    val preview: CalibRect?,
    val compare: CalibRect,
    val barTop: Float,
    /** 波形、偏移、按钮这一段（可滚动）的顶边 */
    val lowerTop: Float,
)

/**
 * 校准页的几何（dp）。预览窗就是播放页原来的视频容器挪进来的（见 [fusionCalibrationPreview]），
 * 校准页自己画的标签、对照窗与它用同一套算法，两边才对得齐。尺寸照设计稿（电视 960×540），
 * 屏幕矮时先缩窗口，给下面的波形和控件留够位置。
 */
internal object FusionCalibrationGeometry {
    const val TV_SIDE = 58f
    const val TV_HEADER_TOP = 10f
    const val TV_HEADER_HEIGHT = 64f
    const val TV_WINDOWS_TOP = 84f
    const val TV_WINDOW_GAP = 24f
    const val WAVES_GAP = 12f
    const val WAVES_HEIGHT = 54f

    /** 窗口下方要留的高度：12 + 波形 54 + 12 + 偏移 60 + 10 + 按钮 44 + 底边 24 */
    const val TV_LOWER = 216f
    const val TV_MIN_WINDOW_HEIGHT = 90f

    const val PORTRAIT_BAR = 64f
    const val PORTRAIT_WINDOW_GAP = 4f

    /** 竖屏窗口下方至少留的高度（波形、偏移、按钮），不够时这一段滚动 */
    const val PORTRAIT_LOWER = 300f
    const val PORTRAIT_MIN_WINDOW_HEIGHT = 120f

    fun tv(width: Float, height: Float): TvCalibGeometry {
        var windowWidth = (width - TV_SIDE * 2 - TV_WINDOW_GAP) / 2
        var windowHeight = windowWidth * 9 / 16
        val maxHeight = max(height - TV_WINDOWS_TOP - TV_LOWER, TV_MIN_WINDOW_HEIGHT)
        if (windowHeight > maxHeight) {
            windowHeight = maxHeight
            windowWidth = windowHeight * 16 / 9
        }
        val left = (width - windowWidth * 2 - TV_WINDOW_GAP) / 2
        val preview = CalibRect(left, TV_WINDOWS_TOP, windowWidth, windowHeight)
        val compare = CalibRect(left + windowWidth + TV_WINDOW_GAP, TV_WINDOWS_TOP, windowWidth, windowHeight)
        val wavesTop = preview.bottom + WAVES_GAP
        return TvCalibGeometry(
            preview = preview,
            compare = compare,
            sidePadding = TV_SIDE,
            wavesTop = wavesTop,
            controlsTop = wavesTop + WAVES_HEIGHT + WAVES_GAP,
        )
    }

    /**
     * @param topInset 顶边安全区（刘海、状态栏）
     * @param previewInline false = 大屏分栏：预览窗留在第一栏，这里只排对照窗
     */
    fun portrait(
        width: Float,
        height: Float,
        topInset: Float,
        bottomInset: Float,
        previewInline: Boolean,
    ): PortraitCalibGeometry {
        val windowsTop = topInset + PORTRAIT_BAR
        val count = if (previewInline) 2 else 1
        var windowWidth = width
        var windowHeight = width * 9 / 16
        val available = height - bottomInset - windowsTop - PORTRAIT_LOWER - PORTRAIT_WINDOW_GAP * (count - 1)
        if (windowHeight * count > available) {
            windowHeight = max(available / count, PORTRAIT_MIN_WINDOW_HEIGHT)
            windowWidth = min(width, windowHeight * 16 / 9)
            windowHeight = windowWidth * 9 / 16
        }
        val left = (width - windowWidth) / 2
        val preview = if (previewInline) CalibRect(left, windowsTop, windowWidth, windowHeight) else null
        val compareTop = preview?.let { it.bottom + PORTRAIT_WINDOW_GAP } ?: windowsTop
        val compare = CalibRect(left, compareTop, windowWidth, windowHeight)
        return PortraitCalibGeometry(
            preview = preview,
            compare = compare,
            barTop = topInset,
            lowerTop = compare.bottom + WAVES_GAP,
        )
    }

    /**
     * 预览窗在根容器里的位置（px）。大屏分栏时返回 null：预览窗留在第一栏原处（portraitPaneVideo），
     * 校准页的其余部分排在第二栏。
     */
    fun previewRectPx(
        isPortrait: Boolean,
        isPanes: Boolean,
        widthPx: Int,
        heightPx: Int,
        density: Float,
        topInsetPx: Int,
        bottomInsetPx: Int,
    ): IntRect? {
        if (isPanes) return null
        val width = widthPx / density
        val height = heightPx / density
        val rect = if (isPortrait) {
            portrait(width, height, topInsetPx / density, bottomInsetPx / density, previewInline = true).preview
        } else {
            tv(width, height).preview
        }
        return rect?.toPx(density)
    }
}

/**
 * 播放页视频容器最外层的常驻修饰符：[rect] 返回 null 时原样透传；校准时按返回的矩形（px）把视频摆进预览窗，
 * 播放器、Surface 都不重建。必须常驻、只换参数：增删祖先修饰符会让 positionInRoot 带着旧偏移（67288bff）。
 * [rect] 在测量阶段调用，里面读的状态只引起重新布局。
 */
fun Modifier.fusionCalibrationPreview(
    rect: Density.(containerWidthPx: Int, containerHeightPx: Int) -> IntRect?,
): Modifier = layout { measurable, constraints ->
    val target = if (constraints.hasBoundedWidth && constraints.hasBoundedHeight) {
        rect(constraints.maxWidth, constraints.maxHeight)
    } else null
    if (target == null || target.width <= 0 || target.height <= 0) {
        val placeable = measurable.measure(constraints)
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    } else {
        val placeable = measurable.measure(Constraints.fixed(target.width, target.height))
        layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(target.left, target.top) }
    }
}

/** 校准页里按绝对坐标（px）摆放一块：本节点报告整个容器的尺寸，内容按 [rect] 摆，从右到左时不镜像 */
internal fun Modifier.calibPlace(rect: IntRect): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(
        Constraints.fixed(rect.width.coerceAtLeast(0), rect.height.coerceAtLeast(0)),
    )
    val width = if (constraints.hasBoundedWidth) constraints.maxWidth else rect.right
    val height = if (constraints.hasBoundedHeight) constraints.maxHeight else rect.bottom
    layout(width, height) { placeable.place(rect.left, rect.top) }
}
