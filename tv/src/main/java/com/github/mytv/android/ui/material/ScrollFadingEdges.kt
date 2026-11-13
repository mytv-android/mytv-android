package com.github.mytv.android.ui.material

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawModifierNode
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.DrawResult
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

object ScrollFadingEdgesDefaults {
    /** 渐隐带长度 */
    val Length: Dp = 32.dp
}

/**
 * 可滚动列表的边缘渐隐，提示那一侧还有内容：起点一侧只在还能往回滚（canScrollBackward）时、
 * 终点一侧只在还能往前滚（canScrollForward）时，把内容在 [length] 内按 smoothstep 淡到透明；滚到头的一侧是硬边。
 *
 * - 真 alpha 遮罩（离屏层 + DstOut），不画颜色：列表叠在视频上的渐变托底上，没有实色可以盖。
 * - 滚动状态只在绘制阶段读，滚动时只重绘、不重组。横向起点跟随布局方向（RTL 起点在右）。
 * - 离屏层按列表自身尺寸裁切：交叉轴方向会溢出列表边界的内容（如没有交叉轴留白、聚焦放大的卡片）会被切掉。
 * - 聚焦项不能落进渐隐带：焦点滚动须与边缘留出至少 [length]。material 的 [LazyColumn] / [LazyRow] 自带
 *   [ProvideTvBringIntoViewSpec]（留 25% 容器、最多 200px）已满足；直接用 foundation 列表的套一层
 *   [ProvideScrollFadingEdgesBringIntoViewSpec]。
 *
 * @param state 列表自己的状态（LazyListState / LazyGridState / ScrollState），不要另建
 * @param fadeStart false 时起点一侧不淡、只淡终点一侧（频道面板货架：焦点组总顶在第一行，起点一侧静止时没有半张卡，
 *   淡了反而把第一行的标题带淡掉）
 */
fun Modifier.scrollFadingEdges(
    state: ScrollableState,
    orientation: Orientation = Orientation.Vertical,
    length: Dp = ScrollFadingEdgesDefaults.Length,
    fadeStart: Boolean = true,
): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    // 按值比较的节点元素：参数不变时重组不会更新节点、遮罩画刷缓存不作废
    // （drawWithCache 的 lambda 捕获参数，每次调用都是新实例，宿主每次重组都会作废缓存并重画离屏层）
    .then(ScrollFadingEdgesElement(state, orientation, length, fadeStart))

private data class ScrollFadingEdgesElement(
    val state: ScrollableState,
    val orientation: Orientation,
    val length: Dp,
    val fadeStart: Boolean,
) : ModifierNodeElement<ScrollFadingEdgesNode>() {
    override fun create() = ScrollFadingEdgesNode(state, orientation, length, fadeStart)

    override fun update(node: ScrollFadingEdgesNode) = node.update(state, orientation, length, fadeStart)
}

private class ScrollFadingEdgesNode(
    private var state: ScrollableState,
    private var orientation: Orientation,
    private var length: Dp,
    private var fadeStart: Boolean,
) : DelegatingNode() {
    private val cacheDraw = delegate(CacheDrawModifierNode { buildFadingEdges() })

    fun update(state: ScrollableState, orientation: Orientation, length: Dp, fadeStart: Boolean) {
        this.state = state
        this.orientation = orientation
        this.length = length
        this.fadeStart = fadeStart
        cacheDraw.invalidateDrawCache()
    }

    private fun CacheDrawScope.buildFadingEdges(): DrawResult {
        val scrollState = state
        val horizontal = orientation == Orientation.Horizontal
        val fade = length.toPx().coerceAtMost((if (horizontal) size.width else size.height) / 2f)
        val band = if (horizontal) Size(fade, size.height) else Size(size.width, fade)
        // 渐变从边缘（全遮）指向内侧（不遮）
        val leftOrTop = if (horizontal) {
            Brush.horizontalGradient(*FadeMaskStops, startX = 0f, endX = fade)
        } else {
            Brush.verticalGradient(*FadeMaskStops, startY = 0f, endY = fade)
        }
        val rightOrBottom = if (horizontal) {
            Brush.horizontalGradient(*FadeMaskStops, startX = size.width, endX = size.width - fade)
        } else {
            Brush.verticalGradient(*FadeMaskStops, startY = size.height, endY = size.height - fade)
        }
        val rightOrBottomTopLeft =
            if (horizontal) Offset(size.width - fade, 0f) else Offset(0f, size.height - fade)
        val startIsLeftOrTop = !horizontal || layoutDirection == LayoutDirection.Ltr
        val startBrush = if (startIsLeftOrTop) leftOrTop else rightOrBottom
        val startTopLeft = if (startIsLeftOrTop) Offset.Zero else rightOrBottomTopLeft
        val endBrush = if (startIsLeftOrTop) rightOrBottom else leftOrTop
        val endTopLeft = if (startIsLeftOrTop) rightOrBottomTopLeft else Offset.Zero
        val fadeStartEdge = fadeStart

        return onDrawWithContent {
            drawContent()
            if (fade <= 0f) return@onDrawWithContent
            if (fadeStartEdge && scrollState.canScrollBackward) {
                drawRect(startBrush, startTopLeft, band, blendMode = BlendMode.DstOut)
            }
            if (scrollState.canScrollForward) {
                drawRect(endBrush, endTopLeft, band, blendMode = BlendMode.DstOut)
            }
        }
    }
}

/**
 * 给直接用 foundation 列表（LazyColumn / LazyVerticalGrid 等）的 [scrollFadingEdges] 配套：在外层焦点滚动规则
 * （电视 30% 轴心 / 非电视最少滚动）算出的落点上，聚焦项离边缘不足 [length] 时再多滚一点，让它完整落在渐隐带之外。
 * 原规则已留够边距时滚动不变；列表滚到头滚不动时动画自行结束（ContentInViewNode：滚动未被消费即取消），那一端也没有渐隐。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ProvideScrollFadingEdgesBringIntoViewSpec(
    length: Dp = ScrollFadingEdgesDefaults.Length,
    content: @Composable () -> Unit,
) {
    val parentSpec = LocalBringIntoViewSpec.current
    val marginPx = with(LocalDensity.current) { length.toPx() }
    val spec = remember(parentSpec, marginPx) { FadingEdgeMarginBringIntoViewSpec(parentSpec, marginPx) }

    CompositionLocalProvider(
        LocalBringIntoViewSpec provides spec,
        content = content,
    )
}

/** 外层规则的落点夹进 [marginPx, containerSize - marginPx]；两侧都留边距放不下（项太大 / 容器太小）时不干预 */
@OptIn(ExperimentalFoundationApi::class)
private class FadingEdgeMarginBringIntoViewSpec(
    private val parent: BringIntoViewSpec,
    private val marginPx: Float,
) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val distance = parent.calculateScrollDistance(offset, size, containerSize)
        if (size + marginPx * 2 > containerSize) return distance

        val leading = offset - distance
        val trailing = leading + size
        return when {
            leading < marginPx -> distance + (leading - marginPx)
            trailing > containerSize - marginPx -> distance + (trailing - (containerSize - marginPx))
            else -> distance
        }
    }
}

/** 渐隐采样数（smoothstep 按折线近似） */
private const val FadeSteps = 8

/** DstOut 遮罩：边缘全遮（内容全透明），到内侧按 smoothstep 减到不遮，两端斜率为 0 */
private val FadeMaskStops: Array<Pair<Float, Color>> = Array(FadeSteps + 1) { i ->
    val u = i / FadeSteps.toFloat()
    u to Color.Black.copy(alpha = 1f - u * u * (3f - 2f * u))
}
