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
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.github.mytv.android.ui.screen.components.AppThemeBackdrop
import com.github.mytv.android.ui.theme.DESIGN_WIDTH

/** 界面布局形态：只由窗口实际宽高决定，与设备类型无关 */
enum class LayoutMode { LANDSCAPE, PORTRAIT }

val LocalLayoutMode = staticCompositionLocalOf { LayoutMode.LANDSCAPE }

/** 竖屏设计基准宽度：竖屏界面按「窗口宽 / 400dp」缩放，所有竖屏稿按 400dp 宽设计 */
const val PORTRAIT_DESIGN_WIDTH = 400f

@Composable
@ReadOnlyComposable
fun isPortraitLayout(): Boolean = LocalLayoutMode.current == LayoutMode.PORTRAIT

internal fun resolveLayoutMode(widthDp: Int, heightDp: Int): LayoutMode =
    if (heightDp > widthDp) LayoutMode.PORTRAIT else LayoutMode.LANDSCAPE

/** 横屏保持旧公式（含手动缩放）；竖屏忽略手动缩放，按 400dp 设计宽缩放并夹在 0.85~1.3 */
internal fun resolveDensityScale(mode: LayoutMode, widthDp: Int, manualRatio: Float): Float =
    when (mode) {
        LayoutMode.PORTRAIT -> (widthDp / PORTRAIT_DESIGN_WIDTH).coerceIn(0.85f, 1.3f)
        LayoutMode.LANDSCAPE -> if (manualRatio == 0f) widthDp.toFloat() / DESIGN_WIDTH else manualRatio
    }

/**
 * 每个 Activity 的 setContent 里包一层，取代原来的 LocalDensity 缩放代码。
 * 竖屏时：显示系统栏；主题背景（背景图 / 纹理 / surfaceDim + 遮罩，与横屏 AppThemeWrapper 同一套）铺满整窗，
 * 连状态栏、导航栏底下也画；内容避开安全区与输入法。竖屏页面自己不再画整页底色。
 */
@Composable
fun ProvideAdaptiveLayout(
    content: @Composable () -> Unit,
) {
    val configuration = LocalConfiguration.current
    val mode = resolveLayoutMode(configuration.screenWidthDp, configuration.screenHeightDp)
    val isPortrait = mode == LayoutMode.PORTRAIT
    val systemDensity = LocalDensity.current

    SystemBarsEffect(showBars = isPortrait, lightBars = MaterialTheme.colorScheme.surface.luminance() > 0.5f)

    CompositionLocalProvider(
        LocalLayoutMode provides mode,
        LocalDensity provides Density(
            density = systemDensity.density *
                resolveDensityScale(mode, configuration.screenWidthDp, Configs.uiDensityScaleRatio),
            fontScale = systemDensity.fontScale * Configs.uiFontScaleRatio,
        ),
    ) {
        // 把最小约束传给子节点：原来这些子节点直接挂在 setContent 的根下，根节点给的是「固定为窗口大小」的约束；
        // 普通 Box 会把最小约束放宽到 0。两层都传递下去后，横屏下每个子节点拿到的约束与改动前逐一相同。
        Box(modifier = Modifier.fillMaxSize(), propagateMinConstraints = true) {
            // 条件块是独立的组，切换时不影响下面内容 Box 的身份
            if (isPortrait) AppThemeBackdrop(cacheImage = true)
            // 两种形态必须是同一个 Box 调用点，只换 modifier；否则旋转会销毁整棵子树，播放器重新起播。
            Box(
                modifier = if (isPortrait) Modifier.windowInsetsPadding(WindowInsets.safeDrawing) else Modifier,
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
