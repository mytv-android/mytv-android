package com.github.mytv.android.ui.screen.settings.categories

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import com.github.mytv.android.R
import com.github.mytv.android.ui.screen.settings.SettingsViewModel
import com.github.mytv.android.ui.screen.settings.components.SettingsCategoryScreen
import com.github.mytv.android.ui.screen.settings.components.SettingsListItem
import com.github.mytv.android.ui.screen.settings.components.SettingsPickerItem
import com.github.mytv.android.ui.screen.settings.components.SettingsTag
import com.github.mytv.android.ui.screen.settings.components.SettingsTextListItem
import com.github.mytv.android.ui.screen.settings.components.networkRetryCountChoice
import com.github.mytv.android.ui.screen.settings.components.networkRetryIntervalChoice
import com.github.mytv.android.ui.screen.settings.components.rememberSettingsAdvancedState
import com.github.mytv.android.ui.screen.settings.components.settingsAdvancedSection
import com.github.mytv.android.ui.screen.settings.components.githubMirrorChoice
import com.github.mytv.android.ui.screen.settings.components.settingsSection
import com.github.mytv.android.ui.screen.settings.settingsVM
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.core.designsystem.Icon.Outlined
import com.github.mytv.core.util.utils.headersValid

/**
 * 网络与代理：下载失败时（重试次数、间隔）、代理（代理服务器、代理规则子页）；高级里是 UA、附加请求头、DNS。
 */
@Composable
fun SettingsNetworkScreen(
    modifier: Modifier = Modifier,
    settingsViewModel: SettingsViewModel = settingsVM,
    toVideoPlayerProxyRuleScreen: () -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val advanced = rememberSettingsAdvancedState("network")

    SettingsCategoryScreen(
        modifier = modifier,
        title = stringResource(R.string.settings_category_network),
        summary = stringResource(R.string.settings_category_network_summary),
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        settingsSection(R.string.settings_section_network_retry, key = "network_retry") {
            item(key = "network_retry_count") {
                SettingsPickerItem(
                    modifier = Modifier.focusRequester(firstItemFocusRequester),
                    title = stringResource(R.string.ui_network_retry_count),
                    choice = networkRetryCountChoice(),
                    description = stringResource(R.string.ui_network_retry_count_desc),
                )
            }

            item(key = "network_retry_interval") {
                SettingsPickerItem(
                    title = stringResource(R.string.ui_network_retry_interval),
                    choice = networkRetryIntervalChoice(),
                )
            }
        }

        settingsSection(R.string.settings_section_network_proxy, key = "network_proxy") {
            item(key = "network_github_mirror") {
                SettingsPickerItem(
                    title = stringResource(R.string.settings_network_github_mirror),
                    choice = githubMirrorChoice(),
                    description = stringResource(R.string.settings_network_github_mirror_desc),
                )
            }

            item(key = "network_proxy") {
                SettingsTextListItem(
                    headlineContent = stringResource(R.string.ui_player_view_proxy),
                    supportingContent = stringResource(R.string.settings_network_proxy_desc),
                    trailingText = Configs.videoPlayerProxy.ifBlank { stringResource(R.string.settings_value_not_set) },
                    value = Configs.videoPlayerProxy,
                    onValueChange = { Configs.videoPlayerProxy = it },
                    placeholder = "http://host:port / socks5://host:port",
                )
            }

            item(key = "network_proxy_rules") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.settings_network_proxy_rules),
                    supportingContent = stringResource(R.string.settings_network_proxy_rules_desc),
                    valueLabel = stringResource(
                        R.string.ui_player_view_proxy_rules_count,
                        settingsViewModel.videoPlayerProxyRuleList.list.size,
                    ),
                    onSelect = toVideoPlayerProxyRuleScreen,
                    link = true,
                )
            }
        }

        settingsAdvancedSection(advanced, key = "network") {
            item(key = "network_user_agent") {
                SettingsTextListItem(
                    headlineContent = stringResource(R.string.ui_player_view_user_agent),
                    supportingContent = stringResource(R.string.settings_network_ua_desc),
                    trailingText = Configs.videoPlayerUserAgent,
                    value = Configs.videoPlayerUserAgent,
                    onValueChange = { Configs.videoPlayerUserAgent = it },
                )
            }

            item(key = "network_headers") {
                val headers = Configs.videoPlayerHeaders
                val isValid = headers.headersValid()
                val headerCount = headers.lines().count { it.isNotBlank() }
                val invalidHeaders = stringResource(R.string.ui_player_view_custom_headers_hint)
                SettingsTextListItem(
                    headlineContent = stringResource(R.string.ui_player_view_custom_headers),
                    supportingContent = stringResource(R.string.settings_network_headers_desc),
                    trailingText = if (headerCount == 0) {
                        stringResource(R.string.settings_value_not_set)
                    } else {
                        stringResource(R.string.settings_network_headers_count, headerCount)
                    },
                    trailingIcon = if (!isValid) Outlined.Error else null,
                    value = headers,
                    onValueChange = { Configs.videoPlayerHeaders = it },
                    placeholder = "Referer: https://example.com",
                    hint = invalidHeaders,
                    singleLine = false,
                    monospace = true,
                    validate = { if (it.headersValid()) null else invalidHeaders },
                )
            }

            item(key = "network_dns") {
                SettingsTextListItem(
                    headlineContent = stringResource(R.string.ui_player_view_dns),
                    supportingContent = stringResource(R.string.ui_player_view_dns_desc),
                    tags = listOf(SettingsTag.condition(stringResource(R.string.settings_tag_media3_only))),
                    trailingText = Configs.videoPlayerDns.ifBlank { stringResource(R.string.settings_value_system_default) },
                    value = Configs.videoPlayerDns,
                    onValueChange = { Configs.videoPlayerDns = it },
                    hint = stringResource(R.string.ui_player_view_dns_desc),
                )
            }
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsNetworkScreenPreview() {
    MyTvTheme {
        SettingsNetworkScreen()
    }
}
