package com.github.mytv.android.ui.screen.settings.categories

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import com.github.mytv.android.R
import com.github.mytv.android.ui.material.Switch
import com.github.mytv.android.ui.screen.settings.SettingsViewModel
import com.github.mytv.android.ui.screen.settings.components.SettingsCategoryScreen
import com.github.mytv.android.ui.screen.settings.components.SettingsChoiceItem
import com.github.mytv.android.ui.screen.settings.components.SettingsListItem
import com.github.mytv.android.ui.screen.settings.components.SettingsPickerItem
import com.github.mytv.android.ui.screen.settings.components.SettingsTextListItem
import com.github.mytv.android.ui.screen.settings.components.epgRefreshTimeThresholdChoice
import com.github.mytv.android.ui.screen.settings.components.iptvHybridModeChoice
import com.github.mytv.android.ui.screen.settings.components.iptvSourceCacheTimeChoice
import com.github.mytv.android.ui.screen.settings.components.rememberSettingsAdvancedState
import com.github.mytv.android.ui.screen.settings.components.settingsAdvancedSection
import com.github.mytv.android.ui.screen.settings.components.settingsSection
import com.github.mytv.android.ui.screen.settings.settingsVM
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.utils.ChannelAlias
import com.github.mytv.core.data.utils.Globals
import kotlinx.coroutines.launch

