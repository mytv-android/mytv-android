package com.github.mytv.android.ui.screen.settings.categories

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import com.github.mytv.android.R
import com.github.mytv.android.ui.screen.settings.SettingsViewModel
import com.github.mytv.android.ui.screen.settings.components.SettingsCategoryScreen
import com.github.mytv.android.ui.screen.settings.components.SettingsChoice
import com.github.mytv.android.ui.screen.settings.components.SettingsChoiceItem
import com.github.mytv.android.ui.screen.settings.components.SettingsChoiceOption
import com.github.mytv.android.ui.screen.settings.components.SettingsListItem
import com.github.mytv.android.ui.screen.settings.components.SettingsPickerItem
import com.github.mytv.android.ui.screen.settings.components.appLanguageChoice
import com.github.mytv.android.ui.screen.settings.components.appStartupScreenChoice
import com.github.mytv.android.ui.screen.settings.components.settingsSection
import com.github.mytv.android.ui.screen.settings.components.uiDensityScaleRatioChoice
import com.github.mytv.android.ui.screen.settings.components.uiFontScaleRatioChoice
import com.github.mytv.android.ui.screen.settings.components.uiScreenOrientationChoice
import com.github.mytv.android.ui.screen.settings.components.uiTimeShowModeChoice
import com.github.mytv.android.ui.screen.settings.settingsVM
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.OrientationPolicy

/**
 * 外观：主题（深浅模式、配色、自定义主题入口）、语言与启动、大小、屏幕时钟。
 * 自定义主题与主题色板在「主题」子页；屏幕方向只在非电视设备上出现。
 */
@Composable
fun SettingsLookScreen(
    modifier: Modifier = Modifier,
    settingsViewModel: SettingsViewModel = settingsVM,
    toThemeScreen: () -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val context = LocalContext.current
    val isTvDevice = remember(context) { OrientationPolicy.isTvDevice(context) }

    SettingsCategoryScreen(
        modifier = modifier,
        title = stringResource(R.string.settings_category_look),
        summary = stringResource(R.string.settings_category_look_summary),
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        settingsSection(R.string.settings_section_look_theme, key = "look_theme") {
            item(key = "look_theme_mode") {
                SettingsChoiceItem(
                    modifier = Modifier.focusRequester(firstItemFocusRequester),
                    title = stringResource(R.string.app_theme_mode),
                    choice = themeModeChoice(),
                )
            }

            item(key = "look_theme_color") {
                SettingsPickerItem(
                    title = stringResource(R.string.app_theme_color),
                    choice = themeColorProviderChoice(),
                    description = stringResource(R.string.app_theme_color_desc),
                )
            }

            item(key = "look_theme_custom") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_theme_custom),
                    supportingContent = stringResource(R.string.ui_theme_custom_desc),
                    valueLabel = settingsViewModel.themeAppCurrent?.name,
                    onSelect = toThemeScreen,
                    link = true,
                )
            }
        }

        settingsSection(R.string.settings_section_look_language, key = "look_language") {
            item(key = "look_language") {
                SettingsPickerItem(
                    title = stringResource(R.string.ui_settings_language),
                    choice = appLanguageChoice(),
                )
            }

            item(key = "look_startup") {
                SettingsPickerItem(
                    title = stringResource(R.string.ui_app_startup_page),
                    choice = appStartupScreenChoice(),
                )
            }

            if (!isTvDevice) {
                item(key = "look_orientation") {
                    SettingsChoiceItem(
                        title = stringResource(R.string.ui_screen_orientation),
                        choice = uiScreenOrientationChoice(),
                        description = stringResource(R.string.ui_screen_orientation_desc),
                    )
                }
            }
        }

        settingsSection(R.string.settings_section_look_size, key = "look_size") {
            item(key = "look_density") {
                SettingsPickerItem(
                    title = stringResource(R.string.ui_density_scale_ratio),
                    choice = uiDensityScaleRatioChoice(),
                    description = stringResource(R.string.settings_look_density_desc),
                )
            }

            item(key = "look_font") {
                SettingsPickerItem(
                    title = stringResource(R.string.ui_font_scale_ratio),
                    choice = uiFontScaleRatioChoice(),
                    description = stringResource(R.string.settings_look_font_desc),
                )
            }
        }

        settingsSection(R.string.settings_section_look_clock, key = "look_clock") {
            item(key = "look_time_show") {
                SettingsChoiceItem(
                    title = stringResource(R.string.ui_time_show_mode),
                    choice = uiTimeShowModeChoice(),
                    description = stringResource(R.string.settings_look_time_desc),
                )
            }
        }
    }
}

/** 深浅模式：浅色 / 深色 / 跟随系统（Configs.themeMode 0 / 1 / 2） */
@Composable
private fun themeModeChoice(): SettingsChoice {
    val options = listOf(
        SettingsChoiceOption(stringResource(R.string.app_theme_light)),
        SettingsChoiceOption(stringResource(R.string.app_theme_dark)),
        SettingsChoiceOption(stringResource(R.string.app_theme_system)),
    )
    val selectedIndex = Configs.themeMode.takeIf { it in options.indices } ?: -1
    return SettingsChoice(
        options = options,
        selectedIndex = selectedIndex,
        valueLabel = options.getOrNull(selectedIndex)?.label.orEmpty(),
        onSelect = { index -> Configs.themeMode = index },
    )
}

/** 配色：内置颜色 / 基于背景颜色 / 朴素颜色（Configs.themeColorProvider 0 / 1 / 2） */
@Composable
private fun themeColorProviderChoice(): SettingsChoice {
    val options = listOf(
        SettingsChoiceOption(stringResource(R.string.app_theme_color_follow_system)),
        SettingsChoiceOption(stringResource(R.string.app_theme_color_follow_app_background)),
        SettingsChoiceOption(stringResource(R.string.app_theme_color_pure)),
    )
    val selectedIndex = Configs.themeColorProvider.takeIf { it in options.indices } ?: -1
    return SettingsChoice(
        options = options,
        selectedIndex = selectedIndex,
        valueLabel = options.getOrNull(selectedIndex)?.label.orEmpty(),
        onSelect = { index -> Configs.themeColorProvider = index },
    )
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsLookScreenPreview() {
    MyTvTheme {
        SettingsLookScreen()
    }
}
