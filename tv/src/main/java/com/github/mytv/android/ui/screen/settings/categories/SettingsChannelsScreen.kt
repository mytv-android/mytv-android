package com.github.mytv.android.ui.screen.settings.categories

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import com.github.mytv.android.R
import com.github.mytv.android.ui.material.Switch
import com.github.mytv.android.ui.screen.settings.components.SettingsCategoryScreen
import com.github.mytv.android.ui.screen.settings.components.SettingsChoice
import com.github.mytv.android.ui.screen.settings.components.SettingsChoiceItem
import com.github.mytv.android.ui.screen.settings.components.SettingsChoiceOption
import com.github.mytv.android.ui.screen.settings.components.SettingsListItem
import com.github.mytv.android.ui.screen.settings.components.SettingsPickerItem
import com.github.mytv.android.ui.screen.settings.components.SettingsTag
import com.github.mytv.android.ui.screen.settings.components.channelPreviewParallelCountChoice
import com.github.mytv.android.ui.screen.settings.components.rememberSettingsAdvancedState
import com.github.mytv.android.ui.screen.settings.components.settingsAdvancedSection
import com.github.mytv.android.ui.screen.settings.components.settingsSection
import com.github.mytv.android.ui.screen.settings.components.uiLazyRenderIntervalChoice
import com.github.mytv.android.ui.screen.settings.components.uiLazyRenderParallelCountChoice
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.core.util.utils.M3u8AnalysisUtil

/**
 * 选台与频道列表：选台界面、频道列表、播放时；高级里是预览加载的四项原始参数（「预览加载速度」三档即它们的组合）。
 * 只对经典选台界面生效的项带「经典样式」标签，选新版时照样显示。
 */
