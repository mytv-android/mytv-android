package com.github.mytv.android.ui.screen.settings.subcategories

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.github.mytv.core.designsystem.Icon.Outlined
import com.github.mytv.android.R
import com.github.mytv.android.python.PythonService
import com.github.mytv.android.services.ServiceEditor
import com.github.mytv.android.services.ServiceRegistry
import com.github.mytv.android.ui.material.ListItem
import com.github.mytv.android.ui.screen.settings.components.SettingsDialogButton
import com.github.mytv.android.ui.screen.settings.components.SettingsEditDialog
import com.github.mytv.android.ui.screen.settings.components.SettingsFilePickerMode
import com.github.mytv.android.ui.screen.settings.components.SettingsOptionRow
import com.github.mytv.android.ui.screen.settings.components.SettingsSwitchRow
import com.github.mytv.android.ui.screen.settings.components.SettingsTextField
import com.github.mytv.android.ui.utils.focusOnLaunched
import com.github.mytv.android.ui.utils.handleKeyEvents

private fun defaultPortOf(language: String) = when (language) {
    PythonService.LANGUAGE_PHP -> PythonService.DEFAULT_PORT_PHP
    PythonService.LANGUAGE_JS -> PythonService.DEFAULT_PORT_JS
    else -> PythonService.DEFAULT_PORT
}

/**
 * 服务添加/编辑，字段与网页面板的服务对话框一致；保存走 [ServiceEditor]，与面板同一套校验。
 * 从电脑选择脚本文件上传仍只在网页面板提供，应用内「直接填写」可粘贴代码。
 */
