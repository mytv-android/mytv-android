package com.github.mytv.android.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import com.github.mytv.android.ui.screen.settings.settingsVM
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.DevicePerformance
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamiccolor.ColorSpec
import com.materialkolor.ktx.animateColorScheme
import com.materialkolor.rememberDynamicColorScheme
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MyTvTheme(
    content: @Composable () -> Unit,
) {
    val themeMode = Configs.themeMode
    val themeColorProvider = Configs.themeColorProvider
    val themeColor = settingsVM.themeColor
    val systemInDarkTheme = isSystemInDarkTheme()
    // Activity 自己处理 uiMode 变化（不重建），「跟随系统」时要随系统深浅色重新计算
    val isInDarkTheme = remember(themeMode, systemInDarkTheme) {
        when (themeMode) {
            0 -> false
            1 -> true
            else -> systemInDarkTheme
        }
    }
    val supportsDynamic = remember { Build.VERSION.SDK_INT >= Build.VERSION_CODES.S }
    val context = LocalContext.current

    val performanceMode = DevicePerformance.isLowPerformance
    val shapes = remember(performanceMode) {
        if (performanceMode) {
            val rect = RoundedCornerShape(0.dp)
            Shapes(
                extraSmall = rect,
                small = rect,
                medium = rect,
                large = rect,
                extraLarge = rect,
                largeIncreased = rect,
                extraLargeIncreased = rect,
                extraExtraLarge = rect,
            )
        } else {
            Shapes()
        }
    }

    val colorScheme = remember(isInDarkTheme, themeColorProvider) {
        if(themeColorProvider == 2){
            if (isInDarkTheme) pureDarkScheme else pureLightScheme
        } else if (supportsDynamic) {
            if (isInDarkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        } else {
            if (isInDarkTheme) darkScheme else lightExpressiveScheme
        }
    }

    if(themeColorProvider == 1){
        // 与 DynamicMaterialExpressiveTheme(seedColor, animate = true) 等价，只是配色先查缓存：
        // 冷启动的 :player 进程每次进直播都重算一遍配色，要几百毫秒（见 SeedColorSchemeCache）
        val cachedScheme = remember(themeColor, isInDarkTheme) {
            SeedColorSchemeCache.read(themeColor, isInDarkTheme)
        }
        val targetScheme = cachedScheme ?: rememberDynamicColorScheme(
            seedColor = themeColor,
            isDark = isInDarkTheme,
            style = PaletteStyle.Expressive,
            specVersion = ColorSpec.SpecVersion.SPEC_2025,
        )
        if (cachedScheme == null) {
            LaunchedEffect(themeColor, isInDarkTheme, targetScheme) {
                SeedColorSchemeCache.write(themeColor, isInDarkTheme, targetScheme)
            }
        }
        // 默认动画规格就是库内部的 defaultColorSpring（internal，不能直接引用），与 animate = true 一致
        val animatedScheme = animateColorScheme(targetScheme)
        MaterialExpressiveTheme(
            colorScheme = animatedScheme,
            motionScheme = MotionScheme.expressive(),
            shapes = shapes,
            typography = Typography,
        ) {
            // 配色动画期间 colorScheme 每帧都是新对象；不 remember 会让
            // staticCompositionLocalOf 的消费方（几乎整个应用）每帧全量重组。
            // 注意不能在 remember 的计算块里读 MaterialTheme.colorScheme（@Composable getter）。
            val dynamicCinemaTokens = remember(animatedScheme, performanceMode) {
                dynamicCinemaTokens(animatedScheme, performanceMode)
            }
            CompositionLocalProvider(
                LocalContentColor provides MaterialTheme.colorScheme.onSurface,
                LocalDynamicCinemaTokens provides dynamicCinemaTokens,
            ) {
                content()
            }
        }
    }else{
        val dynamicCinemaTokens = remember(colorScheme, performanceMode) {
            dynamicCinemaTokens(colorScheme, performanceMode)
        }
        MaterialExpressiveTheme(
            colorScheme = colorScheme,
            motionScheme = MotionScheme.expressive(),
            shapes = shapes,
            typography = Typography,
        ) {
            CompositionLocalProvider(
                LocalContentColor provides MaterialTheme.colorScheme.onSurface,
                LocalDynamicCinemaTokens provides dynamicCinemaTokens,
            ) {
                content()
            }
        }
    }

}

const val SAFE_AREA_HORIZONTAL_PADDING = 58
const val SAFE_AREA_VERTICAL_PADDING = 24
const val LAYOUT_GRID_SPACING = 20
const val LAYOUT_GRID_WIDTH = 52
const val LAYOUT_GRID_COLUMNS = 12
const val DESIGN_WIDTH = 960
const val DESIGN_HEIGHT = 540
