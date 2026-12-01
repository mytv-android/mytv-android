package com.github.mytv.android.ui.material

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.LinearGradientShader
import androidx.compose.ui.graphics.RadialGradientShader
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.DevicePerformance
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeProgressive
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.hazeBlur

/** 视频浮层托底从哪条边（或哪个位置）升起 */
enum class VideoOverlayEdge {
    /** 底部：换台信息条、快捷操作、播放控制。高度 = 内容 + [VideoOverlayScrimDefaults.VerticalExtent] */
    Bottom,

    /** 顶部 */
    Top,

    /** 左侧：经典选台、节目单。宽度 = 内容列 + [VideoOverlayScrimDefaults.SideExtent] */
    Start,

    /** 右侧：线路、订阅源、轨道等选择面板。宽度 = 内容列 + [VideoOverlayScrimDefaults.SideExtent] */
    End,

    /** 右上角：时钟、数字选台。内容左边留 SideExtent、下边留 VerticalExtent，两个方向都淡出 */
    TopEnd,

    /**
     * 右下角：经典选台右下角的当前频道信息。整宽量取，底部渐变只铺终点一侧半屏，
     * 往起点一侧在 18% 屏宽内淡掉，不压到左侧选台列表上；不叠 haze（backdrop 模糊会把列表也糊掉）。
     */
    BottomEnd,

    /**
     * 底部整宽，同屏起点一侧另有一片 Start 渐变（节目单「视频做背景」）：高度 = 内容 + VerticalExtent。
     * 交叠处按 startScrimWidthPxProvider 只补到两者较浓的那个，不叠加变浓；不叠 haze。
     */
    BottomBesideStart,

    /** 中心：屏幕中央的状态提示。四周留 SideExtent（左右）/ VerticalExtent（上下），横纵都向两侧淡出 */
    Center,
}

object VideoOverlayScrimDefaults {
    /** 侧边渐变比内容列多出的宽度（淡出区） */
    val SideExtent: Dp = 120.dp

    /** 上下渐变比内容多出的高度（淡出区） */
    val VerticalExtent: Dp = 80.dp
}

/**
 * 视频浮层托底：从屏幕边缘升起的渐变，颜色跟随主题（videoOverlay.scrim），
 * 叠一层渐进 haze（浓端模糊、淡端无模糊）。只画背景、不放内容，也不画卡片 / 面板 / 边框。
 *
 * - 尺寸由调用方给，渐变只托住内容：底部 = 内容高 + VerticalExtent，侧边 = 内容列宽 + SideExtent。
 * - 透明度：屏幕边缘 86% 缓降到内容外缘 74%，再从内容外缘往里一点起、到盒子边缘按 smoothstep 淡到 0。
 *   淡出两端斜率都是 0，看不出“到这里截止”的分界；淡出区按 dp 固定，不随盒子宽度伸缩。
 * - [hazeState] 传播放页的 hazeState（MainContent 里 hazeSource 那一个）；不传或低性能时只画渐变。
 *   默认 SurfaceView 渲染下 haze 采不到视频，只剩渐变本身，所以渐变浓度按“不模糊也可读”定。
 * - [startScrimWidthPxProvider] 只给 BottomEnd / BottomBesideStart 用：同屏起点一侧还有一片 Start 渐变（从屏幕起点量起的宽度）时传入，
 *   交叠处只补到两者较浓的那个，不叠加变浓（否则两片交界处颜色更深，显出一道边）。
 */
