package com.github.mytv.android.ui.screen.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.github.mytv.android.R
import com.github.mytv.android.cast.Mdns
import com.github.mytv.android.sync.CloudSyncProvider
import com.github.mytv.android.ui.screen.settings.categories.label
import com.github.mytv.android.ui.screen.settings.components.SettingsChoice
import com.github.mytv.android.ui.screen.settings.components.SettingsFilePickerMode
import com.github.mytv.android.ui.screen.settings.components.SettingsPickerSpec
import com.github.mytv.android.ui.screen.settings.components.appLanguageChoice
import com.github.mytv.android.ui.screen.settings.components.appStartupScreenChoice
import com.github.mytv.android.ui.screen.settings.components.channelPreviewParallelCountChoice
import com.github.mytv.android.ui.screen.settings.components.cloudSyncProviderChoice
import com.github.mytv.android.ui.screen.settings.components.epgRefreshTimeThresholdChoice
import com.github.mytv.android.ui.screen.settings.components.iptvHybridModeChoice
import com.github.mytv.android.ui.screen.settings.components.iptvSourceCacheTimeChoice
import com.github.mytv.android.ui.screen.settings.components.githubMirrorChoice
import com.github.mytv.android.ui.screen.settings.components.networkRetryCountChoice
import com.github.mytv.android.ui.screen.settings.components.networkRetryIntervalChoice
import com.github.mytv.android.ui.screen.settings.components.pickerSpec
import com.github.mytv.android.ui.screen.settings.components.translationEngineChoice
import com.github.mytv.android.ui.screen.settings.components.translationPositionChoice
import com.github.mytv.android.ui.screen.settings.components.translationTargetLangChoice
import com.github.mytv.android.ui.screen.settings.components.uiDensityScaleRatioChoice
import com.github.mytv.android.ui.screen.settings.components.uiFontScaleRatioChoice
import com.github.mytv.android.ui.screen.settings.components.uiLazyRenderIntervalChoice
import com.github.mytv.android.ui.screen.settings.components.uiLazyRenderParallelCountChoice
import com.github.mytv.android.ui.screen.settings.components.uiScreenOrientationChoice
import com.github.mytv.android.ui.screen.settings.components.uiTimeShowModeChoice
import com.github.mytv.android.ui.screen.settings.components.updateChannelChoice
import com.github.mytv.android.ui.screen.settings.components.videoPlayerBufferTimeLabel
import com.github.mytv.android.ui.screen.settings.components.videoPlayerBufferTimePickerSpec
import com.github.mytv.android.ui.screen.settings.components.videoPlayerCoreChoice
import com.github.mytv.android.ui.screen.settings.components.videoPlayerDecoderConfigChoice
import com.github.mytv.android.ui.screen.settings.components.videoPlayerDisplayModeChoice
import com.github.mytv.android.ui.screen.settings.components.videoPlayerFrameRateFallbackChoice
import com.github.mytv.android.ui.screen.settings.components.videoPlayerLoadTimeoutChoice
import com.github.mytv.android.ui.screen.settings.components.videoPlayerRenderModeChoice
import com.github.mytv.android.ui.screen.settings.components.videoPlayerRtspTransportChoice
import com.github.mytv.android.ui.screen.settings.components.videoPlayerSeekToModeChoice
import com.github.mytv.android.ui.screen.settings.components.videoPlayerStallRetryChoice
import com.github.mytv.android.ui.screen.settings.components.videoPlayerVolumeBalanceChoice
import com.github.mytv.android.ui.screen.settings.components.webViewCoreChoice
import com.github.mytv.android.ui.screen.settings.components.webViewLayerAccelChoice
import com.github.mytv.android.ui.screen.settings.components.webViewLoadTimeoutChoice
import com.github.mytv.android.ui.screen.settings.components.webViewLoadingStyleChoice
import com.github.mytv.android.ui.screen.settings.components.webViewResolutionChoice
import com.github.mytv.android.ui.screen.settings.components.webViewUaPresetChoice
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.isPortraitLayout
import com.github.mytv.android.utlis.DeviceFileSelection
import com.github.promeg.pinyinhelper.Pinyin

/**
 * 设置搜索的一条结果。title / description 已本地化，value 为当前取值文本；
 * switch 行展示开关，[onToggle] 为空时选中会进入所属分类（有副作用、不能就地切换的开关）。
 * [picker] 不为空时（单选设置）选中就地打开选择面板，与设置页同一个面板，选完取值随配置刷新。
 */
data class SettingsSearchEntry(
    val category: SettingsCategories,
    val title: String,
    val description: String? = null,
    val value: String? = null,
    val isSwitch: Boolean = false,
    val switchOn: Boolean = false,
    val onToggle: (() -> Unit)? = null,
    val subCategory: SettingsSubCategories? = null,
    val picker: SettingsPickerSpec? = null,
    val filePickerMode: SettingsFilePickerMode? = null,
    val onFilePicked: ((DeviceFileSelection) -> Unit)? = null,
)

/**
 * 单选设置的搜索条目：取值文字与选择面板都来自设置页用的同一个 [choice]；
 * [purpose] 是面板标题下的说明，与设置页该行的说明一致（页面行没有说明时为空）。
 */
private fun choiceEntry(
    category: SettingsCategories,
    title: String,
    choice: SettingsChoice,
    description: String? = null,
    purpose: String? = description,
) = SettingsSearchEntry(
    category = category,
    title = title,
    description = description,
    value = choice.valueLabel,
    picker = choice.pickerSpec(title, purpose),
)

/** 预计算名称与拼音首字母，查询时只做包含匹配；与会话内搜索（ChannelSearchIndex）同一套规则。 */
class SettingsSearchIndex(
    entries: List<SettingsSearchEntry>,
    categoryNames: Map<SettingsCategories, String>,
) {
    private class Entry(
        val source: SettingsSearchEntry,
        val title: String,
        val description: String,
        val category: String,
        val initials: String,
    )

    private val entries: List<Entry> = entries.map { entry ->
        val categoryName = categoryNames[entry.category].orEmpty()
        Entry(
            source = entry,
            title = entry.title.lowercase(),
            description = entry.description?.lowercase().orEmpty(),
            category = categoryName.lowercase(),
            initials = pinyinInitials(entry.title) + " " + pinyinInitials(categoryName),
        )
    }

    fun search(keyword: String): List<SettingsSearchEntry> {
        val query = keyword.trim().lowercase()
        if (query.isEmpty()) return emptyList()
        val searchNames = query.any { it.code > 127 }
        return entries.filter {
            if (searchNames) {
                it.title.contains(query) || it.description.contains(query) || it.category.contains(query)
            } else {
                it.initials.contains(query) ||
                    it.title.contains(query) ||
                    it.description.contains(query) ||
                    it.category.contains(query)
            }
        }.map { it.source }
            .sortedBy { settingsCategoryOrder[it.category] ?: Int.MAX_VALUE }
    }
}

