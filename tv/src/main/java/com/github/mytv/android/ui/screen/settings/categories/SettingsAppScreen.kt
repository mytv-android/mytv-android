package com.github.mytv.android.ui.screen.settings.categories

import com.github.mytv.android.ui.screen.components.BreadcrumbTitle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.tooling.preview.Preview
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.material.Switch
import androidx.compose.material3.Text
import kotlinx.coroutines.launch
import com.github.mytv.core.data.utils.Globals
import com.github.mytv.core.data.utils.SP
import com.github.mytv.core.util.utils.FsUtil
import com.github.mytv.core.util.utils.humanizeBytes
import com.github.mytv.android.ui.material.Snackbar
import com.github.mytv.android.ui.screen.Screens
import com.github.mytv.android.ui.screen.settings.SettingsViewModel
import com.github.mytv.android.ui.screen.settings.components.SettingsCategoryScreen
import com.github.mytv.android.ui.screen.settings.components.SettingsListItem
import com.github.mytv.android.ui.screen.settings.settingsVM
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.AppCacheCleaner
import com.github.mytv.android.R
import com.github.mytv.android.cast.CastReceiver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
@Composable
fun SettingsAppScreen(
    modifier: Modifier = Modifier,
    settingsViewModel: SettingsViewModel = settingsVM,
    toLanguageScreen: () -> Unit = {},
    toStartupScreen: () -> Unit = {},
    toCastPanelScreen: () -> Unit = {},
    toBackupScreen: () -> Unit = {},
    onReload: () -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val coroutineScope = rememberCoroutineScope()
    val context = LocalContext.current
    val string_cacheCleared = stringResource(R.string.ui_cache_cleared)
    val string_inited = stringResource(R.string.ui_channel_view_restore_initialization_support)
    SettingsCategoryScreen(
        modifier = modifier,
        header = { BreadcrumbTitle("${stringResource(R.string.ui_dashboard_module_settings)} / ${stringResource(R.string.ui_channel_view_general)}") },
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        item {
            SettingsListItem(
                modifier = Modifier.focusRequester(firstItemFocusRequester),
                index = 1,
                headlineContent = stringResource(R.string.ui_settings_language),
                supportingContent = stringResource(R.string.ui_settings_language_desc),
                onSelect = toLanguageScreen,
                link = true,
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_channel_view_boot_start),
                supportingContent = stringResource(R.string.ui_channel_view_boot_start_support),
                trailingContent = {
                    Switch(Configs.appBootLaunch, null)
                },
                onSelect = {
                    Configs.appBootLaunch = !Configs.appBootLaunch
                    if (Configs.appBootLaunch) Configs.appBootSilentService = false
                },
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_channel_view_boot_silent_service),
                supportingContent = stringResource(R.string.ui_channel_view_boot_silent_service_support),
                trailingContent = {
                    Switch(Configs.appBootSilentService, null)
                },
                onSelect = {
                    Configs.appBootSilentService = !Configs.appBootSilentService
                    if (Configs.appBootSilentService) Configs.appBootLaunch = false
                },
            )
        }

        item {

            val startupScreenLabel = when (Configs.appStartupScreen) {
                Screens.Dashboard.name -> stringResource(R.string.ui_dashboard_module_dashboard)
                Screens.Live.name -> stringResource(R.string.ui_dashboard_module_live)
                Screens.Favorites.name -> stringResource(R.string.ui_dashboard_module_favorites)
                Screens.Search.name -> stringResource(R.string.ui_dashboard_module_search)
                Screens.MultiView.name -> stringResource(R.string.ui_dashboard_module_multi_view)
                Screens.Channels.name -> stringResource(R.string.ui_dashboard_module_all_channels)
                Screens.EpgGuide.name -> stringResource(R.string.ui_dashboard_module_epg_guide)
                else -> ""
            }

            SettingsListItem(
                headlineContent = stringResource(R.string.ui_app_startup_page),
                trailingContent = {
                    Text(startupScreenLabel)
                },
                onSelect = toStartupScreen,
                link = true,
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_channel_view_picture_in_picture),
                trailingContent = {
                    Switch(Configs.appPipEnable, null)
                },
                onSelect = {
                    Configs.appPipEnable = !Configs.appPipEnable
                    if (Configs.appPipEnable) Configs.appBackgroundPlayEnable = false
                },
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_app_background_play),
                supportingContent = stringResource(R.string.ui_app_background_play_desc),
                trailingContent = {
                    Switch(Configs.appBackgroundPlayEnable, null)
                },
                onSelect = {
                    Configs.appBackgroundPlayEnable = !Configs.appBackgroundPlayEnable
                    if (Configs.appBackgroundPlayEnable) Configs.appPipEnable = false
                },
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.settings_app_cast_receiver),
                supportingContent = stringResource(R.string.settings_app_cast_receiver_desc),
                trailingContent = {
                    Switch(Configs.castReceiverEnabled, null)
                },
                onSelect = {
                    Configs.castReceiverEnabled = !Configs.castReceiverEnabled
                    if (Configs.castReceiverEnabled) {
                        CastReceiver.start(context)
                    } else {
                        CastReceiver.stop(context)
                    }
                },
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.settings_cast_panel),
                supportingContent = stringResource(R.string.settings_cast_panel_link_desc),
                onSelect = toCastPanelScreen,
                link = true,
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_app_cache_path_external),
                supportingContent = stringResource(R.string.ui_app_cache_path_external_desc),
                trailingContent = {
                    Switch(Configs.cachePathExternal, null)
                },
                onSelect = {
                    Configs.cachePathExternal = !Configs.cachePathExternal
                },
            )
        }

        item {
            var totalSize by remember { mutableLongStateOf(0L) }
            var cacheRefreshKey by remember { mutableLongStateOf(0L) }
            LaunchedEffect(cacheRefreshKey) {
                FsUtil.getDirSizeFlow(Globals.cacheDir).collect { totalSize = it }
            }

            SettingsListItem(
                headlineContent = stringResource(R.string.ui_channel_view_clear_cache),
                trailingContent = "${stringResource(R.string.ui_channel_view_clear_cache_support)} ${totalSize.humanizeBytes()}",
                onSelect = {
                    settingsViewModel.iptvChannelLinePlayableHostList = emptySet()
                    settingsViewModel.iptvChannelLinePlayableUrlList = emptySet()
                    coroutineScope.launch {
                        AppCacheCleaner.clearAllCaches()
                        cacheRefreshKey = System.currentTimeMillis()

                        Snackbar.show(string_cacheCleared)
                        onReload()
                    }
                },
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_backup_manager),
                supportingContent = stringResource(R.string.ui_backup_manager_desc),
                onSelect = toBackupScreen,
                link = true,
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_channel_view_restore_initialization),
                index = -1,
                onSelect = {
                    SP.clear()
                    Snackbar.show(string_inited)
                    onReload()
                },
            )
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsSystemScreenPreview() {
    MyTvTheme {
        SettingsAppScreen()
    }
}
