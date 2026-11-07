package com.github.mytv.android.ui.screen.settings.categories

import com.github.mytv.android.ui.screen.components.BreadcrumbTitle
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import com.github.mytv.android.ui.screen.settings.components.SettingsCategoryScreen
import com.github.mytv.android.ui.screen.settings.components.SettingsListItem
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.rememberCanRequestPackageInstallsPermission
import com.github.mytv.android.ui.utils.rememberLocalNetworkPermission
import com.github.mytv.android.ui.utils.rememberNotificationPermission
import com.github.mytv.android.ui.utils.rememberReadExternalStoragePermission
import com.github.mytv.android.ui.utils.rememberReadPhoneStatePermission
import com.github.mytv.android.ui.utils.rememberNearbyWifiDevicesPermission
import com.github.mytv.android.ui.utils.rememberOverlayPermission
import com.github.mytv.android.R
import com.github.mytv.core.designsystem.Icon.Outlined
import androidx.compose.ui.res.stringResource

@Composable
fun SettingsPermissionsScreen(
    modifier: Modifier = Modifier,
    onBackPressed: () -> Unit = {},
) {
    SettingsCategoryScreen(
        modifier = modifier,
        header = { BreadcrumbTitle("${stringResource(R.string.ui_dashboard_module_settings)} / ${stringResource(R.string.settings_category_app)} / ${stringResource(R.string.ui_channel_view_permissions)}") },
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        item {
            val (hasPermission, requestPermission) = rememberCanRequestPackageInstallsPermission()

            SettingsListItem(
                modifier = Modifier.focusRequester(firstItemFocusRequester),
                headlineContent = stringResource(R.string.ui_permission_install_other_apps),
                trailingContent = { PermissionStatusIcon(hasPermission) },
                index = 1,
                onSelect = {
                    requestPermission()
                },
            )
        }

        item {
            val (hasPermission, requestPermission) = rememberReadExternalStoragePermission()

            SettingsListItem(
                headlineContent = stringResource(R.string.ui_permission_read_external_storage),
                trailingContent = { PermissionStatusIcon(hasPermission) },
                index = -1,
                onSelect = {
                    requestPermission()
                },
            )
        }

        item {
            val (hasPermission, requestPermission) = rememberNotificationPermission()

            SettingsListItem(
                headlineContent = stringResource(R.string.ui_permission_notification),
                trailingContent = { PermissionStatusIcon(hasPermission) },
                index = -1,
                onSelect = {
                    requestPermission()
                },
            )
        }

        item {
            val (hasPermission, requestPermission) = rememberReadPhoneStatePermission()

            SettingsListItem(
                headlineContent = stringResource(R.string.ui_permission_read_phone_state),
                supportingContent = stringResource(R.string.settings_permission_read_phone_state_desc),
                trailingContent = { PermissionStatusIcon(hasPermission) },
                index = -1,
                onSelect = {
                    requestPermission()
                },
            )
        }

        item {
            // Miracast 接收（Wi-Fi Direct）：API 33+ 附近设备权限，以下为定位权限
            val (hasPermission, requestPermission) = rememberNearbyWifiDevicesPermission()

            SettingsListItem(
                headlineContent = stringResource(R.string.ui_permission_nearby_devices),
                trailingContent = { PermissionStatusIcon(hasPermission) },
                index = -1,
                onSelect = {
                    requestPermission()
                },
            )
        }

        item {
            // 投屏接收：应用在后台时，Android 10+ 只有拿到悬浮窗权限才允许拉起播放器
            val (hasPermission, requestPermission) = rememberOverlayPermission()

            SettingsListItem(
                headlineContent = stringResource(R.string.ui_permission_overlay),
                trailingContent = { PermissionStatusIcon(hasPermission) },
                index = -1,
                onSelect = {
                    requestPermission()
                },
            )
        }

        item {
            // Android 17 本地网络保护：面板/投屏等内嵌服务的局域网可达性（targetSdk ≤ 36 时不需要，恒显示已授权）
            val (hasPermission, requestPermission) = rememberLocalNetworkPermission()

            SettingsListItem(
                headlineContent = stringResource(R.string.ui_permission_local_network),
                supportingContent = stringResource(R.string.settings_permission_local_network_desc),
                trailingContent = { PermissionStatusIcon(hasPermission) },
                index = -1,
                onSelect = {
                    requestPermission()
                },
            )
        }
    }
}

@Composable
private fun PermissionStatusIcon(granted: Boolean) {
    if (granted) {
        Icon(
            imageVector = Outlined.CheckCircle,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
        )
    } else {
        Icon(
            imageVector = Outlined.Cancel, contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
        )
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsPermissionsScreenPreview() {
    MyTvTheme {
        SettingsPermissionsScreen()
    }
}