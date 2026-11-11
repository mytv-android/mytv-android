package com.github.mytv.android.ui.screen.settings.subcategories

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import com.github.mytv.android.R
import com.github.mytv.android.ui.screen.settings.components.SettingsCategoryScreen
import com.github.mytv.android.ui.screen.settings.components.SettingsPickerItem
import com.github.mytv.android.ui.screen.settings.components.SettingsTextListItem
import com.github.mytv.android.ui.screen.settings.components.mpvFilterPresetChoice
import com.github.mytv.android.ui.screen.settings.components.mpvFilterStrengthChoice
import com.github.mytv.android.ui.screen.settings.components.settingsSection
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.Configs

/** 画面滤镜：MPV 预设与自定义 vf 表达式；只对 MPV 内核生效 */
@Composable
fun SettingsVideoPlayerFilterScreen(
    modifier: Modifier = Modifier,
    onBackPressed: () -> Unit = {},
) {
    SettingsCategoryScreen(
        modifier = modifier,
        title = stringResource(R.string.ui_player_view_mpv_filter),
        summary = stringResource(R.string.settings_mpv_filter_desc),
        onBackPressed = onBackPressed,
    ) { _ ->
        settingsSection(R.string.settings_section_enhance_picture, key = "mpv_filter") {
            item(key = "mpv_filter_preset") {
                SettingsPickerItem(
                    title = stringResource(R.string.settings_mpv_filter_preset_title),
                    choice = mpvFilterPresetChoice(),
                    description = stringResource(R.string.settings_mpv_filter_desc),
                )
            }

            when (Configs.videoPlayerMpvFilterPreset) {
                Configs.MpvFilterPreset.SHARPEN,
                Configs.MpvFilterPreset.DENOISE,
                Configs.MpvFilterPreset.COLOR,
                -> item(key = "mpv_filter_strength") {
                    SettingsPickerItem(
                        title = stringResource(R.string.settings_mpv_filter_strength_title),
                        choice = mpvFilterStrengthChoice(),
                    )
                }

                Configs.MpvFilterPreset.CUSTOM -> item(key = "mpv_filter_custom") {
                    val expression = Configs.videoPlayerMpvFilterCustom
                    SettingsTextListItem(
                        headlineContent = stringResource(R.string.settings_mpv_filter_custom_title),
                        supportingContent = stringResource(R.string.settings_mpv_filter_custom_desc),
                        trailingText = expression.ifBlank { stringResource(R.string.settings_value_not_set) },
                        value = expression,
                        onValueChange = { Configs.videoPlayerMpvFilterCustom = it },
                        placeholder = "lavfi=[eq=saturation=1.2]",
                    )
                }

                else -> Unit
            }
        }
    }
}

@Preview(device = "spec:width=1280dp,height=720dp")
@Composable
private fun SettingsVideoPlayerFilterScreenPreview() {
    MyTvTheme {
        SettingsVideoPlayerFilterScreen()
    }
}
