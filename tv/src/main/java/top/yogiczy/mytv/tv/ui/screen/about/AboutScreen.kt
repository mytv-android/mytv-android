package top.yogiczy.mytv.tv.ui.screen.about

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import top.yogiczy.mytv.tv.ui.screen.components.portrait.Corners
import top.yogiczy.mytv.tv.ui.screen.components.portrait.PortraitPressable
import top.yogiczy.mytv.tv.ui.screen.components.portrait.SegmentedGap
import top.yogiczy.mytv.tv.ui.screen.components.portrait.SegmentedSelectedCorners
import top.yogiczy.mytv.tv.ui.screen.components.portrait.emphasized
import top.yogiczy.mytv.tv.ui.screen.components.portrait.portraitContainerColor
import top.yogiczy.mytv.tv.ui.screen.components.portrait.segmentedCorners
import top.yogiczy.mytv.tv.ui.theme.LocalDynamicCinemaTokens
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents
import top.yogiczy.mytv.tv.ui.utils.isPortraitLayout
import top.yogiczy.mytv.tv.utlis.SystemInfo
import top.yogiczy.mytv.tv.utlis.SystemInfoSnapshot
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
        if (isPortraitLayout()) {
            AboutPortraitContent(
                systemInfo = systemInfo,
                latestVersionProvider = latestVersionProvider,
                toUpdateScreen = toUpdateScreen,
            )
            return@AppScreen
        }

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

private class AboutRow(
    val title: String,
    val value: String,
    /** 点开显示二维码（链接、设备 ID）；null 表示只读 */
    val qrcode: AboutQrcode? = null,
)

private class AboutQrcode(val text: String, val description: String? = null)

/**
 * 竖屏关于页。横屏是「左标题、右数值」的单行，长数值（包名、仓库地址、设备 ID）会把标题挤成两三行。
 * 竖屏改为：顶部应用卡（名称、版本、检查更新主按钮），下面按「项目 / 设备 / 网络」分组的分段列表，
 * 每项标题在上、数值在下，长数值直接换行。可扫码的项（仓库、Telegram、设备 ID）点开弹二维码，与横屏一致。
 */
@Composable
private fun AboutPortraitContent(
    systemInfo: SystemInfoSnapshot,
    latestVersionProvider: () -> String,
    toUpdateScreen: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val currentVersion = BuildConfig.VERSION_NAME
    val latestVersion = latestVersionProvider().ifBlank { currentVersion }
    val hasUpdate = latestVersion.compareVersion(currentVersion) > 0
    var qrcode by remember { mutableStateOf<AboutQrcode?>(null) }

    val groups = listOf(
        stringResource(R.string.ui_portrait_about_group_project) to listOf(
            AboutRow(
                title = stringResource(R.string.ui_about_repo),
                value = Constants.APP_REPO,
                qrcode = AboutQrcode(Constants.APP_REPO, stringResource(R.string.ui_about_repo_qrcode_desc)),
            ),
            AboutRow(
                title = stringResource(R.string.ui_about_telegram),
                value = Constants.GROUP_TELEGRAM,
                qrcode = AboutQrcode(Constants.GROUP_TELEGRAM),
            ),
        ),
        stringResource(R.string.ui_portrait_about_group_device) to listOf(
            AboutRow(stringResource(R.string.ui_about_device_name), Globals.deviceName),
            AboutRow(
                title = stringResource(R.string.ui_about_device_id),
                value = Globals.deviceId,
                qrcode = AboutQrcode(Globals.deviceId),
            ),
            AboutRow(stringResource(R.string.ui_about_system_version), systemInfo.systemVersion),
            AboutRow(stringResource(R.string.ui_about_device_brand), systemInfo.brand),
            AboutRow(stringResource(R.string.ui_about_device_model), systemInfo.model),
            AboutRow(stringResource(R.string.ui_about_sdk_version), systemInfo.sdk.toString()),
        ),
        stringResource(R.string.ui_channel_view_network) to listOf(
            AboutRow(stringResource(R.string.ui_about_network_name), systemInfo.networkName),
            AboutRow(stringResource(R.string.ui_about_network_type), systemInfo.networkType),
            AboutRow(stringResource(R.string.ui_about_network_status), systemInfo.networkStatus),
            AboutRow(stringResource(R.string.ui_about_ip_address), systemInfo.ipAddress),
        ),
    )

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(SegmentedGap),
    ) {
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(portraitContainerColor())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.onSurface,
                )
                Text(
                    text = "v" + currentVersion,
                    style = MaterialTheme.typography.headlineSmall.emphasized(),
                    color = colors.onSurface,
                )
                Text(
                    text = listOf(
                        BuildConfig.APPLICATION_ID,
                        BuildConfig.FLAVOR,
                        BuildConfig.BUILD_TYPE,
                        "${BuildConfig.VERSION_NAME}(${BuildConfig.VERSION_CODE})",
                    ).joinToString("_"),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
                PortraitPressable(
                    modifier = Modifier
                        .padding(top = 12.dp)
                        .fillMaxWidth()
                        .height(48.dp),
                    corners = Corners.all(24.dp),
                    pressedCorners = Corners.all(12.dp),
                    color = colors.primary,
                    contentColor = colors.onPrimary,
                    onClick = toUpdateScreen,
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (hasUpdate) {
                            stringResource(R.string.ui_about_update_new, latestVersion)
                        } else {
                            stringResource(R.string.ui_about_check_update)
                        },
                        style = MaterialTheme.typography.labelLarge.emphasized(),
                    )
                }
            }
        }

        groups.forEach { (title, rows) ->
            item {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.primary,
                    modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 8.dp),
                )
            }
            itemsIndexed(rows) { index, row ->
                AboutPortraitRow(
                    row = row,
                    corners = segmentedCorners(index, rows.size),
                    onShowQrcode = { qrcode = it },
                )
            }
        }
    }

    QrcodePopup(
        visibleProvider = { qrcode != null },
        onDismissRequest = { qrcode = null },
        text = qrcode?.text.orEmpty(),
        description = qrcode?.description,
    )
}

@Composable
private fun AboutPortraitRow(row: AboutRow, corners: Corners, onShowQrcode: (AboutQrcode) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val content: @Composable () -> Unit = {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(row.title, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                Text(row.value, style = MaterialTheme.typography.bodyLarge, color = colors.onSurface)
            }
            if (row.qrcode != null) {
                Icon(
                    imageVector = Filled.OpenInNew,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = colors.onSurfaceVariant,
                )
            }
        }
    }

    val qrcode = row.qrcode
    if (qrcode != null) {
        PortraitPressable(
            modifier = Modifier.fillMaxWidth(),
            corners = corners,
            pressedCorners = SegmentedSelectedCorners,
            color = portraitContainerColor(),
            contentColor = colors.onSurface,
            onClick = { onShowQrcode(qrcode) },
        ) { content() }
    } else {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(corners.topStart, corners.topEnd, corners.bottomEnd, corners.bottomStart))
                .background(portraitContainerColor()),
        ) { content() }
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