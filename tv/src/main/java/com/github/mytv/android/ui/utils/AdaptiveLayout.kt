package com.github.mytv.android.ui.utils

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.github.mytv.android.ui.screen.components.AppThemeBackdrop
import com.github.mytv.android.ui.theme.DESIGN_WIDTH

/**
 * 界面布局形态：由窗口实际宽高决定，与设备类型无关。
 * 例外：分栏（双栏、上下两半，见 [LocalWindowLayout]）时整窗按 [PORTRAIT]，栏内渲染竖屏组件；
 * 强制横屏（[LocalLandscapeOverride]、播放页大屏全屏）时按 [LANDSCAPE]。
 */
enum class LayoutMode { LANDSCAPE, PORTRAIT }

val LocalLayoutMode = staticCompositionLocalOf { LayoutMode.LANDSCAPE }

/** 竖屏设计基准宽度：竖屏界面按「窗口宽 / 400dp」缩放，所有竖屏稿按 400dp 宽设计 */
const val PORTRAIT_DESIGN_WIDTH = 400f

/** 竖屏窗口宽达到这个值（平板竖持、大窗口）时不再放大，缩放固定 1.0 */
private const val PORTRAIT_NO_SCALE_MIN_WIDTH_DP = 600

/** 横屏不避让任何系统栏，见 [ProvideAdaptiveLayout] 里内容 Box 的说明 */
private val NoWindowInsets = WindowInsets(0, 0, 0, 0)

@Composable
@ReadOnlyComposable
fun isPortraitLayout(): Boolean = LocalLayoutMode.current == LayoutMode.PORTRAIT

internal fun resolveLayoutMode(widthDp: Int, heightDp: Int): LayoutMode =
    if (heightDp > widthDp) LayoutMode.PORTRAIT else LayoutMode.LANDSCAPE

/**
 * 横屏保持旧公式（含手动缩放）。竖屏忽略手动缩放：
 * - 非电视设备分栏（[split] 不是 [PaneSplit.NONE]）或窗口宽 ≥ 600dp 时固定 1.0，大屏不放大；
 * - 其余按 400dp 设计宽缩放并夹在 0.85~1.3。
 */
internal fun resolveDensityScale(
    mode: LayoutMode,
    widthDp: Int,
    manualRatio: Float,
    isTv: Boolean,
    split: PaneSplit,
): Float =
    when (mode) {
        LayoutMode.PORTRAIT ->
            if (!isTv && (split != PaneSplit.NONE || widthDp >= PORTRAIT_NO_SCALE_MIN_WIDTH_DP)) {
                1f
            } else {
                (widthDp / PORTRAIT_DESIGN_WIDTH).coerceIn(0.85f, 1.3f)
            }
        LayoutMode.LANDSCAPE -> if (manualRatio == 0f) widthDp.toFloat() / DESIGN_WIDTH else manualRatio
    }

/**
 * 每个 Activity 的 setContent 里包一层，取代原来的 LocalDensity 缩放代码。
 * 竖屏时：显示系统栏；主题背景（背景图 / 纹理 / surfaceDim + 遮罩，与横屏 AppThemeWrapper 同一套）铺满整窗，
 * 连状态栏、导航栏底下也画；内容避开安全区与输入法。竖屏页面自己不再画整页底色。
 * 分栏（双栏、上下两半）同样按竖屏处理，系统栏、主题背景与安全区都跟随 isPortrait。
 *
 * 形态判定：强制横屏（[landscapeOverride] 或 [LocalLandscapeOverride]）→ 横屏、不分栏；
 * 否则分栏 → 竖屏；否则按窗口宽高（[resolveLayoutMode]）。
 * @param landscapeOverride 为 true 时强制横屏（电视界面），播放页大屏全屏用
 */
