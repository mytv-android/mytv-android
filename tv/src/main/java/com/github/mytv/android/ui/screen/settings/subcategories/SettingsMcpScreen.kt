package com.github.mytv.android.ui.screen.settings.subcategories

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import com.github.mytv.android.R
import com.github.mytv.android.ui.material.Snackbar
import com.github.mytv.android.ui.material.Switch
import com.github.mytv.android.ui.screen.components.BreadcrumbTitle
import com.github.mytv.android.ui.screen.settings.components.SettingsAction
import com.github.mytv.android.ui.screen.settings.components.SettingsActionItem
import com.github.mytv.android.ui.screen.settings.components.SettingsCategoryScreen
import com.github.mytv.android.ui.screen.settings.components.SettingsChoiceItem
import com.github.mytv.android.ui.screen.settings.components.SettingsChoice
import com.github.mytv.android.ui.screen.settings.components.SettingsListItem
import com.github.mytv.android.ui.screen.settings.components.SettingsChoiceOption
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.utlis.HttpServer

/**
 * AI 助手（MCP）：开关、权限级别、访问令牌、连接地址、电视端提示。
 * 只新增条目，外观沿用设置页现有组件。
 */
@Composable
fun SettingsMcpScreen(
    modifier: Modifier = Modifier,
    onBackPressed: () -> Unit = {},
) {
    // Configs.mcpToken 不是 Compose 状态（普通 SP 字段），令牌展示用本地状态跟随开关
    var token by remember { mutableStateOf(Configs.mcpToken) }
    val context = LocalContext.current

    SettingsCategoryScreen(
        modifier = modifier,
        header = {
            BreadcrumbTitle(
                "${stringResource(R.string.ui_dashboard_module_settings)} / " +
                    "${stringResource(R.string.settings_category_cast)} / " +
                    stringResource(R.string.settings_mcp_title),
            )
        },
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        item {
            SettingsListItem(
                modifier = Modifier.focusRequester(firstItemFocusRequester),
                headlineContent = stringResource(R.string.settings_mcp_enable),
                supportingContent = stringResource(R.string.settings_mcp_enable_desc),
                trailingContent = { Switch(Configs.mcpEnable, null) },
                onSelect = {
                    val enable = !Configs.mcpEnable
                    Configs.mcpEnable = enable
                    if (enable) {
                        token = Configs.ensureMcpToken()
                    }
                },
            )
        }

        item {
            SettingsChoiceItem(
                title = stringResource(R.string.settings_mcp_level),
                choice = mcpLevelChoice(),
                description = stringResource(R.string.settings_mcp_level_desc),
            )
        }

        item {
            SettingsActionItem(
                title = stringResource(R.string.settings_mcp_token),
                valueLabel = token.abbreviateToken(),
                description = stringResource(R.string.settings_mcp_token_desc),
                detail = token,
                actions = listOf(
                    SettingsAction(
                        label = stringResource(R.string.settings_mcp_token_copy),
                        onSelect = {
                            if (token.isBlank()) {
                                Snackbar.show("请先开启 MCP 以生成令牌")
                            } else {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                clipboard?.setPrimaryClip(ClipData.newPlainText("MCP Token", token))
                                Snackbar.show("令牌已复制到剪贴板")
                            }
                        },
                    ),
                    SettingsAction(
                        label = stringResource(R.string.settings_mcp_token_reset),
                        onSelect = {
                            token = Configs.resetMcpToken()
                            Snackbar.show("令牌已重置，客户端需重新配置")
                        },
                    ),
                ),
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.settings_mcp_endpoint),
                supportingContent = "${HttpServer.serverUrl}/mcp",
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.settings_mcp_notice),
                supportingContent = stringResource(R.string.settings_mcp_notice_desc),
                trailingContent = { Switch(Configs.mcpShowNotice, null) },
                onSelect = { Configs.mcpShowNotice = !Configs.mcpShowNotice },
            )
        }
    }
}

@Composable
private fun mcpLevelChoice(): SettingsChoice {
    val levels = Configs.McpPermissionLevel.entries
    val options = remember {
        levels.map { SettingsChoiceOption(it.label) }
    }
    return SettingsChoice(
        options = options,
        selectedIndex = levels.indexOf(Configs.mcpPermissionLevel),
        valueLabel = Configs.mcpPermissionLevel.label,
        onSelect = { index ->
            levels.getOrNull(index)?.let { Configs.mcpPermissionLevel = it }
        },
    )
}

/** 令牌太长，列表里只显示首尾；完整值在 detail（聚焦展开）与面板里 */
private fun String.abbreviateToken(): String =
    if (length <= 12) this else "${take(6)}…${takeLast(4)}"

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsMcpScreenPreview() {
    MyTvTheme {
        SettingsMcpScreen()
    }
}
