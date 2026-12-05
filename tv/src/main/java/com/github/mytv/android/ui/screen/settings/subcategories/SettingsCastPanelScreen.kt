package com.github.mytv.android.ui.screen.settings.subcategories

import com.github.mytv.android.ui.screen.components.BreadcrumbTitle
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.github.mytv.android.R
import com.github.mytv.android.cast.CastReceiver
import com.github.mytv.android.cast.CastStatus
import com.github.mytv.android.cast.DlnaRenderer
import com.github.mytv.android.cast.Mdns
import com.github.mytv.android.ui.material.Snackbar
import com.github.mytv.android.ui.screen.settings.components.SettingsCategoryScreen
import com.github.mytv.android.ui.screen.settings.components.SettingsListItem
import com.github.mytv.android.ui.screen.settings.components.SettingsTextListItem
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.Configs
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import android.os.Build

/**
 * 投屏接收面板：设备改名（各协议通告共用，改完即时重建通告）+
 * 各组件运行状态（DLNA / AirPlay / Miracast / Google Cast，轮询 [CastStatus]）。
 */
@Composable
fun SettingsCastPanelScreen(
    modifier: Modifier = Modifier,
    onBackPressed: () -> Unit = {},
) {
    val context = LocalContext.current
    val string_tooLong = stringResource(R.string.settings_cast_device_name_too_long)
    val string_updated = stringResource(R.string.settings_cast_device_name_updated)

    // 状态由各组件异步写（探测/慢查失败来得晚），轮询取快照驱动刷新
    var snapshot by remember { mutableStateOf(CastStatus.snapshot()) }
    LaunchedEffect(Unit) {
        while (isActive) {
            snapshot = CastStatus.snapshot()
            delay(1000)
        }
    }

    SettingsCategoryScreen(
        modifier = modifier,
        header = {
            BreadcrumbTitle(
                "${stringResource(R.string.ui_dashboard_module_settings)} / " +
                    "${stringResource(R.string.settings_category_cast)} / " +
                    stringResource(R.string.settings_cast_panel),
            )
        },
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        item {
            SettingsTextListItem(
                modifier = Modifier.focusRequester(firstItemFocusRequester),
                headlineContent = stringResource(R.string.settings_cast_device_name),
                value = Configs.castDeviceName,
                onValueChange = { name ->
                    Configs.castDeviceName = name
                    snapshot = CastStatus.snapshot()
                    // 服务在跑则触发 onStartCommand 的改名重建，mDNS/DLNA 立即换新名通告
                    if (Configs.castReceiverEnabled) {
                        CastReceiver.start(context)
                    }
                    Snackbar.show(string_updated)
                },
                index = 1,
                supportingContent = stringResource(R.string.settings_cast_device_name_desc),
                trailingText = Mdns.deviceDisplayName(),
                placeholder = Build.MODEL,
                hint = stringResource(R.string.settings_cast_device_name_hint, Build.MODEL),
                validate = { if (it.length > 32) string_tooLong else null },
            )
        }

        item {
            StatusItem(
                headlineContent = "DLNA",
                running = snapshot.dlnaRunning,
                supportingText = if (snapshot.dlnaRunning) {
                    stringResource(R.string.settings_cast_port, snapshot.dlnaPort)
                } else {
                    null
                },
                index = 2,
            )
        }

        item {
            StatusItem(
                headlineContent = "AirPlay",
                running = snapshot.airplayMode != CastStatus.AirPlayMode.OFF,
                supportingText = when (snapshot.airplayMode) {
                    CastStatus.AirPlayMode.NATIVE ->
                        stringResource(R.string.settings_cast_airplay_native)
                    CastStatus.AirPlayMode.CLASSIC ->
                        stringResource(
                            if (snapshot.airplayNativeMissing) {
                                R.string.settings_cast_airplay_classic_missing
                            } else {
                                R.string.settings_cast_airplay_classic
                            }
                        )
                    CastStatus.AirPlayMode.OFF -> null
                },
                index = 3,
            )
        }

        item {
            StatusItem(
                headlineContent = "Miracast",
                running = snapshot.miracastRunning,
                unavailable = !snapshot.miracastRunning &&
                    snapshot.miracastReason != CastStatus.MiracastReason.NONE,
                supportingText = if (snapshot.miracastRunning) null else miracastReasonText(snapshot.miracastReason),
                index = 4,
            )
        }

        item {
            StatusItem(
                headlineContent = "MiLink",
                running = snapshot.milinkRunning,
                supportingText = if (snapshot.milinkRunning) {
                    stringResource(R.string.settings_cast_port, snapshot.milinkPort)
                } else {
                    null
                },
                index = 5,
            )
        }

        item {
            StatusItem(
                headlineContent = "MiPlay",
                running = snapshot.miplayRunning,
                supportingText = if (snapshot.miplayRunning) {
                    stringResource(R.string.settings_cast_port, snapshot.miplayPort)
                } else {
                    null
                },
                index = 6,
            )
        }

        item {
            StatusItem(
                headlineContent = "Lelink",
                running = snapshot.lelinkRunning,
                supportingText = if (snapshot.lelinkRunning) {
                    stringResource(R.string.settings_cast_port, snapshot.lelinkPort)
                } else {
                    null
                },
                index = 7,
            )
        }

        item {
            StatusItem(
                headlineContent = "Google Cast",
                running = snapshot.castv2Running,
                supportingText = if (snapshot.castv2Running) {
                    stringResource(
                        R.string.settings_cast_castv2_desc,
                        snapshot.castv2Port,
                        snapshot.castv2Connections,
                    )
                } else {
                    null
                },
                index = 8,
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.settings_cast_ip),
                supportingContent = if (!snapshot.serviceAlive) {
                    stringResource(R.string.settings_cast_service_off)
                } else {
                    null
                },
                trailingContent = DlnaRenderer.localIpAddress(),
                index = -1,
            )
        }
    }
}