@Composable
fun PythonServiceEditDialog(
    editService: PythonService? = null,
    onSaved: (String) -> Unit = {},
    onDismissRequest: () -> Unit = {},
) {
    val initial = editService ?: PythonService()
    val isEdit = editService != null
    val scope = rememberCoroutineScope()

    var name by remember { mutableStateOf(initial.name) }
    var language by remember { mutableStateOf(initial.language) }
    var port by remember { mutableStateOf(initial.port.toString()) }
    var codeSource by remember { mutableIntStateOf(initial.codeSource) }
    var codeUrl by remember { mutableStateOf(initial.codeUrl) }
    var code by remember { mutableStateOf("") }
    var loadedCode by remember { mutableStateOf("") }
    var refreshIntervalHours by remember { mutableStateOf(initial.refreshIntervalHours.toString()) }
    var enabled by remember { mutableStateOf(initial.enabled) }
    var lanShare by remember { mutableStateOf(initial.lanShare) }
    var httpUserAgent by remember { mutableStateOf(initial.httpUserAgent) }
    var httpProxy by remember { mutableStateOf(initial.httpProxy) }
    var extraArgs by remember { mutableStateOf(initial.extraArgs) }
    var envVars by remember { mutableStateOf(initial.envVars) }
    var autoRestart by remember { mutableStateOf(initial.autoRestart) }
    var saving by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<String?>(null) }

    // 编辑「直接填写」的服务时载入已保存的脚本，未改动则保存时不重写
    LaunchedEffect(Unit) {
        if (isEdit && initial.codeSource == PythonService.CODE_SOURCE_UPLOAD) {
            val saved = withContext(Dispatchers.IO) { ServiceRegistry.readScript(initial.id) }.orEmpty()
            code = saved
            loadedCode = saved
        }
    }

    val required = stringResource(R.string.ui_settings_edit_required)
    val invalidNumber = stringResource(R.string.ui_settings_edit_invalid_number)
    val nameError = if (name.isBlank()) required else null
    val portValue = port.trim().toIntOrNull()?.takeIf { it in 1..65535 }
    val codeError = when (codeSource) {
        PythonService.CODE_SOURCE_UPLOAD -> if (code.isBlank()) required else null
        else -> if (codeUrl.isBlank()) required else null
    }
    val canConfirm = !saving && nameError == null && portValue != null && codeError == null

    SettingsEditDialog(
        title = stringResource(
            if (isEdit) R.string.ui_python_service_edit else R.string.ui_python_service_add
        ),
        onDismissRequest = onDismissRequest,
        confirmEnabled = canConfirm,
        confirmText = stringResource(
            if (saving) R.string.ui_python_service_saving else R.string.ui_password_dialog_confirm
        ),
        onConfirm = {
            if (canConfirm) {
                saving = true
                saveError = null
                scope.launch {
                    val request = ServiceEditor.Request(
                        id = initial.id,
                        name = name,
                        language = language,
                        port = portValue,
                        enabled = enabled,
                        lanShare = lanShare,
                        codeSource = codeSource,
                        codeUrl = if (codeSource == PythonService.CODE_SOURCE_UPLOAD) "" else codeUrl,
                        code = if (codeSource == PythonService.CODE_SOURCE_UPLOAD && code != loadedCode) code else "",
                        httpUserAgent = httpUserAgent,
                        httpProxy = httpProxy,
                        refreshIntervalHours = refreshIntervalHours.trim().toIntOrNull() ?: 0,
                        extraArgs = extraArgs,
                        envVars = envVars,
                        autoRestart = autoRestart,
                    )
                    val result = runCatching { withContext(Dispatchers.IO) { ServiceEditor.save(request) } }
                    saving = false
                    result
                        .onSuccess(onSaved)
                        .onFailure { saveError = it.message ?: it.javaClass.simpleName }
                }
            }
        },
    ) {
        saveError?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }

        SettingsTextField(
            modifier = Modifier.focusOnLaunched(),
            value = name,
            onValueChange = { name = it },
            label = stringResource(R.string.ui_python_service_name),
            supportingText = nameError.takeIf { name.isNotEmpty() },
            isError = nameError != null && name.isNotEmpty(),
        )

        // 语言决定脚本存放目录与运行环境，已保存的服务不可再改
        if (isEdit) {
            Text(
                "${stringResource(R.string.ui_python_service_language)}：" +
                    when (language) {
                        PythonService.LANGUAGE_PHP -> "PHP"
                        PythonService.LANGUAGE_JS -> "JavaScript"
                        else -> "Python"
                    },
                style = MaterialTheme.typography.bodyMedium,
            )
        } else {
            SettingsOptionRow(
                label = stringResource(R.string.ui_python_service_language),
                options = listOf(
                    PythonService.LANGUAGE_PYTHON to "Python",
                    PythonService.LANGUAGE_PHP to "PHP",
                    PythonService.LANGUAGE_JS to "JavaScript",
                ),
                selected = language,
                onSelect = {
                    // 端口仍是旧语言默认值时跟着换，避免各语言服务默认端口撞车
                    if (port == defaultPortOf(language).toString()) port = defaultPortOf(it).toString()
                    language = it
                },
            )
        }

        SettingsTextField(
            value = port,
            onValueChange = { port = it.filter(Char::isDigit) },
            label = stringResource(R.string.ui_python_service_port),
            supportingText = if (portValue == null) invalidNumber else null,
            isError = portValue == null,
            keyboardType = KeyboardType.Number,
        )

        SettingsOptionRow(
            label = stringResource(R.string.ui_python_service_code_source),
            options = listOf(
                PythonService.CODE_SOURCE_URL to stringResource(R.string.ui_python_service_code_source_url),
                PythonService.CODE_SOURCE_FILE to stringResource(R.string.ui_python_service_code_source_file),
                PythonService.CODE_SOURCE_UPLOAD to stringResource(R.string.ui_python_service_code_source_paste),
            ),
            selected = codeSource,
            onSelect = { codeSource = it },
        )

        when (codeSource) {
            PythonService.CODE_SOURCE_URL -> {
                SettingsTextField(
                    value = codeUrl,
                    onValueChange = { codeUrl = it },
                    label = stringResource(R.string.ui_python_service_code_url),
                    supportingText = stringResource(R.string.ui_python_service_code_url_hint),
                    keyboardType = KeyboardType.Uri,
                )
                SettingsTextField(
                    value = refreshIntervalHours,
                    onValueChange = { refreshIntervalHours = it.filter(Char::isDigit) },
                    label = stringResource(R.string.ui_python_service_refresh_interval),
                    supportingText = stringResource(R.string.ui_python_service_refresh_interval_hint),
                    keyboardType = KeyboardType.Number,
                )
            }

            PythonService.CODE_SOURCE_FILE -> {
                SettingsTextField(
                    value = codeUrl,
                    onValueChange = { codeUrl = it },
                    label = stringResource(R.string.ui_python_service_code_file_path),
                    placeholder = "/storage/emulated/0/Download/service.py",
                    filePickerMode = SettingsFilePickerMode.FILE,
                )
            }

            else -> {
                SettingsTextField(
                    value = code,
                    onValueChange = { code = it },
                    label = stringResource(R.string.ui_python_service_code),
                    supportingText = stringResource(R.string.ui_python_service_code_hint),
                    singleLine = false,
                    monospace = true,
                )
            }
        }

        SettingsSwitchRow(
            text = stringResource(R.string.ui_python_service_enabled),
            checked = enabled,
            onCheckedChange = { enabled = it },
        )
        SettingsSwitchRow(
            text = stringResource(R.string.ui_python_service_lan_share),
            checked = lanShare,
            onCheckedChange = { lanShare = it },
        )

        Text(
            stringResource(R.string.ui_python_service_advanced),
            style = MaterialTheme.typography.titleSmall,
        )
        SettingsTextField(
            value = httpUserAgent,
            onValueChange = { httpUserAgent = it },
            label = stringResource(R.string.ui_python_service_user_agent),
        )
        SettingsTextField(
            value = httpProxy,
            onValueChange = { httpProxy = it },
            label = stringResource(R.string.ui_iptv_source_proxy),
            supportingText = stringResource(R.string.ui_python_service_proxy_hint),
        )
        SettingsTextField(
            value = extraArgs,
            onValueChange = { extraArgs = it },
            label = stringResource(R.string.ui_python_service_extra_args),
            supportingText = stringResource(R.string.ui_python_service_extra_args_hint),
        )
        SettingsTextField(
            value = envVars,
            onValueChange = { envVars = it },
            label = stringResource(R.string.ui_python_service_env_vars),
            supportingText = stringResource(R.string.ui_python_service_env_vars_hint),
            singleLine = false,
            monospace = true,
        )
        SettingsSwitchRow(
            text = stringResource(R.string.ui_python_service_auto_restart),
            checked = autoRestart,
            onCheckedChange = { autoRestart = it },
        )
    }
}

