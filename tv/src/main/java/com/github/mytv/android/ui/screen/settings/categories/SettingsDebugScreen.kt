package com.github.mytv.android.ui.screen.settings.categories

import com.github.mytv.android.ui.screen.components.BreadcrumbTitle
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.tooling.preview.Preview
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.material.Switch
import com.github.mytv.android.ui.screen.settings.SettingsViewModel
import com.github.mytv.android.ui.screen.settings.components.SettingsCategoryScreen
import com.github.mytv.android.ui.screen.settings.components.SettingsListItem
import com.github.mytv.android.ui.screen.settings.settingsVM
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.R
import androidx.compose.ui.res.stringResource

@Composable
fun SettingsDebugScreen(
    modifier: Modifier = Modifier,
    settingsViewModel: SettingsViewModel = settingsVM,
    toUiSettingsDecoderInfoScreen: () -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    SettingsCategoryScreen(
        modifier = modifier,
        header = { BreadcrumbTitle("${stringResource(R.string.ui_dashboard_module_settings)} / ${stringResource(R.string.ui_channel_view_debug)}") },
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        // item {
        //     SettingsListItem(
        //         modifier = Modifier.focusRequester(firstItemFocusRequester),
        //         headlineContent = "开发者模式",
        //         trailingContent = {
        //             Switch(Configs.debugDeveloperMode, null)
        //         },
        //         onSelect = {
        //             Configs.debugDeveloperMode = !Configs.debugDeveloperMode
        //         },
        //     )
        // }

        item {
            SettingsListItem(
                modifier = Modifier.focusRequester(firstItemFocusRequester),
                headlineContent = stringResource(R.string.ui_debug_show_fps),
                supportingContent = stringResource(R.string.ui_debug_show_fps_desc),
                index = 1,
                trailingContent = {
                    Switch(Configs.debugShowFps, null)
                },
                onSelect = {
                    Configs.debugShowFps = !Configs.debugShowFps
                },
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_debug_show_player_metadata),
                supportingContent = stringResource(R.string.ui_debug_show_player_metadata_desc),
                trailingContent = {
                    Switch(Configs.debugShowVideoPlayerMetadata, null)
                },
                onSelect = {
                    Configs.debugShowVideoPlayerMetadata =
                        !Configs.debugShowVideoPlayerMetadata
                },
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_debug_show_layout_grids),
                trailingContent = {
                    Switch(Configs.debugShowLayoutGrids, null)
                },
                onSelect = {
                    Configs.debugShowLayoutGrids =
                        !Configs.debugShowLayoutGrids
                },
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_debug_decoder_info),
                supportingContent = stringResource(R.string.ui_debug_decoder_info_desc),
                index = -1,
                onSelect = toUiSettingsDecoderInfoScreen,
                link = true,
            )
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
