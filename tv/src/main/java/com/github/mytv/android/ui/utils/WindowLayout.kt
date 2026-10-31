package com.github.mytv.android.ui.utils

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import androidx.window.layout.WindowLayoutInfo
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/*
 * 大屏分栏：窗口形态（单栏 / 左右两栏 / 上下两半）与折痕信息，以及把容器切成两栏的工具。
 * 判定规则见 design/large-screens.html「怎么判定布局」。分栏只在页面层换容器，栏内照常渲染现有竖屏组件，
 * 组件本身不改；两栏形态下整窗按竖屏处理（LocalLayoutMode = PORTRAIT、显示系统栏、铺主题背景、缩放 1.0）。
 */

/** 窗口分栏方式 */
enum class PaneSplit {
    /** 单栏：现有横屏（电视界面）或竖屏（手机界面） */
    NONE,

    /** 左右两栏：平板横持、折叠屏内屏横持、大窗口、书本姿态、双屏跨屏 */
    SIDE_BY_SIDE,

    /** 上下两半：半开放桌上（横向折痕） */
    TOP_BOTTOM,
}

/** 有分隔的折痕方向：取 WindowLayoutInfo.displayFeatures 里第一条 isSeparating 为真的 FoldingFeature */
internal enum class SeparatingFold { NONE, HORIZONTAL, VERTICAL }

/**
 * 窗口布局信息，由 [ProvideAdaptiveLayout] 通过 [LocalWindowLayout] 提供。
 * @property split 分栏方式；强制横屏（[LocalLandscapeOverride]）时恒为 [PaneSplit.NONE]
 * @property hingeBounds 决定分栏的折痕在窗口坐标中的范围（px）。只有分栏由有分隔的折痕决定时才有；
 * 按窗口宽度分栏、或没有分栏时为 null。宽 0 的折痕照常给出
 * @property hingeOccluding 折痕是否遮挡内容（物理铰链，occlusionType = FULL）；分栏时这块区域本来就不放内容
 */
@Immutable
data class WindowLayout(
    val split: PaneSplit,
    val hingeBounds: IntRect?,
    val hingeOccluding: Boolean,
) {
    companion object {
        /** 单栏、无折痕：电视、手机与默认值 */
        val SINGLE = WindowLayout(split = PaneSplit.NONE, hingeBounds = null, hingeOccluding = false)
    }
}

val LocalWindowLayout = staticCompositionLocalOf { WindowLayout.SINGLE }

/**
 * 强制横屏（电视界面）开关，由 [ProvideAdaptiveLayout] 提供。值为 true 时整窗按 [LayoutMode.LANDSCAPE] 渲染、不分栏，
 * 用于只适合横屏的页面（多屏同播，见 [ForceLandscapeEffect]）。
 */
val LocalLandscapeOverride = staticCompositionLocalOf<MutableState<Boolean>> { mutableStateOf(false) }

/** 双栏的最小窗口：宽 ≥ 840dp 且高 ≥ 480dp。高的条件把横持的大手机（如 915×412dp）留在现有横屏界面 */
private const val TWO_PANE_MIN_WIDTH_DP = 840
private const val TWO_PANE_MIN_HEIGHT_DP = 480

/**
 * 按顺序取第一条命中的规则：
 * 1. 电视 → 单栏；
 * 2. 屏幕方向设为「横屏」→ 单栏（用户明确要电视界面）；
 * 3. 有分隔的横向折痕（半开放桌上）→ 上下两半；
 * 4. 有分隔的纵向折痕（书本姿态、双屏跨屏）→ 左右两栏；
 * 5. 宽 ≥ 840dp 且高 ≥ 480dp → 左右两栏；
 * 6. 其余 → 单栏。
 * 多窗口（分屏、自由窗口）时系统不报告折痕，自然落到第 5、6 条。
 */
