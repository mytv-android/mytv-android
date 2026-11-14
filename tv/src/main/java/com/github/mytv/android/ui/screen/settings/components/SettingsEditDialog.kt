package com.github.mytv.android.ui.screen.settings.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.github.mytv.core.designsystem.Icon.Filled
import com.github.mytv.core.util.utils.actionView
import com.github.mytv.android.R
import com.github.mytv.android.ui.material.ListItem
import com.github.mytv.android.ui.material.Surface
import com.github.mytv.android.ui.material.Switch
import com.github.mytv.android.ui.screen.components.Qrcode
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.utils.clickableNoIndication
import com.github.mytv.android.ui.utils.focusOnLaunched
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.isPortraitLayout
import com.github.mytv.android.ui.utils.tryRequestFocus
import com.github.mytv.android.utlis.DeviceFileSelection
import com.github.mytv.android.utlis.HttpServer

/** 编辑框当前显示的内容：选择改法（仅电视）、网页面板二维码、应用内表单 */
private enum class SettingsEditStep { METHOD, QRCODE, INPUT }

/**
 * 应用内编辑设置的对话框外壳：标题 + 表单 + 「取消 / 确定」。
 * 电视上先选改法：「扫码编辑」显示网页面板二维码，「直接输入」才展开表单，
 * 免得遥控器要穿过整张表单才找到扫码入口；扫码页左下角「返回」回到这一步。手机竖屏直接显示表单。
 * 表单左下角「扫码编辑」仍可切到二维码，两种改法并存：在面板里保存后，应用内即时生效。
 * 传了 [onDelete] 时左下角多一个「删除」（选择改法时也有），用于编辑列表中的已有条目。
 */
@Composable
fun SettingsEditDialog(
    title: String,
    onDismissRequest: () -> Unit,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
    confirmEnabled: Boolean = true,
    confirmText: String = stringResource(R.string.ui_password_dialog_confirm),
    onDelete: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val isPortrait = isPortraitLayout()
    // 表单在选「直接输入」之后才组合，调用方首个输入框的 focusOnLaunched 那时才生效
    var step by remember {
        mutableStateOf(if (isPortrait) SettingsEditStep.INPUT else SettingsEditStep.METHOD)
    }
    val sideButtonFocusRequester = remember { FocusRequester() }

    AlertDialog(
        modifier = modifier,
        // 对话框 20dp（低性能 8dp）
        shape = LocalDynamicCinemaTokens.current.shapes.panel,
        onDismissRequest = onDismissRequest,
        title = {
            Text(
                text = title,
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
            )
        },
        text = {
            when (step) {
                SettingsEditStep.METHOD -> SettingsEditMethods(
                    onScan = { step = SettingsEditStep.QRCODE },
                    onInput = { step = SettingsEditStep.INPUT },
                )
                SettingsEditStep.QRCODE -> SettingsPanelQrcode()
                SettingsEditStep.INPUT -> Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    content = content,
                )
            }
        },
        dismissButton = {
            // 电视上从选择改法进入扫码时，聚焦的选项随之消失，焦点交给「返回」
            LaunchedEffect(step) {
                if (step == SettingsEditStep.QRCODE && !isPortrait) {
                    sideButtonFocusRequester.tryRequestFocus()
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // 「扫码编辑」与「返回」是同一个按钮，表单与二维码互切时焦点留在原处
                if (step != SettingsEditStep.METHOD) {
                    SettingsDialogButton(
                        modifier = Modifier.focusRequester(sideButtonFocusRequester),
                        text = stringResource(
                            when {
                                step == SettingsEditStep.INPUT -> R.string.ui_settings_edit_scan
                                isPortrait -> R.string.ui_settings_edit_back
                                else -> R.string.ui_return
                            }
                        ),
                        onSelect = {
                            step = when {
                                step == SettingsEditStep.INPUT -> SettingsEditStep.QRCODE
                                isPortrait -> SettingsEditStep.INPUT
                                else -> SettingsEditStep.METHOD
                            }
                        },
                    )
                }
                if (onDelete != null && step != SettingsEditStep.QRCODE) {
                    SettingsDialogButton(
                        text = stringResource(R.string.ui_channel_view_delete),
                        onSelect = onDelete,
                    )
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingsDialogButton(
                    text = stringResource(R.string.ui_password_dialog_cancel),
                    onSelect = onDismissRequest,
                )
                if (step == SettingsEditStep.INPUT) {
                    SettingsDialogButton(
                        text = confirmText,
                        onSelect = onConfirm,
                        enabled = confirmEnabled,
                        primary = true,
                    )
                }
            }
        },
    )
}

/** 电视端的第一步：扫码到手机上改，或用遥控器直接填写；默认聚焦扫码。行样式同设置页分组列表（组首 / 组尾，行距 2dp） */
@Composable
private fun SettingsEditMethods(
    onScan: () -> Unit,
    onInput: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        ListItem(
            modifier = Modifier
                .focusOnLaunched()
                .handleKeyEvents(onSelect = onScan),
            selected = false,
            headlineContent = { Text(stringResource(R.string.ui_settings_edit_scan)) },
            supportingContent = { Text(stringResource(R.string.ui_settings_edit_scan_desc)) },
            contentColor = MaterialTheme.colorScheme.onSurface,
            index = 1,
        )
        ListItem(
            modifier = Modifier.handleKeyEvents(onSelect = onInput),
            selected = false,
            headlineContent = { Text(stringResource(R.string.ui_settings_edit_input)) },
            supportingContent = { Text(stringResource(R.string.ui_settings_edit_input_desc)) },
            contentColor = MaterialTheme.colorScheme.onSurface,
            index = -1,
        )
    }
}

