package com.github.mytv.android.ui.screen.settings.components

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.mytv.android.R
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.utils.focusOnLaunched
import com.github.mytv.android.utlis.DeviceFileBrowser
import com.github.mytv.android.utlis.DeviceFileBrowserException
import com.github.mytv.android.utlis.DeviceFileError
import com.github.mytv.android.utlis.DeviceFileRoot
import com.github.mytv.android.utlis.DeviceFileSelection
import com.github.mytv.android.utlis.FileListData
import com.github.mytv.core.designsystem.Icon.Filled
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

enum class SettingsFilePickerMode { FILE, DIRECTORY, FILE_OR_DIRECTORY }

/** 通用设备文件选择器：只回填路径，不上传、不复制，也不读取文件内容。 */
@Composable
internal fun SettingsFilePickerDialog(
    mode: SettingsFilePickerMode,
    initialPath: String,
    onSelect: (DeviceFileSelection) -> Unit,
    onDismissRequest: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var roots by remember { mutableStateOf<List<DeviceFileRoot>>(emptyList()) }
    var externalStorageGranted by remember { mutableStateOf(true) }
    var currentPath by remember { mutableStateOf<String?>(null) }
    var listing by remember { mutableStateOf<FileListData?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }

    val invalidPathText = stringResource(R.string.ui_file_picker_invalid_path)
    val directoryErrorText = stringResource(R.string.ui_file_picker_directory_error)

    fun navigate(path: String) {
        listing = null
        error = null
        currentPath = path
    }

    fun select(path: String) {
        scope.launch {
            try {
                val selection = DeviceFileBrowser.select(path)
                if (selection == null) error = invalidPathText else onSelect(selection)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = invalidPathText
            }
        }
    }

    LaunchedEffect(reload) {
        val previousPath = currentPath
        loading = true
        try {
            val rootData = DeviceFileBrowser.roots()
            roots = rootData.roots
            externalStorageGranted = rootData.externalStorageGranted
            if (previousPath == null) {
                val initialDirectory = DeviceFileBrowser.initialDirectory(initialPath.toDeviceFilePath()).path
                if (currentPath == null) currentPath = initialDirectory
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            error = directoryErrorText
            loading = false
        }
    }

    LaunchedEffect(currentPath, reload) {
        val path = currentPath ?: return@LaunchedEffect
        loading = true
        error = null
        try {
            listing = DeviceFileBrowser.list(path)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: DeviceFileBrowserException) {
            listing = null
            error = when (e.error) {
                DeviceFileError.INVALID_PATH -> invalidPathText
                DeviceFileError.NOT_DIRECTORY -> directoryErrorText
            }
        } catch (_: Exception) {
            listing = null
            error = directoryErrorText
        } finally {
            loading = false
        }
    }

    val displayedPath = listing?.path ?: currentPath.orEmpty()
    val selectedRoot = roots
        .filter { displayedPath == it.path || displayedPath.startsWith(it.path + File.separator) }
        .maxByOrNull { it.path.length }
        ?.path
        .orEmpty()

    AlertDialog(
        shape = LocalDynamicCinemaTokens.current.shapes.panel,
        onDismissRequest = onDismissRequest,
        title = {
            Text(
                text = stringResource(
                    when (mode) {
                        SettingsFilePickerMode.FILE -> R.string.ui_file_picker_title_file
                        SettingsFilePickerMode.DIRECTORY -> R.string.ui_file_picker_title_directory
                        SettingsFilePickerMode.FILE_OR_DIRECTORY -> R.string.ui_file_picker_title_any
                    }
                ),
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
            )
        },
        text = {
            BackHandler(enabled = listing?.parent != null) {
                listing?.parent?.let(::navigate)
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (roots.isNotEmpty() && !externalStorageGranted) {
                    Text(
                        text = stringResource(R.string.ui_file_picker_permission_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (roots.isNotEmpty()) {
                    SettingsOptionRow(
                        label = stringResource(R.string.ui_file_picker_storage_location),
                        options = roots.map { it.path to it.name },
                        selected = selectedRoot,
                        onSelect = ::navigate,
                    )
                }
                if (displayedPath.isNotEmpty()) {
                    Text(
                        text = displayedPath,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                when {
                    loading -> Text(
                        text = stringResource(R.string.ui_file_picker_loading),
                        style = MaterialTheme.typography.bodyMedium,
                    )

                    error != null -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = error.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                        SettingsListItem(
                            headlineContent = stringResource(R.string.ui_file_picker_retry),
                            onSelect = { reload++ },
                        )
                    }

                    else -> {
                        val data = listing
                        val entries = data?.entries.orEmpty().filter {
                            mode != SettingsFilePickerMode.DIRECTORY || it.isDir
                        }
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f, fill = false),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            data?.parent?.let { parent ->
                                item(key = "parent:${data.path}") {
                                    SettingsListItem(
                                        modifier = Modifier.focusOnLaunched(data.path),
                                        headlineContent = stringResource(R.string.ui_file_picker_parent),
                                        trailingIcon = Filled.KeyboardArrowUp,
                                        onSelect = { navigate(parent) },
                                    )
                                }
                            }
                            if (data != null && entries.isEmpty()) {
                                item(key = "empty:${data.path}") {
                                    Text(
                                        text = stringResource(R.string.ui_file_picker_empty),
                                        modifier = Modifier.padding(12.dp),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            itemsIndexed(
                                items = entries,
                                key = { _, entry -> "${data?.path}/${entry.name}" },
                                contentType = { _, entry -> if (entry.isDir) "directory" else "file" },
                            ) { index, entry ->
                                val path = File(data?.path, entry.name).path
                                SettingsListItem(
                                    modifier = if (data?.parent == null && index == 0) {
                                        Modifier.focusOnLaunched(data?.path ?: path)
                                    } else {
                                        Modifier
                                    },
                                    headlineContent = entry.name,
                                    trailingIcon = if (entry.isDir) Filled.ChevronRight else null,
                                    onSelect = {
                                        if (entry.isDir) navigate(path) else select(path)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingsDialogButton(
                    text = stringResource(R.string.ui_password_dialog_cancel),
                    onSelect = onDismissRequest,
                )
                if (mode != SettingsFilePickerMode.FILE) {
                    SettingsDialogButton(
                        text = stringResource(R.string.ui_file_picker_select_current),
                        onSelect = { listing?.path?.let(::select) },
                        enabled = listing != null && !loading && error == null,
                        primary = true,
                    )
                }
            }
        },
    )
}

/** file URI 只用于定位初始目录；普通绝对路径（含 #、空格、中文）保持原样。 */
private fun String.toDeviceFilePath(): String {
    val raw = trim()
    if (!raw.startsWith("file://", ignoreCase = true)) return raw
    return runCatching { Uri.parse(raw).path }.getOrNull().orEmpty()
}
