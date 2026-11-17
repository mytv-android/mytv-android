package com.github.mytv.android.ui.screen.settings.categories

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.github.mytv.android.BuildConfig
import com.github.mytv.android.R
import com.github.mytv.android.sync.CloudSync
import com.github.mytv.android.sync.CloudSyncData
import com.github.mytv.android.sync.CloudSyncProvider
import com.github.mytv.android.ui.material.Snackbar
import com.github.mytv.android.ui.material.Switch
import com.github.mytv.android.ui.screen.settings.SettingsViewModel
import com.github.mytv.android.ui.screen.settings.components.SettingsAction
import com.github.mytv.android.ui.screen.settings.components.SettingsActionItem
import com.github.mytv.android.ui.screen.settings.components.SettingsCategoryScreen
import com.github.mytv.android.ui.screen.settings.components.SettingsDialogButton
import com.github.mytv.android.ui.screen.settings.components.SettingsFilePickerMode
import com.github.mytv.android.ui.screen.settings.components.SettingsListItem
import com.github.mytv.android.ui.screen.settings.components.SettingsPickerItem
import com.github.mytv.android.ui.screen.settings.components.SettingsTextListItem
import com.github.mytv.android.ui.screen.settings.components.cloudSyncProviderChoice
import com.github.mytv.android.ui.screen.settings.components.settingsSection
import com.github.mytv.android.ui.screen.settings.settingsVM
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.focusOnLaunched
import com.github.mytv.core.data.utils.Globals
import kotlinx.coroutines.launch
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * 备份与同步：云同步（存到哪里、所选方式的字段、上传 / 恢复、启动时自动恢复、导入 / 导出应用数据文件）、
 * 本机（本机备份子页、系统备份）。「从云端恢复」与「导入」都先弹框确认版本 / 时间 / 设备后才应用。
 */