@Composable
fun SettingsChannelsScreen(
    modifier: Modifier = Modifier,
    onBackPressed: () -> Unit = {},
) {
    val advanced = rememberSettingsAdvancedState("channels")

    SettingsCategoryScreen(
        modifier = modifier,
        title = stringResource(R.string.settings_category_channels),
        summary = stringResource(R.string.settings_category_channels_summary),
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        settingsSection(R.string.settings_section_channels_picker, key = "channels_picker") {
            item(key = "channels_panel_style") {
                SettingsChoiceItem(
                    modifier = Modifier.focusRequester(firstItemFocusRequester),
                    title = stringResource(R.string.settings_channels_panel_style),
                    choice = panelStyleChoice(),
                    description = stringResource(R.string.settings_channels_panel_style_desc),
                )
            }

            item(key = "channels_epg_guide_style") {
                SettingsChoiceItem(
                    title = stringResource(R.string.settings_epg_guide_style),
                    choice = epgGuideStyleChoice(),
                    description = stringResource(R.string.settings_epg_guide_style_desc),
                )
            }

            item(key = "channels_classic_source_list") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_classic_show_source_list),
                    supportingContent = stringResource(R.string.ui_classic_show_source_list_desc),
                    tags = listOf(classicTag()),
                    trailingContent = { Switch(Configs.uiClassicShowSourceList, null) },
                    onSelect = {
                        Configs.uiClassicShowSourceList = !Configs.uiClassicShowSourceList
                    },
                )
            }

            item(key = "channels_classic_channel_info") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_classic_show_channel_info),
                    supportingContent = stringResource(R.string.ui_classic_show_channel_info_desc),
                    tags = listOf(classicTag()),
                    trailingContent = { Switch(Configs.uiClassicShowChannelInfo, null) },
                    onSelect = {
                        Configs.uiClassicShowChannelInfo = !Configs.uiClassicShowChannelInfo
                    },
                )
            }

            item(key = "channels_classic_channel_no") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_classic_show_channel_no),
                    supportingContent = stringResource(R.string.ui_classic_show_channel_no_desc),
                    tags = listOf(classicTag()),
                    trailingContent = { Switch(Configs.uiClassicShowChannelNo, null) },
                    onSelect = {
                        Configs.uiClassicShowChannelNo = !Configs.uiClassicShowChannelNo
                    },
                )
            }

            item(key = "channels_classic_epg_always") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_epg_always_show_in_classic_channel_screen),
                    supportingContent = stringResource(R.string.ui_epg_always_show_in_classic_channel_screen_desc),
                    tags = listOf(classicTag()),
                    trailingContent = { Switch(Configs.alwaysShowEPGInClassicChannelScreen, null) },
                    onSelect = {
                        Configs.alwaysShowEPGInClassicChannelScreen = !Configs.alwaysShowEPGInClassicChannelScreen
                    },
                )
            }

            item(key = "channels_classic_all_channels") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_classic_show_all_channels),
                    supportingContent = stringResource(R.string.ui_classic_show_all_channels_desc),
                    tags = listOf(classicTag()),
                    trailingContent = { Switch(Configs.uiClassicShowAllChannels, null) },
                    onSelect = {
                        Configs.uiClassicShowAllChannels = !Configs.uiClassicShowAllChannels
                    },
                )
            }

            item(key = "channels_favorite") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.iptv_channel_favorite_enable),
                    supportingContent = stringResource(R.string.iptv_channel_favorite_enable_desc),
                    trailingContent = { Switch(Configs.iptvChannelFavoriteEnable, null) },
                    onSelect = {
                        Configs.iptvChannelFavoriteEnable = !Configs.iptvChannelFavoriteEnable
                    },
                )
            }

            item(key = "channels_recent") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.iptv_channel_recent_enable),
                    supportingContent = stringResource(R.string.iptv_channel_recent_enable_desc),
                    trailingContent = { Switch(Configs.iptvChannelHistoryEnable, null) },
                    onSelect = {
                        Configs.iptvChannelHistoryEnable = !Configs.iptvChannelHistoryEnable
                    },
                )
            }
        }

        settingsSection(R.string.settings_section_channels_list, key = "channels_list") {
            item(key = "channels_logo") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_show_channel_logo),
                    trailingContent = { Switch(Configs.uiShowChannelLogo, null) },
                    onSelect = { Configs.uiShowChannelLogo = !Configs.uiShowChannelLogo },
                )
            }

            item(key = "channels_epg_progress") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_show_epg_programme_progress),
                    supportingContent = stringResource(R.string.ui_show_epg_programme_progress_desc),
                    trailingContent = { Switch(Configs.uiShowEpgProgrammeProgress, null) },
                    onSelect = {
                        Configs.uiShowEpgProgrammeProgress = !Configs.uiShowEpgProgrammeProgress
                    },
                )
            }

            item(key = "channels_preview") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_show_channel_preview),
                    supportingContent = stringResource(R.string.settings_channels_preview_desc),
                    trailingContent = { Switch(Configs.uiShowChannelPreview, null) },
                    onSelect = { Configs.uiShowChannelPreview = !Configs.uiShowChannelPreview },
                )
            }

            item(key = "channels_preview_speed") {
                val choice = previewSpeedChoice()
                val description = stringResource(R.string.settings_channels_preview_speed_desc)
                SettingsChoiceItem(
                    title = stringResource(R.string.settings_channels_preview_speed),
                    choice = choice,
                    description = if (choice.selectedIndex < 0) {
                        stringResource(R.string.settings_channels_preview_speed_desc_custom, description)
                    } else {
                        description
                    },
                    fallbackLabel = stringResource(R.string.settings_value_custom),
                )
            }

            item(key = "channels_list_animation") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_list_animation),
                    supportingContent = stringResource(R.string.ui_list_animation_desc),
                    trailingContent = { Switch(Configs.uiListAnimation, null) },
                    onSelect = { Configs.uiListAnimation = !Configs.uiListAnimation },
                )
            }
        }

        settingsSection(R.string.settings_section_channels_playing, key = "channels_playing") {
            item(key = "channels_info_panel") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_channel_change_show_info_panel),
                    supportingContent = stringResource(R.string.ui_channel_change_show_info_panel_desc),
                    trailingContent = { Switch(Configs.iptvChannelChangeShowInfoPanel, null) },
                    onSelect = {
                        Configs.iptvChannelChangeShowInfoPanel = !Configs.iptvChannelChangeShowInfoPanel
                    },
                )
            }

            item(key = "channels_permanent_progress") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_show_epg_programme_permanent_progress),
                    supportingContent = stringResource(R.string.ui_show_epg_programme_permanent_progress_desc),
                    trailingContent = { Switch(Configs.uiShowEpgProgrammePermanentProgress, null) },
                    onSelect = {
                        Configs.uiShowEpgProgrammePermanentProgress = !Configs.uiShowEpgProgrammePermanentProgress
                    },
                )
            }

            item(key = "channels_replay_badge") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_show_replay_badge),
                    supportingContent = stringResource(R.string.ui_show_replay_badge_desc),
                    trailingContent = { Switch(Configs.uiShowReplayBadge, null) },
                    onSelect = { Configs.uiShowReplayBadge = !Configs.uiShowReplayBadge },
                )
            }
        }

        settingsAdvancedSection(advanced, key = "channels") {
            item(key = "channels_preview_parallel_count") {
                SettingsPickerItem(
                    title = stringResource(R.string.ui_channel_preview_parallel_count),
                    choice = channelPreviewParallelCountChoice(),
                    description = stringResource(R.string.ui_channel_preview_parallel_count_desc),
                    detail = stringResource(R.string.ui_channel_preview_parallel_count_desc_detail),
                )
            }

            item(key = "channels_lazy_render") {
                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_lazy_render),
                    supportingContent = stringResource(R.string.ui_lazy_render_desc),
                    detail = stringResource(R.string.ui_lazy_render_desc_detail),
                    trailingContent = { Switch(Configs.uiLazyRender, null) },
                    onSelect = { Configs.uiLazyRender = !Configs.uiLazyRender },
                )
            }

            item(key = "channels_lazy_render_parallel_count") {
                SettingsPickerItem(
                    title = stringResource(R.string.ui_lazy_render_parallel_count),
                    choice = uiLazyRenderParallelCountChoice(),
                    description = stringResource(R.string.ui_lazy_render_parallel_count_desc),
                    detail = stringResource(R.string.ui_lazy_render_parallel_count_desc_detail),
                )
            }

            item(key = "channels_lazy_render_interval") {
                SettingsPickerItem(
                    title = stringResource(R.string.ui_lazy_render_interval),
                    choice = uiLazyRenderIntervalChoice(),
                    description = stringResource(R.string.ui_lazy_render_interval_desc),
                    detail = stringResource(R.string.ui_lazy_render_interval_desc_detail),
                )
            }
        }
    }
}

