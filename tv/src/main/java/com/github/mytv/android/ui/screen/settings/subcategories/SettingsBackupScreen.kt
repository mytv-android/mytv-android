package com.github.mytv.android.ui.screen.settings.subcategories

import com.github.mytv.android.ui.screen.components.BreadcrumbTitle
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.github.mytv.core.designsystem.Icon.Filled
import com.github.mytv.core.util.utils.humanizeBytes
import com.github.mytv.android.R
import com.github.mytv.android.ui.material.ConfirmDialog
import com.github.mytv.android.ui.material.Snackbar
import com.github.mytv.android.ui.screen.settings.components.SettingsCategoryScreen
import com.github.mytv.android.ui.screen.settings.components.SettingsDialogButton
import com.github.mytv.android.ui.screen.settings.components.SettingsListItem
import com.github.mytv.android.ui.screen.settings.components.SettingsTextEditDialog
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.focusOnLaunched
import com.github.mytv.android.utlis.BackupItem
import com.github.mytv.android.utlis.BackupManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val BACKUP_NAME_REGEX = Regex("^[A-Za-z0-9._-]{1,64}$")

/**
 * 备份管理：在本机创建 / 恢复 / 删除数据快照（应用设置 + 数据库），与网页面板「备份管理」同一份备份。
 */
@Composable
fun SettingsBackupScreen(
    modifier: Modifier = Modifier,
    onBackPressed: () -> Unit = {},
) {
    val coroutineScope = rememberCoroutineScope()
    val locale = Locale.getDefault()
    val timeFormat = remember(locale) { SimpleDateFormat("yyyy-MM-dd HH:mm:ss", locale) }
    var backups by remember { mutableStateOf(emptyList<BackupItem>()) }
    var refreshKey by remember { mutableLongStateOf(0L) }
    var isCreateVisible by remember { mutableStateOf(false) }
    var selectedBackup by remember { mutableStateOf<BackupItem?>(null) }
    // 备份删除的二次确认：恢复对话框里点「删除」只转到确认弹窗，不直接删
    var pendingDeleteBackup by remember { mutableStateOf<BackupItem?>(null) }

    val stringCreated = stringResource(R.string.ui_backup_create_success)
    val stringRestored = stringResource(R.string.ui_backup_restore_success)
    val stringDeleted = stringResource(R.string.ui_backup_delete_success)
    val stringFailed = stringResource(R.string.ui_backup_operation_failed)
    val stringInvalidName = stringResource(R.string.ui_backup_name_hint)

    LaunchedEffect(refreshKey) {
        backups = withContext(Dispatchers.IO) { BackupManager.list() }
    }

    /** 在 IO 线程执行备份操作，结束后提示并刷新列表 */
    fun runBackupAction(successText: String, action: () -> Unit) {
        coroutineScope.launch {
            val result = runCatching { withContext(Dispatchers.IO) { action() } }
            result
                .onSuccess { Snackbar.show(successText) }
                .onFailure { Snackbar.show("$stringFailed：${it.message ?: ""}") }
            refreshKey = System.currentTimeMillis()
        }
    }

    SettingsCategoryScreen(
        modifier = modifier,
        header = {
            BreadcrumbTitle(
                "${stringResource(R.string.ui_dashboard_module_settings)} / " +
                    "${stringResource(R.string.settings_category_sync)} / " +
                    stringResource(R.string.ui_backup_manager)
            )
        },
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        val total = backups.size + 1

        item {
            SettingsListItem(
                modifier = Modifier.focusRequester(firstItemFocusRequester),
                headlineContent = stringResource(R.string.ui_backup_create),
                supportingContent = stringResource(R.string.ui_backup_manager_desc),
                trailingIcon = Filled.Add,
                index = segmentIndex(0, total),
                onSelect = { isCreateVisible = true },
            )
        }

        backups.forEachIndexed { i, backup ->
            item {
                val time = remember(backup.time, timeFormat) { timeFormat.format(Date(backup.time)) }
                SettingsListItem(
                    headlineContent = backup.name,
                    supportingContent = "$time · ${backup.size.humanizeBytes()}",
                    index = segmentIndex(i + 1, total),
                    onSelect = { selectedBackup = backup },
                )
            }
        }
    }

    if (isCreateVisible) {
        val defaultName = remember {
            "backup_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        }
        SettingsTextEditDialog(
            title = stringResource(R.string.ui_backup_create),
            initialValue = defaultName,
            label = stringResource(R.string.ui_backup_name),
            hint = stringInvalidName,
            validate = { if (BACKUP_NAME_REGEX.matches(it)) null else stringInvalidName },
            onConfirm = { name ->
                isCreateVisible = false
                runBackupAction(stringCreated) { BackupManager.create(name) }
            },
            onDismissRequest = { isCreateVisible = false },
        )
    }

    selectedBackup?.let { backup ->
        AlertDialog(
            onDismissRequest = { selectedBackup = null },
            title = {
                Text(
                    text = backup.name,
                    modifier = Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center,
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.ui_backup_restore_warning),
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                )
            },
            dismissButton = {
                SettingsDialogButton(
                    text = stringResource(R.string.ui_channel_view_delete),
                    onSelect = {
                        selectedBackup = null
                        pendingDeleteBackup = backup
                    },
                )
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SettingsDialogButton(
                        modifier = Modifier.focusOnLaunched(),
                        text = stringResource(R.string.ui_password_dialog_cancel),
                        onSelect = { selectedBackup = null },
                    )
                    SettingsDialogButton(
                        text = stringResource(R.string.ui_backup_restore),
                        primary = true,
                        onSelect = {
                            selectedBackup = null
                            runBackupAction(stringRestored) { BackupManager.restore(backup.name) }
                        },
                    )
                }
            },
        )
    }

    pendingDeleteBackup?.let { backup ->
        ConfirmDialog(
            title = "删除备份",
            text = "确定删除备份「${backup.name}」？删除后无法恢复。",
            confirmText = stringResource(R.string.ui_channel_view_delete),
            onConfirm = { runBackupAction(stringDeleted) { BackupManager.delete(backup.name) } },
            onDismissRequest = { pendingDeleteBackup = null },
        )
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsBackupScreenPreview() {
    MyTvTheme {
        SettingsBackupScreen()
    }
}