/** 网页面板二维码：手机扫码打开面板；触屏设备点一下直接用浏览器打开 */
@Composable
private fun SettingsPanelQrcode() {
    val context = LocalContext.current
    val url = HttpServer.serverUrl + "?lang=${stringResource(R.string.lang_code)}"

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Qrcode(
            modifier = Modifier
                .size(200.dp)
                .clickableNoIndication { context.actionView(url) },
            text = url,
        )
        Text(
            text = url,
            style = MaterialTheme.typography.titleSmall,
            textAlign = TextAlign.Center,
        )
        Text(
            text = stringResource(R.string.ui_settings_edit_scan_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

/** 对话框底部的胶囊按钮；不可用时保留焦点但不响应，避免遥控器焦点跳走 */
@Composable
fun SettingsDialogButton(
    text: String,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    primary: Boolean = false,
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val colors = MaterialTheme.colorScheme

    // 主操作 filled primary，其余 tonal；聚焦反色，不缩放
    Surface(
        modifier = modifier.alpha(if (enabled) 1f else 0.38f),
        onSelect = { if (enabled) onSelect() },
        shape = dynamicCinema.shapes.pill,
        color = if (primary) colors.primary else colors.secondaryContainer,
        contentColor = if (primary) colors.onPrimary else colors.onSecondaryContainer,
        focusedColor = dynamicCinema.focus.container,
        focusedContentColor = dynamicCinema.focus.content,
        pressedColor = dynamicCinema.focus.container,
        focusedBorder = dynamicCinema.focus.borderStroke,
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
            style = MaterialTheme.typography.labelLarge,
        )
    }
}

/**
 * 表单输入框。遥控器用方向键在各框之间移动时不弹输入法，按确认键才弹；触屏点按照常弹出。
 */
@Composable
fun SettingsTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    supportingText: String? = null,
    isError: Boolean = false,
    singleLine: Boolean = true,
    keyboardType: KeyboardType = KeyboardType.Text,
    monospace: Boolean = false,
    filePickerMode: SettingsFilePickerMode? = null,
    filePickerValue: (DeviceFileSelection) -> String = { it.path },
) {
    var picking by remember(filePickerMode) { mutableStateOf(false) }
    // 可选文字的 lambda 无条件创建、按需传入。写成 `x?.let { { Text(it) } }` 时 ?.let 不生成分组，
    // x 在空与非空之间变化会让 rememberComposableLambda 的槽位错位，读到别的值直接 ClassCastException 崩溃
    val placeholderContent: @Composable () -> Unit = { Text(placeholder.orEmpty()) }
    val supportingContent: @Composable () -> Unit = { Text(supportingText.orEmpty()) }
    val browseContentDescription = stringResource(R.string.ui_file_picker_browse)
    val filePickerContent: @Composable () -> Unit = {
        Icon(
            Filled.Topic,
            contentDescription = browseContentDescription,
            modifier = Modifier.handleKeyEvents(
                onSelect = { picking = true },
                clickableNoIndication = false,
            ),
        )
    }

    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        label = { Text(label) },
        placeholder = if (placeholder != null) placeholderContent else null,
        supportingText = if (supportingText != null) supportingContent else null,
        trailingIcon = if (filePickerMode != null) filePickerContent else null,
        isError = isError,
        singleLine = singleLine,
        minLines = if (singleLine) 1 else 3,
        maxLines = if (singleLine) 1 else 8,
        textStyle = if (monospace) {
            LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace)
        } else {
            LocalTextStyle.current
        },
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, showKeyboardOnFocus = false),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = MaterialTheme.colorScheme.primary,
            unfocusedBorderColor = MaterialTheme.colorScheme.outline,
        ),
    )

    if (filePickerMode != null && picking) {
        SettingsFilePickerDialog(
            mode = filePickerMode,
            initialPath = value,
            onSelect = {
                onValueChange(filePickerValue(it))
                picking = false
            },
            onDismissRequest = { picking = false },
        )
    }
}