internal fun resolvePaneSplit(
    isTv: Boolean,
    orientationSetting: Configs.UiScreenOrientation,
    widthDp: Int,
    heightDp: Int,
    separatingFold: SeparatingFold,
): PaneSplit = when {
    isTv -> PaneSplit.NONE
    orientationSetting == Configs.UiScreenOrientation.LANDSCAPE -> PaneSplit.NONE
    separatingFold == SeparatingFold.HORIZONTAL -> PaneSplit.TOP_BOTTOM
    separatingFold == SeparatingFold.VERTICAL -> PaneSplit.SIDE_BY_SIDE
    widthDp >= TWO_PANE_MIN_WIDTH_DP && heightDp >= TWO_PANE_MIN_HEIGHT_DP -> PaneSplit.SIDE_BY_SIDE
    else -> PaneSplit.NONE
}

/**
 * 收集当前 Activity 的折痕信息，按 [resolvePaneSplit] 得出窗口布局。电视不收集，恒为单栏。
 * 读取「屏幕方向」设置（快照状态），设置改动后随之重组。
 */
@Composable
internal fun rememberWindowLayout(isTv: Boolean, widthDp: Int, heightDp: Int): WindowLayout {
    val activity = LocalContext.current.findHostActivity()
    val windowLayoutInfoFlow: Flow<WindowLayoutInfo> = remember(activity, isTv) {
        if (activity == null || isTv) {
            emptyFlow()
        } else {
            WindowInfoTracker.getOrCreate(activity).windowLayoutInfo(activity)
        }
    }
    val windowLayoutInfo by windowLayoutInfoFlow.collectAsStateWithLifecycle(initialValue = null)
    val fold = windowLayoutInfo?.displayFeatures
        ?.filterIsInstance<FoldingFeature>()
        ?.firstOrNull { it.isSeparating }
    val separatingFold = when (fold?.orientation) {
        FoldingFeature.Orientation.HORIZONTAL -> SeparatingFold.HORIZONTAL
        FoldingFeature.Orientation.VERTICAL -> SeparatingFold.VERTICAL
        else -> SeparatingFold.NONE
    }
    val split = resolvePaneSplit(isTv, Configs.uiScreenOrientation, widthDp, heightDp, separatingFold)
    return when {
        split == PaneSplit.NONE -> WindowLayout.SINGLE
        // 规则里折痕排在宽度前面：有分隔的折痕时分栏一定由它决定
        fold != null -> WindowLayout(
            split = split,
            hingeBounds = fold.bounds.let { IntRect(it.left, it.top, it.right, it.bottom) },
            hingeOccluding = fold.occlusionType == FoldingFeature.OcclusionType.FULL,
        )
        else -> WindowLayout(split = split, hingeBounds = null, hingeOccluding = false)
    }
}

/** 左右分且没有折痕时，哪一栏固定宽度 */
enum class FixedPane {
    /** 左栏（第一栏）固定宽度，右栏占余下宽度 */
    START,

    /** 右栏（第二栏）固定宽度，左栏占余下宽度 */
    END,

    /** 不固定：两栏等分 */
    NONE,
}

/** 两栏矩形（容器坐标，px）。左右分时 [first] 在左，上下分时 [first] 在上；遮挡型铰链所占区域不属于任何一栏 */
@Immutable
data class PaneBounds(val first: IntRect, val second: IntRect)

/**
 * 把容器切成两栏（容器坐标，px）：
 * - 左右分：折痕与容器相交时以折痕为界，第一栏 [0, hinge.left)、第二栏 [hinge.right, 宽)，折痕区域留空（宽 0 的折痕即两栏相接）；
 *   没有折痕时 [fixed] 那一侧宽 [fixedWidthPx]，另一侧占余下宽度，[FixedPane.NONE] 等分；
 * - 上下分：第一栏 [0, hinge.top)、第二栏 [hinge.bottom, 高)；折痕不与容器相交时返回 null，调用方退回单栏；
 * - 不分栏返回 null。
 */