@Composable
fun VideoOverlayScrim(
    edge: VideoOverlayEdge,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null,
    startScrimWidthPxProvider: () -> Int = { 0 },
) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val density = LocalDensity.current
    val scrimColor = LocalDynamicCinemaTokens.current.videoOverlay.scrim
    val sideFade = with(density) { (VideoOverlayScrimDefaults.SideExtent + SideFadeInset).toPx() }
    val verticalFade = with(density) { (VideoOverlayScrimDefaults.VerticalExtent + VerticalFadeInset).toPx() }

    // SurfaceView 下 haze 采不到视频（文件头注释已说明），挂 blur 只多一遍全屏采样、零视觉收益。
    val blurModifier = if (hazeState != null && edge != VideoOverlayEdge.BottomEnd &&
        edge != VideoOverlayEdge.BottomBesideStart &&
        !DevicePerformance.isLowPerformance &&
        Configs.videoPlayerRenderMode == Configs.VideoPlayerRenderMode.TEXTURE_VIEW
    ) {
        val blurStyle = remember(edge, rtl, sideFade, verticalFade) {
            HazeBlurStyle {
                blurRadius(24.dp)
                noiseFactor(0f)
                progressive(HazeProgressive.Brush(blurMaskBrush(edge, rtl, sideFade, verticalFade)))
            }
        }
        Modifier.hazeBlur(input = HazeInput.Backdrop(hazeState), style = blurStyle)
    } else {
        Modifier
    }

    when (edge) {
        VideoOverlayEdge.BottomEnd, VideoOverlayEdge.BottomBesideStart -> {
            val fullWidth = edge == VideoOverlayEdge.BottomBesideStart
            val paint = remember(rtl, scrimColor, verticalFade) {
                EdgeRampBrush(VideoOverlayEdge.Bottom, rtl, scrimColor, verticalFade, EdgeAlpha, HoldAlpha)
            }
            Box(
                modifier = modifier
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithCache {
                        // Measurement writes this input before draw; no composition feedback loop.
                        val mask = BottomEndMaskBrush(rtl, startScrimWidthPxProvider().toFloat(), sideFade, fullWidth)
                        onDrawBehind {
                            drawRect(paint)
                            drawRect(mask, blendMode = BlendMode.DstIn)
                        }
                    },
            )
        }
        VideoOverlayEdge.TopEnd, VideoOverlayEdge.Center -> {
            // 两个方向都要淡出：离屏层里先画一个方向的渐变，再用另一个方向的遮罩（DstIn）相乘；
            // 不用 ComposeShader（API 28 以下硬件加速不支持同类着色器组合）
            val (paint, mask) = remember(edge, rtl, scrimColor, sideFade, verticalFade) {
                when (edge) {
                    VideoOverlayEdge.TopEnd ->
                        EdgeRampBrush(VideoOverlayEdge.End, rtl, scrimColor, sideFade, EdgeAlpha, HoldAlpha) to
                            EdgeRampBrush(VideoOverlayEdge.Top, rtl, Color.Black, verticalFade, 1f, 1f)

                    else ->
                        CenterRampBrush(horizontal = true, scrimColor, sideFade, EdgeAlpha, HoldAlpha) to
                            CenterRampBrush(horizontal = false, Color.Black, verticalFade, 1f, 1f)
                }
            }
            Box(
                modifier = modifier
                    .then(blurModifier)
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawBehind {
                        drawRect(paint)
                        drawRect(mask, blendMode = BlendMode.DstIn)
                    },
            )
        }

        else -> {
            val paint = remember(edge, rtl, scrimColor, sideFade, verticalFade) {
                EdgeRampBrush(edge, rtl, scrimColor, fadeFor(edge, sideFade, verticalFade), EdgeAlpha, HoldAlpha)
            }
            Box(
                modifier = modifier
                    .then(blurModifier)
                    .background(paint),
            )
        }
    }
}

/** 屏幕边缘处的浓度 */
private const val EdgeAlpha = 0.86f

/** 内容外缘（淡出起点）的浓度 */
private const val HoldAlpha = 0.74f

/** 淡出从内容外缘往里多少开始：侧边 / 上下 */
private val SideFadeInset = 32.dp
private val VerticalFadeInset = 24.dp

/** 淡出段的取样数（smoothstep 按折线近似） */
private const val FadeSteps = 8

private fun fadeFor(edge: VideoOverlayEdge, sideFade: Float, verticalFade: Float): Float = when (edge) {
    VideoOverlayEdge.Start, VideoOverlayEdge.End -> sideFade
    else -> verticalFade
}