/** 长按服务弹出的操作菜单 */
@Composable
fun PythonServiceActionsDialog(
    service: PythonService,
    onDismissRequest: () -> Unit = {},
    onEdit: () -> Unit = {},
    onViewLog: () -> Unit = {},
    onRefreshScript: (() -> Unit)? = null,
    onAddSubscription: () -> Unit = {},
    onDelete: () -> Unit = {},
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = {
            Text(
                text = service.name,
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                ServiceActionItem(
                    modifier = Modifier.focusOnLaunched(),
                    imageVector = Outlined.Settings,
                    text = stringResource(R.string.ui_python_service_edit),
                    onSelect = onEdit,
                )
                ServiceActionItem(
                    imageVector = Outlined.LibraryBooks,
                    text = stringResource(R.string.ui_python_service_view_log),
                    onSelect = onViewLog,
                )
                onRefreshScript?.let {
                    ServiceActionItem(
                        imageVector = Outlined.Refresh,
                        text = stringResource(R.string.ui_python_service_refresh_now),
                        onSelect = it,
                    )
                }
                ServiceActionItem(
                    imageVector = Outlined.Subscriptions,
                    text = stringResource(R.string.ui_python_service_add_subscription),
                    onSelect = onAddSubscription,
                )
                ServiceActionItem(
                    imageVector = Outlined.Delete,
                    text = stringResource(R.string.ui_channel_view_delete),
                    onSelect = onDelete,
                )
            }
        },
        confirmButton = {
            SettingsDialogButton(
                text = stringResource(R.string.ui_password_dialog_cancel),
                onSelect = onDismissRequest,
            )
        },
    )
}

@Composable
private fun ServiceActionItem(
    modifier: Modifier = Modifier,
    imageVector: ImageVector,
    text: String,
    onSelect: () -> Unit,
) {
    ListItem(
        modifier = modifier
            .fillMaxWidth()
            .handleKeyEvents(onSelect = onSelect),
        selected = false,
        leadingContent = { Icon(imageVector, contentDescription = null) },
        headlineContent = { Text(text) },
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
    )
}

/**
 * 服务日志：每 3 秒刷新一次并跟到最新。日志区可获得焦点，遥控器上下键滚动，滚到底后再按下键到「复制日志」与「返回」。
 */
@Composable
fun PythonServiceLogDialog(
    service: PythonService,
    onDismissRequest: () -> Unit = {},
) {
    var log by remember { mutableStateOf("") }
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val logCopied = stringResource(R.string.ui_python_service_log_copied)

    val copyLog: () -> Unit = {
        val clipboardManager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        if (clipboardManager != null) {
            clipboardManager.setPrimaryClip(ClipData.newPlainText(service.name, log))
            Toast.makeText(context, logCopied, Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(context, R.string.ui_error_clipboard_service_unavailable, Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(service.id) {
        while (true) {
            log = withContext(Dispatchers.IO) { ServiceRegistry.readLogTail(service.id) }
            delay(3000)
        }
    }
    LaunchedEffect(Unit) {
        snapshotFlow { scrollState.maxValue }.collect { scrollState.scrollTo(it) }
    }

    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = {
            Text(
                text = "${service.name} · ${stringResource(R.string.ui_python_service_view_log)}",
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
            )
        },
        text = {
            Text(
                text = log.ifBlank { stringResource(R.string.ui_python_service_log_empty) },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .focusOnLaunched()
                    .onPreviewKeyEvent {
                        if (it.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when {
                            it.key == Key.DirectionUp && scrollState.canScrollBackward -> {
                                scope.launch { scrollState.animateScrollBy(-240f) }
                                true
                            }

                            it.key == Key.DirectionDown && scrollState.canScrollForward -> {
                                scope.launch { scrollState.animateScrollBy(240f) }
                                true
                            }

                            else -> false
                        }
                    }
                    .focusable()
                    .verticalScroll(scrollState),
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            )
        },
        dismissButton = {
            SettingsDialogButton(
                text = stringResource(R.string.ui_python_service_copy_log),
                onSelect = copyLog,
            )
        },
        confirmButton = {
            SettingsDialogButton(
                text = stringResource(R.string.ui_return),
                onSelect = onDismissRequest,
            )
        },
    )
}