@Composable
private fun miracastReasonText(reason: CastStatus.MiracastReason): String? = when (reason) {
    CastStatus.MiracastReason.NONE -> null
    CastStatus.MiracastReason.NEED_API_28 -> stringResource(R.string.settings_cast_miracast_reason_need_api_28)
    CastStatus.MiracastReason.NO_WIFI_DIRECT -> stringResource(R.string.settings_cast_miracast_reason_no_wifi_direct)
    CastStatus.MiracastReason.NO_PERMISSION -> stringResource(R.string.settings_cast_miracast_reason_no_permission)
    CastStatus.MiracastReason.WIFI_OFF -> stringResource(R.string.settings_cast_miracast_reason_wifi_off)
    CastStatus.MiracastReason.INIT_FAILED -> stringResource(R.string.settings_cast_miracast_reason_init)
    CastStatus.MiracastReason.WFD_IE_FAILED -> stringResource(R.string.settings_cast_miracast_reason_wfd_ie)
    CastStatus.MiracastReason.GROUP_FAILED -> stringResource(R.string.settings_cast_miracast_reason_group)
    CastStatus.MiracastReason.RTSP_PORT_BUSY -> stringResource(R.string.settings_cast_miracast_reason_port)
}

/** 状态行：尾部彩色状态词（运行中 primary / 不可用 error / 未启用 灰），说明行给原因或端口 */
@Composable
private fun StatusItem(
    headlineContent: String,
    running: Boolean,
    supportingText: String?,
    index: Int,
    unavailable: Boolean = false,
) {
    val colorScheme = MaterialTheme.colorScheme
    val stateText = when {
        running -> stringResource(R.string.settings_cast_state_running)
        unavailable -> stringResource(R.string.settings_cast_state_unavailable)
        else -> stringResource(R.string.settings_cast_state_off)
    }
    val stateColor = when {
        running -> colorScheme.primary
        unavailable -> colorScheme.error
        else -> colorScheme.onSurfaceVariant
    }
    SettingsListItem(
        headlineContent = headlineContent,
        supportingContent = supportingText,
        trailingContent = {
            Text(
                text = stateText,
                style = MaterialTheme.typography.labelLarge,
                color = stateColor,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        },
        index = index,
    )
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsCastPanelScreenPreview() {
    MyTvTheme {
        SettingsCastPanelScreen()
    }
}
