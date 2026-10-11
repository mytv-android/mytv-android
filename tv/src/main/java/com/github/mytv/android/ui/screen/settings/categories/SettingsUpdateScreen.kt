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
fun SettingsUpdateScreen(
    modifier: Modifier = Modifier,
    settingsViewModel: SettingsViewModel = settingsVM,
    toUpdateChannelScreen: () -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    SettingsCategoryScreen(
        modifier = modifier,
        header = { BreadcrumbTitle("${stringResource(R.string.ui_dashboard_module_settings)} / ${stringResource(R.string.ui_channel_view_update)}") },
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        item {
            val channel = Configs.updateChannel

            SettingsListItem(
            modifier = Modifier.focusRequester(firstItemFocusRequester),
            headlineContent = stringResource(R.string.ui_channel_view_update_channel),
            trailingContent = when (channel) {
                "stable" -> stringResource(R.string.ui_channel_view_stable)
                "beta" -> stringResource(R.string.ui_channel_view_beta)
                "dev" -> stringResource(R.string.ui_channel_view_dev)
                else -> channel
            },
            index = 1,
            onSelect = toUpdateChannelScreen,
            link = true,
            )
        }

        item {
            val forceRemind = Configs.updateForceRemind

            SettingsListItem(
                headlineContent = stringResource(R.string.ui_channel_view_force_remind),
                supportingContent = if (forceRemind)
                        stringResource(R.string.ui_channel_view_force_remind_on)
                    else
                        stringResource(R.string.ui_channel_view_force_remind_off),
                trailingContent = {
                    Switch(forceRemind, null)
                },
                index = -1,
                onSelect = {
                    Configs.updateForceRemind = !Configs.updateForceRemind
                },
            )
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsUpdateScreenPreview() {
    MyTvTheme {
        SettingsUpdateScreen()
    }
}
