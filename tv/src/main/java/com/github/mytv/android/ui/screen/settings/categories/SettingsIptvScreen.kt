package com.github.mytv.android.ui.screen.settings.categories

import com.github.mytv.android.ui.screen.components.BreadcrumbTitle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.LocalContentColor
import com.github.mytv.android.ui.material.Switch
import androidx.compose.material3.Text
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.utils.Globals
import com.github.mytv.core.data.utils.ChannelAlias
import com.github.mytv.core.util.utils.humanizeMs
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.TagName
import com.github.mytv.android.ui.material.Tag
import com.github.mytv.android.ui.material.TagDefaults
import com.github.mytv.android.ui.screen.settings.SettingsViewModel
import com.github.mytv.android.ui.screen.settings.components.SettingsCategoryScreen
import com.github.mytv.android.ui.screen.settings.components.SettingsListItem
import com.github.mytv.android.ui.screen.settings.components.SettingsTextListItem
import com.github.mytv.android.ui.screen.settings.settingsVM
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.R
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.launch
@Composable
fun SettingsIptvScreen(
    modifier: Modifier = Modifier,
    channelGroupListProvider: () -> ChannelGroupList = { ChannelGroupList() },
    settingsViewModel: SettingsViewModel = settingsVM,
    toIptvSourceScreen: () -> Unit = {},
    toIptvSourceCacheTimeScreen: () -> Unit = {},
    toChannelGroupVisibilityScreen: () -> Unit = {},
    toChannelHiddenListScreen: () -> Unit = {},
    toIptvHybridModeScreen: () -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val coroutineScope = rememberCoroutineScope()

    SettingsCategoryScreen(
        modifier = modifier,
        header = { BreadcrumbTitle("${stringResource(R.string.ui_dashboard_module_settings)} / ${stringResource(R.string.ui_channel_view_source)}") },
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        item {
            val currentIptvSource = settingsViewModel.iptvSourceCurrent

            SettingsListItem(
                modifier = Modifier.focusRequester(firstItemFocusRequester),
                headlineContent = stringResource(R.string.ui_custom_subscription_source),
                trailingContent = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (!currentIptvSource.name.isNullOrEmpty()) {
                            Tag(
                                currentIptvSource.TagName(),
                                colors = TagDefaults.colors(
                                    containerColor = LocalContentColor.current.copy(0.1f)
                                ),
                            )
                        }
                        Text(currentIptvSource.name)
                    }
                },
                index = 1,
                onSelect = toIptvSourceScreen,
                link = true,
            )
        }

        item {
            val cacheTime = Configs.iptvSourceCacheTime

            SettingsListItem(
                headlineContent = stringResource(R.string.ui_subscription_source_cache_time),
                trailingContent = when (cacheTime) {
                    0L -> stringResource(R.string.ui_subscription_source_cache_time_none)
                    Long.MAX_VALUE -> stringResource(R.string.ui_subscription_source_cache_time_forever)
                    else -> cacheTime.humanizeMs()
                },
                onSelect = toIptvSourceCacheTimeScreen,
                link = true,
            )
        }

        item {
            val allCount = channelGroupListProvider().size
            val hiddenCount = Configs.iptvChannelGroupHiddenList.size

            SettingsListItem(
                headlineContent = stringResource(R.string.ui_channel_group_manage),
                trailingContent = {
                    if (hiddenCount == 0) {
                        Text(stringResource(R.string.ui_channel_group_count, allCount))
                    } else {
                        Text(stringResource(R.string.ui_channel_group_count_hidden, allCount, hiddenCount))
                    }
                },
                onSelect = { toChannelGroupVisibilityScreen() },
                link = true,
            )
        }

        item {
            val hiddenCount = Configs.iptvChannelHiddenList.size
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_channel_hidden_list),
                supportingContent = stringResource(R.string.ui_channel_hidden_list_desc),
                trailingContent = {
                    if (hiddenCount == 0) {
                        Text(stringResource(R.string.ui_channel_hidden_list_empty))
                    } else {
                        Text(stringResource(R.string.ui_channel_group_count, hiddenCount))
                    }
                },
                onSelect = { toChannelHiddenListScreen() },
                link = true,
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_support_encrypted_channel_groups),
                supportingContent = stringResource(R.string.ui_support_encrypted_channel_groups_desc),
                trailingContent = {
                    Switch(
                        checked = Configs.iptvChannelGroupEncrypted,
                        onCheckedChange = null,
                    )
                },
                onSelect = {
                    Configs.iptvChannelGroupEncrypted = !Configs.iptvChannelGroupEncrypted
                },
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_settings_iptv_channel_group_config),
                supportingContent = stringResource(R.string.ui_settings_iptv_channel_group_config_desc),
                trailingContent = {
                    Switch(
                        checked = Configs.iptvChannelGroupConfigEnable,
                        onCheckedChange = null,
                    )
                },
                onSelect = {
                    Configs.iptvChannelGroupConfigEnable = !Configs.iptvChannelGroupConfigEnable
                },
            )
        }

        item {
            val aliasMap = remember(Configs.iptvChannelNameAlias) {
                runCatching {
                    Globals.json.decodeFromString<Map<String, List<String>>>(Configs.iptvChannelNameAlias)
                }.getOrDefault(emptyMap())
            }

            val invalidJson = stringResource(R.string.ui_settings_edit_invalid_json)
            SettingsTextListItem(
                headlineContent = stringResource(R.string.ui_channel_alias),
                trailingContent = {
                    Text(stringResource(R.string.ui_channel_alias_count, aliasMap.size, aliasMap.values.sumOf { it.size }))
                },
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

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_similar_channel_merge),
                supportingContent = stringResource(R.string.ui_similar_channel_merge_desc),
                trailingContent = {
                    Switch(Configs.iptvSimilarChannelMerge, null)
                },
                onSelect = {
                    Configs.iptvSimilarChannelMerge =
                        !Configs.iptvSimilarChannelMerge
                },
            )
        }

        item {
            SettingsTextListItem(
                headlineContent = stringResource(R.string.ui_channel_logo_provider),
                trailingText = Configs.iptvChannelLogoProvider,
                value = Configs.iptvChannelLogoProvider,
                onValueChange = { Configs.iptvChannelLogoProvider = it },
                hint = stringResource(R.string.ui_channel_logo_provider_edit_hint),
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_channel_logo_override),
                supportingContent = stringResource(R.string.ui_channel_logo_override_desc),
                trailingContent = {
                    Switch(Configs.iptvChannelLogoOverride, null)
                },
                onSelect = {
                    Configs.iptvChannelLogoOverride =
                        !Configs.iptvChannelLogoOverride
                },
            )
        }

        item {
            SettingsListItem(
                headlineContent = stringResource(R.string.ui_iptv_pltv_to_tvod),
                supportingContent = stringResource(R.string.ui_iptv_pltv_to_tvod_desc),
                trailingContent = {
                    Switch(Configs.iptvPLTVToTVOD, null)
                },
                onSelect = {
                    Configs.iptvPLTVToTVOD =
                        !Configs.iptvPLTVToTVOD
                },
            )
        }

        item {
            val hybridMode = Configs.iptvHybridMode

            SettingsListItem(
                headlineContent = stringResource(R.string.ui_auto_add_web_source),
                supportingContent = stringResource(R.string.ui_auto_add_web_source_desc),
                trailingContent = { 
                    Text(when (hybridMode) {
                        Configs.IptvHybridMode.DISABLE -> stringResource(R.string.ui_hybrid_mode_disable)
                        Configs.IptvHybridMode.IPTV_FIRST -> stringResource(R.string.ui_hybrid_mode_to_back)
                        Configs.IptvHybridMode.HYBRID_FIRST -> stringResource(R.string.ui_hybrid_mode_to_front)
                    })
                },
                onSelect = toIptvHybridModeScreen,
                link = true,
            )
        }

        item {
            SettingsTextListItem(
                headlineContent = stringResource(R.string.ui_iptv_hybrid_yangshipin_cookie),
                supportingContent = stringResource(R.string.ui_iptv_hybrid_yangshipin_cookie_desc),
                trailingText = Configs.iptvHybridYangshipinCookie.take(50)+"...",
                index = -1,
                value = Configs.iptvHybridYangshipinCookie,
                onValueChange = { Configs.iptvHybridYangshipinCookie = it },
                singleLine = false,
            )
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsIptvScreenPreview() {
    MyTvTheme {
        SettingsIptvScreen()
    }
}