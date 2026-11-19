package com.github.mytv.android.ui.screen.settings.categories

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import com.github.mytv.android.R
import com.github.mytv.android.cast.CastReceiver
import com.github.mytv.android.cast.Mdns
import com.github.mytv.android.ui.material.Switch
import com.github.mytv.android.ui.screen.settings.components.SettingsCategoryScreen
import com.github.mytv.android.ui.screen.settings.components.SettingsListItem
import com.github.mytv.android.ui.screen.settings.components.settingsSection
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.Configs

/**
 * 投屏与扩展：投屏（接收开关、设备名称与投屏状态子页）、脚本服务子页、可下载组件子页。
 */
@Composable
fun SettingsCastScreen(
    modifier: Modifier = Modifier,
    toCastPanelScreen: () -> Unit = {},
    toMcpScreen: () -> Unit = {},
    toPythonServiceScreen: () -> Unit = {},
    toComponentsScreen: () -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val context = LocalContext.current

    SettingsCategoryScreen(
        modifier = modifier,
        title = stringResource(R.string.settings_category_cast),
        summary = stringResource(R.string.settings_category_cast_summary),
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        settingsSection(R.string.settings_section_cast_cast, key = "cast_cast") {
            item(key = "cast_receiver") {
                SettingsListItem(
                    modifier = Modifier.focusRequester(firstItemFocusRequester),
                    headlineContent = stringResource(R.string.settings_app_cast_receiver),
                    supportingContent = stringResource(R.string.settings_app_cast_receiver_desc),
                    trailingContent = { Switch(Configs.castReceiverEnabled, null) },
                    onSelect = {
                        Configs.castReceiverEnabled = !Configs.castReceiverEnabled
                        if (Configs.castReceiverEnabled) {
                            CastReceiver.start(context)
                        } else {
                            CastReceiver.stop(context)
                        }
                    },
                )
            }

            item(key = "cast_panel") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.settings_cast_panel_link),
                    supportingContent = stringResource(R.string.settings_cast_panel_link_desc),
                    valueLabel = Mdns.deviceDisplayName(),
                    onSelect = toCastPanelScreen,
                    link = true,
                )
            }
        }

        settingsSection(R.string.settings_mcp_section, key = "cast_mcp") {
            item(key = "cast_mcp") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.settings_mcp_title),
                    supportingContent = stringResource(R.string.settings_mcp_summary),
                    valueLabel = if (Configs.mcpEnable) {
                        Configs.mcpPermissionLevel.label
                    } else {
                        stringResource(R.string.settings_mcp_off)
                    },
                    onSelect = toMcpScreen,
                    link = true,
                )
            }
        }

        settingsSection(R.string.ui_python_service, key = "cast_script") {
            item(key = "cast_script") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_python_service),
                    supportingContent = stringResource(R.string.settings_cast_script_desc),
                    onSelect = toPythonServiceScreen,
                    link = true,
                )
            }
        }

        settingsSection(R.string.settings_section_cast_components, key = "cast_components") {
            item(key = "cast_components") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_settings_components),
                    supportingContent = stringResource(R.string.settings_cast_components_desc),
                    onSelect = toComponentsScreen,
                    link = true,
                )
            }
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsCastScreenPreview() {
    MyTvTheme {
        SettingsCastScreen()
    }
}