/** 订阅源与节目单：订阅源、节目单、频道整理；高级里是运营商回看、分组附加参数、同时加载全部节目单 */
@Composable
fun SettingsSourceScreen(
    modifier: Modifier = Modifier,
    channelGroupListProvider: () -> ChannelGroupList = { ChannelGroupList() },
    settingsViewModel: SettingsViewModel = settingsVM,
    toIptvSourceScreen: () -> Unit = {},
    toEpgSourceScreen: () -> Unit = {},
    toChannelGroupVisibilityScreen: () -> Unit = {},
    toChannelHiddenListScreen: () -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val coroutineScope = rememberCoroutineScope()
    val advanced = rememberSettingsAdvancedState("source")

    SettingsCategoryScreen(
        modifier = modifier,
        title = stringResource(R.string.settings_category_source),
        summary = stringResource(R.string.settings_category_source_summary),
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        settingsSection(R.string.settings_section_source_iptv, key = "source_iptv") {
            item(key = "source_iptv_source") {
                SettingsListItem(
                    modifier = Modifier.focusRequester(firstItemFocusRequester),
                    headlineContent = stringResource(R.string.ui_custom_subscription_source),
                    supportingContent = stringResource(R.string.settings_source_iptv_desc),
                    valueLabel = stringResource(
                        R.string.settings_source_iptv_value,
                        settingsViewModel.iptvSourceList.size,
                        settingsViewModel.iptvSourceCurrent.name,
                    ),
                    onSelect = toIptvSourceScreen,
                    link = true,
                )
            }

            item(key = "source_cache_time") {
                SettingsPickerItem(
                    title = stringResource(R.string.ui_subscription_source_cache_time),
                    choice = iptvSourceCacheTimeChoice(),
                    description = stringResource(R.string.settings_source_cache_time_desc),
                )
            }

            item(key = "source_hybrid_mode") {
                SettingsChoiceItem(
                    title = stringResource(R.string.ui_auto_add_web_source),
                    choice = iptvHybridModeChoice(),
                    description = stringResource(R.string.ui_auto_add_web_source_desc),
                )
            }

            item(key = "source_yangshipin_cookie") {
                SettingsTextListItem(
                    headlineContent = stringResource(R.string.ui_iptv_hybrid_yangshipin_cookie),
                    supportingContent = stringResource(R.string.ui_iptv_hybrid_yangshipin_cookie_desc),
                    trailingText = Configs.iptvHybridYangshipinCookie.take(50) + "...",
                    value = Configs.iptvHybridYangshipinCookie,
                    onValueChange = { Configs.iptvHybridYangshipinCookie = it },
                    singleLine = false,
                )
            }
        }

        settingsSection(R.string.settings_section_source_epg, key = "source_epg") {
            item(key = "source_epg_enable") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_epg_enable),
                    supportingContent = stringResource(R.string.ui_epg_enable_desc),
                    trailingContent = { Switch(Configs.epgEnable, null) },
                    onSelect = { Configs.epgEnable = !Configs.epgEnable },
                )
            }

            item(key = "source_epg_source") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_epg_source_custom),
                    supportingContent = stringResource(R.string.settings_source_epg_desc),
                    valueLabel = settingsViewModel.epgSourceCurrent.name,
                    onSelect = toEpgSourceScreen,
                    link = true,
                )
            }

            item(key = "source_epg_follow_iptv") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_epg_source_follow_iptv),
                    supportingContent = stringResource(R.string.ui_epg_source_follow_iptv_desc),
                    trailingContent = { Switch(Configs.epgSourceFollowIptv, null) },
                    onSelect = {
                        Configs.epgSourceFollowIptv = !Configs.epgSourceFollowIptv
                    },
                )
            }

            item(key = "source_epg_refresh_time") {
                SettingsPickerItem(
                    title = stringResource(R.string.ui_epg_refresh_time_threshold),
                    choice = epgRefreshTimeThresholdChoice(),
                    description = stringResource(R.string.settings_source_epg_refresh_desc),
                )
            }
        }

        settingsSection(R.string.settings_section_source_organize, key = "source_organize") {
            item(key = "source_group_hidden") {
                val allCount = channelGroupListProvider().size
                val hiddenCount = Configs.iptvChannelGroupHiddenList.size

                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_channel_group_manage),
                    supportingContent = stringResource(R.string.settings_source_group_hidden_desc),
                    valueLabel = if (hiddenCount == 0) {
                        stringResource(R.string.ui_channel_group_count, allCount)
                    } else {
                        stringResource(R.string.ui_channel_group_count_hidden, allCount, hiddenCount)
                    },
                    onSelect = toChannelGroupVisibilityScreen,
                    link = true,
                )
            }

            item(key = "source_channel_hidden") {
                val hiddenCount = Configs.iptvChannelHiddenList.size

                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_channel_hidden_list),
                    supportingContent = stringResource(R.string.ui_channel_hidden_list_desc),
                    valueLabel = if (hiddenCount == 0) {
                        stringResource(R.string.ui_channel_hidden_list_empty)
                    } else {
                        stringResource(R.string.ui_channel_group_count, hiddenCount)
                    },
                    onSelect = toChannelHiddenListScreen,
                    link = true,
                )
            }

            item(key = "source_channel_alias") {
                val aliasMap = remember(Configs.iptvChannelNameAlias) {
                    runCatching {
                        Globals.json.decodeFromString<Map<String, List<String>>>(Configs.iptvChannelNameAlias)
                    }.getOrDefault(emptyMap())
                }

                val invalidJson = stringResource(R.string.ui_settings_edit_invalid_json)
                SettingsTextListItem(
                    headlineContent = stringResource(R.string.ui_channel_alias),
                    supportingContent = stringResource(R.string.settings_source_alias_desc),
                    trailingText = stringResource(
                        R.string.ui_channel_alias_count,
                        aliasMap.size,
                        aliasMap.values.sumOf { it.size },
                    ),
                    value = Configs.iptvChannelNameAlias,
                    onValueChange = { alias ->
                        // 与网页面板保存后一致：更新配置并重建别名表
                        Configs.iptvChannelNameAlias = alias
                        ChannelAlias.configuredDefaultAlias = alias
                        coroutineScope.launch { ChannelAlias.refresh() }
                    },
                    hint = stringResource(R.string.ui_channel_alias_edit_hint),
                    singleLine = false,
                    monospace = true,
                    validate = { text ->
                        if (text.isEmpty()) null
                        else runCatching {
                            Globals.json.decodeFromString<Map<String, List<String>>>(text)
                        }.fold(onSuccess = { null }, onFailure = { invalidJson })
                    },
                )
            }

            item(key = "source_similar_merge") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_similar_channel_merge),
                    supportingContent = stringResource(R.string.ui_similar_channel_merge_desc),
                    trailingContent = { Switch(Configs.iptvSimilarChannelMerge, null) },
                    onSelect = {
                        Configs.iptvSimilarChannelMerge = !Configs.iptvSimilarChannelMerge
                    },
                )
            }

            item(key = "source_logo_provider") {
                SettingsTextListItem(
                    headlineContent = stringResource(R.string.ui_channel_logo_provider),
                    supportingContent = stringResource(R.string.settings_source_logo_provider_desc),
                    trailingText = Configs.iptvChannelLogoProvider,
                    value = Configs.iptvChannelLogoProvider,
                    onValueChange = { Configs.iptvChannelLogoProvider = it },
                    hint = stringResource(R.string.ui_channel_logo_provider_edit_hint),
                )
            }

            item(key = "source_logo_override") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_channel_logo_override),
                    supportingContent = stringResource(R.string.ui_channel_logo_override_desc),
                    trailingContent = { Switch(Configs.iptvChannelLogoOverride, null) },
                    onSelect = {
                        Configs.iptvChannelLogoOverride = !Configs.iptvChannelLogoOverride
                    },
                )
            }

            item(key = "source_group_encrypted") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_support_encrypted_channel_groups),
                    supportingContent = stringResource(R.string.ui_support_encrypted_channel_groups_desc),
                    trailingContent = { Switch(Configs.iptvChannelGroupEncrypted, null) },
                    onSelect = {
                        Configs.iptvChannelGroupEncrypted = !Configs.iptvChannelGroupEncrypted
                    },
                )
            }
        }

        settingsAdvancedSection(advanced, key = "source") {
            item(key = "source_pltv_to_tvod") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_iptv_pltv_to_tvod),
                    supportingContent = stringResource(R.string.ui_iptv_pltv_to_tvod_desc),
                    trailingContent = { Switch(Configs.iptvPLTVToTVOD, null) },
                    onSelect = { Configs.iptvPLTVToTVOD = !Configs.iptvPLTVToTVOD },
                )
            }

            item(key = "source_group_config") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_settings_iptv_channel_group_config),
                    supportingContent = stringResource(R.string.ui_settings_iptv_channel_group_config_desc),
                    detail = stringResource(R.string.ui_settings_iptv_channel_group_config_desc_detail),
                    trailingContent = { Switch(Configs.iptvChannelGroupConfigEnable, null) },
                    onSelect = {
                        Configs.iptvChannelGroupConfigEnable = !Configs.iptvChannelGroupConfigEnable
                    },
                )
            }

            item(key = "source_epg_load_all") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_epg_source_load_all),
                    supportingContent = stringResource(R.string.ui_epg_source_load_all_desc),
                    detail = stringResource(R.string.ui_epg_source_load_all_desc_detail),
                    trailingContent = { Switch(Configs.epgSourceLoadAll, null) },
                    onSelect = { Configs.epgSourceLoadAll = !Configs.epgSourceLoadAll },
                )
            }
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsSourceScreenPreview() {
    MyTvTheme {
        SettingsSourceScreen()
    }
}
