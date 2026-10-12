package com.github.mytv.android.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.github.mytv.android.BuildConfig
import com.github.mytv.core.data.utils.SP

/**
 * 按种子色算出的配色（themeColorProvider == 1）。配色要跑一遍 HCT 计算，冷启动的 :player 进程里
 * 每次进直播都要几百毫秒；算过一次就存进 SP，其他进程和下次启动直接复用。
 * 键里带 versionCode：升级后（配色库可能变了）重算一次。
 */
internal object SeedColorSchemeCache {
    private const val KEY = "THEME_SEED_COLOR_SCHEME_CACHE"

    fun read(seed: Color, isDark: Boolean): ColorScheme? {
        val parts = SP.getString(KEY, "").split('|')
        if (parts.size != 2 || parts[0] != header(seed, isDark)) return null
        val colors = parts[1].split(',').map { Color(it.toIntOrNull() ?: return null) }
        if (colors.size != ROLES.size) return null
        val base = if (isDark) darkColorScheme() else lightColorScheme()
        return ROLES.foldIndexed(base) { i, scheme, role -> role.set(scheme, colors[i]) }
    }

    fun write(seed: Color, isDark: Boolean, scheme: ColorScheme) {
        val colors = ROLES.joinToString(",") { it.get(scheme).toArgb().toString() }
        SP.putString(KEY, "${header(seed, isDark)}|$colors")
    }

    private fun header(seed: Color, isDark: Boolean) = "${BuildConfig.VERSION_CODE},${seed.toArgb()},$isDark"

    private class Role(val get: (ColorScheme) -> Color, val set: (ColorScheme, Color) -> ColorScheme)

    private val ROLES = listOf(
        Role(ColorScheme::primary) { s, c -> s.copy(primary = c) },
        Role(ColorScheme::onPrimary) { s, c -> s.copy(onPrimary = c) },
        Role(ColorScheme::primaryContainer) { s, c -> s.copy(primaryContainer = c) },
        Role(ColorScheme::onPrimaryContainer) { s, c -> s.copy(onPrimaryContainer = c) },
        Role(ColorScheme::inversePrimary) { s, c -> s.copy(inversePrimary = c) },
        Role(ColorScheme::secondary) { s, c -> s.copy(secondary = c) },
        Role(ColorScheme::onSecondary) { s, c -> s.copy(onSecondary = c) },
        Role(ColorScheme::secondaryContainer) { s, c -> s.copy(secondaryContainer = c) },
        Role(ColorScheme::onSecondaryContainer) { s, c -> s.copy(onSecondaryContainer = c) },
        Role(ColorScheme::tertiary) { s, c -> s.copy(tertiary = c) },
        Role(ColorScheme::onTertiary) { s, c -> s.copy(onTertiary = c) },
        Role(ColorScheme::tertiaryContainer) { s, c -> s.copy(tertiaryContainer = c) },
        Role(ColorScheme::onTertiaryContainer) { s, c -> s.copy(onTertiaryContainer = c) },
        Role(ColorScheme::background) { s, c -> s.copy(background = c) },
        Role(ColorScheme::onBackground) { s, c -> s.copy(onBackground = c) },
        Role(ColorScheme::surface) { s, c -> s.copy(surface = c) },
        Role(ColorScheme::onSurface) { s, c -> s.copy(onSurface = c) },
        Role(ColorScheme::surfaceVariant) { s, c -> s.copy(surfaceVariant = c) },
        Role(ColorScheme::onSurfaceVariant) { s, c -> s.copy(onSurfaceVariant = c) },
        Role(ColorScheme::surfaceTint) { s, c -> s.copy(surfaceTint = c) },
        Role(ColorScheme::inverseSurface) { s, c -> s.copy(inverseSurface = c) },
        Role(ColorScheme::inverseOnSurface) { s, c -> s.copy(inverseOnSurface = c) },
        Role(ColorScheme::error) { s, c -> s.copy(error = c) },
        Role(ColorScheme::onError) { s, c -> s.copy(onError = c) },
        Role(ColorScheme::errorContainer) { s, c -> s.copy(errorContainer = c) },
        Role(ColorScheme::onErrorContainer) { s, c -> s.copy(onErrorContainer = c) },
        Role(ColorScheme::outline) { s, c -> s.copy(outline = c) },
        Role(ColorScheme::outlineVariant) { s, c -> s.copy(outlineVariant = c) },
        Role(ColorScheme::scrim) { s, c -> s.copy(scrim = c) },
        Role(ColorScheme::surfaceBright) { s, c -> s.copy(surfaceBright = c) },
        Role(ColorScheme::surfaceDim) { s, c -> s.copy(surfaceDim = c) },
        Role(ColorScheme::surfaceContainer) { s, c -> s.copy(surfaceContainer = c) },
        Role(ColorScheme::surfaceContainerHigh) { s, c -> s.copy(surfaceContainerHigh = c) },
        Role(ColorScheme::surfaceContainerHighest) { s, c -> s.copy(surfaceContainerHighest = c) },
        Role(ColorScheme::surfaceContainerLow) { s, c -> s.copy(surfaceContainerLow = c) },
        Role(ColorScheme::surfaceContainerLowest) { s, c -> s.copy(surfaceContainerLowest = c) },
        Role(ColorScheme::primaryFixed) { s, c -> s.copy(primaryFixed = c) },
        Role(ColorScheme::primaryFixedDim) { s, c -> s.copy(primaryFixedDim = c) },
        Role(ColorScheme::onPrimaryFixed) { s, c -> s.copy(onPrimaryFixed = c) },
        Role(ColorScheme::onPrimaryFixedVariant) { s, c -> s.copy(onPrimaryFixedVariant = c) },
        Role(ColorScheme::secondaryFixed) { s, c -> s.copy(secondaryFixed = c) },
        Role(ColorScheme::secondaryFixedDim) { s, c -> s.copy(secondaryFixedDim = c) },
        Role(ColorScheme::onSecondaryFixed) { s, c -> s.copy(onSecondaryFixed = c) },
        Role(ColorScheme::onSecondaryFixedVariant) { s, c -> s.copy(onSecondaryFixedVariant = c) },
        Role(ColorScheme::tertiaryFixed) { s, c -> s.copy(tertiaryFixed = c) },
        Role(ColorScheme::tertiaryFixedDim) { s, c -> s.copy(tertiaryFixedDim = c) },
        Role(ColorScheme::onTertiaryFixed) { s, c -> s.copy(onTertiaryFixed = c) },
        Role(ColorScheme::onTertiaryFixedVariant) { s, c -> s.copy(onTertiaryFixedVariant = c) },
    )
}