/**
 * 沿一条轴从实端到淡端的透明度（位置 0..1 → 透明度）：实端 [edgeAlpha] 线性缓降到 [holdAlpha]，
 * 最后 [fade]（与 [length] 同单位）内按 smoothstep 淡到 0。
 */
private fun rampStops(length: Float, fade: Float, edgeAlpha: Float, holdAlpha: Float): List<Pair<Float, Float>> {
    if (length <= 0f) return listOf(0f to 0f, 1f to 0f)
    val knee = (1f - fade / length).coerceIn(0f, 1f)
    val stops = ArrayList<Pair<Float, Float>>(FadeSteps + 2)
    stops += 0f to if (knee > 0f) edgeAlpha else holdAlpha
    for (i in 0..FadeSteps) {
        val u = i / FadeSteps.toFloat()
        val eased = u * u * (3f - 2f * u)
        stops += (knee + (1f - knee) * u) to holdAlpha * (1f - eased)
    }
    return stops
}

private fun Color.ramp(stops: List<Pair<Float, Float>>): List<Color> = stops.map { copy(alpha = it.second) }

/** 从 [edge] 那条边（Start / End / Top / Bottom）升起的单向渐变；淡出区是固定像素，到绘制拿到尺寸时才换算成比例 */
private class EdgeRampBrush(
    private val edge: VideoOverlayEdge,
    private val rtl: Boolean,
    private val color: Color,
    private val fadePx: Float,
    private val edgeAlpha: Float,
    private val holdAlpha: Float,
) : ShaderBrush() {
    override fun createShader(size: Size): Shader {
        val (solid, faded) = when (edge) {
            VideoOverlayEdge.Start, VideoOverlayEdge.End -> {
                val solidLeft = (edge == VideoOverlayEdge.Start) != rtl
                val left = Offset.Zero
                val right = Offset(size.width, 0f)
                if (solidLeft) left to right else right to left
            }

            VideoOverlayEdge.Top -> Offset.Zero to Offset(0f, size.height)
            else -> Offset(0f, size.height) to Offset.Zero
        }
        val stops = rampStops((faded - solid).getDistance(), fadePx, edgeAlpha, holdAlpha)
        return LinearGradientShader(solid, faded, color.ramp(stops), stops.map { it.first })
    }
}

/** Center 用：沿一条轴从中线向两侧对称淡出——中线 [edgeAlpha]，内容外缘 [holdAlpha]，最后 [fadePx] 内淡到 0 */
private class CenterRampBrush(
    private val horizontal: Boolean,
    private val color: Color,
    private val fadePx: Float,
    private val edgeAlpha: Float,
    private val holdAlpha: Float,
) : ShaderBrush() {
    override fun createShader(size: Size): Shader {
        val length = if (horizontal) size.width else size.height
        val half = rampStops(length / 2f, fadePx, edgeAlpha, holdAlpha)
        // 半条轴的分布从中线往外，起点一侧取镜像
        val stops = half.asReversed().map { (position, alpha) -> 0.5f - position / 2f to alpha } +
            half.drop(1).map { (position, alpha) -> 0.5f + position / 2f to alpha }
        val end = if (horizontal) Offset(size.width, 0f) else Offset(0f, size.height)
        return LinearGradientShader(Offset.Zero, end, color.ramp(stops), stops.map { it.first })
    }
}

/**
 * BottomEnd 的横向遮罩（只用 alpha）：终点一侧半屏满，往起点一侧在 18% 屏宽内平滑淡到 0（RTL 镜像）；
 * [fullWidth]（BottomBesideStart）时整宽都满，只按起点一侧的 Start 渐变扣减。
 * 同屏起点一侧还有宽 [startScrimWidthPx] 的 Start 渐变时，按它在每个位置的浓度 a 反算本层要补多少：
 * 叠上去（src-over）后正好是 max(a, 本层浓度)，交叠处不会比任一片更浓，两片之间没有分界。
 */