@Composable
fun ProvideAdaptiveLayout(
    landscapeOverride: Boolean = false,
    content: @Composable () -> Unit,
) {
    val configuration = LocalConfiguration.current
    val context = LocalContext.current
    val isTv = remember { OrientationPolicy.isTvDevice(context) }
    val landscapeOverrideState = remember { mutableStateOf(false) }
    val forceLandscape = landscapeOverride || landscapeOverrideState.value
    val windowLayout = rememberWindowLayout(isTv, configuration.screenWidthDp, configuration.screenHeightDp)
        .let { if (forceLandscape) WindowLayout.SINGLE else it }
    val mode = when {
        forceLandscape -> LayoutMode.LANDSCAPE
        windowLayout.split != PaneSplit.NONE -> LayoutMode.PORTRAIT
        else -> resolveLayoutMode(configuration.screenWidthDp, configuration.screenHeightDp)
    }
    val isPortrait = mode == LayoutMode.PORTRAIT
    val systemDensity = LocalDensity.current

    SystemBarsEffect(showBars = isPortrait, lightBars = MaterialTheme.colorScheme.surface.luminance() > 0.5f)

    CompositionLocalProvider(
        LocalLayoutMode provides mode,
        LocalWindowLayout provides windowLayout,
        LocalLandscapeOverride provides landscapeOverrideState,
        LocalDensity provides Density(
            density = systemDensity.density * resolveDensityScale(
                mode = mode,
                widthDp = configuration.screenWidthDp,
                manualRatio = Configs.uiDensityScaleRatio,
                isTv = isTv,
                split = windowLayout.split,
            ),
            fontScale = systemDensity.fontScale * Configs.uiFontScaleRatio,
        ),
    ) {
        // 把最小约束传给子节点：原来这些子节点直接挂在 setContent 的根下，根节点给的是「固定为窗口大小」的约束；
        // 普通 Box 会把最小约束放宽到 0。两层都传递下去后，横屏下每个子节点拿到的约束与改动前逐一相同。
        Box(modifier = Modifier.fillMaxSize(), propagateMinConstraints = true) {
            // 条件块是独立的组，切换时不影响下面内容 Box 的身份
            if (isPortrait) AppThemeBackdrop(cacheImage = true)
            // 所有形态（横屏、竖屏、分栏、强制横屏）必须是同一个 Box 调用点，只换 modifier；
            // 否则旋转、折叠 / 展开、进出全屏会销毁整棵子树，播放器重新起播。
            // 横屏也保留 windowInsetsPadding（传零 insets），不能把它从修饰符链上去掉：Compose 1.12/1.13 的
            // RectManager 缓存了「外层 → 内层坐标器」的偏移，去掉这层 padding 时缓存不会作废，横屏下子树的
            // positionInRoot() 一直多出竖屏的状态栏高度。AndroidView 按它摆放宿主 View，SurfaceView 换台
            // （Surface 尺寸变化）时按宿主位置摆放 Surface，画面整体下移一个状态栏高度（Android 10 实测）。
            Box(
                modifier = Modifier.windowInsetsPadding(if (isPortrait) WindowInsets.safeDrawing else NoWindowInsets),
                propagateMinConstraints = true,
            ) {
                content()
            }
        }
    }
}

@Composable
private fun SystemBarsEffect(showBars: Boolean, lightBars: Boolean) {
    val view = LocalView.current
    LaunchedEffect(showBars, lightBars) {
        val window = view.context.findHostActivity()?.window ?: return@LaunchedEffect
        val controller = WindowCompat.getInsetsController(window, view)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (showBars) {
            controller.show(WindowInsetsCompat.Type.systemBars())
            controller.isAppearanceLightStatusBars = lightBars
            controller.isAppearanceLightNavigationBars = lightBars
        } else {
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
    }
}

/** 竖屏时铺满父容器宽度，横屏时保持原来的固定宽度 */
fun Modifier.adaptiveWidth(landscapeWidth: Dp): Modifier = composed {
    if (isPortraitLayout()) fillMaxWidth() else width(landscapeWidth)
}

/** 网格列数：竖屏用 [portrait]，横屏保持 [landscape] */
@Composable
@ReadOnlyComposable
fun adaptiveColumns(landscape: Int, portrait: Int): Int =
    if (isPortraitLayout()) portrait else landscape

/** 竖屏纵向堆叠、横屏横向排列，用于「左说明 + 右按钮」这类两栏页面。子元素不能用 RowScope 专属修饰符。 */
@Composable
fun AdaptiveRowOrColumn(
    modifier: Modifier = Modifier,
    landscapeSpacing: Dp,
    portraitSpacing: Dp,
    content: @Composable () -> Unit,
) {
    if (isPortraitLayout()) {
        Column(
            modifier = modifier,
            verticalArrangement = Arrangement.spacedBy(portraitSpacing),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) { content() }
    } else {
        Row(
            modifier = modifier,
            horizontalArrangement = Arrangement.spacedBy(landscapeSpacing),
        ) { content() }
    }
}
