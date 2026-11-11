package com.github.mytv.android.ui.screen.settings.categories

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import com.github.mytv.android.R
import com.github.mytv.android.ui.screen.settings.components.SettingsCategoryScreen
import com.github.mytv.android.ui.screen.settings.components.SettingsListItem
import com.github.mytv.android.ui.screen.settings.components.SettingsTag
import com.github.mytv.android.ui.screen.settings.components.settingsSection
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.Configs

/** 字幕与画质：AI 实时字幕、字幕翻译、字幕样式、画质增强（各自进入子页） */
@Composable
fun SettingsEnhanceScreen(
    modifier: Modifier = Modifier,
    toVideoPlayerASRScreen: () -> Unit = {},
    toVideoPlayerTranslationScreen: () -> Unit = {},
    toUiVideoPlayerSubtitleSettingsScreen: () -> Unit = {},
    toVideoPlayerEnhancementScreen: () -> Unit = {},
    toVideoPlayerFilterScreen: () -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    SettingsCategoryScreen(
        modifier = modifier,
        title = stringResource(R.string.settings_category_enhance),
        summary = stringResource(R.string.settings_category_enhance_summary),
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        settingsSection(R.string.settings_section_enhance_subtitles, key = "enhance_subtitles") {
            item(key = "enhance_asr") {
                SettingsListItem(
                    modifier = Modifier.focusRequester(firstItemFocusRequester),
                    headlineContent = stringResource(R.string.ui_player_view_real_time_asr),
                    supportingContent = stringResource(R.string.ui_player_view_real_time_asr_desc),
                    valueLabel = if (Configs.videoPlayerRealTimeASR) {
                        stringResource(R.string.ui_player_view_asr_status_on)
                    } else {
                        stringResource(R.string.ui_player_view_asr_status_off)
                    },
                    onSelect = toVideoPlayerASRScreen,
                    link = true,
                    beta = true,
                )
            }

            item(key = "enhance_translation") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_player_view_asr_translation),
                    supportingContent = stringResource(R.string.ui_player_view_asr_translation_desc),
                    valueLabel = Configs.videoPlayerASRTranslationEngine.ifBlank {
                        stringResource(R.string.ui_player_view_asr_translation_not_configured)
                    },
                    onSelect = toVideoPlayerTranslationScreen,
                    link = true,
                    beta = true,
                )
            }

            item(key = "enhance_subtitle_style") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_video_player_subtitle_settings),
                    supportingContent = stringResource(R.string.ui_video_player_subtitle_settings_desc),
                    onSelect = toUiVideoPlayerSubtitleSettingsScreen,
                    link = true,
                )
            }
        }

        settingsSection(R.string.settings_section_enhance_picture, key = "enhance_picture") {
            item(key = "enhance_video_enhancement") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_player_view_video_enhancement),
                    supportingContent = stringResource(R.string.ui_player_view_video_enhancement_desc),
                    valueLabel = "${stringResource(Configs.globalVideoPlayerSuperResolutionMode.labelResId)} / " +
                        stringResource(Configs.globalVideoPlayerFrameInterpolationMode.labelResId) +
                        if (Configs.globalVideoPlayerInterpolationTargetFps ==
                            Configs.VideoPlayerInterpolationTargetFps.AUTO
                        ) {
                            ""
                        } else {
                            " · ${stringResource(Configs.globalVideoPlayerInterpolationTargetFps.labelResId)}"
                        },
                    tags = listOf(SettingsTag.experimental()),
                    onSelect = toVideoPlayerEnhancementScreen,
                    link = true,
                )
            }

            item(key = "enhance_mpv_filter") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_player_view_mpv_filter),
                    supportingContent = stringResource(R.string.settings_mpv_filter_desc),
                    valueLabel = when (Configs.videoPlayerMpvFilterPreset) {
                        Configs.MpvFilterPreset.OFF -> stringResource(R.string.settings_mpv_filter_preset_off)
                        Configs.MpvFilterPreset.SHARPEN -> stringResource(R.string.settings_mpv_filter_preset_sharpen)
                        Configs.MpvFilterPreset.DENOISE -> stringResource(R.string.settings_mpv_filter_preset_denoise)
                        Configs.MpvFilterPreset.COLOR -> stringResource(R.string.settings_mpv_filter_preset_color)
                        Configs.MpvFilterPreset.DEINTERLACE ->
                            stringResource(R.string.settings_mpv_filter_preset_deinterlace)
                        Configs.MpvFilterPreset.CUSTOM -> stringResource(R.string.settings_mpv_filter_preset_custom)
                    },
                    onSelect = toVideoPlayerFilterScreen,
                    link = true,
                )
            }
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsEnhanceScreenPreview() {
    MyTvTheme {
        SettingsEnhanceScreen()
    }
}
