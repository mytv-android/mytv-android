package com.github.mytv.android.ui.screen.settings.categories

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import com.github.mytv.android.R
import com.github.mytv.android.ui.material.ConfirmDialog
import com.github.mytv.android.ui.material.Snackbar
import com.github.mytv.android.ui.material.Switch
import com.github.mytv.android.ui.screen.settings.SettingsViewModel
import com.github.mytv.android.ui.screen.settings.components.SettingsAction
import com.github.mytv.android.ui.screen.settings.components.SettingsActionItem
import com.github.mytv.android.ui.screen.settings.components.SettingsCategoryScreen
import com.github.mytv.android.ui.screen.settings.components.SettingsChoiceItem
import com.github.mytv.android.ui.screen.settings.components.SettingsListItem
import com.github.mytv.android.ui.screen.settings.components.settingsSection
import com.github.mytv.android.ui.screen.settings.components.updateChannelChoice
import com.github.mytv.android.ui.screen.settings.settingsVM
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.AppCacheCleaner
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.core.data.utils.Globals
import com.github.mytv.core.data.utils.SP
import com.github.mytv.core.util.utils.FsUtil
import com.github.mytv.core.util.utils.humanizeBytes
import kotlinx.coroutines.launch

/**
 * 应用与系统：开机（自动打开 / 只启动后台服务，二者互斥）、更新（渠道、弹窗提醒）、
 * 存储与权限（缓存管理、清除缓存、缓存位置、权限子页、恢复初始设置）。
 */
@Composable
fun SettingsAppScreen(
    modifier: Modifier = Modifier,
    settingsViewModel: SettingsViewModel = settingsVM,
    toPermissionsScreen: () -> Unit = {},
    toCacheManagementScreen: () -> Unit = {},
    onCheckUpdate: () -> Unit = {},
    onReload: () -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val coroutineScope = rememberCoroutineScope()
    val stringCacheCleared = stringResource(R.string.ui_cache_cleared)
    val stringInited = stringResource(R.string.ui_channel_view_restore_initialization_support)
    // 「恢复初始设置」的二次确认：SP.clear() 清掉订阅源、收藏与全部偏好，不可撤销
    var restoreConfirmVisible by remember { mutableStateOf(false) }

    SettingsCategoryScreen(
        modifier = modifier,
        title = stringResource(R.string.settings_category_app),
        summary = stringResource(R.string.settings_category_app_summary),
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        settingsSection(R.string.settings_section_app_boot, key = "app_boot") {
            item(key = "app_boot_launch") {
                SettingsListItem(
                    modifier = Modifier.focusRequester(firstItemFocusRequester),
                    headlineContent = stringResource(R.string.ui_channel_view_boot_start),
                    supportingContent = stringResource(R.string.ui_channel_view_boot_start_support),
                    trailingContent = { Switch(Configs.appBootLaunch, null) },
                    onSelect = {
                        Configs.appBootLaunch = !Configs.appBootLaunch
                        if (Configs.appBootLaunch) Configs.appBootSilentService = false
                    },
                )
            }

            item(key = "app_boot_silent_service") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_channel_view_boot_silent_service),
                    supportingContent = stringResource(R.string.ui_channel_view_boot_silent_service_support),
                    trailingContent = { Switch(Configs.appBootSilentService, null) },
                    onSelect = {
                        Configs.appBootSilentService = !Configs.appBootSilentService
                        if (Configs.appBootSilentService) Configs.appBootLaunch = false
                    },
                )
            }
        }

        settingsSection(R.string.settings_section_app_update, key = "app_update") {
            item(key = "app_update_channel") {
                SettingsChoiceItem(
                    title = stringResource(R.string.ui_channel_view_update_channel),
                    choice = updateChannelChoice(onCheckUpdate),
                    description = stringResource(R.string.settings_app_update_channel_desc),
                )
            }

            item(key = "app_update_force_remind") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_channel_view_force_remind),
                    trailingContent = { Switch(Configs.updateForceRemind, null) },
                    onSelect = {
                        Configs.updateForceRemind = !Configs.updateForceRemind
                    },
                )
            }
        }

        settingsSection(R.string.settings_section_app_storage, key = "app_storage") {
            item(key = "app_cache_management") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.settings_cache_title),
                    supportingContent = stringResource(R.string.settings_cache_summary),
                    onSelect = toCacheManagementScreen,
                    link = true,
                )
            }

            item(key = "app_clear_cache") {
                var totalSize by remember { mutableLongStateOf(0L) }
                var cacheRefreshKey by remember { mutableLongStateOf(0L) }
                LaunchedEffect(cacheRefreshKey) {
                    FsUtil.getDirSizeFlow(Globals.cacheDir).collect { totalSize = it }
                }

                SettingsActionItem(
                    title = stringResource(R.string.ui_channel_view_clear_cache),
                    description = stringResource(R.string.settings_app_clear_cache_desc),
                    valueLabel = totalSize.humanizeBytes(),
                    actions = listOf(
                        SettingsAction(
                            label = stringResource(R.string.settings_action_clear),
                            onSelect = {
                                settingsViewModel.iptvChannelLinePlayableHostList = emptySet()
                                settingsViewModel.iptvChannelLinePlayableUrlList = emptySet()
                                coroutineScope.launch {
                                    AppCacheCleaner.clearAllCaches()
                                    cacheRefreshKey = System.currentTimeMillis()

                                    Snackbar.show(stringCacheCleared)
                                    onReload()
                                }
                            },
                        ),
                    ),
                )
            }

            item(key = "app_cache_external") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_app_cache_path_external),
                    supportingContent = stringResource(R.string.ui_app_cache_path_external_desc),
                    trailingContent = { Switch(Configs.cachePathExternal, null) },
                    onSelect = {
                        Configs.cachePathExternal = !Configs.cachePathExternal
                    },
                )
            }

            item(key = "app_permissions") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_channel_view_permissions),
                    supportingContent = stringResource(R.string.settings_app_permissions_desc),
                    onSelect = toPermissionsScreen,
                    link = true,
                )
            }

            item(key = "app_restore_initialization") {
                SettingsActionItem(
                    title = stringResource(R.string.ui_channel_view_restore_initialization),
                    description = stringResource(R.string.settings_app_restore_desc),
                    danger = true,
                    actions = listOf(
                        SettingsAction(
                            label = stringResource(R.string.settings_action_restore),
                            danger = true,
                            onSelect = { restoreConfirmVisible = true },
                        ),
                    ),
                )
            }
        }
    }

    if (restoreConfirmVisible) {
        ConfirmDialog(
            title = stringResource(R.string.ui_channel_view_restore_initialization),
            text = "确定恢复初始设置？订阅源、收藏与全部偏好设置都将被清除，此操作不可撤销。",
            confirmText = stringResource(R.string.settings_action_restore),
            onConfirm = {
                SP.clear()
                Snackbar.show(stringInited)
                onReload()
            },
            onDismissRequest = { restoreConfirmVisible = false },
        )
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsAppScreenPreview() {
    MyTvTheme {
        SettingsAppScreen()
    }
}
