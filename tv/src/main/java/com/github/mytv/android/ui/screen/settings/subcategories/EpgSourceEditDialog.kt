package com.github.mytv.android.ui.screen.settings.subcategories

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import com.github.mytv.core.data.entities.epgsource.EpgSource
import com.github.mytv.android.R
import com.github.mytv.android.ui.screen.settings.components.SettingsEditDialog
import com.github.mytv.android.ui.screen.settings.components.SettingsOptionRow
import com.github.mytv.android.ui.screen.settings.components.SettingsSwitchRow
import com.github.mytv.android.ui.screen.settings.components.SettingsTextField
import com.github.mytv.android.ui.utils.focusOnLaunched

/**
 * 节目单添加/编辑，字段与网页面板的节目单对话框一致。
 * 缓存时长、时间偏移可能为负数，用普通键盘输入（数字键盘不一定有负号）。
 */
@Composable
fun EpgSourceEditDialog(
    editSource: EpgSource? = null,
    existingSourcesProvider: () -> List<EpgSource> = { emptyList() },
    onConfirm: (EpgSource) -> Unit = {},
    onDismissRequest: () -> Unit = {},
) {
    val initial = editSource ?: EpgSource()

    var name by remember { mutableStateOf(initial.name) }
    var url by remember { mutableStateOf(initial.url) }
    var format by remember { mutableStateOf(initial.format ?: "") }
    var cacheHour by remember { mutableStateOf(initial.cacheHour.toString()) }
    var timeZoneOffset by remember { mutableStateOf(initial.timeZoneOffset.toString()) }
    var externalStorage by remember { mutableStateOf(initial.externalStorage) }

    val required = stringResource(R.string.ui_settings_edit_required)
    val duplicated = stringResource(R.string.ui_epg_source_duplicated)
    val invalidNumber = stringResource(R.string.ui_settings_edit_invalid_number)
    val nameError = if (name.isBlank()) required else null
    val urlError = when {
        url.isBlank() -> required
        existingSourcesProvider().any {
            it != editSource && it.name == name.trim() && it.url == url.trim()
        } -> duplicated
        else -> null
    }
    val cacheHourValue = cacheHour.trim().toIntOrNull()?.takeIf { it >= -1 }
    val timeZoneOffsetValue = timeZoneOffset.trim().toIntOrNull()?.takeIf { it in -12..12 }
    val canConfirm = nameError == null && urlError == null &&
        cacheHourValue != null && timeZoneOffsetValue != null

    SettingsEditDialog(
        title = stringResource(
            if (editSource == null) R.string.ui_epg_source_add else R.string.ui_epg_source_edit
        ),
        onDismissRequest = onDismissRequest,
        confirmEnabled = canConfirm,
        onConfirm = {
            if (canConfirm) {
                onConfirm(
                    initial.copy(
                        name = name.trim(),
                        url = url.trim(),
                        format = format.ifBlank { null },
                        cacheHour = cacheHourValue!!,
                        timeZoneOffset = timeZoneOffsetValue!!,
                        externalStorage = externalStorage,
                    )
                )
            }
        },
    ) {
        SettingsTextField(
            modifier = Modifier.focusOnLaunched(),
            value = name,
            onValueChange = { name = it },
            label = stringResource(R.string.ui_iptv_source_name),
            supportingText = nameError.takeIf { name.isNotEmpty() },
            isError = nameError != null && name.isNotEmpty(),
        )
        SettingsTextField(
            value = url,
            onValueChange = { url = it },
            label = stringResource(R.string.ui_iptv_source_url),
            placeholder = "https://example.com/epg.xml",
            supportingText = urlError.takeIf { url.isNotEmpty() },
            isError = urlError != null && url.isNotEmpty(),
            keyboardType = KeyboardType.Uri,
        )
        SettingsOptionRow(
            label = stringResource(R.string.ui_epg_source_format),
            options = listOf(
                "" to stringResource(R.string.ui_epg_source_format_auto),
                "XML" to "XML",
                "DIYP" to "DIYP",
                "SPTV" to "SPTV",
                "LOVETV" to "LOVETV",
            ),
            selected = format,
            onSelect = { format = it },
        )
        SettingsTextField(
            value = cacheHour,
            onValueChange = { cacheHour = it },
            label = stringResource(R.string.ui_epg_source_cache_hour),
            supportingText = if (cacheHourValue == null) invalidNumber
            else stringResource(R.string.ui_epg_source_cache_hour_hint),
            isError = cacheHourValue == null,
        )
        SettingsTextField(
            value = timeZoneOffset,
            onValueChange = { timeZoneOffset = it },
            label = stringResource(R.string.ui_epg_source_time_zone_offset),
            supportingText = if (timeZoneOffsetValue == null) invalidNumber
            else stringResource(R.string.ui_epg_source_time_zone_offset_hint),
            isError = timeZoneOffsetValue == null,
        )
        SettingsSwitchRow(
            text = stringResource(R.string.ui_epg_source_external_storage),
            checked = externalStorage,
            onCheckedChange = { externalStorage = it },
        )
    }
}
