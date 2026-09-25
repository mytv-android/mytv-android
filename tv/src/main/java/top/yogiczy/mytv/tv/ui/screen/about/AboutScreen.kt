package top.yogiczy.mytv.tv.ui.screen.about

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Icon
import top.yogiczy.mytv.tv.ui.material.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import top.yogiczy.mytv.core.data.utils.Constants
import top.yogiczy.mytv.core.data.utils.Globals
import top.yogiczy.mytv.core.util.utils.compareVersion
import top.yogiczy.mytv.tv.BuildConfig
import top.yogiczy.mytv.tv.R
import top.yogiczy.mytv.tv.ui.material.SimplePopup
import top.yogiczy.mytv.tv.ui.rememberChildPadding
import top.yogiczy.mytv.tv.ui.screen.components.AppScreen
import top.yogiczy.mytv.tv.ui.screen.components.QrcodePopup
import top.yogiczy.mytv.tv.ui.theme.LocalDynamicCinemaTokens
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents
import top.yogiczy.mytv.tv.utlis.SystemInfo
import androidx.compose.ui.res.stringResource
import top.yogiczy.mytv.core.designsystem.Icon.Filled
@Composable
fun AboutScreen(
    modifier: Modifier = Modifier,
    latestVersionProvider: () -> String = { "" },
    toUpdateScreen: () -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val childPadding = rememberChildPadding()
    val dynamicCinema = LocalDynamicCinemaTokens.current
    // 系统信息在进入页面时读取一次快照（关于页为短时停留页面）
    val systemInfo = remember { SystemInfo.snapshot() }

    AppScreen(
        modifier = modifier,
        header = { Text(stringResource(R.string.ui_dashboard_module_about)) },
        canBack = true,
        onBackPressed = onBackPressed,
    ) {
        LazyColumn(
            modifier = Modifier.padding(top = 10.dp),
            contentPadding = childPadding.copy(top = 10.dp).paddingValues,
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.ui_about_app_id)) },
                    trailingContent = {
                        Text(
                            listOf(
                            BuildConfig.APPLICATION_ID,
                            BuildConfig.FLAVOR,
                            BuildConfig.BUILD_TYPE,
                            "${BuildConfig.VERSION_NAME}(${BuildConfig.VERSION_CODE})",
                            ).joinToString("_")
                        )
                    },
                    selected = false,
                    index = 1,
                )
            }

            item {
                var visible by remember { mutableStateOf(false) }
                ListItem(
                    modifier = Modifier.handleKeyEvents(onSelect = { visible = true }),
                    headlineContent = { Text(stringResource(R.string.ui_about_repo)) },
                    trailingContent = {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(Constants.APP_REPO)

                        Icon(
                            Filled.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    },
                    selected = false,
                    index = 0,
                )

                QrcodePopup(
                    visibleProvider = { visible },
                    onDismissRequest = { visible = false },
                    text = Constants.APP_REPO,
                    description = stringResource(R.string.ui_about_repo_qrcode_desc),
                )
            }

            item {
                var visible by remember { mutableStateOf(false) }

                ListItem(
                    modifier = Modifier.handleKeyEvents(onSelect = { visible = true }),
                    headlineContent = { Text(stringResource(R.string.ui_about_telegram)) },
                    trailingContent = {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(Constants.GROUP_TELEGRAM)

                        Icon(
                            Filled.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    },
                    selected = false,
                    index = 0,
                )

                QrcodePopup(
                    visibleProvider = { visible },
                    onDismissRequest = { visible = false },
                    text = Constants.GROUP_TELEGRAM,
                )
            }

            item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.ui_about_device_name)) },
                    trailingContent = { Text(Globals.deviceName) },
                    selected = false,
                    index = 0,
                )
            }

            item {
                var visible by remember { mutableStateOf(false) }

                ListItem(
                    modifier = Modifier.handleKeyEvents(onSelect = {
                    visible = true
                    }),
                    headlineContent = { Text(stringResource(R.string.ui_about_device_id)) },
                    trailingContent = {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(Globals.deviceId)

                        Icon(
                            Filled.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    },
                    selected = false,
                    index = 0,
                )

                QrcodePopup(
                    visibleProvider = { visible },
                    onDismissRequest = { visible = false },
                    text = Globals.deviceId,
                )
            }

            item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.ui_about_system_version)) },
                    trailingContent = { Text(systemInfo.systemVersion) },
                    selected = false,
                    index = 0,
                )
            }

            item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.ui_about_device_brand)) },
                    trailingContent = { Text(systemInfo.brand) },
                    selected = false,
                    index = 0,
                )
            }

            item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.ui_about_device_model)) },
                    trailingContent = { Text(systemInfo.model) },
                    selected = false,
                    index = 0,
                )
            }

            item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.ui_about_sdk_version)) },
                    trailingContent = { Text(systemInfo.sdk.toString()) },
                    selected = false,
                    index = 0,
                )
            }

            item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.ui_about_network_name)) },
                    trailingContent = { Text(systemInfo.networkName) },
                    selected = false,
                    index = 0,
                )
            }

            item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.ui_about_network_type)) },
                    trailingContent = { Text(systemInfo.networkType) },
                    selected = false,
                    index = 0,
                )
            }

            item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.ui_about_network_status)) },
                    trailingContent = { Text(systemInfo.networkStatus) },
                    selected = false,
                    index = 0,
                )
            }

            item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.ui_about_ip_address)) },
                    trailingContent = { Text(systemInfo.ipAddress) },
                    selected = false,
                    index = 0,
                )
            }

            item {
                ListItem(
                    modifier = Modifier.handleKeyEvents(onSelect = toUpdateScreen),
                    headlineContent = { Text(stringResource(R.string.ui_about_check_update)) },
                    trailingContent = {
                    val currentVersion = BuildConfig.VERSION_NAME
                    val latestVersion = latestVersionProvider().ifBlank { currentVersion }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (latestVersion.compareVersion(currentVersion) > 0) {
                        Text(
                            stringResource(R.string.ui_about_update_new, latestVersion),
                            style = MaterialTheme.typography.labelLarge,
                            color = dynamicCinema.focus.content,
                        )
                        } else {
                        Text(stringResource(R.string.ui_about_update_none))
                        }

                        Icon(
                            Filled.ChevronRight,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    },
                    selected = false,
                    index = -1,
                )
            }
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun AboutScreenPreview() {
    MyTvTheme {
        AboutScreen(
            latestVersionProvider = { "9.0.0" },
        )
    }
}