private class BottomEndMaskBrush(
    private val rtl: Boolean,
    private val startScrimWidthPx: Float,
    private val startFadePx: Float,
    private val fullWidth: Boolean = false,
) : ShaderBrush() {
    override fun createShader(size: Size): Shader {
        val width = size.width.coerceAtLeast(1f)
        val startRamp = if (startScrimWidthPx > 0f) {
            rampStops(startScrimWidthPx, startFadePx, EdgeAlpha, HoldAlpha)
        } else {
            null
        }
        val stops = List(MaskSamples + 1) { i ->
            // p：离起点一侧的比例
            val p = i / MaskSamples.toFloat()
            val own = if (fullWidth) 1f else smoothstep((p - 0.32f) / 0.18f)
            val a = if (startRamp != null) alphaAt(startRamp, p * width / startScrimWidthPx) else 0f
            // 目标 max(a, HoldAlpha × own)；src-over 叠在 a 上需要的浓度 = (目标 − a) / (1 − a)，再折成本层遮罩
            val m = ((HoldAlpha * own - a) / (HoldAlpha * (1f - a).coerceAtLeast(0.001f))).coerceIn(0f, 1f)
            p to m
        }
        val start = Offset(if (rtl) width else 0f, 0f)
        val end = Offset(if (rtl) 0f else width, 0f)
        return LinearGradientShader(start, end, Color.Black.ramp(stops), stops.map { it.first })
    }
}

/** BottomEnd 遮罩的取样数 */
private const val MaskSamples = 48

private fun smoothstep(u: Float): Float {
    val t = u.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** 在 [rampStops] 给出的折线上按位置（0..1，超出 1 视为 0）插值 */
private fun alphaAt(stops: List<Pair<Float, Float>>, position: Float): Float {
    if (position >= 1f) return 0f
    if (position <= 0f) return stops.first().second
    val i = stops.indexOfFirst { it.first >= position }
    if (i <= 0) return stops.first().second
    val (p0, a0) = stops[i - 1]
    val (p1, a1) = stops[i]
    return if (p1 <= p0) a1 else a0 + (a1 - a0) * (position - p0) / (p1 - p0)
}

/** TopEnd 的 haze 强度：以右上角（RTL 左上角）为圆心、贴合盒子宽高的椭圆，落在渐变范围以内 */
private class CornerMaskBrush(private val rtl: Boolean) : ShaderBrush() {
    override fun createShader(size: Size): Shader {
        val cx = if (rtl) 0f else size.width
        val radius = size.height.coerceAtLeast(1f)
        val stops = rampStops(length = 1f, fade = 0.5f, edgeAlpha = 1f, holdAlpha = 1f)
        return RadialGradientShader(Offset(cx, 0f), radius, Color.Black.ramp(stops), stops.map { it.first }).apply {
            setLocalMatrix(android.graphics.Matrix().apply { setScale(size.width / radius, 1f, cx, 0f) })
        }
    }
}

/** Center 的 haze 强度：盒子内切椭圆，中心一半满强度，往外平滑淡到 0，落在柔边矩形渐变以内 */
private class CenterMaskBrush : ShaderBrush() {
    override fun createShader(size: Size): Shader {
        val center = Offset(size.width / 2f, size.height / 2f)
        val radius = (size.height / 2f).coerceAtLeast(1f)
        val stops = rampStops(length = 1f, fade = 0.5f, edgeAlpha = 1f, holdAlpha = 1f)
        return RadialGradientShader(center, radius, Color.Black.ramp(stops), stops.map { it.first }).apply {
            setLocalMatrix(android.graphics.Matrix().apply { setScale(size.width / 2f / radius, 1f, center.x, center.y) })
        }
    }
}

/** haze 渐进强度（只用 alpha），形状与渐变一致、不超出渐变：浓端满强度，往内容外淡到 0 */
private fun blurMaskBrush(edge: VideoOverlayEdge, rtl: Boolean, sideFade: Float, verticalFade: Float): Brush =
    when (edge) {
        VideoOverlayEdge.TopEnd -> CornerMaskBrush(rtl)
        VideoOverlayEdge.Center -> CenterMaskBrush()
        else -> EdgeRampBrush(edge, rtl, Color.Black, fadeFor(edge, sideFade, verticalFade), 1f, 1f)
    }
