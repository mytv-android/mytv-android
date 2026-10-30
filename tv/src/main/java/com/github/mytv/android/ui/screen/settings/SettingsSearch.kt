package com.github.mytv.android.ui.screen.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.github.mytv.android.R
import com.github.mytv.android.sync.CloudSyncProvider
import com.github.mytv.android.ui.screen.Screens
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.core.util.utils.humanizeBufferNum
import com.github.mytv.core.util.utils.humanizeMs
import com.github.promeg.pinyinhelper.Pinyin
import java.text.DecimalFormat

/**
 * 设置搜索的一条结果。title / description 已本地化，value 为当前取值文本；
 * switch 行展示开关，[onToggle] 为空时选中会进入所属分类（有副作用、不能就地切换的开关）。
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
 * 构建全部可搜索设置（只含分类页顶层的行）。条件行按当前开关过滤，
 * 保证结果一定是当前页面上能看到的行。
 */
@Composable
fun rememberSettingsSearchEntries(
    settingsViewModel: SettingsViewModel = settingsVM,
): List<SettingsSearchEntry> {
    val list = ArrayList<SettingsSearchEntry>(96)

    // 通用
    list += SettingsSearchEntry(
        category = SettingsCategories.APP,
        title = stringResource(R.string.ui_settings_language),
        description = stringResource(R.string.ui_settings_language_desc),
        subCategory = SettingsSubCategories.APP_LANGUAGE,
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
    val startupScreenLabel = when (Configs.appStartupScreen) {
        Screens.Dashboard.name -> stringResource(R.string.ui_dashboard_module_dashboard)
        Screens.Live.name -> stringResource(R.string.ui_dashboard_module_live)
        Screens.Favorites.name -> stringResource(R.string.ui_dashboard_module_favorites)
        Screens.Search.name -> stringResource(R.string.ui_dashboard_module_search)
        Screens.MultiView.name -> stringResource(R.string.ui_dashboard_module_multi_view)
        Screens.Channels.name -> stringResource(R.string.ui_dashboard_module_all_channels)
        Screens.EpgGuide.name -> stringResource(R.string.ui_dashboard_module_epg_guide)
        else -> ""
    }
    list += SettingsSearchEntry(
        category = SettingsCategories.APP,
        title = stringResource(R.string.ui_app_startup_page),
        value = startupScreenLabel,
        subCategory = SettingsSubCategories.APP_STARTUP_PAGE,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.APP,
        title = stringResource(R.string.ui_channel_view_picture_in_picture),
        isSwitch = true,
        switchOn = Configs.appPipEnable,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.APP,
        title = stringResource(R.string.ui_app_background_play),
        description = stringResource(R.string.ui_app_background_play_desc),
        isSwitch = true,
        switchOn = Configs.appBackgroundPlayEnable,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.APP,
        title = stringResource(R.string.settings_app_cast_receiver),
        description = stringResource(R.string.settings_app_cast_receiver_desc),
        isSwitch = true,
        switchOn = Configs.castReceiverEnabled,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.APP,
        title = stringResource(R.string.settings_cast_panel),
        description = stringResource(R.string.settings_cast_panel_link_desc),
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
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.APP,
        title = stringResource(R.string.ui_backup_manager),
        description = stringResource(R.string.ui_backup_manager_desc),
        subCategory = SettingsSubCategories.APP_BACKUP,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.APP,
        title = stringResource(R.string.ui_channel_view_restore_initialization),
    )

    // 订阅源
    list += SettingsSearchEntry(
        category = SettingsCategories.IPTV,
        title = stringResource(R.string.ui_custom_subscription_source),
        value = settingsViewModel.iptvSourceCurrent.name,
        subCategory = SettingsSubCategories.IPTV_SOURCE,
    )
    val iptvCacheTime = Configs.iptvSourceCacheTime
    list += SettingsSearchEntry(
        category = SettingsCategories.IPTV,
        title = stringResource(R.string.ui_subscription_source_cache_time),
        value = when (iptvCacheTime) {
            0L -> stringResource(R.string.ui_subscription_source_cache_time_none)
            Long.MAX_VALUE -> stringResource(R.string.ui_subscription_source_cache_time_forever)
            else -> iptvCacheTime.humanizeMs()
        },
        subCategory = SettingsSubCategories.IPTV_SOURCE_CACHE_TIME,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.IPTV,
        title = stringResource(R.string.ui_channel_group_manage),
        subCategory = SettingsSubCategories.CHANNEL_GROUP_VISIBILITY,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.IPTV,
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
        category = SettingsCategories.IPTV,
        title = stringResource(R.string.ui_support_encrypted_channel_groups),
        description = stringResource(R.string.ui_support_encrypted_channel_groups_desc),
        isSwitch = true,
        switchOn = Configs.iptvChannelGroupEncrypted,
        onToggle = { Configs.iptvChannelGroupEncrypted = !Configs.iptvChannelGroupEncrypted },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.IPTV,
        title = stringResource(R.string.ui_settings_iptv_channel_group_config),
        description = stringResource(R.string.ui_settings_iptv_channel_group_config_desc),
        isSwitch = true,
        switchOn = Configs.iptvChannelGroupConfigEnable,
        onToggle = { Configs.iptvChannelGroupConfigEnable = !Configs.iptvChannelGroupConfigEnable },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.IPTV,
        title = stringResource(R.string.ui_channel_alias),
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.IPTV,
        title = stringResource(R.string.ui_similar_channel_merge),
        description = stringResource(R.string.ui_similar_channel_merge_desc),
        isSwitch = true,
        switchOn = Configs.iptvSimilarChannelMerge,
        onToggle = { Configs.iptvSimilarChannelMerge = !Configs.iptvSimilarChannelMerge },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.IPTV,
        title = stringResource(R.string.ui_channel_logo_provider),
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.IPTV,
        title = stringResource(R.string.ui_channel_logo_override),
        description = stringResource(R.string.ui_channel_logo_override_desc),
        isSwitch = true,
        switchOn = Configs.iptvChannelLogoOverride,
        onToggle = { Configs.iptvChannelLogoOverride = !Configs.iptvChannelLogoOverride },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.IPTV,
        title = stringResource(R.string.ui_iptv_pltv_to_tvod),
        description = stringResource(R.string.ui_iptv_pltv_to_tvod_desc),
        isSwitch = true,
        switchOn = Configs.iptvPLTVToTVOD,
        onToggle = { Configs.iptvPLTVToTVOD = !Configs.iptvPLTVToTVOD },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.IPTV,
        title = stringResource(R.string.ui_auto_add_web_source),
        description = stringResource(R.string.ui_auto_add_web_source_desc),
        value = when (Configs.iptvHybridMode) {
            Configs.IptvHybridMode.DISABLE -> stringResource(R.string.ui_hybrid_mode_disable)
            Configs.IptvHybridMode.IPTV_FIRST -> stringResource(R.string.ui_hybrid_mode_to_back)
            Configs.IptvHybridMode.HYBRID_FIRST -> stringResource(R.string.ui_hybrid_mode_to_front)
        },
        subCategory = SettingsSubCategories.IPTV_HYBRID_MODE,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.IPTV,
        title = stringResource(R.string.ui_iptv_hybrid_yangshipin_cookie),
        description = stringResource(R.string.ui_iptv_hybrid_yangshipin_cookie_desc),
    )

    // 节目单
    list += SettingsSearchEntry(
        category = SettingsCategories.EPG,
        title = stringResource(R.string.ui_epg_enable),
        description = stringResource(R.string.ui_epg_enable_desc),
        isSwitch = true,
        switchOn = Configs.epgEnable,
        onToggle = { Configs.epgEnable = !Configs.epgEnable },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.EPG,
        title = stringResource(R.string.ui_epg_source_follow_iptv),
        description = stringResource(R.string.ui_epg_source_follow_iptv_desc),
        isSwitch = true,
        switchOn = Configs.epgSourceFollowIptv,
        onToggle = { Configs.epgSourceFollowIptv = !Configs.epgSourceFollowIptv },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.EPG,
        title = stringResource(R.string.ui_epg_source_load_all),
        description = stringResource(R.string.ui_epg_source_load_all_desc),
        isSwitch = true,
        switchOn = Configs.epgSourceLoadAll,
        onToggle = { Configs.epgSourceLoadAll = !Configs.epgSourceLoadAll },
    )
    if (Configs.uiUseClassicPanelScreen) {
        list += SettingsSearchEntry(
            category = SettingsCategories.EPG,
            title = stringResource(R.string.ui_epg_always_show_in_classic_channel_screen),
            description = stringResource(R.string.ui_epg_always_show_in_classic_channel_screen_desc),
            isSwitch = true,
            switchOn = Configs.alwaysShowEPGInClassicChannelScreen,
            onToggle = {
                Configs.alwaysShowEPGInClassicChannelScreen = !Configs.alwaysShowEPGInClassicChannelScreen
            },
        )
    }
    list += SettingsSearchEntry(
        category = SettingsCategories.EPG,
        title = stringResource(R.string.ui_epg_source_custom),
        value = settingsViewModel.epgSourceCurrent.name,
        subCategory = SettingsSubCategories.EPG_SOURCE,
    )
    val epgThreshold = Configs.epgRefreshTimeThreshold
    list += SettingsSearchEntry(
        category = SettingsCategories.EPG,
        title = stringResource(R.string.ui_epg_refresh_time_threshold),
        description = if (epgThreshold < 0) {
            stringResource(R.string.ui_epg_refresh_time_on_startup_threshold_desc)
        } else {
            stringResource(R.string.ui_epg_refresh_time_threshold_desc, epgThreshold)
        },
        value = if (epgThreshold < 0) stringResource(R.string.epg_loaded_on_Startup) else "${epgThreshold}:00",
        subCategory = SettingsSubCategories.EPG_REFRESH_TIME_THRESHOLD,
    )

    // 界面
    list += SettingsSearchEntry(
        category = SettingsCategories.UI,
        title = stringResource(R.string.ui_show_epg_programme_progress),
        description = stringResource(R.string.ui_show_epg_programme_progress_desc),
        isSwitch = true,
        switchOn = Configs.uiShowEpgProgrammeProgress,
        onToggle = { Configs.uiShowEpgProgrammeProgress = !Configs.uiShowEpgProgrammeProgress },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.UI,
        title = stringResource(R.string.ui_show_epg_programme_permanent_progress),
        description = stringResource(R.string.ui_show_epg_programme_permanent_progress_desc),
        isSwitch = true,
        switchOn = Configs.uiShowEpgProgrammePermanentProgress,
        onToggle = {
            Configs.uiShowEpgProgrammePermanentProgress = !Configs.uiShowEpgProgrammePermanentProgress
        },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.UI,
        title = stringResource(R.string.ui_show_channel_logo),
        isSwitch = true,
        switchOn = Configs.uiShowChannelLogo,
        onToggle = { Configs.uiShowChannelLogo = !Configs.uiShowChannelLogo },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.UI,
        title = stringResource(R.string.ui_show_replay_badge),
        description = stringResource(R.string.ui_show_replay_badge_desc),
        isSwitch = true,
        switchOn = Configs.uiShowReplayBadge,
        onToggle = { Configs.uiShowReplayBadge = !Configs.uiShowReplayBadge },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.UI,
        title = stringResource(R.string.ui_show_channel_preview),
        isSwitch = true,
        switchOn = Configs.uiShowChannelPreview,
        onToggle = { Configs.uiShowChannelPreview = !Configs.uiShowChannelPreview },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.UI,
        title = stringResource(R.string.ui_channel_preview_parallel_count),
        description = stringResource(R.string.ui_channel_preview_parallel_count_desc),
        value = Configs.channelPreviewParallelCount.toString(),
        subCategory = SettingsSubCategories.UI_CHANNEL_PREVIEW_PARALLEL_COUNT,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.UI,
        title = stringResource(R.string.ui_list_animation),
        description = stringResource(R.string.ui_list_animation_desc),
        isSwitch = true,
        switchOn = Configs.uiListAnimation,
        onToggle = { Configs.uiListAnimation = !Configs.uiListAnimation },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.UI,
        title = stringResource(R.string.ui_lazy_render),
        description = stringResource(R.string.ui_lazy_render_desc),
        isSwitch = true,
        switchOn = Configs.uiLazyRender,
        onToggle = { Configs.uiLazyRender = !Configs.uiLazyRender },
    )
    if (Configs.uiLazyRender) {
        list += SettingsSearchEntry(
            category = SettingsCategories.UI,
            title = stringResource(R.string.ui_lazy_render_parallel_count),
            description = stringResource(R.string.ui_lazy_render_parallel_count_desc),
            value = Configs.uiLazyRenderParallelCount.toString(),
            subCategory = SettingsSubCategories.UI_LAZY_RENDER_PARALLEL_COUNT,
        )
        val interval = Configs.uiLazyRenderInterval
        list += SettingsSearchEntry(
            category = SettingsCategories.UI,
            title = stringResource(R.string.ui_lazy_render_interval),
            description = stringResource(R.string.ui_lazy_render_interval_desc),
            value = if (interval < 0) "关闭" else "${interval}ms",
            subCategory = SettingsSubCategories.UI_LAZY_RENDER_INTERVAL,
        )
    }
    list += SettingsSearchEntry(
        category = SettingsCategories.UI,
        title = stringResource(R.string.ui_use_classic_panel_screen),
        description = stringResource(R.string.ui_use_classic_panel_screen_desc),
        isSwitch = true,
        switchOn = Configs.uiUseClassicPanelScreen,
        onToggle = { Configs.uiUseClassicPanelScreen = !Configs.uiUseClassicPanelScreen },
    )
    if (Configs.uiUseClassicPanelScreen) {
        list += SettingsSearchEntry(
            category = SettingsCategories.UI,
            title = stringResource(R.string.ui_classic_show_source_list),
            description = stringResource(R.string.ui_classic_show_source_list_desc),
            isSwitch = true,
            switchOn = Configs.uiClassicShowSourceList,
            onToggle = { Configs.uiClassicShowSourceList = !Configs.uiClassicShowSourceList },
        )
        list += SettingsSearchEntry(
            category = SettingsCategories.UI,
            title = stringResource(R.string.ui_classic_show_channel_info),
            description = stringResource(R.string.ui_classic_show_channel_info_desc),
            isSwitch = true,
            switchOn = Configs.uiClassicShowChannelInfo,
            onToggle = { Configs.uiClassicShowChannelInfo = !Configs.uiClassicShowChannelInfo },
        )
        list += SettingsSearchEntry(
            category = SettingsCategories.UI,
            title = stringResource(R.string.ui_classic_show_channel_no),
            description = stringResource(R.string.ui_classic_show_channel_no_desc),
            isSwitch = true,
            switchOn = Configs.uiClassicShowChannelNo,
            onToggle = { Configs.uiClassicShowChannelNo = !Configs.uiClassicShowChannelNo },
        )
        list += SettingsSearchEntry(
            category = SettingsCategories.UI,
            title = stringResource(R.string.ui_classic_show_all_channels),
            description = stringResource(R.string.ui_classic_show_all_channels_desc),
            isSwitch = true,
            switchOn = Configs.uiClassicShowAllChannels,
            onToggle = { Configs.uiClassicShowAllChannels = !Configs.uiClassicShowAllChannels },
        )
    }
    list += SettingsSearchEntry(
        category = SettingsCategories.UI,
        title = stringResource(R.string.ui_channel_change_show_info_panel),
        description = stringResource(R.string.ui_channel_change_show_info_panel_desc),
        isSwitch = true,
        switchOn = Configs.iptvChannelChangeShowInfoPanel,
        onToggle = { Configs.iptvChannelChangeShowInfoPanel = !Configs.iptvChannelChangeShowInfoPanel },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.UI,
        title = stringResource(R.string.ui_channel_change_black_screen),
        description = stringResource(R.string.ui_channel_change_black_screen_desc),
        isSwitch = true,
        switchOn = Configs.iptvChannelChangeBlackScreen,
        onToggle = { Configs.iptvChannelChangeBlackScreen = !Configs.iptvChannelChangeBlackScreen },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.UI,
        title = stringResource(R.string.ui_time_show_mode),
        value = when (Configs.uiTimeShowMode) {
            Configs.UiTimeShowMode.HIDDEN -> stringResource(R.string.ui_time_shows_hidden)
            Configs.UiTimeShowMode.ALWAYS -> stringResource(R.string.ui_time_shows_always)
            Configs.UiTimeShowMode.EVERY_HOUR -> stringResource(R.string.ui_time_shows_every_hour)
            Configs.UiTimeShowMode.HALF_HOUR -> stringResource(R.string.ui_time_shows_half_hour)
        },
        subCategory = SettingsSubCategories.UI_TIME_SHOW_MODE,
    )
    val context = LocalContext.current
    val isTvDevice = remember(context) {
        com.github.mytv.android.ui.utils.OrientationPolicy.isTvDevice(context)
    }
    if (!isTvDevice) {
        list += SettingsSearchEntry(
            category = SettingsCategories.UI,
            title = stringResource(R.string.ui_screen_orientation),
            description = stringResource(R.string.ui_screen_orientation_desc),
            value = stringResource(
                when (Configs.uiScreenOrientation) {
                    Configs.UiScreenOrientation.AUTO -> R.string.ui_screen_orientation_auto
                    Configs.UiScreenOrientation.LANDSCAPE -> R.string.ui_screen_orientation_landscape
                    Configs.UiScreenOrientation.PORTRAIT -> R.string.ui_screen_orientation_portrait
                }
            ),
            subCategory = SettingsSubCategories.UI_SCREEN_ORIENTATION,
        )
    }
    val densityScale = Configs.uiDensityScaleRatio
    list += SettingsSearchEntry(
        category = SettingsCategories.UI,
        title = stringResource(R.string.ui_density_scale_ratio),
        value = if (densityScale == 0f) {
            stringResource(R.string.ui_density_scale_ratio_auto)
        } else {
            "×${DecimalFormat("#.#").format(densityScale)}"
        },
        subCategory = SettingsSubCategories.UI_DENSITY_SCALE_RATIO,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.UI,
        title = stringResource(R.string.ui_font_scale_ratio),
        value = "×${DecimalFormat("#.#").format(Configs.uiFontScaleRatio)}",
        subCategory = SettingsSubCategories.UI_FONT_SCALE_RATIO,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.UI,
        title = stringResource(R.string.ui_video_player_subtitle_settings),
        description = stringResource(R.string.ui_video_player_subtitle_settings_desc),
        subCategory = SettingsSubCategories.UI_VIDEO_PLAYER_SUBTITLE,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.UI,
        title = stringResource(R.string.ui_focus_optimize),
        description = stringResource(R.string.ui_focus_optimize_desc),
        isSwitch = true,
        switchOn = Configs.uiFocusOptimize,
        onToggle = { Configs.uiFocusOptimize = !Configs.uiFocusOptimize },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.UI,
        title = stringResource(R.string.iptv_channel_favorite_enable),
        description = stringResource(R.string.iptv_channel_favorite_enable_desc),
        isSwitch = true,
        switchOn = Configs.iptvChannelFavoriteEnable,
        onToggle = { Configs.iptvChannelFavoriteEnable = !Configs.iptvChannelFavoriteEnable },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.UI,
        title = stringResource(R.string.iptv_channel_recent_enable),
        description = stringResource(R.string.iptv_channel_recent_enable_desc),
        isSwitch = true,
        switchOn = Configs.iptvChannelHistoryEnable,
        onToggle = { Configs.iptvChannelHistoryEnable = !Configs.iptvChannelHistoryEnable },
    )

    // 主题
    list += SettingsSearchEntry(
        category = SettingsCategories.THEME,
        title = stringResource(R.string.app_theme_mode),
        description = stringResource(R.string.app_theme_mode_desc),
        value = stringResource(
            when (Configs.themeMode) {
                0 -> R.string.app_theme_light
                1 -> R.string.app_theme_dark
                else -> R.string.app_theme_system
            }
        ),
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.THEME,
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
        category = SettingsCategories.THEME,
        title = stringResource(R.string.ui_theme_custom),
        description = stringResource(R.string.ui_theme_custom_desc),
        value = settingsViewModel.themeAppCurrent?.name,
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
    list += SettingsSearchEntry(
        category = SettingsCategories.CONTROL,
        title = stringResource(R.string.ui_gesture_zones),
        description = stringResource(R.string.ui_gesture_zones_desc),
        subCategory = SettingsSubCategories.UI_GESTURE_ZONES,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.CONTROL,
        title = stringResource(R.string.ui_control_action_settings),
        description = stringResource(R.string.ui_control_action_settings_desc),
        subCategory = SettingsSubCategories.UI_CONTROL_ACTION,
    )

    // 播放器
    list += SettingsSearchEntry(
        category = SettingsCategories.VIDEO_PLAYER,
        title = stringResource(R.string.ui_player_view_render_mode),
        value = Configs.videoPlayerRenderMode.label,
        subCategory = SettingsSubCategories.VIDEO_PLAYER_RENDER_MODE,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.VIDEO_PLAYER,
        title = stringResource(R.string.ui_player_view_player_config),
        value = when (Configs.videoPlayerDecoderConfig) {
            0 -> stringResource(R.string.ui_player_view_player_config_none)
            1 -> stringResource(R.string.ui_player_view_player_config_host)
            else -> stringResource(R.string.ui_player_view_player_config_url)
        },
        subCategory = SettingsSubCategories.VIDEO_PLAYER_CONFIG,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.VIDEO_PLAYER,
        title = stringResource(R.string.ui_player_view_decoder_regex),
        description = stringResource(R.string.ui_player_view_decoder_regex_desc),
        value = stringResource(
            R.string.ui_player_view_proxy_rules_count,
            settingsViewModel.videoPlayerDecoderConfigRegexList.list.size,
        ),
        subCategory = SettingsSubCategories.VIDEO_PLAYER_DECODER_REGEX,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.VIDEO_PLAYER,
        title = stringResource(R.string.ui_player_view_player_core),
        value = Configs.globalVideoPlayerCore.label,
        subCategory = SettingsSubCategories.VIDEO_PLAYER_CORE,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.VIDEO_PLAYER,
        title = stringResource(R.string.ui_player_view_volume_normalization),
        description = stringResource(R.string.ui_player_view_volume_normalization_desc),
        value = when (settingsViewModel.videoPlayerVolumeBalanceLevel) {
            Configs.AudioBalanceLevel.Off -> stringResource(R.string.ui_player_view_volume_balance_level_off)
            Configs.AudioBalanceLevel.Low -> stringResource(R.string.ui_player_view_volume_balance_level_low)
            Configs.AudioBalanceLevel.Medium -> stringResource(R.string.ui_player_view_volume_balance_level_medium)
            Configs.AudioBalanceLevel.High -> stringResource(R.string.ui_player_view_volume_balance_level_high)
        },
        subCategory = SettingsSubCategories.VIDEO_PLAYER_VOLUME_BALANCE,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.VIDEO_PLAYER,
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
        category = SettingsCategories.VIDEO_PLAYER,
        title = stringResource(R.string.ui_player_view_asr_translation),
        description = stringResource(R.string.ui_player_view_asr_translation_desc),
        value = Configs.videoPlayerASRTranslationEngine.ifBlank {
            stringResource(R.string.ui_player_view_asr_translation_not_configured)
        },
        subCategory = SettingsSubCategories.VIDEO_PLAYER_TRANSLATION,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.VIDEO_PLAYER,
        title = stringResource(R.string.ui_player_view_force_soft_decode),
        description = stringResource(R.string.ui_player_view_force_soft_decode_desc),
        isSwitch = true,
        switchOn = Configs.globalVideoPlayerForceSoftDecode,
        onToggle = { Configs.globalVideoPlayerForceSoftDecode = !Configs.globalVideoPlayerForceSoftDecode },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.VIDEO_PLAYER,
        title = stringResource(R.string.ui_player_view_media3_soft_decode_audio_only),
        description = stringResource(R.string.ui_player_view_media3_soft_decode_audio_only_desc),
        isSwitch = true,
        switchOn = Configs.globalVideoPlayerMedia3SoftDecodeAudioOnly,
        onToggle = {
            Configs.globalVideoPlayerMedia3SoftDecodeAudioOnly = !Configs.globalVideoPlayerMedia3SoftDecodeAudioOnly
        },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.VIDEO_PLAYER,
        title = stringResource(R.string.ui_player_view_media3_tunneled),
        description = stringResource(R.string.ui_player_view_media3_tunneled_desc),
        isSwitch = true,
        switchOn = Configs.videoPlayerMedia3Tunneled,
        onToggle = { Configs.videoPlayerMedia3Tunneled = !Configs.videoPlayerMedia3Tunneled },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.VIDEO_PLAYER,
        title = stringResource(R.string.ui_player_view_aac_prefer),
        description = stringResource(R.string.ui_player_view_aac_prefer_desc),
        isSwitch = true,
        switchOn = Configs.videoPlayerAacPrefer,
        onToggle = { Configs.videoPlayerAacPrefer = !Configs.videoPlayerAacPrefer },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.VIDEO_PLAYER,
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
        category = SettingsCategories.VIDEO_PLAYER,
        title = stringResource(R.string.ui_player_view_video_enhancement),
        description = stringResource(R.string.ui_player_view_video_enhancement_desc),
        value = enhancementValue,
        subCategory = SettingsSubCategories.VIDEO_PLAYER_ENHANCEMENT,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.VIDEO_PLAYER,
        title = stringResource(R.string.ui_player_view_stop_previous_media_item),
        isSwitch = true,
        switchOn = Configs.videoPlayerStopPreviousMediaItem,
        onToggle = { Configs.videoPlayerStopPreviousMediaItem = !Configs.videoPlayerStopPreviousMediaItem },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.VIDEO_PLAYER,
        title = stringResource(R.string.ui_player_view_fit_frame_rate),
        description = stringResource(R.string.ui_player_view_fit_frame_rate_desc),
        isSwitch = true,
        switchOn = Configs.videoPlayerFitFrameRate,
        onToggle = { Configs.videoPlayerFitFrameRate = !Configs.videoPlayerFitFrameRate },
    )
    if (Configs.videoPlayerFitFrameRate) {
        list += SettingsSearchEntry(
            category = SettingsCategories.VIDEO_PLAYER,
            title = stringResource(R.string.ui_player_view_frame_rate_fallback),
            description = stringResource(R.string.ui_player_view_frame_rate_fallback_desc),
            value = stringResource(Configs.videoPlayerFrameRateFallback.labelResId),
            subCategory = SettingsSubCategories.VIDEO_PLAYER_FRAME_RATE_FALLBACK,
        )
    }
    list += SettingsSearchEntry(
        category = SettingsCategories.VIDEO_PLAYER,
        title = stringResource(R.string.video_player_support_better_detection),
        description = stringResource(R.string.video_player_support_better_detection_desc),
        isSwitch = true,
        switchOn = Configs.videoPlayerApplyBetterDetection,
        onToggle = { Configs.videoPlayerApplyBetterDetection = !Configs.videoPlayerApplyBetterDetection },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.VIDEO_PLAYER,
        title = stringResource(R.string.ui_player_view_extract_header_from_link),
        description = stringResource(R.string.ui_player_view_extract_header_from_link_desc),
        isSwitch = true,
        switchOn = Configs.videoPlayerExtractHeaderFromLink,
        onToggle = { Configs.videoPlayerExtractHeaderFromLink = !Configs.videoPlayerExtractHeaderFromLink },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.VIDEO_PLAYER,
        title = stringResource(R.string.ui_player_view_display_mode),
        value = Configs.videoPlayerDisplayMode.label,
        subCategory = SettingsSubCategories.VIDEO_PLAYER_DISPLAY_MODE,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.VIDEO_PLAYER,
        title = stringResource(R.string.ui_player_view_seekto_mode),
        value = Configs.videoPlayerSeekToMode.label,
        subCategory = SettingsSubCategories.VIDEO_PLAYER_SEEKTO_MODE,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.VIDEO_PLAYER,
        title = stringResource(R.string.ui_player_view_load_timeout),
        description = stringResource(R.string.ui_player_view_load_timeout_desc),
        value = Configs.videoPlayerLoadTimeout.humanizeMs(),
        subCategory = SettingsSubCategories.VIDEO_PLAYER_LOAD_TIMEOUT,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.VIDEO_PLAYER,
        title = stringResource(R.string.ui_player_view_buffer_time),
        description = stringResource(R.string.ui_player_view_buffer_time_desc),
        value = Configs.videoPlayerBufferTime.humanizeBufferNum(),
        subCategory = SettingsSubCategories.VIDEO_PLAYER_BUFFER_TIME,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.VIDEO_PLAYER,
        title = stringResource(R.string.ui_player_view_stall_retry),
        description = stringResource(R.string.ui_player_view_stall_retry_desc),
        value = if (Configs.videoPlayerStallRetryTimeout <= 0) {
            stringResource(R.string.ui_player_view_stall_retry_off)
        } else {
            Configs.videoPlayerStallRetryTimeout.humanizeMs()
        },
        subCategory = SettingsSubCategories.VIDEO_PLAYER_STALL_RETRY,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.VIDEO_PLAYER,
        title = stringResource(R.string.ui_player_view_rtsp_transport),
        value = Configs.videoPlayerRtspTransport.label,
        subCategory = SettingsSubCategories.VIDEO_PLAYER_RTSP_TRANSPORT,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.VIDEO_PLAYER,
        title = stringResource(R.string.ui_player_view_user_agent),
        value = Configs.videoPlayerUserAgent,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.VIDEO_PLAYER,
        title = stringResource(R.string.ui_player_view_custom_headers),
        value = Configs.videoPlayerHeaders,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.VIDEO_PLAYER,
        title = stringResource(R.string.ui_player_view_dns),
        description = stringResource(R.string.ui_player_view_dns_desc),
        value = Configs.videoPlayerDns,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.VIDEO_PLAYER,
        title = stringResource(R.string.ui_player_view_proxy),
        value = Configs.videoPlayerProxy,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.VIDEO_PLAYER,
        title = stringResource(R.string.ui_player_view_proxy_rules),
        value = String.format(
            stringResource(R.string.ui_player_view_proxy_rules_count),
            settingsViewModel.videoPlayerProxyRuleList.list.size,
        ),
        subCategory = SettingsSubCategories.VIDEO_PLAYER_PROXY_RULES,
    )

    // 网页播放器
    list += SettingsSearchEntry(
        category = SettingsCategories.WEBVIEW_PLAYER,
        title = stringResource(R.string.ui_player_view_webview_core),
        value = Configs.webViewCore.label,
        subCategory = SettingsSubCategories.WEBVIEW_CORE,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.WEBVIEW_PLAYER,
        title = stringResource(R.string.ui_replace_system_webview),
        description = stringResource(R.string.ui_replace_system_webview_desc),
        isSwitch = true,
        switchOn = Configs.replaceSystemWebView,
        onToggle = { Configs.replaceSystemWebView = !Configs.replaceSystemWebView },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.WEBVIEW_PLAYER,
        title = stringResource(R.string.ui_webview_load_timeout),
        description = stringResource(R.string.ui_webview_load_timeout_desc),
        value = Configs.webViewLoadTimeout.humanizeMs(),
        subCategory = SettingsSubCategories.WEBVIEW_PLAYER_LOAD_TIMEOUT,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.WEBVIEW_PLAYER,
        title = stringResource(R.string.ui_webview_loading_style),
        description = stringResource(R.string.ui_webview_loading_style_desc),
        value = when (Configs.webViewLoadingStyle) {
            1 -> stringResource(R.string.ui_webview_loading_style_percent)
            2 -> stringResource(R.string.ui_webview_loading_style_black)
            else -> stringResource(R.string.ui_webview_loading_style_normal)
        },
        subCategory = SettingsSubCategories.WEBVIEW_LOADING_STYLE,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.WEBVIEW_PLAYER,
        title = stringResource(R.string.ui_webview_resolution),
        description = stringResource(R.string.ui_webview_resolution_desc),
        value = when (Configs.webViewResolution) {
            1 -> stringResource(R.string.ui_webview_resolution_full)
            2 -> stringResource(R.string.ui_webview_resolution_p75)
            3 -> stringResource(R.string.ui_webview_resolution_p50)
            else -> stringResource(R.string.ui_webview_resolution_auto)
        },
        subCategory = SettingsSubCategories.WEBVIEW_RESOLUTION,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.WEBVIEW_PLAYER,
        title = stringResource(R.string.ui_webview_ua_preset),
        description = stringResource(R.string.ui_webview_ua_preset_desc),
        value = when (Configs.webViewUaPreset) {
            1 -> stringResource(R.string.ui_webview_ua_windows)
            2 -> stringResource(R.string.ui_webview_ua_macos)
            3 -> stringResource(R.string.ui_webview_ua_ipad)
            else -> stringResource(R.string.ui_webview_ua_system)
        },
        subCategory = SettingsSubCategories.WEBVIEW_UA_PRESET,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.WEBVIEW_PLAYER,
        title = stringResource(R.string.ui_webview_load_image),
        description = stringResource(R.string.ui_webview_load_image_desc),
        isSwitch = true,
        switchOn = Configs.webViewLoadImage,
        onToggle = { Configs.webViewLoadImage = !Configs.webViewLoadImage },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.WEBVIEW_PLAYER,
        title = stringResource(R.string.ui_webview_layer_accel),
        description = stringResource(R.string.ui_webview_layer_accel_desc),
        value = when (Configs.webViewLayerAccel) {
            1 -> stringResource(R.string.ui_webview_layer_hardware)
            2 -> stringResource(R.string.ui_webview_layer_software)
            else -> stringResource(R.string.ui_webview_layer_off)
        },
        subCategory = SettingsSubCategories.WEBVIEW_LAYER_ACCEL,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.WEBVIEW_PLAYER,
        title = stringResource(R.string.ui_webview_clear_cache),
        description = stringResource(R.string.ui_webview_clear_cache_desc),
    )

    // 更新
    list += SettingsSearchEntry(
        category = SettingsCategories.UPDATE,
        title = stringResource(R.string.ui_channel_view_update_channel),
        value = when (Configs.updateChannel) {
            "stable" -> stringResource(R.string.ui_channel_view_stable)
            "beta" -> stringResource(R.string.ui_channel_view_beta)
            "dev" -> stringResource(R.string.ui_channel_view_dev)
            else -> Configs.updateChannel
        },
        subCategory = SettingsSubCategories.UPDATE_CHANNEL,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.UPDATE,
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
    list += SettingsSearchEntry(
        category = SettingsCategories.NETWORK,
        title = stringResource(R.string.ui_network_retry_count),
        description = stringResource(R.string.ui_network_retry_count_desc),
        value = Configs.networkRetryCount.toString(),
        subCategory = SettingsSubCategories.NETWORK_RETRY_COUNT,
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.NETWORK,
        title = stringResource(R.string.ui_network_retry_interval),
        description = stringResource(R.string.ui_network_retry_interval_desc),
        value = Configs.networkRetryInterval.humanizeMs(),
        subCategory = SettingsSubCategories.NETWORK_RETRY_INTERVAL,
    )

    // 云同步
    list += SettingsSearchEntry(
        category = SettingsCategories.CLOUD_SYNC,
        title = stringResource(R.string.cloud_sync_data),
        description = stringResource(R.string.cloud_sync_data_long_press),
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.CLOUD_SYNC,
        title = stringResource(R.string.cloud_sync_auto_pull),
        description = stringResource(R.string.cloud_sync_auto_pull_desc),
        isSwitch = true,
        switchOn = Configs.cloudSyncAutoPull,
        onToggle = { Configs.cloudSyncAutoPull = !Configs.cloudSyncAutoPull },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.CLOUD_SYNC,
        title = stringResource(R.string.ui_app_backup_enable),
        description = stringResource(R.string.ui_app_backup_enable_desc),
        isSwitch = true,
        switchOn = Configs.appBackupEnable,
        onToggle = { Configs.appBackupEnable = !Configs.appBackupEnable },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.CLOUD_SYNC,
        title = stringResource(R.string.cloud_sync_provider),
        value = Configs.cloudSyncProvider.label,
        subCategory = SettingsSubCategories.CLOUD_SYNC_PROVIDER,
    )
    when (Configs.cloudSyncProvider) {
        CloudSyncProvider.GITHUB_GIST -> {
            list += SettingsSearchEntry(
                category = SettingsCategories.CLOUD_SYNC,
                title = stringResource(R.string.cloud_sync_github_gist_id),
                value = Configs.cloudSyncGithubGistId,
            )
            list += SettingsSearchEntry(
                category = SettingsCategories.CLOUD_SYNC,
                title = stringResource(R.string.cloud_sync_github_gist_token),
            )
        }

        CloudSyncProvider.GITEE_GIST -> {
            list += SettingsSearchEntry(
                category = SettingsCategories.CLOUD_SYNC,
                title = stringResource(R.string.cloud_sync_gitee_gist_id),
                value = Configs.cloudSyncGiteeGistId,
            )
            list += SettingsSearchEntry(
                category = SettingsCategories.CLOUD_SYNC,
                title = stringResource(R.string.cloud_sync_gitee_gist_token),
            )
        }

        CloudSyncProvider.NETWORK_URL -> {
            list += SettingsSearchEntry(
                category = SettingsCategories.CLOUD_SYNC,
                title = stringResource(R.string.cloud_sync_network_url),
                value = Configs.cloudSyncNetworkUrl,
            )
        }

        CloudSyncProvider.LOCAL_FILE -> {
            list += SettingsSearchEntry(
                category = SettingsCategories.CLOUD_SYNC,
                title = stringResource(R.string.cloud_sync_local_file_path),
                value = Configs.cloudSyncLocalFilePath,
            )
        }

        CloudSyncProvider.WEBDAV -> {
            list += SettingsSearchEntry(
                category = SettingsCategories.CLOUD_SYNC,
                title = stringResource(R.string.cloud_sync_webdav_url),
                value = Configs.cloudSyncWebDavUrl,
            )
            list += SettingsSearchEntry(
                category = SettingsCategories.CLOUD_SYNC,
                title = stringResource(R.string.cloud_sync_webdav_username),
                value = Configs.cloudSyncWebDavUsername,
            )
            list += SettingsSearchEntry(
                category = SettingsCategories.CLOUD_SYNC,
                title = stringResource(R.string.cloud_sync_webdav_password),
            )
        }
    }

    // 权限
    list += SettingsSearchEntry(
        category = SettingsCategories.PERMISSIONS,
        title = stringResource(R.string.ui_permission_install_other_apps),
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.PERMISSIONS,
        title = stringResource(R.string.ui_permission_read_external_storage),
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.PERMISSIONS,
        title = stringResource(R.string.ui_permission_notification),
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.PERMISSIONS,
        title = stringResource(R.string.ui_permission_read_phone_state),
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.PERMISSIONS,
        title = stringResource(R.string.ui_permission_nearby_devices),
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
        title = stringResource(R.string.ui_debug_show_player_metadata),
        description = stringResource(R.string.ui_debug_show_player_metadata_desc),
        isSwitch = true,
        switchOn = Configs.debugShowVideoPlayerMetadata,
        onToggle = { Configs.debugShowVideoPlayerMetadata = !Configs.debugShowVideoPlayerMetadata },
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.DEBUG,
        title = stringResource(R.string.ui_debug_show_layout_grids),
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

    // 组件（下载管理）
    list += SettingsSearchEntry(
        category = SettingsCategories.COMPONENTS,
        title = stringResource(R.string.ui_python_service_runtime),
        description = stringResource(R.string.ui_python_service_runtime_desc),
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.COMPONENTS,
        title = stringResource(R.string.ui_php_service_runtime),
        description = stringResource(R.string.ui_php_service_runtime_desc),
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.COMPONENTS,
        title = stringResource(R.string.ui_cast_airplay_runtime),
        description = stringResource(R.string.ui_cast_airplay_runtime_desc),
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.COMPONENTS,
        title = stringResource(R.string.ui_components_sherpa),
        description = stringResource(R.string.ui_components_sherpa_desc),
    )
    list += SettingsSearchEntry(
        category = SettingsCategories.COMPONENTS,
        title = stringResource(R.string.ui_components_asr_models),
    )

    return list
}
