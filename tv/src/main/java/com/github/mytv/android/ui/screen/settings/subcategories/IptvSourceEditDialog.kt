package com.github.mytv.android.ui.screen.settings.subcategories

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import com.github.mytv.core.data.entities.iptvsource.IptvSource
import com.github.mytv.core.data.repositories.iptv.StalkerPortalClient
import com.github.mytv.android.R
import com.github.mytv.android.ui.screen.settings.components.SettingsEditDialog
import com.github.mytv.android.ui.screen.settings.components.SettingsFilePickerMode
import com.github.mytv.android.ui.screen.settings.components.SettingsOptionRow
import com.github.mytv.android.ui.screen.settings.components.SettingsSwitchRow
import com.github.mytv.android.ui.screen.settings.components.SettingsTextField
import com.github.mytv.android.ui.utils.focusOnLaunched

/** 地址 scheme 本身就是网络协议的订阅源（与网页面板一致） */
private val NETWORK_SCHEME = Regex("^(ftp|ftps|smb|smb2|cifs|webdav|webdavs|dav|davs)://", RegexOption.IGNORE_CASE)

/**
 * 订阅源添加/编辑：远程、文件、Xtream、Stalker Portal，字段与网页面板的订阅源对话框一致。
 * 聚合配置走 [AggregateIptvSourceDialog]；从电脑上传文件内容仍只在网页面板提供。
 */
