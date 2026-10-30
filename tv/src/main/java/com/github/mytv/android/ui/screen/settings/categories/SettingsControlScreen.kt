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
fun SettingsControlScreen(
    modifier: Modifier = Modifier,
    settingsViewModel: SettingsViewModel = settingsVM,
    toUiControlActionSettingsScreen: () -> Unit = {},
    toGestureZonesScreen: () -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    SettingsCategoryScreen(
        modifier = modifier,
        header = { BreadcrumbTitle("${stringResource(R.string.ui_dashboard_module_settings)} / ${stringResource(R.string.ui_channel_view_control)}") },
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        item {
            val loop = Configs.iptvChannelChangeListLoop

            SettingsListItem(
                modifier = Modifier.focusRequester(firstItemFocusRequester),
                index = 1,
                headlineContent = stringResource(R.string.ui_channel_list_loop),
                supportingContent = stringResource(R.string.ui_channel_list_loop_desc),
                trailingContent = {
                    Switch(loop, null)
                },
                onSelect = {
                    Configs.iptvChannelChangeListLoop = !Configs.iptvChannelChangeListLoop
                },
            )
        }
        
        item {
            val crossGroup = Configs.iptvChannelChangeCrossGroup

            SettingsListItem(
                headlineContent = stringResource(R.string.ui_channel_change_cross_group),
                supportingContent = stringResource(R.string.ui_channel_change_cross_group_desc),
                trailingContent = {
                    Switch(crossGroup, null)
                },
                onSelect = {
                    Configs.iptvChannelChangeCrossGroup = !Configs.iptvChannelChangeCrossGroup
                },
            )
        }
        
        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_gesture_zones),
                supportingContent = stringResource(R.string.ui_gesture_zones_desc),
                onSelect = toGestureZonesScreen,
                link = true,
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_control_action_settings),
                supportingContent = stringResource(R.string.ui_control_action_settings_desc),
                index = -1,
                onSelect = toUiControlActionSettingsScreen,
                link = true,
            )
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsControlScreenPreview() {
    MyTvTheme {
        SettingsControlScreen()
    }
}