private val settingsCategoryOrder: Map<SettingsCategories, Int> =
    SettingsCategories.entries.withIndex().associate { (index, category) -> category to index }

private fun pinyinInitials(text: String): String =
    Pinyin.toPinyin(text, ",").split(",")
        .joinToString("") { token -> token.firstOrNull()?.lowercase() ?: "" }

/**
 * 构建全部可搜索设置（只含分类页顶层的行）。依赖其他开关的行、只对经典选台界面生效的行在页面上常驻显示，
 * 这里也不过滤；仍按条件出现的行（非电视设备才有的屏幕方向、当前云同步服务商的字段、
 * 「遥控与手势」里按设备与横竖屏显示的按键 / 手势行）与页面同样过滤。
 * [onCheckUpdate] 给「更新渠道」的选择面板用（选完按新渠道检查更新）。
 */
@Composable
fun rememberSettingsSearchEntries(
    settingsViewModel: SettingsViewModel = settingsVM,
    onCheckUpdate: () -> Unit = {},
): List<SettingsSearchEntry> {
    val list = ArrayList<SettingsSearchEntry>(96)

    // 通用
    list += choiceEntry(
        category = SettingsCategories.LOOK,
        title = stringResource(R.string.ui_settings_language),
        choice = appLanguageChoice(),
        description = stringResource(R.string.ui_settings_language_desc),
        purpose = null,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.APP,
        title = stringResource(R.string.ui_channel_view_boot_start),
        description = stringResource(R.string.ui_channel_view_boot_start_support),
        isSwitch = true,
        switchOn = Configs.appBootLaunch,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.APP,
        title = stringResource(R.string.ui_channel_view_boot_silent_service),
        description = stringResource(R.string.ui_channel_view_boot_silent_service_support),
        isSwitch = true,
        switchOn = Configs.appBootSilentService,
    )
    list += choiceEntry(
        category = SettingsCategories.LOOK,
        title = stringResource(R.string.ui_app_startup_page),
        choice = appStartupScreenChoice(),
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.PLAYER,
        title = stringResource(R.string.ui_channel_view_picture_in_picture),
        isSwitch = true,
        switchOn = Configs.appPipEnable,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.PLAYER,
        title = stringResource(R.string.ui_app_background_play),
        description = stringResource(R.string.ui_app_background_play_desc),
        isSwitch = true,
        switchOn = Configs.appBackgroundPlayEnable,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.CAST,
        title = stringResource(R.string.settings_app_cast_receiver),
        description = stringResource(R.string.settings_app_cast_receiver_desc),
        isSwitch = true,
        switchOn = Configs.castReceiverEnabled,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.CAST,
        title = stringResource(R.string.settings_cast_panel_link),
        description = stringResource(R.string.settings_cast_panel_link_desc),
        value = Mdns.deviceDisplayName(),
        subCategory = SettingsSubCategories.CAST_PANEL,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.APP,
        title = stringResource(R.string.ui_app_cache_path_external),
        description = stringResource(R.string.ui_app_cache_path_external_desc),
        isSwitch = true,
        switchOn = Configs.cachePathExternal,
        onToggle = { Configs.cachePathExternal = !Configs.cachePathExternal },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.APP,
        title = stringResource(R.string.ui_channel_view_clear_cache),
        description = stringResource(R.string.settings_app_clear_cache_desc),
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.APP,
        title = stringResource(R.string.settings_cache_title),
        description = stringResource(R.string.settings_cache_summary),
        subCategory = SettingsSubCategories.CACHE_MANAGEMENT,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.SYNC,
        title = stringResource(R.string.ui_backup_manager),
        description = stringResource(R.string.ui_backup_manager_desc),
        subCategory = SettingsSubCategories.APP_BACKUP,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.APP,
        title = stringResource(R.string.ui_channel_view_restore_initialization),
        description = stringResource(R.string.settings_app_restore_desc),
    )

    // 订阅源
    list += SettingsSearchEntry(
        category = SettingsCategories.SOURCE,
        title = stringResource(R.string.ui_custom_subscription_source),
        value = settingsViewModel.iptvSourceCurrent.name,
        subCategory = SettingsSubCategories.IPTV_SOURCE,
    )
    list += choiceEntry(
        category = SettingsCategories.SOURCE,
        title = stringResource(R.string.ui_subscription_source_cache_time),
        choice = iptvSourceCacheTimeChoice(),
        purpose = stringResource(R.string.settings_source_cache_time_desc),
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.SOURCE,
        title = stringResource(R.string.ui_channel_group_manage),
        subCategory = SettingsSubCategories.CHANNEL_GROUP_VISIBILITY,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.SOURCE,
        title = stringResource(R.string.ui_channel_hidden_list),
        description = stringResource(R.string.ui_channel_hidden_list_desc),
        value = if (Configs.iptvChannelHiddenList.isEmpty()) {
            stringResource(R.string.ui_channel_hidden_list_empty)
        } else {
            stringResource(R.string.ui_channel_group_count, Configs.iptvChannelHiddenList.size)
        },
        subCategory = SettingsSubCategories.CHANNEL_HIDDEN_LIST,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.SOURCE,
        title = stringResource(R.string.ui_support_encrypted_channel_groups),
        description = stringResource(R.string.ui_support_encrypted_channel_groups_desc),
        isSwitch = true,
        switchOn = Configs.iptvChannelGroupEncrypted,
        onToggle = { Configs.iptvChannelGroupEncrypted = !Configs.iptvChannelGroupEncrypted },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.SOURCE,
        title = stringResource(R.string.ui_settings_iptv_channel_group_config),
        description = stringResource(R.string.ui_settings_iptv_channel_group_config_desc),
        isSwitch = true,
        switchOn = Configs.iptvChannelGroupConfigEnable,
        onToggle = { Configs.iptvChannelGroupConfigEnable = !Configs.iptvChannelGroupConfigEnable },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.SOURCE,
        title = stringResource(R.string.ui_channel_alias),
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.SOURCE,
        title = stringResource(R.string.ui_similar_channel_merge),
        description = stringResource(R.string.ui_similar_channel_merge_desc),
        isSwitch = true,
        switchOn = Configs.iptvSimilarChannelMerge,
        onToggle = { Configs.iptvSimilarChannelMerge = !Configs.iptvSimilarChannelMerge },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.SOURCE,
        title = stringResource(R.string.ui_channel_logo_provider),
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.SOURCE,
        title = stringResource(R.string.ui_channel_logo_override),
        description = stringResource(R.string.ui_channel_logo_override_desc),
        isSwitch = true,
        switchOn = Configs.iptvChannelLogoOverride,
        onToggle = { Configs.iptvChannelLogoOverride = !Configs.iptvChannelLogoOverride },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.SOURCE,
        title = stringResource(R.string.ui_iptv_pltv_to_tvod),
        description = stringResource(R.string.ui_iptv_pltv_to_tvod_desc),
        isSwitch = true,
        switchOn = Configs.iptvPLTVToTVOD,
        onToggle = { Configs.iptvPLTVToTVOD = !Configs.iptvPLTVToTVOD },
    )
    list += choiceEntry(
        category = SettingsCategories.SOURCE,
        title = stringResource(R.string.ui_auto_add_web_source),
        choice = iptvHybridModeChoice(),
        description = stringResource(R.string.ui_auto_add_web_source_desc),
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.SOURCE,
        title = stringResource(R.string.ui_iptv_hybrid_yangshipin_cookie),
        description = stringResource(R.string.ui_iptv_hybrid_yangshipin_cookie_desc),
    )

    // 节目单
    list += SettingsSearchEntry(
        category = SettingsCategories.SOURCE,
        title = stringResource(R.string.ui_epg_enable),
        description = stringResource(R.string.ui_epg_enable_desc),
        isSwitch = true,
        switchOn = Configs.epgEnable,
        onToggle = { Configs.epgEnable = !Configs.epgEnable },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.SOURCE,
        title = stringResource(R.string.ui_epg_source_follow_iptv),
        description = stringResource(R.string.ui_epg_source_follow_iptv_desc),
        isSwitch = true,
        switchOn = Configs.epgSourceFollowIptv,
        onToggle = { Configs.epgSourceFollowIptv = !Configs.epgSourceFollowIptv },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.SOURCE,
        title = stringResource(R.string.ui_epg_source_load_all),
        description = stringResource(R.string.ui_epg_source_load_all_desc),
        isSwitch = true,
        switchOn = Configs.epgSourceLoadAll,
        onToggle = { Configs.epgSourceLoadAll = !Configs.epgSourceLoadAll },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.CHANNELS,
        title = stringResource(R.string.ui_epg_always_show_in_classic_channel_screen),
        description = stringResource(R.string.ui_epg_always_show_in_classic_channel_screen_desc),
        isSwitch = true,
        switchOn = Configs.alwaysShowEPGInClassicChannelScreen,
        onToggle = {
            Configs.alwaysShowEPGInClassicChannelScreen = !Configs.alwaysShowEPGInClassicChannelScreen
        },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.SOURCE,
        title = stringResource(R.string.ui_epg_source_custom),
        value = settingsViewModel.epgSourceCurrent.name,
        subCategory = SettingsSubCategories.EPG_SOURCE,
    )
    val epgThreshold = Configs.epgRefreshTimeThreshold
    list += choiceEntry(
        category = SettingsCategories.SOURCE,
        title = stringResource(R.string.ui_epg_refresh_time_threshold),
        choice = epgRefreshTimeThresholdChoice(),
        description = if (epgThreshold < 0) {
            stringResource(R.string.ui_epg_refresh_time_on_startup_threshold_desc)
        } else {
            stringResource(R.string.ui_epg_refresh_time_threshold_desc, epgThreshold)
        },
        purpose = stringResource(R.string.settings_source_epg_refresh_desc),
    )

    // 界面
    list += SettingsSearchEntry(
        category = SettingsCategories.CHANNELS,
        title = stringResource(R.string.ui_show_epg_programme_progress),
        description = stringResource(R.string.ui_show_epg_programme_progress_desc),
        isSwitch = true,
        switchOn = Configs.uiShowEpgProgrammeProgress,
        onToggle = { Configs.uiShowEpgProgrammeProgress = !Configs.uiShowEpgProgrammeProgress },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.CHANNELS,
        title = stringResource(R.string.ui_show_epg_programme_permanent_progress),
        description = stringResource(R.string.ui_show_epg_programme_permanent_progress_desc),
        isSwitch = true,
        switchOn = Configs.uiShowEpgProgrammePermanentProgress,
        onToggle = {
            Configs.uiShowEpgProgrammePermanentProgress = !Configs.uiShowEpgProgrammePermanentProgress
        },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.CHANNELS,
        title = stringResource(R.string.ui_show_channel_logo),
        isSwitch = true,
        switchOn = Configs.uiShowChannelLogo,
        onToggle = { Configs.uiShowChannelLogo = !Configs.uiShowChannelLogo },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.CHANNELS,
        title = stringResource(R.string.ui_show_replay_badge),
        description = stringResource(R.string.ui_show_replay_badge_desc),
        isSwitch = true,
        switchOn = Configs.uiShowReplayBadge,
        onToggle = { Configs.uiShowReplayBadge = !Configs.uiShowReplayBadge },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.CHANNELS,
        title = stringResource(R.string.ui_show_channel_preview),
        isSwitch = true,
        switchOn = Configs.uiShowChannelPreview,
        onToggle = { Configs.uiShowChannelPreview = !Configs.uiShowChannelPreview },
    )
    list += choiceEntry(
        category = SettingsCategories.CHANNELS,
        title = stringResource(R.string.ui_channel_preview_parallel_count),
        choice = channelPreviewParallelCountChoice(),
        description = stringResource(R.string.ui_channel_preview_parallel_count_desc),
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.CHANNELS,
        title = stringResource(R.string.ui_list_animation),
        description = stringResource(R.string.ui_list_animation_desc),
        isSwitch = true,
        switchOn = Configs.uiListAnimation,
        onToggle = { Configs.uiListAnimation = !Configs.uiListAnimation },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.CHANNELS,
        title = stringResource(R.string.ui_lazy_render),
        description = stringResource(R.string.ui_lazy_render_desc),
        isSwitch = true,
        switchOn = Configs.uiLazyRender,
        onToggle = { Configs.uiLazyRender = !Configs.uiLazyRender },
    )
    list += choiceEntry(
        category = SettingsCategories.CHANNELS,
        title = stringResource(R.string.ui_lazy_render_parallel_count),
        choice = uiLazyRenderParallelCountChoice(),
        description = stringResource(R.string.ui_lazy_render_parallel_count_desc),
    )
    list += choiceEntry(
        category = SettingsCategories.CHANNELS,
        title = stringResource(R.string.ui_lazy_render_interval),
        choice = uiLazyRenderIntervalChoice(),
        description = stringResource(R.string.ui_lazy_render_interval_desc),
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.CHANNELS,
        title = stringResource(R.string.settings_channels_panel_style),
        description = stringResource(R.string.settings_channels_panel_style_desc),
        value = if (Configs.uiUseClassicPanelScreen) {
            stringResource(R.string.settings_choice_panel_classic)
        } else {
            stringResource(R.string.settings_choice_panel_new)
        },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.CHANNELS,
        title = stringResource(R.string.settings_epg_guide_style),
        description = stringResource(R.string.settings_epg_guide_style_desc),
        value = if (Configs.uiEpgGuideVideoBackground) {
            stringResource(R.string.settings_choice_epg_guide_background)
        } else {
            stringResource(R.string.settings_choice_epg_guide_window)
        },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.CHANNELS,
        title = stringResource(R.string.ui_classic_show_source_list),
        description = stringResource(R.string.ui_classic_show_source_list_desc),
        isSwitch = true,
        switchOn = Configs.uiClassicShowSourceList,
        onToggle = { Configs.uiClassicShowSourceList = !Configs.uiClassicShowSourceList },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.CHANNELS,
        title = stringResource(R.string.ui_classic_show_channel_info),
        description = stringResource(R.string.ui_classic_show_channel_info_desc),
        isSwitch = true,
        switchOn = Configs.uiClassicShowChannelInfo,
        onToggle = { Configs.uiClassicShowChannelInfo = !Configs.uiClassicShowChannelInfo },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.CHANNELS,
        title = stringResource(R.string.ui_classic_show_channel_no),
        description = stringResource(R.string.ui_classic_show_channel_no_desc),
        isSwitch = true,
        switchOn = Configs.uiClassicShowChannelNo,
        onToggle = { Configs.uiClassicShowChannelNo = !Configs.uiClassicShowChannelNo },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.CHANNELS,
        title = stringResource(R.string.ui_classic_show_all_channels),
        description = stringResource(R.string.ui_classic_show_all_channels_desc),
        isSwitch = true,
        switchOn = Configs.uiClassicShowAllChannels,
        onToggle = { Configs.uiClassicShowAllChannels = !Configs.uiClassicShowAllChannels },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.CHANNELS,
        title = stringResource(R.string.ui_channel_change_show_info_panel),
        description = stringResource(R.string.ui_channel_change_show_info_panel_desc),
        isSwitch = true,
        switchOn = Configs.iptvChannelChangeShowInfoPanel,
        onToggle = { Configs.iptvChannelChangeShowInfoPanel = !Configs.iptvChannelChangeShowInfoPanel },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.PLAYER,
        title = stringResource(R.string.ui_channel_change_black_screen),
        description = stringResource(R.string.ui_channel_change_black_screen_desc),
        isSwitch = true,
        switchOn = Configs.iptvChannelChangeBlackScreen,
        onToggle = { Configs.iptvChannelChangeBlackScreen = !Configs.iptvChannelChangeBlackScreen },
    )
    list += choiceEntry(
        category = SettingsCategories.LOOK,
        title = stringResource(R.string.ui_time_show_mode),
        choice = uiTimeShowModeChoice(),
        description = stringResource(R.string.settings_look_time_desc),
    )
    val context = LocalContext.current
    val isTvDevice = remember(context) {
        com.github.mytv.android.ui.utils.OrientationPolicy.isTvDevice(context)
    }
    if (!isTvDevice) {
        list += choiceEntry(
            category = SettingsCategories.LOOK,
            title = stringResource(R.string.ui_screen_orientation),
            choice = uiScreenOrientationChoice(),
            description = stringResource(R.string.ui_screen_orientation_desc),
        )
    }
    list += choiceEntry(
        category = SettingsCategories.LOOK,
        title = stringResource(R.string.ui_density_scale_ratio),
        choice = uiDensityScaleRatioChoice(),
        description = stringResource(R.string.settings_look_density_desc),
    )
    list += choiceEntry(
        category = SettingsCategories.LOOK,
        title = stringResource(R.string.ui_font_scale_ratio),
        choice = uiFontScaleRatioChoice(),
        description = stringResource(R.string.settings_look_font_desc),
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.ENHANCE,
        title = stringResource(R.string.ui_video_player_subtitle_settings),
        description = stringResource(R.string.ui_video_player_subtitle_settings_desc),
        subCategory = SettingsSubCategories.UI_VIDEO_PLAYER_SUBTITLE,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.DEBUG,
        title = stringResource(R.string.ui_focus_optimize),
        description = stringResource(R.string.ui_focus_optimize_desc),
        isSwitch = true,
        switchOn = Configs.uiFocusOptimize,
        onToggle = { Configs.uiFocusOptimize = !Configs.uiFocusOptimize },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.CHANNELS,
        title = stringResource(R.string.iptv_channel_favorite_enable),
        description = stringResource(R.string.iptv_channel_favorite_enable_desc),
        isSwitch = true,
        switchOn = Configs.iptvChannelFavoriteEnable,
        onToggle = { Configs.iptvChannelFavoriteEnable = !Configs.iptvChannelFavoriteEnable },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.CHANNELS,
        title = stringResource(R.string.iptv_channel_recent_enable),
        description = stringResource(R.string.iptv_channel_recent_enable_desc),
        isSwitch = true,
        switchOn = Configs.iptvChannelHistoryEnable,
        onToggle = { Configs.iptvChannelHistoryEnable = !Configs.iptvChannelHistoryEnable },
    )

    // 主题
    list += SettingsSearchEntry(
        category = SettingsCategories.LOOK,
        title = stringResource(R.string.app_theme_mode),
        value = stringResource(
            when (Configs.themeMode) {
                0 -> R.string.app_theme_light
                1 -> R.string.app_theme_dark
                else -> R.string.app_theme_system
            }
        ),
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.LOOK,
        title = stringResource(R.string.app_theme_color),
        description = stringResource(R.string.app_theme_color_desc),
        value = stringResource(
            when (Configs.themeColorProvider) {
                0 -> R.string.app_theme_color_follow_system
                1 -> R.string.app_theme_color_follow_app_background
                else -> R.string.app_theme_color_pure
            }
        ),
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.LOOK,
        title = stringResource(R.string.ui_theme_custom),
        description = stringResource(R.string.ui_theme_custom_desc),
        value = settingsViewModel.themeAppCurrent?.name,
        subCategory = SettingsSubCategories.THEME,
    )

    // 控制
    list += SettingsSearchEntry(
        category = SettingsCategories.CONTROL,
        title = stringResource(R.string.ui_channel_list_loop),
        description = stringResource(R.string.ui_channel_list_loop_desc),
        isSwitch = true,
        switchOn = Configs.iptvChannelChangeListLoop,
        onToggle = { Configs.iptvChannelChangeListLoop = !Configs.iptvChannelChangeListLoop },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.CONTROL,
        title = stringResource(R.string.ui_channel_change_cross_group),
        description = stringResource(R.string.ui_channel_change_cross_group_desc),
        isSwitch = true,
        switchOn = Configs.iptvChannelChangeCrossGroup,
        onToggle = { Configs.iptvChannelChangeCrossGroup = !Configs.iptvChannelChangeCrossGroup },
    )
    val isPortrait = isPortraitLayout()
    val controlRows = ArrayList<Pair<String, String>>()
    if (isTvDevice || !isPortrait) {
        controlRows += stringResource(R.string.ui_control_up) to Configs.keyDownEventUp.label
        controlRows += stringResource(R.string.ui_control_down) to Configs.keyDownEventDown.label
        controlRows += stringResource(R.string.ui_control_left) to Configs.keyDownEventLeft.label
        controlRows += stringResource(R.string.ui_control_right) to Configs.keyDownEventRight.label
        controlRows += stringResource(R.string.ui_control_select) to Configs.keyDownEventSelect.label
        controlRows += stringResource(R.string.ui_control_long_select) to Configs.keyDownEventLongSelect.label
        controlRows += stringResource(R.string.ui_control_long_up) to Configs.keyDownEventLongUp.label
        controlRows += stringResource(R.string.ui_control_long_down) to Configs.keyDownEventLongDown.label
        controlRows += stringResource(R.string.ui_control_long_left) to Configs.keyDownEventLongLeft.label
        controlRows += stringResource(R.string.ui_control_long_right) to Configs.keyDownEventLongRight.label
    }
    if (!isTvDevice) {
        controlRows += stringResource(R.string.ui_gesture_zone_left_up) to Configs.gestureZoneLeftUp.label
        controlRows += stringResource(R.string.ui_gesture_zone_left_down) to Configs.gestureZoneLeftDown.label
        controlRows += stringResource(R.string.ui_gesture_zone_middle_up) to Configs.gestureZoneMiddleUp.label
        controlRows += stringResource(R.string.ui_gesture_zone_middle_down) to Configs.gestureZoneMiddleDown.label
        controlRows += stringResource(R.string.ui_gesture_zone_right_up) to Configs.gestureZoneRightUp.label
        controlRows += stringResource(R.string.ui_gesture_zone_right_down) to Configs.gestureZoneRightDown.label
        controlRows += stringResource(R.string.settings_control_swipe_left) to Configs.keyDownEventLeft.label
        controlRows += stringResource(R.string.settings_control_swipe_right) to Configs.keyDownEventRight.label
        controlRows += stringResource(R.string.settings_control_tap) to Configs.keyDownEventSelect.label
        controlRows += stringResource(R.string.settings_control_long_press) to Configs.keyDownEventLongSelect.label
    }
    controlRows.forEach { (title, value) ->
        list += SettingsSearchEntry(
            category = SettingsCategories.CONTROL,
            title = title,
            value = value,
        )
    }

    // 播放器
    list += choiceEntry(
        category = SettingsCategories.PLAYER,
        title = stringResource(R.string.ui_player_view_render_mode),
        choice = videoPlayerRenderModeChoice(),
        purpose = stringResource(R.string.settings_player_render_mode_desc),
    )
    list += choiceEntry(
        category = SettingsCategories.PLAYER,
        title = stringResource(R.string.ui_player_view_player_config),
        choice = videoPlayerDecoderConfigChoice(),
        purpose = stringResource(R.string.settings_player_decoder_config_desc),
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.PLAYER,
        title = stringResource(R.string.ui_player_view_decoder_regex),
        description = stringResource(R.string.ui_player_view_decoder_regex_desc),
        value = stringResource(
            R.string.ui_player_view_proxy_rules_count,
            settingsViewModel.videoPlayerDecoderConfigRegexList.list.size,
        ),
        subCategory = SettingsSubCategories.VIDEO_PLAYER_DECODER_REGEX,
    )
    list += choiceEntry(
        category = SettingsCategories.PLAYER,
        title = stringResource(R.string.ui_player_view_player_core),
        choice = videoPlayerCoreChoice(),
        purpose = stringResource(R.string.settings_player_core_desc),
    )
    list += choiceEntry(
        category = SettingsCategories.PLAYER,
        title = stringResource(R.string.ui_player_view_volume_normalization),
        choice = videoPlayerVolumeBalanceChoice(settingsViewModel),
        description = stringResource(R.string.ui_player_view_volume_normalization_desc),
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.PLAYER,
        title = stringResource(R.string.settings_player_volume),
        description = stringResource(R.string.settings_player_volume_desc),
        value = stringResource(R.string.settings_value_percent, Configs.videoPlayerVolume),
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.ENHANCE,
        title = stringResource(R.string.ui_player_view_real_time_asr),
        description = stringResource(R.string.ui_player_view_real_time_asr_desc),
        value = if (Configs.videoPlayerRealTimeASR) {
            stringResource(R.string.ui_player_view_asr_status_on)
        } else {
            stringResource(R.string.ui_player_view_asr_status_off)
        },
        subCategory = SettingsSubCategories.VIDEO_PLAYER_ASR,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.ENHANCE,
        title = stringResource(R.string.ui_player_view_asr_translation),
        description = stringResource(R.string.ui_player_view_asr_translation_desc),
        value = Configs.videoPlayerASRTranslationEngine.ifBlank {
            stringResource(R.string.ui_player_view_asr_translation_not_configured)
        },
        subCategory = SettingsSubCategories.VIDEO_PLAYER_TRANSLATION,
    )
    list += choiceEntry(
        category = SettingsCategories.ENHANCE,
        title = stringResource(R.string.ui_player_view_asr_translation_engine),
        choice = translationEngineChoice(),
    )
    list += choiceEntry(
        category = SettingsCategories.ENHANCE,
        title = stringResource(R.string.ui_player_view_asr_translation_target_lang),
        choice = translationTargetLangChoice(),
        description = stringResource(R.string.ui_player_view_asr_translation_target_lang_desc),
    )
    list += choiceEntry(
        category = SettingsCategories.ENHANCE,
        title = stringResource(R.string.ui_player_view_asr_translation_position),
        choice = translationPositionChoice(),
        description = stringResource(R.string.ui_player_view_asr_translation_position_desc),
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.PLAYER,
        title = stringResource(R.string.ui_player_view_force_soft_decode),
        description = stringResource(R.string.ui_player_view_force_soft_decode_desc),
        isSwitch = true,
        switchOn = Configs.globalVideoPlayerForceSoftDecode,
        onToggle = { Configs.globalVideoPlayerForceSoftDecode = !Configs.globalVideoPlayerForceSoftDecode },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.PLAYER,
        title = stringResource(R.string.ui_player_view_media3_soft_decode_audio_only),
        description = stringResource(R.string.ui_player_view_media3_soft_decode_audio_only_desc),
        isSwitch = true,
        switchOn = Configs.globalVideoPlayerMedia3SoftDecodeAudioOnly,
        onToggle = {
            Configs.globalVideoPlayerMedia3SoftDecodeAudioOnly = !Configs.globalVideoPlayerMedia3SoftDecodeAudioOnly
        },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.PLAYER,
        title = stringResource(R.string.ui_player_view_media3_tunneled),
        description = stringResource(R.string.ui_player_view_media3_tunneled_desc),
        isSwitch = true,
        switchOn = Configs.videoPlayerMedia3Tunneled,
        onToggle = { Configs.videoPlayerMedia3Tunneled = !Configs.videoPlayerMedia3Tunneled },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.PLAYER,
        title = stringResource(R.string.ui_player_view_surface_recreate_compat),
        description = stringResource(R.string.ui_player_view_surface_recreate_compat_desc),
        isSwitch = true,
        switchOn = Configs.videoPlayerSurfaceRecreateCompat,
        onToggle = {
            Configs.videoPlayerSurfaceRecreateCompat = !Configs.videoPlayerSurfaceRecreateCompat
        },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.PLAYER,
        title = stringResource(R.string.ui_player_view_aac_prefer),
        description = stringResource(R.string.ui_player_view_aac_prefer_desc),
        isSwitch = true,
        switchOn = Configs.videoPlayerAacPrefer,
        onToggle = { Configs.videoPlayerAacPrefer = !Configs.videoPlayerAacPrefer },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.PLAYER,
        title = stringResource(R.string.ui_player_view_audio_screensaver),
        description = stringResource(R.string.ui_player_view_audio_screensaver_desc),
        isSwitch = true,
        switchOn = Configs.videoPlayerAudioScreensaver,
        onToggle = { Configs.videoPlayerAudioScreensaver = !Configs.videoPlayerAudioScreensaver },
    )
    val enhancementValue = "${stringResource(Configs.globalVideoPlayerSuperResolutionMode.labelResId)} / " +
        stringResource(Configs.globalVideoPlayerFrameInterpolationMode.labelResId) +
        if (Configs.globalVideoPlayerInterpolationTargetFps == Configs.VideoPlayerInterpolationTargetFps.AUTO) {
            ""
        } else {
            " · ${stringResource(Configs.globalVideoPlayerInterpolationTargetFps.labelResId)}"
        }
    list += SettingsSearchEntry(
        category = SettingsCategories.ENHANCE,
        title = stringResource(R.string.ui_player_view_video_enhancement),
        description = stringResource(R.string.ui_player_view_video_enhancement_desc),
        value = enhancementValue,
        subCategory = SettingsSubCategories.VIDEO_PLAYER_ENHANCEMENT,
    )
    val mpvFilterValue = when (Configs.videoPlayerMpvFilterPreset) {
        Configs.MpvFilterPreset.OFF -> stringResource(R.string.settings_mpv_filter_preset_off)
        Configs.MpvFilterPreset.SHARPEN -> stringResource(R.string.settings_mpv_filter_preset_sharpen)
        Configs.MpvFilterPreset.DENOISE -> stringResource(R.string.settings_mpv_filter_preset_denoise)
        Configs.MpvFilterPreset.COLOR -> stringResource(R.string.settings_mpv_filter_preset_color)
        Configs.MpvFilterPreset.DEINTERLACE -> stringResource(R.string.settings_mpv_filter_preset_deinterlace)
        Configs.MpvFilterPreset.CUSTOM -> stringResource(R.string.settings_mpv_filter_preset_custom)
    }
    list += SettingsSearchEntry(
        category = SettingsCategories.ENHANCE,
        title = stringResource(R.string.ui_player_view_mpv_filter),
        description = stringResource(R.string.settings_mpv_filter_desc),
        value = mpvFilterValue,
        subCategory = SettingsSubCategories.VIDEO_PLAYER_FILTER,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.PLAYER,
        title = stringResource(R.string.ui_player_view_stop_previous_media_item),
        isSwitch = true,
        switchOn = Configs.videoPlayerStopPreviousMediaItem,
        onToggle = { Configs.videoPlayerStopPreviousMediaItem = !Configs.videoPlayerStopPreviousMediaItem },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.PLAYER,
        title = stringResource(R.string.ui_player_view_fit_frame_rate),
        description = stringResource(R.string.ui_player_view_fit_frame_rate_desc),
        isSwitch = true,
        switchOn = Configs.videoPlayerFitFrameRate,
        onToggle = { Configs.videoPlayerFitFrameRate = !Configs.videoPlayerFitFrameRate },
    )
    list += choiceEntry(
        category = SettingsCategories.PLAYER,
        title = stringResource(R.string.ui_player_view_frame_rate_fallback),
        choice = videoPlayerFrameRateFallbackChoice(),
        description = stringResource(R.string.ui_player_view_frame_rate_fallback_desc),
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.PLAYER,
        title = stringResource(R.string.video_player_support_better_detection),
        description = stringResource(R.string.video_player_support_better_detection_desc),
        isSwitch = true,
        switchOn = Configs.videoPlayerApplyBetterDetection,
        onToggle = { Configs.videoPlayerApplyBetterDetection = !Configs.videoPlayerApplyBetterDetection },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.PLAYER,
        title = stringResource(R.string.ui_player_view_extract_header_from_link),
        description = stringResource(R.string.ui_player_view_extract_header_from_link_desc),
        isSwitch = true,
        switchOn = Configs.videoPlayerExtractHeaderFromLink,
        onToggle = { Configs.videoPlayerExtractHeaderFromLink = !Configs.videoPlayerExtractHeaderFromLink },
    )
    list += choiceEntry(
        category = SettingsCategories.PLAYER,
        title = stringResource(R.string.ui_player_view_display_mode),
        choice = videoPlayerDisplayModeChoice(),
        purpose = stringResource(R.string.settings_player_display_mode_desc),
    )
    list += choiceEntry(
        category = SettingsCategories.PLAYER,
        title = stringResource(R.string.ui_player_view_seekto_mode),
        choice = videoPlayerSeekToModeChoice(),
        purpose = stringResource(R.string.settings_player_seek_desc),
    )
    list += choiceEntry(
        category = SettingsCategories.PLAYER,
        title = stringResource(R.string.ui_player_view_load_timeout),
        choice = videoPlayerLoadTimeoutChoice(),
        description = stringResource(R.string.ui_player_view_load_timeout_desc),
    )
    // 起播前缓冲：与设置页同一个自定义面板（预设 + 滑块）
    list += SettingsSearchEntry(
        category = SettingsCategories.PLAYER,
        title = stringResource(R.string.ui_player_view_buffer_time),
        description = stringResource(R.string.ui_player_view_buffer_time_desc),
        value = videoPlayerBufferTimeLabel(),
        picker = videoPlayerBufferTimePickerSpec(),
    )
    list += choiceEntry(
        category = SettingsCategories.PLAYER,
        title = stringResource(R.string.ui_player_view_stall_retry),
        choice = videoPlayerStallRetryChoice(),
        description = stringResource(R.string.ui_player_view_stall_retry_desc),
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.PLAYER,
        title = stringResource(R.string.ui_player_view_epg_timeline),
        description = stringResource(R.string.ui_player_view_epg_timeline_desc),
        isSwitch = true,
        switchOn = Configs.videoPlayerEpgTimeline,
        onToggle = { Configs.videoPlayerEpgTimeline = !Configs.videoPlayerEpgTimeline },
    )
    list += choiceEntry(
        category = SettingsCategories.PLAYER,
        title = stringResource(R.string.ui_player_view_rtsp_transport),
        choice = videoPlayerRtspTransportChoice(),
        purpose = stringResource(R.string.settings_player_rtsp_desc),
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.NETWORK,
        title = stringResource(R.string.ui_player_view_user_agent),
        description = stringResource(R.string.settings_network_ua_desc),
        value = Configs.videoPlayerUserAgent,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.NETWORK,
        title = stringResource(R.string.ui_player_view_custom_headers),
        description = stringResource(R.string.settings_network_headers_desc),
        value = Configs.videoPlayerHeaders,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.NETWORK,
        title = stringResource(R.string.ui_player_view_dns),
        description = stringResource(R.string.ui_player_view_dns_desc),
        value = Configs.videoPlayerDns,
    )
    list += choiceEntry(
        category = SettingsCategories.NETWORK,
        title = stringResource(R.string.settings_network_github_mirror),
        choice = githubMirrorChoice(),
        description = stringResource(R.string.settings_network_github_mirror_desc),
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.NETWORK,
        title = stringResource(R.string.ui_player_view_proxy),
        description = stringResource(R.string.settings_network_proxy_desc),
        value = Configs.videoPlayerProxy,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.NETWORK,
        title = stringResource(R.string.settings_network_proxy_rules),
        description = stringResource(R.string.settings_network_proxy_rules_desc),
        value = String.format(
            stringResource(R.string.ui_player_view_proxy_rules_count),
            settingsViewModel.videoPlayerProxyRuleList.list.size,
        ),
        subCategory = SettingsSubCategories.VIDEO_PLAYER_PROXY_RULES,
    )

    // 网页播放器
    list += choiceEntry(
        category = SettingsCategories.PLAYER,
        title = stringResource(R.string.ui_player_view_webview_core),
        choice = webViewCoreChoice(),
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.PLAYER,
        title = stringResource(R.string.ui_replace_system_webview),
        description = stringResource(R.string.ui_replace_system_webview_desc),
        isSwitch = true,
        switchOn = Configs.replaceSystemWebView,
        onToggle = { Configs.replaceSystemWebView = !Configs.replaceSystemWebView },
    )
    list += choiceEntry(
        category = SettingsCategories.PLAYER,
        title = stringResource(R.string.ui_webview_load_timeout),
        choice = webViewLoadTimeoutChoice(),
        description = stringResource(R.string.ui_webview_load_timeout_desc),
    )
    list += choiceEntry(
        category = SettingsCategories.PLAYER,
        title = stringResource(R.string.ui_webview_loading_style),
        choice = webViewLoadingStyleChoice(),
        description = stringResource(R.string.ui_webview_loading_style_desc),
    )
    list += choiceEntry(
        category = SettingsCategories.PLAYER,
        title = stringResource(R.string.ui_webview_resolution),
        choice = webViewResolutionChoice(),
        description = stringResource(R.string.ui_webview_resolution_desc),
    )
    list += choiceEntry(
        category = SettingsCategories.PLAYER,
        title = stringResource(R.string.ui_webview_ua_preset),
        choice = webViewUaPresetChoice(),
        description = stringResource(R.string.ui_webview_ua_preset_desc),
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.PLAYER,
        title = stringResource(R.string.ui_webview_load_image),
        description = stringResource(R.string.ui_webview_load_image_desc),
        isSwitch = true,
        switchOn = Configs.webViewLoadImage,
        onToggle = { Configs.webViewLoadImage = !Configs.webViewLoadImage },
    )
    list += choiceEntry(
        category = SettingsCategories.PLAYER,
        title = stringResource(R.string.ui_webview_layer_accel),
        choice = webViewLayerAccelChoice(),
        description = stringResource(R.string.ui_webview_layer_accel_desc),
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.PLAYER,
        title = stringResource(R.string.ui_webview_clear_cache),
        description = stringResource(R.string.ui_webview_clear_cache_desc),
        subCategory = SettingsSubCategories.WEBVIEW_PLAYER,
    )

    // 更新
    list += choiceEntry(
        category = SettingsCategories.APP,
        title = stringResource(R.string.ui_channel_view_update_channel),
        choice = updateChannelChoice(onCheckUpdate),
        description = stringResource(R.string.settings_app_update_channel_desc),
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.APP,
        title = stringResource(R.string.ui_channel_view_force_remind),
        description = if (Configs.updateForceRemind) {
            stringResource(R.string.ui_channel_view_force_remind_on)
        } else {
            stringResource(R.string.ui_channel_view_force_remind_off)
        },
        isSwitch = true,
        switchOn = Configs.updateForceRemind,
        onToggle = { Configs.updateForceRemind = !Configs.updateForceRemind },
    )

    // 网络
    list += choiceEntry(
        category = SettingsCategories.NETWORK,
        title = stringResource(R.string.ui_network_retry_count),
        choice = networkRetryCountChoice(),
        description = stringResource(R.string.ui_network_retry_count_desc),
    )
    list += choiceEntry(
        category = SettingsCategories.NETWORK,
        title = stringResource(R.string.ui_network_retry_interval),
        choice = networkRetryIntervalChoice(),
        description = stringResource(R.string.ui_network_retry_interval_desc),
        purpose = null,
    )

    // 云同步
    list += SettingsSearchEntry(
        category = SettingsCategories.SYNC,
        title = stringResource(R.string.settings_sync_now),
        description = if (Configs.cloudSyncProvider.supportPush) {
            "${stringResource(R.string.cloud_sync_push)} / ${stringResource(R.string.cloud_sync_pull)}"
        } else {
            stringResource(R.string.cloud_sync_pull)
        },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.SYNC,
        title = stringResource(R.string.cloud_sync_auto_pull),
        description = stringResource(R.string.cloud_sync_auto_pull_desc),
        isSwitch = true,
        switchOn = Configs.cloudSyncAutoPull,
        onToggle = { Configs.cloudSyncAutoPull = !Configs.cloudSyncAutoPull },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.SYNC,
        title = stringResource(R.string.ui_app_backup_enable),
        description = stringResource(R.string.ui_app_backup_enable_desc),
        isSwitch = true,
        switchOn = Configs.appBackupEnable,
        onToggle = { Configs.appBackupEnable = !Configs.appBackupEnable },
    )
    list += choiceEntry(
        category = SettingsCategories.SYNC,
        title = stringResource(R.string.cloud_sync_provider),
        choice = cloudSyncProviderChoice(),
        description = stringResource(R.string.settings_sync_provider_desc),
    )
    when (Configs.cloudSyncProvider) {
        CloudSyncProvider.GITHUB_GIST -> {
            list += SettingsSearchEntry(
                category = SettingsCategories.SYNC,
                title = stringResource(R.string.cloud_sync_github_gist_id),
                value = Configs.cloudSyncGithubGistId,
            )
            list += SettingsSearchEntry(
                category = SettingsCategories.SYNC,
                title = stringResource(R.string.cloud_sync_github_gist_token),
            )
        }

        CloudSyncProvider.GITEE_GIST -> {
            list += SettingsSearchEntry(
                category = SettingsCategories.SYNC,
                title = stringResource(R.string.cloud_sync_gitee_gist_id),
                value = Configs.cloudSyncGiteeGistId,
            )
            list += SettingsSearchEntry(
                category = SettingsCategories.SYNC,
                title = stringResource(R.string.cloud_sync_gitee_gist_token),
            )
        }

        CloudSyncProvider.NETWORK_URL -> {
            list += SettingsSearchEntry(
                category = SettingsCategories.SYNC,
                title = stringResource(R.string.cloud_sync_network_url),
                value = Configs.cloudSyncNetworkUrl,
            )
        }

        CloudSyncProvider.LOCAL_FILE -> {
            list += SettingsSearchEntry(
                category = SettingsCategories.SYNC,
                title = stringResource(R.string.cloud_sync_local_file_path),
                value = Configs.cloudSyncLocalFilePath,
                filePickerMode = SettingsFilePickerMode.FILE_OR_DIRECTORY,
                onFilePicked = {
                    Configs.cloudSyncLocalFilePath =
                        if (it.isDirectory) it.path.trimEnd('/') + "/" else it.path
                },
            )
        }

        CloudSyncProvider.WEBDAV -> {
            list += SettingsSearchEntry(
                category = SettingsCategories.SYNC,
                title = stringResource(R.string.cloud_sync_webdav_url),
                value = Configs.cloudSyncWebDavUrl,
            )
            list += SettingsSearchEntry(
                category = SettingsCategories.SYNC,
                title = stringResource(R.string.cloud_sync_webdav_username),
                value = Configs.cloudSyncWebDavUsername,
            )
            list += SettingsSearchEntry(
                category = SettingsCategories.SYNC,
                title = stringResource(R.string.cloud_sync_webdav_password),
            )
        }
    }

    // 权限
    list += SettingsSearchEntry(
        category = SettingsCategories.APP,
        title = stringResource(R.string.ui_channel_view_permissions),
        description = stringResource(R.string.settings_app_permissions_desc),
        subCategory = SettingsSubCategories.PERMISSIONS,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.APP,
        title = stringResource(R.string.ui_permission_install_other_apps),
        subCategory = SettingsSubCategories.PERMISSIONS,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.APP,
        title = stringResource(R.string.ui_permission_read_external_storage),
        subCategory = SettingsSubCategories.PERMISSIONS,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.APP,
        title = stringResource(R.string.ui_permission_notification),
        subCategory = SettingsSubCategories.PERMISSIONS,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.APP,
        title = stringResource(R.string.ui_permission_read_phone_state),
        description = stringResource(R.string.settings_permission_read_phone_state_desc),
        subCategory = SettingsSubCategories.PERMISSIONS,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.APP,
        title = stringResource(R.string.ui_permission_nearby_devices),
        subCategory = SettingsSubCategories.PERMISSIONS,
    )

    // 调试
    list += SettingsSearchEntry(
        category = SettingsCategories.DEBUG,
        title = stringResource(R.string.ui_debug_show_fps),
        description = stringResource(R.string.ui_debug_show_fps_desc),
        isSwitch = true,
        switchOn = Configs.debugShowFps,
        onToggle = { Configs.debugShowFps = !Configs.debugShowFps },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.DEBUG,
        title = stringResource(R.string.settings_debug_player_info),
        description = stringResource(R.string.ui_debug_show_player_metadata_desc),
        isSwitch = true,
        switchOn = Configs.debugShowVideoPlayerMetadata,
        onToggle = { Configs.debugShowVideoPlayerMetadata = !Configs.debugShowVideoPlayerMetadata },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.DEBUG,
        title = stringResource(R.string.ui_debug_show_layout_grids),
        description = stringResource(R.string.settings_debug_layout_grids_desc),
        isSwitch = true,
        switchOn = Configs.debugShowLayoutGrids,
        onToggle = { Configs.debugShowLayoutGrids = !Configs.debugShowLayoutGrids },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.DEBUG,
        title = stringResource(R.string.ui_debug_decoder_info),
        description = stringResource(R.string.ui_debug_decoder_info_desc),
        subCategory = SettingsSubCategories.UI_SETTINGS_DECODER_INFO,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.DEBUG,
        title = stringResource(R.string.ui_channel_view_log),
        description = stringResource(R.string.settings_debug_log_desc),
        subCategory = SettingsSubCategories.LOG,
    )

    list += SettingsSearchEntry(
        category = SettingsCategories.CAST,
        title = stringResource(R.string.settings_mcp_title),
        description = stringResource(R.string.settings_mcp_summary),
        isSwitch = true,
        switchOn = Configs.mcpEnable,
        onToggle = {
            Configs.mcpEnable = !Configs.mcpEnable
            if (Configs.mcpEnable) Configs.ensureMcpToken()
        },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.CAST,
        title = stringResource(R.string.settings_mcp_level),
        description = stringResource(R.string.settings_mcp_level_desc),
        value = Configs.mcpPermissionLevel.label,
        subCategory = SettingsSubCategories.MCP,
    )

    // 脚本服务、组件（下载管理）
    list += SettingsSearchEntry(
        category = SettingsCategories.CAST,
        title = stringResource(R.string.ui_python_service),
        description = stringResource(R.string.settings_cast_script_desc),
        subCategory = SettingsSubCategories.PYTHON_SERVICE,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.CAST,
        title = stringResource(R.string.ui_settings_components),
        description = stringResource(R.string.settings_cast_components_desc),
        subCategory = SettingsSubCategories.COMPONENTS,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.CAST,
        title = stringResource(R.string.ui_python_service_runtime),
        description = stringResource(R.string.settings_component_python_desc),
        subCategory = SettingsSubCategories.COMPONENTS,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.CAST,
        title = stringResource(R.string.ui_php_service_runtime),
        description = stringResource(R.string.settings_component_php_desc),
        subCategory = SettingsSubCategories.COMPONENTS,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.CAST,
        title = stringResource(R.string.ui_cast_airplay_runtime),
        description = stringResource(R.string.ui_cast_airplay_runtime_desc),
        subCategory = SettingsSubCategories.COMPONENTS,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.CAST,
        title = stringResource(R.string.ui_components_sherpa),
        description = stringResource(R.string.ui_components_sherpa_desc),
        subCategory = SettingsSubCategories.COMPONENTS,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.CAST,
        title = stringResource(R.string.ui_components_asr_models),
        subCategory = SettingsSubCategories.COMPONENTS,
    )

    return list
}