internal fun computePaneBounds(
    split: PaneSplit,
    containerWidthPx: Int,
    containerHeightPx: Int,
    hingeInContainer: IntRect?,
    fixed: FixedPane,
    fixedWidthPx: Int,
): PaneBounds? {
    val width = containerWidthPx
    val height = containerHeightPx
    val hinge = hingeInContainer?.takeIf {
        it.left < width && it.right > 0 && it.top < height && it.bottom > 0
    }
    return when (split) {
        PaneSplit.NONE -> null

        PaneSplit.SIDE_BY_SIDE -> {
            val firstRight: Int
            val secondLeft: Int
            if (hinge != null) {
                firstRight = hinge.left.coerceIn(0, width)
                secondLeft = hinge.right.coerceIn(0, width)
            } else {
                firstRight = when (fixed) {
                    FixedPane.START -> fixedWidthPx
                    FixedPane.END -> width - fixedWidthPx
                    FixedPane.NONE -> width / 2
                }.coerceIn(0, width)
                secondLeft = firstRight
            }
            PaneBounds(
                first = IntRect(0, 0, firstRight, height),
                second = IntRect(secondLeft, 0, width, height),
            )
        }

        PaneSplit.TOP_BOTTOM -> hinge?.let {
            PaneBounds(
                first = IntRect(0, 0, width, it.top.coerceIn(0, height)),
                second = IntRect(0, it.bottom.coerceIn(0, height), width, height),
            )
        }
    }
}

/**
 * 分栏几何，用 [rememberPaneLayoutState] 创建，容器挂上 [paneContainer]：
 * - 组合期读 [split] 决定按单栏还是两栏组合；
 * - 测量 / 摆放期调 [bounds]，按容器的实际约束算两栏矩形，容器尺寸变化（旋转、展开、拖动窗口）当帧生效。
 *
 * 坐标原点是挂了 [paneContainer] 的节点，调用方的子节点要从这个原点摆放（Box 的默认对齐即可）。
 * 折痕是窗口坐标，换算到容器坐标要用容器在窗口中的位置，这个位置经 onGloballyPositioned 写入，晚一帧生效；
 * 还没拿到位置时按容器位于窗口原点换算。
 */
@Stable
class PaneLayoutState internal constructor(
    private val windowLayout: WindowLayout,
    private val fixed: FixedPane,
    private val fixedWidthPx: Int,
    private val containerInWindow: MutableState<IntRect?>,
) {
    /**
     * 当前分栏方式（组合期读取）。上下分但折痕不与容器相交时（按上一帧的容器判断）为 [PaneSplit.NONE]。
     * 只在结果变化时引起重组。
     */
    val split: PaneSplit by derivedStateOf {
        val container = containerInWindow.value
        when {
            windowLayout.split == PaneSplit.NONE -> PaneSplit.NONE
            container == null -> windowLayout.split
            computeBounds(container.width, container.height, container) == null -> PaneSplit.NONE
            else -> windowLayout.split
        }
    }

    /** 测量 / 摆放期调用：按容器宽高（px）算两栏矩形；不分栏、或上下分时折痕不与容器相交返回 null */
    fun bounds(containerWidthPx: Int, containerHeightPx: Int): PaneBounds? =
        computeBounds(containerWidthPx, containerHeightPx, containerInWindow.value)

    private fun computeBounds(width: Int, height: Int, container: IntRect?): PaneBounds? {
        val hinge = windowLayout.hingeBounds?.let { hinge ->
            if (container == null) hinge else hinge.translate(-container.left, -container.top)
        }
        return computePaneBounds(windowLayout.split, width, height, hinge, fixed, fixedWidthPx)
    }

    internal val onContainerPositioned: (LayoutCoordinates) -> Unit = { coordinates ->
        containerInWindow.value = IntRect(coordinates.positionInWindow().round(), coordinates.size)
    }
}