@Composable
private fun classicTag(): SettingsTag = SettingsTag.condition(stringResource(R.string.settings_tag_classic))

/** 选台界面样式：新版 / 经典（即原「经典选台界面」开关） */
@Composable
private fun panelStyleChoice(): SettingsChoice {
    val options = listOf(
        SettingsChoiceOption(stringResource(R.string.settings_choice_panel_new)),
        SettingsChoiceOption(stringResource(R.string.settings_choice_panel_classic)),
    )
    val selectedIndex = if (Configs.uiUseClassicPanelScreen) 1 else 0
    return SettingsChoice(
        options = options,
        selectedIndex = selectedIndex,
        valueLabel = options[selectedIndex].label,
        onSelect = { index -> Configs.uiUseClassicPanelScreen = index == 1 },
    )
}

/** 节目单界面：大预览窗 / 视频做背景 */
@Composable
private fun epgGuideStyleChoice(): SettingsChoice {
    val options = listOf(
        SettingsChoiceOption(stringResource(R.string.settings_choice_epg_guide_window)),
        SettingsChoiceOption(stringResource(R.string.settings_choice_epg_guide_background)),
    )
    val selectedIndex = if (Configs.uiEpgGuideVideoBackground) 1 else 0
    return SettingsChoice(
        options = options,
        selectedIndex = selectedIndex,
        valueLabel = options[selectedIndex].label,
        onSelect = { index -> Configs.uiEpgGuideVideoBackground = index == 1 },
    )
}

/**
 * 预览加载速度：三档对应高级里四项的组合——
 * 省流量 = 同时 1 个 + 分批（每批 1 个、间隔 500ms）；均衡 = 同时 1 个、不分批；快速 = 同时 3 个、不分批。
 * 当前组合不是这三档时下标为 -1（显示「自定义」）；选一档时只写入该档涉及的项。
 */
@Composable
private fun previewSpeedChoice(): SettingsChoice {
    val options = listOf(
        SettingsChoiceOption(stringResource(R.string.settings_choice_preview_saver)),
        SettingsChoiceOption(stringResource(R.string.settings_choice_preview_balanced)),
        SettingsChoiceOption(stringResource(R.string.settings_choice_preview_fast)),
    )
    val parallelCount = Configs.channelPreviewParallelCount
    val lazyRender = Configs.uiLazyRender
    val selectedIndex = when {
        !lazyRender && parallelCount == 1 -> 1
        !lazyRender && parallelCount == 3 -> 2
        lazyRender && parallelCount == 1 &&
            Configs.uiLazyRenderParallelCount == 1 && Configs.uiLazyRenderInterval == 500L -> 0

        else -> -1
    }
    return SettingsChoice(
        options = options,
        selectedIndex = selectedIndex,
        valueLabel = options.getOrNull(selectedIndex)?.label ?: stringResource(R.string.settings_value_custom),
        onSelect = { index ->
            val count = if (index == 2) 3 else 1
            if (Configs.channelPreviewParallelCount != count) {
                Configs.channelPreviewParallelCount = count
                M3u8AnalysisUtil.updateParallelCount()
            }
            Configs.uiLazyRender = index == 0
            if (index == 0) {
                Configs.uiLazyRenderParallelCount = 1
                Configs.uiLazyRenderInterval = 500L
            }
        },
    )
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsChannelsScreenPreview() {
    MyTvTheme {
        SettingsChannelsScreen()
    }
}
