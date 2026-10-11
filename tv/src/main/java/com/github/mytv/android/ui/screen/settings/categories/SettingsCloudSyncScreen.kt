package com.github.mytv.android.ui.screen.settings.categories

import com.github.mytv.android.ui.screen.components.BreadcrumbTitle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.material.Switch
import androidx.compose.material3.Text
import kotlinx.coroutines.launch
import com.github.mytv.android.sync.CloudSync
import com.github.mytv.android.sync.CloudSyncData
import com.github.mytv.android.sync.CloudSyncProvider
import com.github.mytv.android.ui.material.ProgressIndicator
import com.github.mytv.android.ui.material.Snackbar
import com.github.mytv.android.ui.screen.components.AppScaffoldHeaderBtn
import com.github.mytv.android.ui.screen.settings.SettingsViewModel
import com.github.mytv.android.ui.screen.settings.components.SettingsCategoryScreen
import com.github.mytv.android.ui.screen.settings.components.SettingsListItem
import com.github.mytv.android.ui.screen.settings.components.SettingsTextListItem
import com.github.mytv.android.ui.screen.settings.settingsVM
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.core.designsystem.Icon.Outlined
import java.text.SimpleDateFormat
import java.util.Locale
import com.github.mytv.android.R
import androidx.compose.ui.res.stringResource
@Composable
fun SettingsCloudSyncScreen(
    modifier: Modifier = Modifier,
    settingsViewModel: SettingsViewModel = settingsVM,
    toCloudSyncProviderScreen: () -> Unit = {},
    onReload: () -> Unit = {},
    onBackPressed: () -> Unit = {},
    debugInitialSyncData: CloudSyncData? = null,
) {
    val coroutineScope = rememberCoroutineScope()
    var syncData by remember { mutableStateOf(debugInitialSyncData) }
    val string_syncFailed = stringResource(R.string.cloud_sync_pull_failed)
    val string_pushSuccess = stringResource(R.string.cloud_sync_push_success)
    val string_pushFailed = stringResource(R.string.cloud_sync_push_failed)
    val string_applySuccess = stringResource(R.string.cloud_sync_apply_success)
    suspend fun pullSyncData() {
        syncData = null
        runCatching { syncData = CloudSync.pull() }
            .onFailure {
                Snackbar.show(string_syncFailed)
                syncData = CloudSyncData.EMPTY
            }
    }

    LaunchedEffect(Unit) { pullSyncData() }

    SettingsCategoryScreen(
        modifier = modifier,
        header = { BreadcrumbTitle("${stringResource(R.string.ui_dashboard_module_settings)} / ${stringResource(R.string.ui_channel_view_cloud_sync)}") },
        headerExtra = {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (Configs.cloudSyncProvider.supportPull) {
                    AppScaffoldHeaderBtn(
                        title = stringResource(R.string.cloud_sync_pull),
                        imageVector = Outlined.CloudDownload,
                        loading = syncData == null,
                        onSelect = { coroutineScope.launch { pullSyncData() } },
                    )
                }

                if (Configs.cloudSyncProvider.supportPush) {
                    var pushLoading by remember { mutableStateOf(false) }
                    AppScaffoldHeaderBtn(
                        title = stringResource(R.string.cloud_sync_push),
                        imageVector = Outlined.CloudUpload,
                        loading = pushLoading,
                        onSelect = {
                            coroutineScope.launch {
                                pushLoading = true
                                runCatching { CloudSync.push() }
                                    .onSuccess {
                                        Snackbar.show(string_pushSuccess)
                                        pullSyncData()
                                    }
                                    .onFailure { Snackbar.show(string_pushFailed) }
                                pushLoading = false
                            }
                        },
                    )
                }
            }
        },
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        item {
            SettingsListItem(
                modifier = Modifier.focusRequester(firstItemFocusRequester),
                headlineContent = stringResource(R.string.cloud_sync_data),
                index = 1,
                supportingContent = stringResource(R.string.cloud_sync_data_long_press),
                trailingContent = {
                    if (syncData == null) {
                        return@SettingsListItem ProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            color = LocalContentColor.current,
                        )
                    }

                    syncData?.let { nnSyncData ->
                        if (nnSyncData == CloudSyncData.EMPTY) {
                            Text(stringResource(R.string.cloud_sync_no_data))
                        } else {
                            Column {
                                Text("${stringResource(R.string.cloud_sync_version)}: ${nnSyncData.version}")

                                val timeFormat =
                                    SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
                                Text("${stringResource(R.string.cloud_sync_push_time)}: ${timeFormat.format(nnSyncData.syncAt)}")
                                Text("${stringResource(R.string.cloud_sync_push_device)}: ${nnSyncData.syncFrom}")
                                nnSyncData.description?.let { Text("${stringResource(R.string.cloud_sync_description)}: $it") }
                            }
                        }
                    }
                },
                onLongSelect = {
                    syncData?.let { nnSyncData ->
                        if (syncData != CloudSyncData.EMPTY) {
                            coroutineScope.launch {
                                nnSyncData.apply()
                                settingsViewModel.refresh()
                                Snackbar.show(string_applySuccess)
                                onReload()
                            }
                        }
                    }
                },
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.cloud_sync_auto_pull),
                supportingContent = stringResource(R.string.cloud_sync_auto_pull_desc),
                trailingContent = {
                    Switch(Configs.cloudSyncAutoPull, null)
                },
                onSelect = {
                    Configs.cloudSyncAutoPull = !Configs.cloudSyncAutoPull
                },
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_app_backup_enable),
                supportingContent = stringResource(R.string.ui_app_backup_enable_desc),
                trailingContent = {
                    Switch(Configs.appBackupEnable, null)
                },
                onSelect = {
                    Configs.appBackupEnable = !Configs.appBackupEnable
                },
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.cloud_sync_provider),
                trailingContent = Configs.cloudSyncProvider.label,
                onSelect = toCloudSyncProviderScreen,
                link = true,
            )
        }

        when (Configs.cloudSyncProvider) {
            CloudSyncProvider.GITHUB_GIST -> {
                item {
                    SettingsTextListItem(
                        headlineContent = stringResource(R.string.cloud_sync_github_gist_id),
                        trailingText = Configs.cloudSyncGithubGistId,
                        value = Configs.cloudSyncGithubGistId,
                        onValueChange = { Configs.cloudSyncGithubGistId = it },
                    )
                }

                item {
                    SettingsTextListItem(
                        headlineContent = stringResource(R.string.cloud_sync_github_gist_token),
                        index = -1,
                        trailingText = Configs.cloudSyncGithubGistToken,
                        value = Configs.cloudSyncGithubGistToken,
                        onValueChange = { Configs.cloudSyncGithubGistToken = it },
                    )
                }
            }

            CloudSyncProvider.GITEE_GIST -> {
                item {
                    SettingsTextListItem(
                        headlineContent = stringResource(R.string.cloud_sync_gitee_gist_id),
                        trailingText = Configs.cloudSyncGiteeGistId,
                        value = Configs.cloudSyncGiteeGistId,
                        onValueChange = { Configs.cloudSyncGiteeGistId = it },
                    )
                }

                item {
                    SettingsTextListItem(
                        headlineContent = stringResource(R.string.cloud_sync_gitee_gist_token),
                        index = -1,
                        trailingText = Configs.cloudSyncGiteeGistToken,
                        value = Configs.cloudSyncGiteeGistToken,
                        onValueChange = { Configs.cloudSyncGiteeGistToken = it },
                    )
                }
            }

            CloudSyncProvider.NETWORK_URL -> {
                item {
                    SettingsTextListItem(
                        headlineContent = stringResource(R.string.cloud_sync_network_url),
                        index = -1,
                        trailingText = Configs.cloudSyncNetworkUrl,
                        value = Configs.cloudSyncNetworkUrl,
                        onValueChange = { Configs.cloudSyncNetworkUrl = it },
                    )
                }
            }

            CloudSyncProvider.LOCAL_FILE -> {
                item {
                    SettingsTextListItem(
                        headlineContent = stringResource(R.string.cloud_sync_local_file_path),
                        index = -1,
                        trailingText = Configs.cloudSyncLocalFilePath,
                        value = Configs.cloudSyncLocalFilePath,
                        onValueChange = { Configs.cloudSyncLocalFilePath = it },
                    )
                }
            }

            CloudSyncProvider.WEBDAV -> {
                item {
                    SettingsTextListItem(
                        headlineContent = stringResource(R.string.cloud_sync_webdav_url),
                        trailingText = Configs.cloudSyncWebDavUrl,
                        value = Configs.cloudSyncWebDavUrl,
                        onValueChange = { Configs.cloudSyncWebDavUrl = it },
                    )
                }

                item {
                    SettingsTextListItem(
                        headlineContent = stringResource(R.string.cloud_sync_webdav_username),
                        trailingText = Configs.cloudSyncWebDavUsername,
                        value = Configs.cloudSyncWebDavUsername,
                        onValueChange = { Configs.cloudSyncWebDavUsername = it },
                    )
                }

                item {
                    SettingsTextListItem(
                        headlineContent = stringResource(R.string.cloud_sync_webdav_password),
                        index = -1,
                        trailingText = Configs.cloudSyncWebDavPassword,
                        value = Configs.cloudSyncWebDavPassword,
                        onValueChange = { Configs.cloudSyncWebDavPassword = it },
                    )
                }
            }
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsCloudSyncScreenPreview() {
    MyTvTheme {
        SettingsCloudSyncScreen(
            settingsViewModel = SettingsViewModel(),
            debugInitialSyncData = CloudSyncData(
                version = "9.9.9",
                syncFrom = "客厅的电视",
                syncAt = System.currentTimeMillis(),
                description = "mytv-android云同步测试",
            ),
        )
    }
}