/**
 * 创建分栏几何。[fixed]、[fixedWidth] 只在左右分且没有折痕时起作用：默认右栏固定 400dp（竖屏设计宽），左栏占余下宽度。
 * 窗口布局（[LocalWindowLayout]）变化时返回新实例，容器位置跨实例保留。
 */
@Composable
fun rememberPaneLayoutState(
    fixed: FixedPane = FixedPane.END,
    fixedWidth: Dp = 400.dp,
): PaneLayoutState {
    val windowLayout = LocalWindowLayout.current
    val fixedWidthPx = with(LocalDensity.current) { fixedWidth.roundToPx() }
    val containerInWindow = remember { mutableStateOf<IntRect?>(null) }
    return remember(windowLayout, fixed, fixedWidthPx) {
        PaneLayoutState(windowLayout, fixed, fixedWidthPx, containerInWindow)
    }
}

/** 把挂载节点在窗口中的位置与尺寸告诉 [state]；[PaneLayoutState.bounds] 以这个节点为坐标原点 */
fun Modifier.paneContainer(state: PaneLayoutState): Modifier = onGloballyPositioned(state.onContainerPositioned)

private val EmptyPane: @Composable () -> Unit = {}

/**
 * 两栏容器：按 [LocalWindowLayout] 把容器切成两栏，栏内照常渲染现有竖屏组件。
 * - 左右分：有折痕时以折痕为界（遮挡型铰链区域留空）；没有折痕时 [fixed] 那一侧固定 [fixedWidth] 宽，另一侧占余下宽度；
 * - 上下分：以折痕为界，[first] 在上、[second] 在下；
 * - 单栏（[PaneSplit.NONE]）或算不出两栏时（上下分但折痕不在容器内）：[first] 铺满容器，[second] 不参与组合。
 *
 * 两栏按精确约束（Constraints.fixed）测量，容器需要有确定的最大宽高。两栏按物理左右 / 上下摆放，
 * 从右到左语言下不镜像（折痕位置是物理的）。单栏、两栏之间切换时 [first] 保持同一个组合位置，
 * 状态不丢。不用 BoxWithConstraints / SubcomposeLayout：容器尺寸在测量期直接取约束，
 * 只有用来换算折痕的容器位置晚一帧（见 [PaneLayoutState]）。
 * @param showSecond 为 false 且没有折痕时 [first] 铺满、[second] 不参与组合；有折痕时仍按折痕分栏，第二栏留空
 */
@Composable
fun AdaptivePanes(
    modifier: Modifier = Modifier,
    fixed: FixedPane = FixedPane.END,
    fixedWidth: Dp = 400.dp,
    showSecond: Boolean = true,
    first: @Composable () -> Unit,
    second: @Composable () -> Unit,
) {
    val state = rememberPaneLayoutState(fixed, fixedWidth)
    val isSplit = state.split != PaneSplit.NONE &&
        (showSecond || LocalWindowLayout.current.hingeBounds != null)
    Layout(
        contents = listOf(first, if (isSplit && showSecond) second else EmptyPane),
        modifier = modifier.paneContainer(state),
    ) { (firstMeasurables, secondMeasurables), constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val bounds = if (isSplit) state.bounds(width, height) else null
        if (bounds == null) {
            val placeables = firstMeasurables.map { it.measure(Constraints.fixed(width, height)) }
            layout(width, height) {
                placeables.forEach { it.place(0, 0) }
            }
        } else {
            val firstPlaceables = firstMeasurables.map {
                it.measure(Constraints.fixed(bounds.first.width, bounds.first.height))
            }
            val secondPlaceables = secondMeasurables.map {
                it.measure(Constraints.fixed(bounds.second.width, bounds.second.height))
            }
            layout(width, height) {
                firstPlaceables.forEach { it.place(bounds.first.left, bounds.first.top) }
                secondPlaceables.forEach { it.place(bounds.second.left, bounds.second.top) }
            }
        }
    }
}