@Composable
fun SettingsSyncScreen(
    modifier: Modifier = Modifier,
    settingsViewModel: SettingsViewModel = settingsVM,
    toBackupScreen: () -> Unit = {},
    onReload: () -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val coroutineScope = rememberCoroutineScope()
    val locale = Locale.getDefault()
    val timeFormat = remember(locale) { SimpleDateFormat("yyyy-MM-dd HH:mm:ss", locale) }

    // 云端数据：null = 读取中；EMPTY = 没有数据（读取失败时也是 EMPTY，另记 pullFailed）
    var syncData by remember { mutableStateOf<CloudSyncData?>(null) }
    var pullFailed by remember { mutableStateOf(false) }
    var pushLoading by remember { mutableStateOf(false) }
    var restoreLoading by remember { mutableStateOf(false) }
    // 待确认恢复的云端数据；非 null 时显示确认框
    var pendingRestore by remember { mutableStateOf<CloudSyncData?>(null) }
    // pendingRestore 来自导入文件时，确认框标题与各字段用导入的文案
    var restoreFromImport by remember { mutableStateOf(false) }
    var exportLoading by remember { mutableStateOf(false) }
    var importLoading by remember { mutableStateOf(false) }

    val stringPullFailed = stringResource(R.string.cloud_sync_pull_failed)
    val stringPushSuccess = stringResource(R.string.cloud_sync_push_success)
    val stringPushFailed = stringResource(R.string.cloud_sync_push_failed)
    val stringApplySuccess = stringResource(R.string.cloud_sync_apply_success)
    val stringNoData = stringResource(R.string.cloud_sync_no_data)
    val stringExportSuccess = stringResource(R.string.cloud_sync_export_success)
    val stringExportFailed = stringResource(R.string.cloud_sync_export_failed)
    val stringImportFailed = stringResource(R.string.cloud_sync_import_failed)

    /** 导出文件名与网页面板一致：设备名-版本-时间.json */
    fun exportFileName(): String {
        val device = Globals.deviceName.replace(Regex("[\\\\/:*?\"<>|]"), "_")
        return "$device-v${BuildConfig.VERSION_NAME}-${System.currentTimeMillis()}.json"
    }

    // 导出 / 导入与网页面板的导入导出同一份数据，经系统文件选择器选位置
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) {
            coroutineScope.launch {
                exportLoading = true
                runCatching {
                    val json = Globals.json.encodeToString(CloudSync.getData())
                    Globals.context.contentResolver.openOutputStream(uri)?.use { output ->
                        output.write(json.toByteArray(Charsets.UTF_8))
                    } ?: throw IOException("无法写入所选位置")
                }.onSuccess { Snackbar.show(stringExportSuccess) }
                    .onFailure { Snackbar.show("$stringExportFailed：${it.message ?: ""}") }
                exportLoading = false
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            coroutineScope.launch {
                importLoading = true
                runCatching {
                    // 全文读成字符串再解码（6.0.1 的 CharsetReader 喂切片会 Bad position）
                    val text = Globals.context.contentResolver.openInputStream(uri)?.use { input ->
                        input.bufferedReader().readText()
                    } ?: throw IOException("无法读取所选文件")
                    Globals.json.decodeFromString<CloudSyncData>(text)
                }.onSuccess {
                    restoreFromImport = true
                    pendingRestore = it
                }.onFailure { Snackbar.show("$stringImportFailed：${it.message ?: ""}") }
                importLoading = false
            }
        }
    }

    suspend fun pullSyncData(): CloudSyncData {
        syncData = null
        val data = runCatching { CloudSync.pull() }
            .onSuccess { pullFailed = false }
            .getOrElse {
                Snackbar.show("$stringPullFailed：${it.message ?: ""}")
                pullFailed = true
                CloudSyncData.EMPTY
            }
        syncData = data
        return data
    }

    // 进页面、换了存储方式时重新读取云端
    LaunchedEffect(Configs.cloudSyncProvider) { pullSyncData() }

    val provider = Configs.cloudSyncProvider

    SettingsCategoryScreen(
        modifier = modifier,
        title = stringResource(R.string.settings_category_sync),
        summary = stringResource(R.string.settings_category_sync_summary),
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        settingsSection(R.string.settings_section_sync_cloud, key = "sync_cloud") {
            item(key = "sync_provider") {
                SettingsPickerItem(
                    modifier = Modifier.focusRequester(firstItemFocusRequester),
                    title = stringResource(R.string.cloud_sync_provider),
                    choice = cloudSyncProviderChoice(),
                    description = stringResource(R.string.settings_sync_provider_desc),
                )
            }

            when (provider) {
                CloudSyncProvider.GITHUB_GIST -> {
                    item(key = "sync_github_gist_id") {
                        SettingsTextListItem(
                            headlineContent = stringResource(R.string.cloud_sync_github_gist_id),
                            trailingText = Configs.cloudSyncGithubGistId,
                            value = Configs.cloudSyncGithubGistId,
                            onValueChange = { Configs.cloudSyncGithubGistId = it },
                        )
                    }
                    item(key = "sync_github_gist_token") {
                        SettingsTextListItem(
                            headlineContent = stringResource(R.string.cloud_sync_github_gist_token),
                            trailingText = Configs.cloudSyncGithubGistToken,
                            value = Configs.cloudSyncGithubGistToken,
                            onValueChange = { Configs.cloudSyncGithubGistToken = it },
                        )
                    }
                }

                CloudSyncProvider.GITEE_GIST -> {
                    item(key = "sync_gitee_gist_id") {
                        SettingsTextListItem(
                            headlineContent = stringResource(R.string.cloud_sync_gitee_gist_id),
                            trailingText = Configs.cloudSyncGiteeGistId,
                            value = Configs.cloudSyncGiteeGistId,
                            onValueChange = { Configs.cloudSyncGiteeGistId = it },
                        )
                    }
                    item(key = "sync_gitee_gist_token") {
                        SettingsTextListItem(
                            headlineContent = stringResource(R.string.cloud_sync_gitee_gist_token),
                            trailingText = Configs.cloudSyncGiteeGistToken,
                            value = Configs.cloudSyncGiteeGistToken,
                            onValueChange = { Configs.cloudSyncGiteeGistToken = it },
                        )
                    }
                }

                CloudSyncProvider.NETWORK_URL -> {
                    item(key = "sync_network_url") {
                        SettingsTextListItem(
                            headlineContent = stringResource(R.string.cloud_sync_network_url),
                            trailingText = Configs.cloudSyncNetworkUrl,
                            value = Configs.cloudSyncNetworkUrl,
                            onValueChange = { Configs.cloudSyncNetworkUrl = it },
                        )
                    }
                }

                CloudSyncProvider.LOCAL_FILE -> {
                    item(key = "sync_local_file_path") {
                        SettingsTextListItem(
                            headlineContent = stringResource(R.string.cloud_sync_local_file_path),
                            trailingText = Configs.cloudSyncLocalFilePath,
                            value = Configs.cloudSyncLocalFilePath,
                            onValueChange = { Configs.cloudSyncLocalFilePath = it },
                            filePickerMode = SettingsFilePickerMode.FILE_OR_DIRECTORY,
                            filePickerValue = {
                                if (it.isDirectory) it.path.trimEnd('/') + "/" else it.path
                            },
                        )
                    }
                }

                CloudSyncProvider.WEBDAV -> {
                    item(key = "sync_webdav_url") {
                        SettingsTextListItem(
                            headlineContent = stringResource(R.string.cloud_sync_webdav_url),
                            trailingText = Configs.cloudSyncWebDavUrl,
                            value = Configs.cloudSyncWebDavUrl,
                            onValueChange = { Configs.cloudSyncWebDavUrl = it },
                        )
                    }
                    item(key = "sync_webdav_username") {
                        SettingsTextListItem(
                            headlineContent = stringResource(R.string.cloud_sync_webdav_username),
                            trailingText = Configs.cloudSyncWebDavUsername,
                            value = Configs.cloudSyncWebDavUsername,
                            onValueChange = { Configs.cloudSyncWebDavUsername = it },
                        )
                    }
                    item(key = "sync_webdav_password") {
                        SettingsTextListItem(
                            headlineContent = stringResource(R.string.cloud_sync_webdav_password),
                            trailingText = Configs.cloudSyncWebDavPassword,
                            value = Configs.cloudSyncWebDavPassword,
                            onValueChange = { Configs.cloudSyncWebDavPassword = it },
                        )
                    }
                }
            }

            item(key = "sync_now") {
                val data = syncData
                val pushAction = SettingsAction(
                    label = stringResource(R.string.cloud_sync_push),
                    loading = pushLoading,
                    onSelect = {
                        if (!pushLoading) {
                            coroutineScope.launch {
                                pushLoading = true
                                runCatching { CloudSync.push() }
                                    .onSuccess {
                                        Snackbar.show(stringPushSuccess)
                                        pullSyncData()
                                    }
                                    .onFailure { Snackbar.show("$stringPushFailed：${it.message ?: ""}") }
                                pushLoading = false
                            }
                        }
                    },
                )
                val restoreAction = SettingsAction(
                    label = stringResource(R.string.cloud_sync_pull),
                    loading = restoreLoading,
                    onSelect = {
                        if (!restoreLoading) {
                            coroutineScope.launch {
                                restoreLoading = true
                                val pulled = pullSyncData()
                                restoreLoading = false
                                when {
                                    pullFailed -> Unit // 读取失败已提示
                                    pulled == CloudSyncData.EMPTY -> Snackbar.show(stringNoData)
                                    else -> pendingRestore = pulled
                                }
                            }
                        }
                    },
                )

                SettingsActionItem(
                    title = stringResource(R.string.settings_sync_now),
                    description = when {
                        data == null -> stringResource(R.string.settings_sync_loading)
                        pullFailed -> stringPullFailed
                        data == CloudSyncData.EMPTY -> stringNoData
                        else -> stringResource(
                            R.string.settings_sync_last_upload,
                            timeFormat.format(data.syncAt),
                            data.syncFrom,
                        )
                    },
                    // 只能恢复、不能上传的方式（网络链接）不显示上传
                    actions = if (provider.supportPush) listOf(pushAction, restoreAction) else listOf(restoreAction),
                )
            }

            item(key = "sync_auto_pull") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.cloud_sync_auto_pull),
                    supportingContent = stringResource(R.string.cloud_sync_auto_pull_desc),
                    trailingContent = { Switch(Configs.cloudSyncAutoPull, null) },
                    onSelect = {
                        Configs.cloudSyncAutoPull = !Configs.cloudSyncAutoPull
                    },
                )
            }

            item(key = "sync_import_export") {
                val exportAction = SettingsAction(
                    label = stringResource(R.string.cloud_sync_export),
                    loading = exportLoading,
                    onSelect = {
                        if (!exportLoading) exportLauncher.launch(exportFileName())
                    },
                )
                val importAction = SettingsAction(
                    label = stringResource(R.string.cloud_sync_import),
                    loading = importLoading,
                    onSelect = {
                        if (!importLoading) {
                            importLauncher.launch(arrayOf("application/json", "application/octet-stream"))
                        }
                    },
                )

                SettingsActionItem(
                    title = stringResource(R.string.settings_sync_import_export),
                    description = stringResource(R.string.settings_sync_import_export_desc),
                    actions = listOf(exportAction, importAction),
                )
            }
        }

        settingsSection(R.string.settings_section_sync_local, key = "sync_local") {
            item(key = "sync_backup") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_backup_manager),
                    supportingContent = stringResource(R.string.ui_backup_manager_desc),
                    onSelect = toBackupScreen,
                    link = true,
                )
            }

            item(key = "sync_system_backup") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_app_backup_enable),
                    supportingContent = stringResource(R.string.ui_app_backup_enable_desc),
                    trailingContent = { Switch(Configs.appBackupEnable, null) },
                    onSelect = {
                        Configs.appBackupEnable = !Configs.appBackupEnable
                    },
                )
            }
        }
    }

    pendingRestore?.let { data ->
        val labels = if (restoreFromImport) {
            RestoreDialogLabels(
                title = stringResource(R.string.settings_sync_import_title),
                versionLabel = stringResource(R.string.settings_sync_import_version),
                timeLabel = stringResource(R.string.settings_sync_import_time),
                deviceLabel = stringResource(R.string.settings_sync_import_device),
                warning = stringResource(R.string.settings_sync_import_warning),
            )
        } else {
            RestoreDialogLabels(
                title = stringResource(R.string.cloud_sync_pull),
                versionLabel = stringResource(R.string.cloud_sync_version),
                timeLabel = stringResource(R.string.cloud_sync_push_time),
                deviceLabel = stringResource(R.string.cloud_sync_push_device),
                warning = stringResource(R.string.settings_sync_restore_warning),
            )
        }
        CloudSyncRestoreDialog(
            data = data,
            labels = labels,
            timeFormat = timeFormat,
            onDismissRequest = {
                restoreFromImport = false
                pendingRestore = null
            },
            onConfirm = {
                restoreFromImport = false
                pendingRestore = null
                coroutineScope.launch {
                    data.apply()
                    settingsViewModel.refresh()
                    Snackbar.show(stringApplySuccess)
                    onReload()
                }
            },
        )
    }
}

