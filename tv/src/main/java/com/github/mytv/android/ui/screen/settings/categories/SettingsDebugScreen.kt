package com.github.mytv.android.ui.screen.settings.categories

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import com.github.mytv.android.R
import com.github.mytv.android.ui.material.Switch
import com.github.mytv.android.ui.screen.settings.components.SettingsCategoryScreen
import com.github.mytv.android.ui.screen.settings.components.SettingsListItem
import com.github.mytv.android.ui.screen.settings.components.rememberSettingsAdvancedState
import com.github.mytv.android.ui.screen.settings.components.settingsAdvancedSection
import com.github.mytv.android.ui.screen.settings.components.settingsSection
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.Configs

/**
 * 帮助与诊断：排查播放问题（播放信息、解码能力子页、运行日志子页）、流畅度（性能信息、焦点优化）；高级里是布局网格。
 */
@Composable
fun SettingsDebugScreen(
    modifier: Modifier = Modifier,
    toUiSettingsDecoderInfoScreen: () -> Unit = {},
    toLogScreen: () -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val advanced = rememberSettingsAdvancedState("debug")

    SettingsCategoryScreen(
        modifier = modifier,
        title = stringResource(R.string.settings_category_debug),
        summary = stringResource(R.string.settings_category_debug_summary),
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        settingsSection(R.string.settings_section_debug_playback, key = "debug_playback") {
            item(key = "debug_player_metadata") {
                SettingsListItem(
                    modifier = Modifier.focusRequester(firstItemFocusRequester),
                    headlineContent = stringResource(R.string.settings_debug_player_info),
                    supportingContent = stringResource(R.string.ui_debug_show_player_metadata_desc),
                    trailingContent = { Switch(Configs.debugShowVideoPlayerMetadata, null) },
                    onSelect = {
                        Configs.debugShowVideoPlayerMetadata = !Configs.debugShowVideoPlayerMetadata
                    },
                )
            }

            item(key = "debug_decoder_info") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_debug_decoder_info),
                    supportingContent = stringResource(R.string.ui_debug_decoder_info_desc),
                    onSelect = toUiSettingsDecoderInfoScreen,
                    link = true,
                )
            }

            item(key = "debug_log") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_channel_view_log),
                    supportingContent = stringResource(R.string.settings_debug_log_desc),
                    onSelect = toLogScreen,
                    link = true,
                )
            }
        }

        settingsSection(R.string.settings_section_debug_smooth, key = "debug_smooth") {
            item(key = "debug_show_fps") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_debug_show_fps),
                    supportingContent = stringResource(R.string.ui_debug_show_fps_desc),
                    trailingContent = { Switch(Configs.debugShowFps, null) },
                    onSelect = {
                        Configs.debugShowFps = !Configs.debugShowFps
                    },
                )
            }

            item(key = "debug_focus_optimize") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_focus_optimize),
                    supportingContent = stringResource(R.string.ui_focus_optimize_desc),
                    trailingContent = { Switch(Configs.uiFocusOptimize, null) },
                    onSelect = {
                        Configs.uiFocusOptimize = !Configs.uiFocusOptimize
                    },
                )
            }
        }

        settingsAdvancedSection(advanced, key = "debug") {
            item(key = "debug_layout_grids") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_debug_show_layout_grids),
                    supportingContent = stringResource(R.string.settings_debug_layout_grids_desc),
                    trailingContent = { Switch(Configs.debugShowLayoutGrids, null) },
                    onSelect = {
                        Configs.debugShowLayoutGrids = !Configs.debugShowLayoutGrids
                    },
                )
            }
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsDebugScreenPreview() {
    MyTvTheme {
        SettingsDebugScreen()
    }
}