/** 单选：一行可换行的胶囊选项，替代网页面板里的下拉框 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> SettingsOptionRow(
    label: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    supportingText: String? = null,
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val colors = MaterialTheme.colorScheme

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            options.forEach { (value, text) ->
                val isSelected = value == selected
                // 筛选 Chip 规格：8dp；已选 secondaryContainer + 前置 ✓（无描边），未选描边；聚焦反色
                Surface(
                    onSelect = { onSelect(value) },
                    shape = dynamicCinema.shapes.chip,
                    color = if (isSelected) dynamicCinema.state.selected else Color.Transparent,
                    contentColor = if (isSelected) dynamicCinema.state.onSelected else colors.onSurfaceVariant,
                    focusedColor = dynamicCinema.focus.container,
                    focusedContentColor = dynamicCinema.focus.content,
                    pressedColor = dynamicCinema.focus.container,
                    border = if (isSelected) null else BorderStroke(1.dp, colors.outlineVariant),
                    focusedBorder = dynamicCinema.focus.borderStroke,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (isSelected) {
                            Icon(Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Text(text, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
        supportingText?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}

/** 开关行：整行可选中切换 */
@Composable
fun SettingsSwitchRow(
    text: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    supportingText: String? = null,
) {
    // 同 SettingsTextField：lambda 无条件创建，避免 ?.let 里条件创建导致槽位错位
    val supportingContent: @Composable () -> Unit = { Text(supportingText.orEmpty()) }

    ListItem(
        modifier = modifier.handleKeyEvents(onSelect = { onCheckedChange(!checked) }),
        selected = false,
        headlineContent = { Text(text) },
        supportingContent = if (supportingText != null) supportingContent else null,
        trailingContent = { Switch(checked, null) },
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
    )
}

/**
 * 文本类设置的编辑框：一个输入框，[validate] 返回错误文案时禁止确定。
 */
@Composable
fun SettingsTextEditDialog(
    title: String,
    initialValue: String,
    onConfirm: (String) -> Unit,
    onDismissRequest: () -> Unit,
    label: String = title,
    placeholder: String? = null,
    hint: String? = null,
    singleLine: Boolean = true,
    monospace: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    validate: (String) -> String? = { null },
    filePickerMode: SettingsFilePickerMode? = null,
    filePickerValue: (DeviceFileSelection) -> String = { it.path },
) {
    var text by remember { mutableStateOf(initialValue) }
    val error = validate(text.trim())

    SettingsEditDialog(
        title = title,
        onDismissRequest = onDismissRequest,
        onConfirm = { if (error == null) onConfirm(text.trim()) },
        confirmEnabled = error == null,
    ) {
        SettingsTextField(
            modifier = Modifier.focusOnLaunched(),
            value = text,
            onValueChange = { text = it },
            label = label,
            placeholder = placeholder,
            supportingText = error ?: hint,
            isError = error != null,
            singleLine = singleLine,
            keyboardType = keyboardType,
            monospace = monospace,
            filePickerMode = filePickerMode,
            filePickerValue = filePickerValue,
        )
    }
}

/**
 * 文本类设置项：原先只能扫码到网页面板改，现在选中即弹出应用内编辑框（编辑框里仍可切到扫码）。
 * 列表上的展示（尾部文字 / 说明行 / 已配置状态）沿用调用方原来的写法：
 * 传 [trailingText] 走胶囊文字样式，否则用 [trailingContent]。
 */
@Composable
fun SettingsTextListItem(
    modifier: Modifier = Modifier,
    headlineContent: String,
    value: String,
    onValueChange: (String) -> Unit,
    index: Int = 0,
    supportingContent: String? = null,
    trailingText: String? = null,
    trailingContent: @Composable () -> Unit = {},
    trailingIcon: ImageVector? = null,
    placeholder: String? = null,
    hint: String? = null,
    singleLine: Boolean = true,
    monospace: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    validate: (String) -> String? = { null },
    tags: List<SettingsTag> = emptyList(),
    detail: String? = null,
    filePickerMode: SettingsFilePickerMode? = null,
    filePickerValue: (DeviceFileSelection) -> String = { it.path },
) {
    var editing by remember { mutableStateOf(false) }

    if (trailingText != null) {
        SettingsListItem(
            modifier = modifier,
            headlineContent = headlineContent,
            index = index,
            supportingContent = supportingContent,
            trailingContent = trailingText,
            trailingIcon = trailingIcon,
            onSelect = { editing = true },
            remoteConfig = true,
            tags = tags,
            detail = detail,
        )
    } else {
        SettingsListItem(
            modifier = modifier,
            headlineContent = headlineContent,
            index = index,
            supportingContent = supportingContent,
            trailingContent = trailingContent,
            trailingIcon = trailingIcon,
            onSelect = { editing = true },
            remoteConfig = true,
            tags = tags,
            detail = detail,
        )
    }

    if (editing) {
        SettingsTextEditDialog(
            title = headlineContent,
            initialValue = value,
            onConfirm = {
                onValueChange(it)
                editing = false
            },
            onDismissRequest = { editing = false },
            placeholder = placeholder,
            hint = hint,
            singleLine = singleLine,
            monospace = monospace,
            keyboardType = keyboardType,
            validate = validate,
            filePickerMode = filePickerMode,
            filePickerValue = filePickerValue,
        )
    }
}
