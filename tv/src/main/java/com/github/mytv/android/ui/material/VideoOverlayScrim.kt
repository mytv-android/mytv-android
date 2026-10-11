package com.github.mytv.android.ui.material

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.RadialGradientShader
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.utils.DevicePerformance
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeProgressive
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.hazeBlur
import kotlin.math.max

/** 视频浮层托底从哪条边（或哪个位置）升起 */
enum class VideoOverlayEdge {
    /** 底部：换台信息条、快捷操作、播放控制。高度 = 内容 + 60dp */
    Bottom,

    /** 顶部 */
    Top,

    /** 左侧：经典选台、节目单。宽度 = 内容列 + 80dp */
    Start,

    /** 右侧：线路、订阅源、轨道等选择面板。宽度 = 内容列 + 80dp */
    End,

    /** 右上角：时钟、数字选台 */
    TopEnd,

    /**
     * 右下角：经典选台右下角的当前频道信息。整宽量取、只在终点一侧画底部渐变
     * （起点一侧 44% 透明、到 52% 淡满），不压到左侧选台列表上；不叠 haze（backdrop 模糊会把列表也糊掉）。
     */
    BottomEnd,

    /** 中心：屏幕中央的状态提示 */
    Center,
}

/**
 * 视频浮层托底：从屏幕边缘升起的深色渐变（固定深色，不随浅色主题变白，浓端约 90%），
 * 叠一层渐进 haze（浓端模糊、淡端无模糊）。只画背景、不放内容，也不画卡片 / 面板 / 边框。
 *
 * - 尺寸由调用方给，渐变只托住内容：底部 = 内容高 + 60dp，侧边 = 内容列宽 + 80dp。
 * - [hazeState] 传播放页的 hazeState（MainContent 里 hazeSource 那一个）；不传或低性能时只画渐变。
 *   默认 SurfaceView 渲染下 haze 采不到视频，只剩渐变本身，所以渐变浓度按“不模糊也可读”定。
 */
@Composable
fun VideoOverlayScrim(
    edge: VideoOverlayEdge,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null,
) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val scrimColor = LocalDynamicCinemaTokens.current.videoOverlay.scrim
    val gradient = remember(edge, rtl, scrimColor) { scrimBrush(edge, rtl, scrimColor) }
    val blurStyle = remember(edge, rtl) {
        HazeBlurStyle {
            blurRadius(24.dp)
            noiseFactor(0f)
            progressive(HazeProgressive.Brush(blurMaskBrush(edge, rtl)))
        }
    }
    if (edge == VideoOverlayEdge.BottomEnd) {
        // 离屏层里先画底部渐变，再用横向遮罩（DstIn）擦掉起点一侧；不用 ComposeShader（API 28 以下硬件加速不支持同类着色器组合）
        Box(
            modifier = modifier
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithCache {
                    val mask = bottomEndMask(rtl)
                    onDrawBehind {
                        drawRect(gradient)
                        drawRect(mask, blendMode = BlendMode.DstIn)
                    }
                },
        )
        return
    }

    val blurModifier = if (hazeState != null && !DevicePerformance.isLowPerformance) {
        Modifier.hazeBlur(input = HazeInput.Backdrop(hazeState), style = blurStyle)
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .then(blurModifier)
            .background(gradient),
    )
}

/** 深色渐变本体：取值来自方案原型（浓端约 90%，内容外 60–90dp 内淡完） */
private fun scrimBrush(edge: VideoOverlayEdge, rtl: Boolean, color: Color): Brush {
    fun c(alpha: Float) = color.copy(alpha = alpha)
    val fromStart = arrayOf(0f to c(0.90f), 0.72f to c(0.74f), 0.90f to c(0.20f), 1f to c(0f))
    val fromEnd = arrayOf(0f to c(0f), 0.10f to c(0.20f), 0.28f to c(0.74f), 1f to c(0.90f))
    return when (edge) {
        VideoOverlayEdge.Bottom, VideoOverlayEdge.BottomEnd -> Brush.verticalGradient(
            0f to c(0f), 0.15f to c(0.20f), 0.45f to c(0.70f), 1f to c(0.90f),
        )

        VideoOverlayEdge.Top -> Brush.verticalGradient(0f to c(0.70f), 1f to c(0f))
        VideoOverlayEdge.Start -> Brush.horizontalGradient(*(if (rtl) fromEnd else fromStart))
        VideoOverlayEdge.End -> Brush.horizontalGradient(*(if (rtl) fromStart else fromEnd))
        VideoOverlayEdge.TopEnd -> cornerBrush(rtl, 0f to c(0.80f), 0.55f to c(0.55f), 1f to c(0f))
        VideoOverlayEdge.Center -> Brush.radialGradient(0f to c(0.82f), 0.60f to c(0.60f), 1f to c(0f))
    }
}

/** haze 渐进强度（只用 alpha）：浓端满强度，往内容外淡到 0 */
private fun blurMaskBrush(edge: VideoOverlayEdge, rtl: Boolean): Brush {
    val on = Color.Black
    val off = Color.Transparent
    val fromStart = arrayOf(0f to on, 0.60f to on, 1f to off)
    val fromEnd = arrayOf(0f to off, 0.40f to on, 1f to on)
    return when (edge) {
        VideoOverlayEdge.Bottom, VideoOverlayEdge.BottomEnd -> Brush.verticalGradient(0f to off, 0.55f to on, 1f to on)
        VideoOverlayEdge.Top -> Brush.verticalGradient(0f to on, 0.30f to on, 0.90f to off)
        VideoOverlayEdge.Start -> Brush.horizontalGradient(*(if (rtl) fromEnd else fromStart))
        VideoOverlayEdge.End -> Brush.horizontalGradient(*(if (rtl) fromStart else fromEnd))
        VideoOverlayEdge.TopEnd -> cornerBrush(rtl, 0f to on, 0.45f to on, 1f to off)
        VideoOverlayEdge.Center -> Brush.radialGradient(0f to on, 0.50f to on, 1f to off)
    }
}

/** 以右上角（RTL 为左上角）为圆心、半径取长边的径向渐变 */
private fun cornerBrush(rtl: Boolean, vararg stops: Pair<Float, Color>): Brush = object : ShaderBrush() {
    override fun createShader(size: Size): Shader = RadialGradientShader(
        center = Offset(if (rtl) 0f else size.width, 0f),
        radius = max(size.width, size.height),
        colors = stops.map { it.second },
        colorStops = stops.map { it.first },
    )
}

/** BottomEnd 的横向遮罩（只用 alpha）：起点一侧 44% 透明、到 52% 满（RTL 镜像） */
private fun bottomEndMask(rtl: Boolean): Brush {
    val on = Color.Black
    val off = Color.Transparent
    return if (rtl) {
        Brush.horizontalGradient(0f to on, 0.48f to on, 0.56f to off, 1f to off)
    } else {
        Brush.horizontalGradient(0f to off, 0.44f to off, 0.52f to on, 1f to on)
    }
}