@Composable
fun IptvSourceEditDialog(
    editSource: IptvSource? = null,
    existingSourcesProvider: () -> List<IptvSource> = { emptyList() },
    onConfirm: (IptvSource) -> Unit = {},
    onDismissRequest: () -> Unit = {},
) {
    val initial = editSource ?: IptvSource(sourceType = 0, protocol = "auto", format = "m3u_plus")

    var name by remember { mutableStateOf(initial.name) }
    var sourceType by remember { mutableIntStateOf(initial.sourceType) }
    var url by remember { mutableStateOf(initial.url) }
    var protocol by remember { mutableStateOf(initial.protocol ?: "auto") }
    var port by remember { mutableStateOf(initial.port?.toString() ?: "") }
    var userName by remember { mutableStateOf(initial.userName ?: "") }
    var password by remember { mutableStateOf(initial.password ?: "") }
    var format by remember { mutableStateOf(initial.format ?: "m3u_plus") }
    var mac by remember { mutableStateOf(initial.mac ?: "") }
    var httpUserAgent by remember { mutableStateOf(initial.httpUserAgent ?: "") }
    var httpHeaders by remember { mutableStateOf(initial.httpHeaders ?: "") }
    var httpProxy by remember { mutableStateOf(initial.httpProxy ?: "") }
    var epg by remember { mutableStateOf(initial.epg ?: "") }
    var autoRefresh by remember { mutableStateOf(initial.autoRefresh.takeIf { it > 0 }?.toString() ?: "") }
    var disableChannelPreview by remember { mutableStateOf(initial.disableChannelPreview) }
    var disableDelayDetection by remember { mutableStateOf(initial.disableDelayDetection) }
    var transformJs by remember { mutableStateOf(initial.transformJs ?: "") }

    // 选了 FTP/SMB/WebDAV，或地址本身就是这些协议时，才需要账号密码与端口
    val showNetworkProtocolFields = sourceType == 0 &&
        (protocol !in listOf("auto", "http") || NETWORK_SCHEME.containsMatchIn(url.trim()))

    val required = stringResource(R.string.ui_settings_edit_required)
    val duplicated = stringResource(R.string.ui_iptv_source_duplicated)
    val nameError = if (name.isBlank()) required else null
    val urlError = when {
        url.isBlank() -> required
        existingSourcesProvider().any {
            it != editSource && it.name == name.trim() && it.url == url.trim()
        } -> duplicated
        else -> null
    }
    val canConfirm = nameError == null && urlError == null

    SettingsEditDialog(
        title = stringResource(
            if (editSource == null) R.string.ui_iptv_source_add else R.string.ui_iptv_source_edit
        ),
        onDismissRequest = onDismissRequest,
        confirmEnabled = canConfirm,
        onConfirm = {
            if (canConfirm) {
                // 归一化同网页面板：空串视为未配置；端口仅接受 1~65535；自动刷新仅接受正整数小时
                onConfirm(
                    (editSource ?: IptvSource()).copy(
                        name = name.trim(),
                        url = url.trim(),
                        sourceType = sourceType,
                        aggregateSources = emptyList(),
                        protocol = protocol.trim().ifBlank { null },
                        port = port.trim().toIntOrNull()?.takeIf { it in 1..65535 },
                        userName = userName.trim().ifBlank { null },
                        password = password.ifBlank { null },
                        format = format,
                        mac = StalkerPortalClient.normalizeMac(mac) ?: mac.trim().ifBlank { null },
                        httpUserAgent = httpUserAgent.trim().ifBlank { null },
                        httpHeaders = httpHeaders.trim().ifBlank { null },
                        httpProxy = httpProxy.trim().ifBlank { null },
                        epg = epg.trim().ifBlank { null },
                        autoRefresh = autoRefresh.trim().toIntOrNull()?.takeIf { it > 0 } ?: 0,
                        disableChannelPreview = disableChannelPreview,
                        disableDelayDetection = disableDelayDetection,
                        transformJs = transformJs.ifBlank { null },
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

        SettingsOptionRow(
            label = stringResource(R.string.ui_iptv_source_type),
            options = listOf(
                0 to stringResource(R.string.iptv_source_remote),
                2 to "Xtream",
                1 to stringResource(R.string.iptv_source_local),
                3 to "Stalker Portal",
            ),
            selected = sourceType,
            onSelect = { sourceType = it },
        )

        SettingsTextField(
            value = url,
            onValueChange = { url = it },
            label = stringResource(
                if (sourceType == 1) R.string.ui_iptv_source_file_path else R.string.ui_iptv_source_url
            ),
            placeholder = when (sourceType) {
                1 -> "/storage/emulated/0/Download/tv.m3u"
                3 -> "http://example.com:8080/c/"
                else -> "https://example.com/tv.m3u"
            },
            supportingText = urlError.takeIf { url.isNotEmpty() } ?: if (showNetworkProtocolFields) {
                stringResource(R.string.ui_iptv_source_network_url_hint)
            } else {
                null
            },
            isError = urlError != null && url.isNotEmpty(),
            keyboardType = KeyboardType.Uri,
            filePickerMode = if (sourceType == 1) SettingsFilePickerMode.FILE else null,
        )

        if (sourceType == 0) {
            SettingsOptionRow(
                label = stringResource(R.string.ui_iptv_source_protocol),
                options = listOf(
                    "auto" to stringResource(R.string.ui_iptv_source_protocol_auto),
                    "http" to "HTTP",
                    "ftp" to "FTP",
                    "ftps" to "FTPS",
                    "smb" to "SMB",
                    "webdav" to "WebDAV",
                    "webdavs" to "WebDAVS",
                ),
                selected = protocol,
                onSelect = { protocol = it },
                supportingText = stringResource(R.string.ui_iptv_source_protocol_hint),
            )
        }

        if (showNetworkProtocolFields) {
            SettingsTextField(
                value = port,
                onValueChange = { port = it.filter(Char::isDigit) },
                label = stringResource(R.string.ui_iptv_source_port),
                supportingText = stringResource(R.string.ui_iptv_source_port_hint),
                keyboardType = KeyboardType.Number,
            )
        }

        if (showNetworkProtocolFields || sourceType == 2 || sourceType == 3) {
            SettingsTextField(
                value = userName,
                onValueChange = { userName = it },
                label = stringResource(
                    if (sourceType == 2 || sourceType == 3) R.string.ui_iptv_source_username
                    else R.string.ui_iptv_source_account
                ),
            )
            SettingsTextField(
                value = password,
                onValueChange = { password = it },
                label = stringResource(R.string.ui_iptv_source_password),
            )
        }

        if (sourceType == 2) {
            SettingsOptionRow(
                label = stringResource(R.string.ui_iptv_source_output_type),
                options = listOf("m3u_plus" to "M3U Plus", "m3u" to "M3U"),
                selected = format,
                onSelect = { format = it },
            )
        }

        if (sourceType == 3) {
            SettingsTextField(
                value = mac,
                onValueChange = { mac = it },
                label = stringResource(R.string.ui_iptv_source_mac),
                placeholder = "00:1A:79:00:00:00",
            )
        }

        SettingsTextField(
            value = httpUserAgent,
            onValueChange = { httpUserAgent = it },
            label = stringResource(R.string.ui_iptv_source_user_agent),
        )
        SettingsTextField(
            value = httpHeaders,
            onValueChange = { httpHeaders = it },
            label = stringResource(R.string.ui_iptv_source_custom_headers),
            supportingText = stringResource(R.string.ui_iptv_source_custom_headers_hint),
            placeholder = "{\"Referer\":\"https://a.com\",\"Cookie\":\"k=v\"}",
            singleLine = false,
            monospace = true,
        )
        SettingsTextField(
            value = httpProxy,
            onValueChange = { httpProxy = it },
            label = stringResource(R.string.ui_iptv_source_proxy),
            placeholder = "http://host:port / socks5://host:port",
        )
        SettingsTextField(
            value = epg,
            onValueChange = { epg = it },
            label = stringResource(R.string.ui_iptv_source_epg_url),
            placeholder = "https://example.com/epg.xml",
            supportingText = stringResource(R.string.ui_iptv_source_epg_url_hint),
            keyboardType = KeyboardType.Uri,
        )
        SettingsTextField(
            value = autoRefresh,
            onValueChange = { autoRefresh = it.filter(Char::isDigit) },
            label = stringResource(R.string.ui_iptv_source_auto_refresh),
            supportingText = stringResource(R.string.ui_iptv_source_auto_refresh_hint),
            keyboardType = KeyboardType.Number,
        )

        SettingsSwitchRow(
            text = stringResource(R.string.ui_iptv_source_disable_preview),
            checked = disableChannelPreview,
            onCheckedChange = { disableChannelPreview = it },
        )
        SettingsSwitchRow(
            text = stringResource(R.string.ui_iptv_source_disable_delay_detect),
            checked = disableDelayDetection,
            onCheckedChange = { disableDelayDetection = it },
        )

        SettingsTextField(
            value = transformJs,
            onValueChange = { transformJs = it },
            label = stringResource(R.string.ui_convert_js),
            placeholder = "function transform(channels) { ... }",
            singleLine = false,
            monospace = true,
        )
    }
}
