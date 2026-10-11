package com.github.mytv.android.ui.screen.settings.categories

import com.github.mytv.android.ui.screen.components.BreadcrumbTitle
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.tooling.preview.Preview
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.material.Switch
import androidx.compose.material3.Text
import com.github.mytv.android.ui.screen.settings.SettingsViewModel
import com.github.mytv.android.ui.screen.settings.components.SettingsCategoryScreen
import com.github.mytv.android.ui.screen.settings.components.SettingsListItem
import com.github.mytv.android.ui.screen.settings.settingsVM
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.R
import androidx.compose.ui.res.stringResource

@Composable
fun SettingsEpgScreen(
    modifier: Modifier = Modifier,
    settingsViewModel: SettingsViewModel = settingsVM,
    toEpgSourceScreen: () -> Unit = {},
    toEpgRefreshTimeThresholdScreen: () -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val epgLoadedOnStartupOptions = stringResource(R.string.epg_loaded_on_Startup)
    SettingsCategoryScreen(
        modifier = modifier,
        header = { BreadcrumbTitle("${stringResource(R.string.ui_dashboard_module_settings)} / ${stringResource(R.string.ui_channel_view_epg)}") },
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        item {
            SettingsListItem(
                modifier = Modifier.focusRequester(firstItemFocusRequester),
                headlineContent = stringResource(R.string.ui_epg_enable),
                supportingContent = stringResource(R.string.ui_epg_enable_desc),
                index = 1,
                trailingContent = { Switch(Configs.epgEnable, null) },
                onSelect = { Configs.epgEnable = !Configs.epgEnable },
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_epg_source_follow_iptv),
                supportingContent = stringResource(R.string.ui_epg_source_follow_iptv_desc),
                trailingContent = { Switch(Configs.epgSourceFollowIptv, null) },
                onSelect = {
                    Configs.epgSourceFollowIptv = !Configs.epgSourceFollowIptv
                },
            )
        }
        
        item{
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_epg_source_load_all),
                supportingContent = stringResource(R.string.ui_epg_source_load_all_desc),
                trailingContent = { Switch(Configs.epgSourceLoadAll, null) },
                onSelect = {
                    Configs.epgSourceLoadAll = !Configs.epgSourceLoadAll
                },
            )
        }
        if (Configs.uiUseClassicPanelScreen) {
            item{
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_epg_always_show_in_classic_channel_screen),
                    supportingContent = stringResource(R.string.ui_epg_always_show_in_classic_channel_screen_desc),
                    trailingContent = { Switch(Configs.alwaysShowEPGInClassicChannelScreen, null) },
                    onSelect = {
                        Configs.alwaysShowEPGInClassicChannelScreen = !Configs.alwaysShowEPGInClassicChannelScreen
                    },
                )
            }
        }

        item {
            val currentEpgSource = settingsViewModel.epgSourceCurrent

            SettingsListItem(
                headlineContent = stringResource(R.string.ui_epg_source_custom),
                trailingContent = { Text(currentEpgSource.name) },
                onSelect = toEpgSourceScreen,
                link = true,
            )
        }

        item {
            val epgRefreshTimeThreshold = Configs.epgRefreshTimeThreshold
            val epgRefreshTimeThresholdText = if (epgRefreshTimeThreshold < 0) {
                epgLoadedOnStartupOptions
            } else {
                "${epgRefreshTimeThreshold}:00"
            }
            val epgRefreshTimeSupportingText = if(epgRefreshTimeThreshold < 0){
                stringResource(R.string.ui_epg_refresh_time_on_startup_threshold_desc)
            } else {
                stringResource(R.string.ui_epg_refresh_time_threshold_desc, epgRefreshTimeThreshold)
            }
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_epg_refresh_time_threshold),
                trailingContent = { Text(epgRefreshTimeThresholdText) },
                supportingContent = epgRefreshTimeSupportingText,
                index = -1,
                onSelect = toEpgRefreshTimeThresholdScreen,
                link = true,
            )
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsEpgScreenPreview() {
    MyTvTheme {
        SettingsEpgScreen()
    }
}