/** 恢复确认框的文案：云端恢复与文件导入各一套标题、字段名与提示 */
private data class RestoreDialogLabels(
    val title: String,
    val versionLabel: String,
    val timeLabel: String,
    val deviceLabel: String,
    val warning: String,
)

/** 恢复前的确认框：来源（云端 / 导入文件）的版本、时间、设备（和备注），确认后用那份设置替换当前设置 */
@Composable
private fun CloudSyncRestoreDialog(
    data: CloudSyncData,
    labels: RestoreDialogLabels,
    timeFormat: SimpleDateFormat,
    onDismissRequest: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = {
            Text(
                text = labels.title,
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("${labels.versionLabel}: ${data.version}")
                Text("${labels.timeLabel}: ${timeFormat.format(data.syncAt)}")
                Text("${labels.deviceLabel}: ${data.syncFrom}")
                data.description?.let { Text("${stringResource(R.string.cloud_sync_description)}: $it") }
                Text(
                    text = labels.warning,
                    modifier = Modifier.padding(top = 8.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingsDialogButton(
                    modifier = Modifier.focusOnLaunched(),
                    text = stringResource(R.string.ui_password_dialog_cancel),
                    onSelect = onDismissRequest,
                )
                SettingsDialogButton(
                    text = stringResource(R.string.settings_action_restore),
                    primary = true,
                    onSelect = onConfirm,
                )
            }
        },
    )
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsSyncScreenPreview() {
    MyTvTheme {
        SettingsSyncScreen(settingsViewModel = SettingsViewModel())
    }
}
