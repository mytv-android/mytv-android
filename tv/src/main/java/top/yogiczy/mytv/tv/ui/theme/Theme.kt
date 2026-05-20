package top.yogiczy.mytv.tv.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import top.yogiczy.mytv.tv.ui.screen.settings.settingsVM
import top.yogiczy.mytv.tv.ui.utils.Configs
import com.materialkolor.DynamicMaterialExpressiveTheme
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MyTvTheme(
    content: @Composable () -> Unit,
) {
    val themeMode = Configs.themeMode
    val themeColorProvider = Configs.themeColorProvider
    val themeColor = settingsVM.themeColor
    val systemInDarkTheme = isSystemInDarkTheme()
    val isInDarkTheme = remember(themeMode) {
        when (themeMode) {
            0 -> false
            1 -> true
            else -> systemInDarkTheme
        }
    }
    val supportsDynamic = remember { Build.VERSION.SDK_INT >= Build.VERSION_CODES.S }
    val context = LocalContext.current

    val performanceMode = Configs.uiPerformanceMode
    val shapes = remember(performanceMode) {
        if (performanceMode) {
            Shapes(
                extraSmall = RectangleShape,
                small = RectangleShape,
                medium = RectangleShape,
                large = RectangleShape,
                extraLarge = RectangleShape,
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

    CompositionLocalProvider(LocalShapes provides shapes) {
        if(themeColorProvider == 1){
            DynamicMaterialExpressiveTheme(
                seedColor = themeColor,
                motionScheme = MotionScheme.expressive(),
                isDark = isInDarkTheme,
                animate = true,
            ) {
                CompositionLocalProvider(
                    LocalContentColor provides MaterialTheme.colorScheme.onSurface,
                ) {
                    content()
                }
            }
        }else{
            MaterialExpressiveTheme(
                colorScheme = colorScheme,
                motionScheme = MotionScheme.expressive(),
                shapes = shapes,
                typography = Typography,
            ) {
                CompositionLocalProvider(
                    LocalContentColor provides MaterialTheme.colorScheme.onSurface,
                ) {
                    content()
                }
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
