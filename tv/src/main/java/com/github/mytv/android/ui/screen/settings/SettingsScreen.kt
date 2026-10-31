package com.github.mytv.android.ui.screen.settings

import androidx.activity.compose.BackHandler
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsNetworkRetryIntervalScreen
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.navigation.NavController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import com.github.mytv.core.data.utils.Constants
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.entities.epg.EpgList
import com.github.mytv.core.data.entities.epgsource.EpgSourceList
import com.github.mytv.core.data.entities.iptvsource.IptvSourceList
import com.github.mytv.core.data.repositories.epg.EpgRepository
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsIptvSourceRefreshViewModel
import com.github.mytv.android.ui.material.Snackbar
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.screensold.update.UpdateRemindScreen
import com.github.mytv.android.ui.screen.settings.categories.SettingsAppScreen
import com.github.mytv.android.ui.screen.settings.categories.SettingsCloudSyncScreen
import com.github.mytv.android.ui.screen.settings.categories.SettingsControlScreen
import com.github.mytv.android.ui.screen.settings.categories.SettingsDebugScreen
import com.github.mytv.android.ui.screen.settings.categories.SettingsEpgScreen
import com.github.mytv.android.ui.screen.settings.categories.SettingsIptvScreen
import com.github.mytv.android.ui.screen.settings.categories.SettingsLogScreen
import com.github.mytv.android.ui.screen.settings.categories.SettingsNetworkScreen
import com.github.mytv.android.ui.screen.settings.categories.SettingsPermissionsScreen
import com.github.mytv.android.ui.screen.settings.categories.SettingsThemeScreen
import com.github.mytv.android.ui.screen.settings.categories.SettingsUiScreen
import com.github.mytv.android.ui.screen.settings.categories.SettingsUpdateScreen
import com.github.mytv.android.ui.screen.settings.categories.SettingsVideoPlayerScreen
import com.github.mytv.android.ui.screen.settings.categories.SettingsWebViewPlayerScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsChannelGroupVisibilityScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsCloudSyncProviderScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsDecoderInfoScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsChannelHiddenListScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsChannelPreviewParallelCountScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsUiLazyRenderIntervalScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsUiLazyRenderParallelCountScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsUiScreenOrientationScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsEpgRefreshTimeThresholdScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsEpgSourceScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsIptvHybridModeScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsUiControlSettingScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsGestureZonesScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsIptvSourceCacheTimeScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsIptvSourceScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsLanguageScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsStartupScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsNetworkRetryCountScreen
import com.github.mytv.android.ui.screen.settings.categories.SettingsComponentsScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsPythonServiceScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsUiDensityScaleRatioScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsUiFontScaleRatioScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsUiTimeShowModeScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsUiVideoPlayerSubtitleSettingsScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsUpdateChannelScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsVideoPlayerCoreScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsVideoPlayerConfigScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsVideoPlayerVolumeBalanceScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsWebViewCoreScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsWebViewLayerAccelScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsWebViewLoadingStyleScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsWebViewResolutionScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsWebViewUaPresetScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsVideoPlayerDisplayModeScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsVideoPlayerFrameRateFallbackScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsVideoPlayerEnhancementScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsVideoPlayerSeekToModeScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsVideoPlayerLoadTimeoutScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsVideoPlayerBufferTimeScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsVideoPlayerStallRetryScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsVideoPlayerASRScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsVideoPlayerTranslationScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsVideoPlayerTranslationEngineScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsVideoPlayerTranslationTargetLangScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsVideoPlayerTranslationStyleScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsVideoPlayerRenderModeScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsVideoPlayerRtspTransportScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsWebViewPlayerLoadTimeoutScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsVideoPlayerProxyRuleScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsVideoPlayerDecoderRegexScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsBackupScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsCastPanelScreen
import com.github.mytv.android.ui.screensold.videoplayer.player.RealtimeVulkanEnhancementRuntimeManager
import com.github.mytv.android.ui.screensold.videoplayer.player.RealtimeVulkanRuntimeKind
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.DevicePerformance
import com.github.mytv.android.ui.utils.FixedPane
import com.github.mytv.android.ui.utils.IptvSourceLoader
import com.github.mytv.android.ui.utils.OrientationPolicy
import com.github.mytv.android.ui.utils.PaneLayoutState
import com.github.mytv.android.ui.utils.PaneSplit
import com.github.mytv.android.ui.utils.PredictiveBackShift
import com.github.mytv.android.ui.utils.ifElse
import com.github.mytv.android.ui.utils.isPortraitLayout
import com.github.mytv.android.ui.utils.navigateSingleTop
import com.github.mytv.android.ui.utils.paneContainer
import com.github.mytv.android.ui.utils.predictiveBackExitTransition
import com.github.mytv.android.ui.utils.rememberPaneLayoutState
import com.github.mytv.android.R
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity

object SettingsScreen {
    const val START_DESTINATION = "startDestination"
}

@Composable
fun SettingsScreen(
    modifier: Modifier = Modifier,
    startDestinationProvider: () -> String? = { null },
    channelGroupListProvider: () -> ChannelGroupList = { ChannelGroupList() },
    settingsViewModel: SettingsViewModel = settingsVM,
    onCheckUpdate: () -> Unit = {},
    onReload: () -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val coroutineScope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        settingsViewModel.refresh()
    }
    val context = LocalContext.current
    val navController = rememberNavController()
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val panelDuration = dynamicCinema.motion.panelDurationMillis
    val predictiveShiftPx = with(LocalDensity.current) { PredictiveBackShift.roundToPx() }
    val currentBackStackEntry by navController.currentBackStackEntryAsState()
    // 有可弹出的设置页时，预测性返回交给 NavHost：手势期间它会同时组合上一级页面。
    val innerNavHostCanPop = currentBackStackEntry != null && navController.previousBackStackEntry != null

    // 大屏左右两栏：左栏固定 400dp 是竖屏分类列表，右栏是下面的 NavHost，只显示分类页及其子页；
    // 有折痕时以折痕为界。上下分（桌上姿态）沿用单栏。
    val isPortrait = isPortraitLayout()
    val paneLayoutState = rememberPaneLayoutState(FixedPane.START)
    val isSideBySide = isPortrait && paneLayoutState.split == PaneSplit.SIDE_BY_SIDE
    val isSideBySideState = rememberUpdatedState(isSideBySide)
    // 返回上一页；左右两栏且右栏已在根页（见 isAtPaneRoot）时直接退出设置，右栏不露出分类列表
    val navigateUpInPane: () -> Unit = {
        if (isSideBySideState.value && navController.isAtPaneRoot()) onBackPressed() else navController.navigateUp()
    }
    // 左栏点分类：只换右栏的分类页，右栏返回栈保持 [起始页, 分类页, 子页…]；右栏正显示这个分类时不重建
    val toPaneCategory: (SettingsCategories) -> Unit = { category ->
        if (navController.currentDestination?.route != category.name || !navController.isAtPaneRoot()) {
            navController.navigate(category.name) {
                // 起始页是分类列表时保留它（回到单栏后返回键回列表）；从深链子页进入时清空整栈，返回直接退出设置
                if (navController.graph.startDestinationRoute == "categories") {
                    popUpTo(navController.graph.startDestinationId)
                } else {
                    popUpTo(navController.graph.id)
                }
                launchSingleTop = true
            }
        }
    }
    // 左右两栏时右栏不显示分类列表 / 搜索：换成竖屏分类列表的第一项
    val currentRoute = currentBackStackEntry?.destination?.route
    LaunchedEffect(isSideBySide, currentRoute) {
        if (isSideBySide && (currentRoute == "categories" || currentRoute == "search")) {
            toPaneCategory(PortraitSettingsGroups.first().second.first())
        }
    }

    // NavHost 在各形态下都是同一个调用点（SettingsPanes 的第一个子项）：旋转、折叠 / 展开时返回栈与页面状态不丢
    val settingsNavHost: @Composable () -> Unit = {
        NavHost(
            navController = navController,
            predictivePopExitTransition = { edge -> predictiveBackExitTransition(edge, predictiveShiftPx) },
            enterTransition = { if (DevicePerformance.isLowPerformance) EnterTransition.None else fadeIn(animationSpec = tween(panelDuration)) },
            exitTransition = { if (DevicePerformance.isLowPerformance) ExitTransition.None else fadeOut(animationSpec = tween(panelDuration)) },
            popEnterTransition = { if (DevicePerformance.isLowPerformance) EnterTransition.None else fadeIn(animationSpec = tween(panelDuration)) },
            popExitTransition = { if (DevicePerformance.isLowPerformance) ExitTransition.None else fadeOut(animationSpec = tween(panelDuration)) },
            startDestination = startDestinationProvider() ?: "categories",
            builder = {
                composable(route = "categories") {
                    // 左右两栏时分类列表在左栏，右栏这一页留空，随即换成第一个分类（见上方 LaunchedEffect）
                    if (!isSideBySideState.value) {
                        SettingsCategoriesScreen(
                            toSettingsCategoryScreen = { navController.navigateSingleTop(it.name) },
                            toSettingsSubCategoryScreen = { navController.navigateSingleTop(it.name) },
                            onOpenSearch = { navController.navigateSingleTop("search") },
                            onBackPressed = onBackPressed,
                        )
                    }
                }

                composable(route = "search") {
                    if (!isSideBySideState.value) {
                        SettingsSearchScreen(
                            onOpenSubCategory = { navController.navigateSingleTop(it.name) },
                            onOpenCategory = { navController.navigateSingleTop(it.name) },
                            onBackPressed = navigateUpInPane,
                        )
                    }
                }

                composable(SettingsCategories.APP.name) {
                    SettingsAppScreen(
                        toLanguageScreen  = { navController.navigateSingleTop(SettingsSubCategories.APP_LANGUAGE.name) },
                        toStartupScreen = { navController.navigateSingleTop(SettingsSubCategories.APP_STARTUP_PAGE.name) },
                        toCastPanelScreen = { navController.navigateSingleTop(SettingsSubCategories.CAST_PANEL.name) },
                        toBackupScreen = { navController.navigateSingleTop(SettingsSubCategories.APP_BACKUP.name) },
                        onReload = onReload,
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsCategories.IPTV.name) {
                    SettingsIptvScreen(
                        channelGroupListProvider = channelGroupListProvider,
                        toIptvSourceScreen = { navController.navigateSingleTop(SettingsSubCategories.IPTV_SOURCE.name) },
                        toIptvSourceCacheTimeScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.IPTV_SOURCE_CACHE_TIME.name)
                        },
                        toChannelGroupVisibilityScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.CHANNEL_GROUP_VISIBILITY.name)
                        },
                        toChannelHiddenListScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.CHANNEL_HIDDEN_LIST.name)
                        },
                        toIptvHybridModeScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.IPTV_HYBRID_MODE.name)
                        },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsCategories.SERVICE.name) {
                    SettingsPythonServiceScreen(
                        toComponentsScreen = {
                            navController.navigateSingleTop(SettingsCategories.COMPONENTS.name)
                        },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsCategories.EPG.name) {
                    SettingsEpgScreen(
                        toEpgSourceScreen = { navController.navigateSingleTop(SettingsSubCategories.EPG_SOURCE.name) },
                        toEpgRefreshTimeThresholdScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.EPG_REFRESH_TIME_THRESHOLD.name)
                        },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsCategories.UI.name) {
                    SettingsUiScreen(
                        toUiTimeShowModeScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.UI_TIME_SHOW_MODE.name)
                        },
                        toUiDensityScaleRatioScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.UI_DENSITY_SCALE_RATIO.name)
                        },
                        toUiFontScaleRatioScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.UI_FONT_SCALE_RATIO.name)
                        },
                        toUiScreenOrientationScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.UI_SCREEN_ORIENTATION.name)
                        },
                        toUiVideoPlayerSubtitleSettingsScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.UI_VIDEO_PLAYER_SUBTITLE.name)
                        },
                        toChannelPreviewParallelCountScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.UI_CHANNEL_PREVIEW_PARALLEL_COUNT.name)
                        },
                        toUiLazyRenderParallelCountScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.UI_LAZY_RENDER_PARALLEL_COUNT.name)
                        },
                        toUiLazyRenderIntervalScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.UI_LAZY_RENDER_INTERVAL.name)
                        },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsCategories.NETWORK.name) {
                    SettingsNetworkScreen(
                        settingsViewModel = settingsViewModel,
                        toNetworkRetryCountScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.NETWORK_RETRY_COUNT.name)
                        },
                        toNetworkRetryIntervalScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.NETWORK_RETRY_INTERVAL.name)
                        },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsCategories.CONTROL.name) {
                    SettingsControlScreen(
                        settingsViewModel = settingsViewModel,
                        toUiControlActionSettingsScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.UI_CONTROL_ACTION.name)
                        },
                        toGestureZonesScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.UI_GESTURE_ZONES.name)
                        },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsCategories.VIDEO_PLAYER.name) {
                    SettingsVideoPlayerScreen(
                        toVideoPlayerConfigScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.VIDEO_PLAYER_CONFIG.name)
                        },
                        toVideoPlayerCoreScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.VIDEO_PLAYER_CORE.name)
                        },
                        toVideoPlayerVolumeBalanceScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.VIDEO_PLAYER_VOLUME_BALANCE.name)
                        },
                        toVideoPlayerRenderModeScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.VIDEO_PLAYER_RENDER_MODE.name)
                        },
                        toVideoPlayerRtspTransportScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.VIDEO_PLAYER_RTSP_TRANSPORT.name)
                        },
                        toVideoPlayerDisplayModeScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.VIDEO_PLAYER_DISPLAY_MODE.name)
                        },
                        toVideoPlayerSeekToModeScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.VIDEO_PLAYER_SEEKTO_MODE.name)
                        },
                        toVideoPlayerFrameRateFallbackScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.VIDEO_PLAYER_FRAME_RATE_FALLBACK.name)
                        },
                        toVideoPlayerEnhancementScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.VIDEO_PLAYER_ENHANCEMENT.name)
                        },
                        toVideoPlayerLoadTimeoutScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.VIDEO_PLAYER_LOAD_TIMEOUT.name)
                        },
                        toVideoPlayerBufferTimeScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.VIDEO_PLAYER_BUFFER_TIME.name)
                        },
                        toVideoPlayerStallRetryScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.VIDEO_PLAYER_STALL_RETRY.name)
                        },
                        toVideoPlayerASRScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.VIDEO_PLAYER_ASR.name)
                        },
                        toVideoPlayerTranslationScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.VIDEO_PLAYER_TRANSLATION.name)
                        },
                        toVideoPlayerDecoderRegexScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.VIDEO_PLAYER_DECODER_REGEX.name)
                        },
                        toVideoPlayerProxyRuleScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.VIDEO_PLAYER_PROXY_RULES.name)
                        },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsCategories.WEBVIEW_PLAYER.name) {
                    SettingsWebViewPlayerScreen(
                        toWebViewCoreScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.WEBVIEW_CORE.name)
                        },
                        toWebViewLoadTimeoutScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.WEBVIEW_PLAYER_LOAD_TIMEOUT.name)
                        },
                        toWebViewLoadingStyleScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.WEBVIEW_LOADING_STYLE.name)
                        },
                        toWebViewResolutionScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.WEBVIEW_RESOLUTION.name)
                        },
                        toWebViewUaPresetScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.WEBVIEW_UA_PRESET.name)
                        },
                        toWebViewLayerAccelScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.WEBVIEW_LAYER_ACCEL.name)
                        },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsCategories.UPDATE.name) {
                    SettingsUpdateScreen(
                        toUpdateChannelScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.UPDATE_CHANNEL.name)
                        },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsCategories.THEME.name) {
                    SettingsThemeScreen(
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsCategories.CLOUD_SYNC.name) {
                    SettingsCloudSyncScreen(
                        toCloudSyncProviderScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.CLOUD_SYNC_PROVIDER.name)
                        },
                        onReload = onReload,
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsCategories.DEBUG.name) {
                    SettingsDebugScreen(
                        toUiSettingsDecoderInfoScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.UI_SETTINGS_DECODER_INFO.name)
                        },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsCategories.LOG.name) {
                    SettingsLogScreen(
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsCategories.PERMISSIONS.name) {
                    SettingsPermissionsScreen(
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.APP_LANGUAGE.name) {
                    SettingsLanguageScreen(
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.APP_STARTUP_PAGE.name) {
                    SettingsStartupScreen(
                        currentStartupPage = Configs.appStartupScreen,
                        onSelect = {
                            Configs.appStartupScreen = it
                        },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.IPTV_SOURCE.name) {
                    SettingsIptvSourceScreen(
                        currentIptvSourceProvider = { settingsViewModel.iptvSourceCurrent },
                        iptvSourceListProvider = { settingsViewModel.iptvSourceList },
                        onSetCurrent = {
                            settingsViewModel.iptvSourceCurrent = it
                            settingsViewModel.iptvChannelLastPlay = Channel.EMPTY
                            settingsViewModel.iptvChannelLastPlayLineIdx = 0
                            onReload()
                        },
                        onDelete = {
                            settingsViewModel.iptvSourceList =
                                IptvSourceList(settingsViewModel.iptvSourceList - it)
                        },
                        onClearCache = {
                            coroutineScope.launch {
                                IptvSourceLoader.clearCache(it)
                                SettingsIptvSourceRefreshViewModel.instance?.iptvSourceDetails?.remove(it.hashCode())
                                Snackbar.show("${context.getString(R.string.ui_cache_cleared)}")
                            }
                        },
                        onAddIptvSource = { source ->
                            settingsViewModel.iptvSourceList =
                                IptvSourceList(settingsViewModel.iptvSourceList + source)
                            settingsViewModel.iptvSourceCurrent = source
                            settingsViewModel.iptvChannelLastPlay = Channel.EMPTY
                            settingsViewModel.iptvChannelLastPlayLineIdx = 0
                            onReload()
                        },
                        onUpdateIptvSource = { original, updated ->
                            // 按 name+url 身份替换；编辑当前源时清空最近播放，避免还原到已变更的旧频道
                            val isCurrent = settingsViewModel.iptvSourceCurrent == original
                            settingsViewModel.iptvSourceList = IptvSourceList(
                                settingsViewModel.iptvSourceList.map { if (it == original) updated else it }
                            )
                            if (isCurrent) {
                                settingsViewModel.iptvChannelLastPlay = Channel.EMPTY
                                settingsViewModel.iptvChannelLastPlayLineIdx = 0
                            }
                            onReload()
                        },
                        onMoveIptvSource = { source, offset ->
                            // 当前源按 name+url 找回（见 Configs.iptvSourceList），调整顺序不影响当前选择
                            val list = settingsViewModel.iptvSourceList.toMutableList()
                            val from = list.indexOf(source)
                            val to = from + offset
                            if (from >= 0 && to in list.indices) {
                                list.add(to, list.removeAt(from))
                                settingsViewModel.iptvSourceList = IptvSourceList(list)
                            }
                        },
                        refresh = {
                            settingsViewModel.iptvSourceList = Configs.iptvSourceList
                        },
                        onBackPressed = {
                            if (!navController.navigateUp()) onBackPressed()
                        },
                    )
                }

                composable(SettingsSubCategories.IPTV_SOURCE_CACHE_TIME.name) {
                    SettingsIptvSourceCacheTimeScreen(
                        cacheTimeProvider = { Configs.iptvSourceCacheTime },
                        onCacheTimeChanged = {
                            Configs.iptvSourceCacheTime = it
                            navController.navigateUp()
                        },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.UI_CONTROL_ACTION.name) {
                    SettingsUiControlSettingScreen(
                        keyDownEventUpProvider = { Configs.keyDownEventUp },
                        onkeyDownEventUpChanged = {
                            Configs.keyDownEventUp = it
                        },
                        keyDownEventDownProvider = { Configs.keyDownEventDown },
                        onkeyDownEventDownChanged = {
                            Configs.keyDownEventDown = it
                        },
                        keyDownEventLeftProvider = { Configs.keyDownEventLeft },
                        onkeyDownEventLeftChanged = {
                            Configs.keyDownEventLeft = it
                        },
                        keyDownEventRightProvider = { Configs.keyDownEventRight },
                        onkeyDownEventRightChanged = {
                            Configs.keyDownEventRight = it
                        },
                        keyDownEventSelectProvider = { Configs.keyDownEventSelect },
                        onkeyDownEventSelectChanged = {
                            Configs.keyDownEventSelect = it
                        },
                        keyDownEventLongSelectProvider = { Configs.keyDownEventLongSelect },
                        onkeyDownEventLongSelectChanged = {
                            Configs.keyDownEventLongSelect = it
                        },
                        keyDownEventLongUpProvider = { Configs.keyDownEventLongUp },
                        onkeyDownEventLongUpChanged = {
                            Configs.keyDownEventLongUp = it
                        },
                        keyDownEventLongDownProvider = { Configs.keyDownEventLongDown },
                        onkeyDownEventLongDownChanged = {
                            Configs.keyDownEventLongDown = it
                        },
                        keyDownEventLongLeftProvider = { Configs.keyDownEventLongLeft },
                        onkeyDownEventLongLeftChanged = {
                            Configs.keyDownEventLongLeft = it
                        },
                        keyDownEventLongRightProvider = { Configs.keyDownEventLongRight },
                        onkeyDownEventLongRightChanged = {
                            Configs.keyDownEventLongRight = it
                        },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.UI_GESTURE_ZONES.name) {
                    SettingsGestureZonesScreen(
                        leftActionProvider = { Configs.gestureZoneLeftAction },
                        onLeftActionChanged = { Configs.gestureZoneLeftAction = it },
                        middleActionProvider = { Configs.gestureZoneMiddleAction },
                        onMiddleActionChanged = { Configs.gestureZoneMiddleAction = it },
                        rightActionProvider = { Configs.gestureZoneRightAction },
                        onRightActionChanged = { Configs.gestureZoneRightAction = it },
                        reverseChannelProvider = { Configs.gestureReverseChannelDirection },
                        onReverseChannelChanged = { Configs.gestureReverseChannelDirection = it },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.CHANNEL_GROUP_VISIBILITY.name) {
                    SettingsChannelGroupVisibilityScreen(
                        channelGroupListProvider = channelGroupListProvider,
                        channelGroupNameHiddenListProvider = { Configs.iptvChannelGroupHiddenList },
                        onChannelGroupNameHiddenListChange = {
                            // 过滤结果由 MainViewModel 监听该配置就地重算，返回键照常回上一页
                            Configs.iptvChannelGroupHiddenList = it
                        },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.CHANNEL_HIDDEN_LIST.name) {
                    SettingsChannelHiddenListScreen(
                        channelHiddenListProvider = { Configs.iptvChannelHiddenList.toList() },
                        onChannelHiddenListChange = {
                            Configs.iptvChannelHiddenList = it.toSet()
                        },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.IPTV_HYBRID_MODE.name) {
                    SettingsIptvHybridModeScreen(
                        hybridModeProvider = { Configs.iptvHybridMode },
                        onHybridModeChanged = {
                            Configs.iptvHybridMode = it
                            navController.navigateUp()
                        },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.EPG_SOURCE.name) {
                    SettingsEpgSourceScreen(
                        currentEpgSourceProvider = { settingsViewModel.epgSourceCurrent },
                        epgSourceListProvider = { settingsViewModel.epgSourceList },
                        onSetCurrent = {
                            settingsViewModel.epgSourceCurrent = it
                            onReload()
                        },
                        onDelete = {
                            settingsViewModel.epgSourceList =
                                EpgSourceList(settingsViewModel.epgSourceList - it)
                        },
                        onClearCache = {
                            coroutineScope.launch {
                                EpgRepository(it).clearCache()
                                EpgList.clearCache()
                                Snackbar.show("${context.getString(R.string.ui_cache_cleared)}")
                            }
                        },
                        onAddEpgSource = {
                            settingsViewModel.epgSourceList = EpgSourceList(settingsViewModel.epgSourceList + it)
                        },
                        onUpdateEpgSource = { original, updated ->
                            // 与网页面板一致：编辑的是当前节目单时一并更新当前项，并重新加载
                            val isCurrent = settingsViewModel.epgSourceCurrent == original
                            settingsViewModel.epgSourceList = EpgSourceList(
                                settingsViewModel.epgSourceList.map { if (it == original) updated else it }
                            )
                            if (isCurrent) {
                                settingsViewModel.epgSourceCurrent = updated
                                onReload()
                            }
                        },
                        onMoveEpgSource = { source, offset ->
                            val list = settingsViewModel.epgSourceList.toMutableList()
                            val from = list.indexOf(source)
                            val to = from + offset
                            if (from >= 0 && to in list.indices) {
                                list.add(to, list.removeAt(from))
                                settingsViewModel.epgSourceList = EpgSourceList(list)
                            }
                        },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.EPG_REFRESH_TIME_THRESHOLD.name) {
                    SettingsEpgRefreshTimeThresholdScreen(
                        timeThresholdProvider = { Configs.epgRefreshTimeThreshold },
                        onTimeThresholdChanged = { Configs.epgRefreshTimeThreshold = it },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.UI_TIME_SHOW_MODE.name) {
                    SettingsUiTimeShowModeScreen(
                        timeShowModeProvider = { Configs.uiTimeShowMode },
                        onTimeShowModeChanged = {
                            Configs.uiTimeShowMode = it
                            navController.navigateUp()
                        },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.UI_SCREEN_ORIENTATION.name) {
                    SettingsUiScreenOrientationScreen(
                        orientationProvider = { Configs.uiScreenOrientation },
                        onOrientationChanged = {
                            Configs.uiScreenOrientation = it
                            OrientationPolicy.applyTo(context)
                            navController.navigateUp()
                        },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.UI_CHANNEL_PREVIEW_PARALLEL_COUNT.name) {
                    SettingsChannelPreviewParallelCountScreen(
                        parallelCountProvider = { Configs.channelPreviewParallelCount },
                        onParallelCountChanged = {
                            Configs.channelPreviewParallelCount = it
                            com.github.mytv.core.util.utils.M3u8AnalysisUtil.updateParallelCount()
                            navController.navigateUp()
                        },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.UI_LAZY_RENDER_PARALLEL_COUNT.name) {
                    SettingsUiLazyRenderParallelCountScreen(
                        parallelCountProvider = { Configs.uiLazyRenderParallelCount },
                        onParallelCountChanged = {
                            Configs.uiLazyRenderParallelCount = it
                            navController.navigateUp()
                        },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.UI_LAZY_RENDER_INTERVAL.name) {
                    SettingsUiLazyRenderIntervalScreen(
                        intervalProvider = { Configs.uiLazyRenderInterval },
                        onIntervalChanged = {
                            Configs.uiLazyRenderInterval = it
                            navController.navigateUp()
                        },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.UI_DENSITY_SCALE_RATIO.name) {
                    SettingsUiDensityScaleRatioScreen(
                        scaleRatioProvider = { Configs.uiDensityScaleRatio },
                        onScaleRatioChanged = { Configs.uiDensityScaleRatio = it },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.UI_FONT_SCALE_RATIO.name) {
                    SettingsUiFontScaleRatioScreen(
                        scaleRatioProvider = { Configs.uiFontScaleRatio },
                        onScaleRatioChanged = { Configs.uiFontScaleRatio = it },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.UI_VIDEO_PLAYER_SUBTITLE.name) {
                    SettingsUiVideoPlayerSubtitleSettingsScreen(
                        subtitleSettingsProvider = { settingsViewModel.uiVideoPlayerSubtitle },
                        onSubtitleSettingsChanged = {
                            settingsViewModel.uiVideoPlayerSubtitle = it
                            // navController.navigateUp()
                        },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.NETWORK_RETRY_COUNT.name) {
                    SettingsNetworkRetryCountScreen(
                        countProvider = { Configs.networkRetryCount },
                        onCountChanged = { count ->
                            Configs.networkRetryCount = count
                            navController.navigateUp()
                        },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.NETWORK_RETRY_INTERVAL.name) {
                    SettingsNetworkRetryIntervalScreen(
                        intervalProvider = { Configs.networkRetryInterval },
                        onIntervalChanged = { interval ->
                            Configs.networkRetryInterval = interval
                            navController.navigateUp()
                        },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.VIDEO_PLAYER_CONFIG.name) {
                    SettingsVideoPlayerConfigScreen(
                        configProvider = { Configs.videoPlayerDecoderConfig },
                        onConfigChanged = {
                            Configs.videoPlayerDecoderConfig = it
                            Configs.videoPlayerDecoderConfigDeviceList = Configs.VideoPlayerDecoderConfigList()
                            navController.navigateUp()
                        },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.VIDEO_PLAYER_CORE.name) {
                    SettingsVideoPlayerCoreScreen(
                        coreProvider = { Configs.globalVideoPlayerCore },
                        onCoreChanged = {
                            Configs.globalVideoPlayerCore = it
                            navController.navigateUp()
                        },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsCategories.COMPONENTS.name) {
                    SettingsComponentsScreen(
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.VIDEO_PLAYER_VOLUME_BALANCE.name) {
                    SettingsVideoPlayerVolumeBalanceScreen(
                        levelProvider = { settingsViewModel.videoPlayerVolumeBalanceLevel },
                        onLevelChanged = {
                            settingsViewModel.videoPlayerVolumeBalanceLevel = it
                            navController.navigateUp()
                        },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.WEBVIEW_CORE.name) {
                    SettingsWebViewCoreScreen(
                        coreProvider = { Configs.webViewCore },
                        onCoreChanged = {
                            Configs.webViewCore = it
                            navController.navigateUp()
                        },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.WEBVIEW_LOADING_STYLE.name) {
                    SettingsWebViewLoadingStyleScreen(
                        styleProvider = { Configs.webViewLoadingStyle },
                        onStyleChanged = {
                            Configs.webViewLoadingStyle = it
                            navController.navigateUp()
                        },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.WEBVIEW_RESOLUTION.name) {
                    SettingsWebViewResolutionScreen(
                        resolutionProvider = { Configs.webViewResolution },
                        onResolutionChanged = {
                            Configs.webViewResolution = it
                            navController.navigateUp()
                        },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.WEBVIEW_UA_PRESET.name) {
                    SettingsWebViewUaPresetScreen(
                        uaPresetProvider = { Configs.webViewUaPreset },
                        onUaPresetChanged = {
                            Configs.webViewUaPreset = it
                            navController.navigateUp()
                        },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.WEBVIEW_LAYER_ACCEL.name) {
                    SettingsWebViewLayerAccelScreen(
                        layerAccelProvider = { Configs.webViewLayerAccel },
                        onLayerAccelChanged = {
                            Configs.webViewLayerAccel = it
                            navController.navigateUp()
                        },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.VIDEO_PLAYER_RENDER_MODE.name) {
                    SettingsVideoPlayerRenderModeScreen(
                        renderModeProvider = { Configs.videoPlayerRenderMode },
                        onRenderModeChanged = {
                            Configs.videoPlayerRenderMode = it
                            navController.navigateUp()
                        },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.VIDEO_PLAYER_RTSP_TRANSPORT.name) {
                    SettingsVideoPlayerRtspTransportScreen(
                        transportProvider = { Configs.videoPlayerRtspTransport },
                        onTransportChanged = {
                            Configs.videoPlayerRtspTransport = it
                            navController.navigateUp()
                        },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.VIDEO_PLAYER_DISPLAY_MODE.name) {
                    SettingsVideoPlayerDisplayModeScreen(
                        displayModeProvider = { Configs.videoPlayerDisplayMode },
                        onDisplayModeChanged = {
                            Configs.videoPlayerDisplayMode = it
                            navController.navigateUp()
                        },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.VIDEO_PLAYER_SEEKTO_MODE.name) {
                    SettingsVideoPlayerSeekToModeScreen(
                        seekToModeProvider = { Configs.videoPlayerSeekToMode },
                        onSeekToModeChanged = {
                            Configs.videoPlayerSeekToMode = it
                            navController.navigateUp()
                        },
                        epgTimelineProvider = { Configs.videoPlayerEpgTimeline },
                        onEpgTimelineChanged = { Configs.videoPlayerEpgTimeline = it },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.VIDEO_PLAYER_FRAME_RATE_FALLBACK.name) {
                    SettingsVideoPlayerFrameRateFallbackScreen(
                        fallbackProvider = { Configs.videoPlayerFrameRateFallback },
                        onFallbackChanged = {
                            Configs.videoPlayerFrameRateFallback = it
                            navController.navigateUp()
                        },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.VIDEO_PLAYER_ENHANCEMENT.name) {
                    SettingsVideoPlayerEnhancementScreen(
                        superResolutionProvider = { Configs.globalVideoPlayerSuperResolutionMode },
                        onSuperResolutionChanged = {
                            Configs.globalVideoPlayerSuperResolutionMode = it
                            Configs.videoPlayerSuperResolutionMode = it
                            if (it == Configs.VideoPlayerSuperResolutionMode.REAL_ESRGAN_VULKAN) {
                                RealtimeVulkanEnhancementRuntimeManager.requestDownload(
                                    RealtimeVulkanRuntimeKind.REAL_ESRGAN,
                                )
                            }
                            navController.navigateUp()
                        },
                        frameInterpolationProvider = { Configs.globalVideoPlayerFrameInterpolationMode },
                        onFrameInterpolationChanged = {
                            Configs.globalVideoPlayerFrameInterpolationMode = it
                            Configs.videoPlayerFrameInterpolationMode = it
                            if (it == Configs.VideoPlayerFrameInterpolationMode.RIFE_VULKAN) {
                                RealtimeVulkanEnhancementRuntimeManager.requestDownload(
                                    RealtimeVulkanRuntimeKind.RIFE,
                                )
                            }
                            navController.navigateUp()
                        },
                        interpolationTargetFpsProvider = {
                            Configs.globalVideoPlayerInterpolationTargetFps
                        },
                        onInterpolationTargetFpsChanged = {
                            Configs.globalVideoPlayerInterpolationTargetFps = it
                            Configs.videoPlayerInterpolationTargetFps = it
                            navController.navigateUp()
                        },
                        aiExecutionBackendProvider = {
                            Configs.globalVideoPlayerAiExecutionBackend
                        },
                        onAiExecutionBackendChanged = {
                            Configs.globalVideoPlayerAiExecutionBackend = it
                            Configs.videoPlayerAiExecutionBackend = it
                            navController.navigateUp()
                        },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.VIDEO_PLAYER_LOAD_TIMEOUT.name) {
                    SettingsVideoPlayerLoadTimeoutScreen(
                        timeoutProvider = { Configs.videoPlayerLoadTimeout },
                        onTimeoutChanged = {
                            Configs.videoPlayerLoadTimeout = it
                            navController.navigateUp()
                        },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.WEBVIEW_PLAYER_LOAD_TIMEOUT.name) {
                    SettingsWebViewPlayerLoadTimeoutScreen(
                        timeoutProvider = { Configs.webViewLoadTimeout },
                        onTimeoutChanged = {
                            Configs.webViewLoadTimeout = it
                            navController.navigateUp()
                        },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.VIDEO_PLAYER_BUFFER_TIME.name) {
                    SettingsVideoPlayerBufferTimeScreen(
                        bufferTimeProvider = { Configs.videoPlayerBufferTime },
                        onBufferTimeChanged = {
                            Configs.videoPlayerBufferTime = it
                            navController.navigateUp()
                        },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.VIDEO_PLAYER_STALL_RETRY.name) {
                    SettingsVideoPlayerStallRetryScreen(
                        timeoutProvider = { Configs.videoPlayerStallRetryTimeout },
                        onTimeoutChanged = {
                            Configs.videoPlayerStallRetryTimeout = it
                            navController.navigateUp()
                        },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.VIDEO_PLAYER_ASR.name) {
                    SettingsVideoPlayerASRScreen(
                        asrEnabledProvider = { Configs.videoPlayerRealTimeASR },
                        onASREnabledChanged = { enabled ->
                            Configs.videoPlayerRealTimeASR = enabled
                            if (enabled && !com.github.mytv.android.ui.screensold.videoplayer.player.SherpaNativeLoader.isLoaded()) {
                                GlobalScope.launch(Dispatchers.IO) {
                                    com.github.mytv.android.ui.screensold.videoplayer.player.SherpaNativeLoader.ensureLoaded()
                                }
                            }
                        },
                        selectedModelProvider = { Configs.videoPlayerASRModel },
                        onSelectedModelChanged = {
                            Configs.videoPlayerASRModel = it
                        },
                        onDownloadModel = { modelId ->
                            val model = com.github.mytv.android.ui.screensold.videoplayer.player.ASRModels.findById(modelId) ?: return@SettingsVideoPlayerASRScreen
                            GlobalScope.launch(Dispatchers.IO) {
                                com.github.mytv.android.ui.screensold.videoplayer.player.ASRModelManager.downloadModel(model)
                            }
                        },
                        onDeleteModel = { modelId ->
                            val model = com.github.mytv.android.ui.screensold.videoplayer.player.ASRModels.findById(modelId) ?: return@SettingsVideoPlayerASRScreen
                            if (Configs.videoPlayerASRModel == modelId) {
                                Configs.videoPlayerASRModel = ""
                            }
                            com.github.mytv.android.ui.screensold.videoplayer.player.ASRModelManager.deleteModel(model)
                        },
                        asrModeProvider = { Configs.videoPlayerASRMode },
                        onASRModeChanged = { Configs.videoPlayerASRMode = it },
                        leadTimeMsProvider = { Configs.videoPlayerASRLeadTimeMs },
                        onLeadTimeMsChanged = { Configs.videoPlayerASRLeadTimeMs = it },
                        autoStreamingFallbackProvider = { Configs.videoPlayerASRAutoStreamingFallback },
                        onAutoStreamingFallbackChanged = { Configs.videoPlayerASRAutoStreamingFallback = it },
                        silenceThresholdMsProvider = { Configs.videoPlayerASRSilenceThresholdMs },
                        onSilenceThresholdMsChanged = { Configs.videoPlayerASRSilenceThresholdMs = it },
                        vadTypeProvider = { Configs.videoPlayerASRVadType },
                        onVadTypeChanged = { Configs.videoPlayerASRVadType = it },
                        geminiApiKeyProvider = { Configs.videoPlayerASRGeminiApiKey },
                        onGeminiApiKeyChanged = { Configs.videoPlayerASRGeminiApiKey = it },
                        geminiEndpointProvider = { Configs.videoPlayerASRGeminiEndpoint },
                        onGeminiEndpointChanged = { Configs.videoPlayerASRGeminiEndpoint = it },
                        aliyunApiKeyProvider = { Configs.videoPlayerASRAliyunApiKey },
                        onAliyunApiKeyChanged = { Configs.videoPlayerASRAliyunApiKey = it },
                        aliyunEndpointProvider = { Configs.videoPlayerASRAliyunEndpoint },
                        onAliyunEndpointChanged = { Configs.videoPlayerASRAliyunEndpoint = it },
                        sonioxApiKeyProvider = { Configs.videoPlayerASRSonioxApiKey },
                        onSonioxApiKeyChanged = { Configs.videoPlayerASRSonioxApiKey = it },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.VIDEO_PLAYER_TRANSLATION.name) {
                    SettingsVideoPlayerTranslationScreen(
                        engineProvider = { Configs.videoPlayerASRTranslationEngine },
                        toTranslationEngineScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.VIDEO_PLAYER_TRANSLATION_ENGINE.name)
                        },
                        targetLangProvider = { Configs.videoPlayerASRTranslationTargetLang },
                        toTranslationTargetLangScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.VIDEO_PLAYER_TRANSLATION_TARGET_LANG.name)
                        },
                        fontScaleProvider = { Configs.videoPlayerASRTranslationFontScale },
                        colorProvider = { Configs.videoPlayerASRTranslationColor },
                        toTranslationStyleScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.VIDEO_PLAYER_TRANSLATION_STYLE.name)
                        },
                        hideOriginalProvider = { Configs.videoPlayerASRTranslationHideOriginal },
                        onHideOriginalChanged = { Configs.videoPlayerASRTranslationHideOriginal = it },
                        tencentSecretIdProvider = { Configs.videoPlayerASRTranslationTencentSecretId },
                        onTencentSecretIdChanged = { Configs.videoPlayerASRTranslationTencentSecretId = it },
                        tencentSecretKeyProvider = { Configs.videoPlayerASRTranslationTencentSecretKey },
                        onTencentSecretKeyChanged = { Configs.videoPlayerASRTranslationTencentSecretKey = it },
                        baiduAppIdProvider = { Configs.videoPlayerASRTranslationBaiduAppId },
                        onBaiduAppIdChanged = { Configs.videoPlayerASRTranslationBaiduAppId = it },
                        baiduSecretKeyProvider = { Configs.videoPlayerASRTranslationBaiduSecretKey },
                        onBaiduSecretKeyChanged = { Configs.videoPlayerASRTranslationBaiduSecretKey = it },
                        mtranserverUrlProvider = { Configs.videoPlayerASRTranslationMTranServerUrl },
                        onMTranServerUrlChanged = { Configs.videoPlayerASRTranslationMTranServerUrl = it },
                        mtranserverTokenProvider = { Configs.videoPlayerASRTranslationMTranServerToken },
                        onMTranServerTokenChanged = { Configs.videoPlayerASRTranslationMTranServerToken = it },
                        youdaoAppKeyProvider = { Configs.videoPlayerASRTranslationYoudaoAppKey },
                        onYoudaoAppKeyChanged = { Configs.videoPlayerASRTranslationYoudaoAppKey = it },
                        youdaoAppSecretProvider = { Configs.videoPlayerASRTranslationYoudaoAppSecret },
                        onYoudaoAppSecretChanged = { Configs.videoPlayerASRTranslationYoudaoAppSecret = it },
                        microsoftKeyProvider = { Configs.videoPlayerASRTranslationMicrosoftKey },
                        onMicrosoftKeyChanged = { Configs.videoPlayerASRTranslationMicrosoftKey = it },
                        microsoftRegionProvider = { Configs.videoPlayerASRTranslationMicrosoftRegion },
                        onMicrosoftRegionChanged = { Configs.videoPlayerASRTranslationMicrosoftRegion = it },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.VIDEO_PLAYER_TRANSLATION_ENGINE.name) {
                    SettingsVideoPlayerTranslationEngineScreen(
                        engineProvider = { Configs.videoPlayerASRTranslationEngine },
                        onEngineChanged = {
                            Configs.videoPlayerASRTranslationEngine = it
                            navController.navigateUp()
                        },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.VIDEO_PLAYER_TRANSLATION_TARGET_LANG.name) {
                    SettingsVideoPlayerTranslationTargetLangScreen(
                        targetLangProvider = { Configs.videoPlayerASRTranslationTargetLang },
                        onTargetLangChanged = {
                            Configs.videoPlayerASRTranslationTargetLang = it
                            navController.navigateUp()
                        },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.VIDEO_PLAYER_TRANSLATION_STYLE.name) {
                    SettingsVideoPlayerTranslationStyleScreen(
                        scaleRatioProvider = { Configs.videoPlayerASRTranslationFontScale },
                        onScaleRatioChanged = { Configs.videoPlayerASRTranslationFontScale = it },
                        colorProvider = { Configs.videoPlayerASRTranslationColor },
                        onColorChanged = { Configs.videoPlayerASRTranslationColor = it },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.UPDATE_CHANNEL.name) {
                    SettingsUpdateChannelScreen(
                        updateChannelProvider = { Configs.updateChannel },
                        onUpdateChannelChanged = {
                            Configs.updateChannel = it
                            navController.navigateUp()
                            onCheckUpdate()
                        },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.CLOUD_SYNC_PROVIDER.name) {
                    SettingsCloudSyncProviderScreen(
                        providerProvider = { Configs.cloudSyncProvider },
                        onProviderChanged = {
                            Configs.cloudSyncProvider = it
                            navController.navigateUp()
                        },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.VIDEO_PLAYER_DECODER_REGEX.name) {
                    SettingsVideoPlayerDecoderRegexScreen(
                        configListProvider = { settingsViewModel.videoPlayerDecoderConfigRegexList },
                        onConfigListChange = { settingsViewModel.videoPlayerDecoderConfigRegexList = it },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.VIDEO_PLAYER_PROXY_RULES.name) {
                    SettingsVideoPlayerProxyRuleScreen(
                        ruleListProvider = { settingsViewModel.videoPlayerProxyRuleList },
                        onRuleListChange = { settingsViewModel.videoPlayerProxyRuleList = it },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.APP_BACKUP.name) {
                    SettingsBackupScreen(
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.CAST_PANEL.name) {
                    SettingsCastPanelScreen(
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.UI_SETTINGS_DECODER_INFO.name) {
                    SettingsDecoderInfoScreen(
                        onBackPressed = navigateUpInPane,
                    )
                }
            }
        )
    }

    AppScreen(
        modifier = modifier,
        onBackPressed = onBackPressed,
        // 左右两栏时返回一律交给末尾的 BackHandler（子页弹出、右栏根页退出设置），各页不再自行注册
        navHostPredictiveBack = innerNavHostCanPop || isSideBySide,
    ) {
        SettingsPanes(
            modifier = Modifier.ifElse(isPortrait, Modifier.paneContainer(paneLayoutState)),
            paneLayoutState = paneLayoutState,
            isSideBySide = isSideBySide,
            navHost = settingsNavHost,
            categories = {
                SettingsCategoriesScreen(
                    toSettingsCategoryScreen = toPaneCategory,
                    toSettingsSubCategoryScreen = { navController.navigateSingleTop(it.name) },
                    onBackPressed = onBackPressed,
                )
            },
        )

        // 更新强提醒：SettingsActivity 没有承载更新页的 NavHost，启动检查发现新版本时
        // 只能消息提示。这里补上全屏覆盖层，与播放器侧同一套检查与忽略语义。
        UpdateRemindScreen()
    }

    // 返回键兜底：注册在 AppScreen 内容之后（回调列表最后、优先级最高），嵌套栈可弹时
    // 由这里直接弹出。遥控器返回键此前依赖 NavHost 内部/预测性返回的交接，实测存在
    // "闪一下停在当前页"的路径；这里保证返回键语义确定。代价是手机手势返回在设置
    // 子页不再走跟手预览，直接提交弹出。
    // 左右两栏时始终由这里处理：子页弹出，右栏根页退出设置（见 navigateUpInPane）。
    BackHandler(enabled = innerNavHostCanPop || isSideBySide) {
        navigateUpInPane()
    }
}

/** 左右两栏时右栏的根页：上一页是分类列表、搜索，或没有上一页 */
private fun NavController.isAtPaneRoot(): Boolean {
    val previousRoute = previousBackStackEntry?.destination?.route
    return previousRoute == null || previousRoute == "categories" || previousRoute == "search"
}

private val EmptyPane: @Composable () -> Unit = {}

/**
 * 设置页容器：左右两栏时 [categories]（分类列表）在左栏、[navHost] 在右栏，按 [paneLayoutState] 分栏
 * （没有折痕时左栏固定宽，有折痕时以折痕为界，遮挡型铰链区域留空）；其余形态只有 [navHost]，
 * 测量摆放与直接放在 Box 里相同。[navHost] 始终是第一个子项，切换形态时组合位置不变。
 * 本节点须挂 paneContainer（坐标原点）；两栏按物理左右摆放，从右到左语言下不镜像。
 */
@Composable
private fun SettingsPanes(
    paneLayoutState: PaneLayoutState,
    isSideBySide: Boolean,
    modifier: Modifier = Modifier,
    navHost: @Composable () -> Unit,
    categories: @Composable () -> Unit,
) {
    Layout(
        contents = listOf(navHost, if (isSideBySide) categories else EmptyPane),
        modifier = modifier,
    ) { (navHostMeasurables, categoriesMeasurables), constraints ->
        val bounds = if (isSideBySide) paneLayoutState.bounds(constraints.maxWidth, constraints.maxHeight) else null
        if (bounds == null) {
            val placeables = navHostMeasurables.map { it.measure(constraints) }
            layout(
                width = placeables.maxOfOrNull { it.width } ?: constraints.minWidth,
                height = placeables.maxOfOrNull { it.height } ?: constraints.minHeight,
            ) {
                placeables.forEach { it.place(0, 0) }
            }
        } else {
            val navHostPlaceables = navHostMeasurables.map {
                it.measure(Constraints.fixed(bounds.second.width, bounds.second.height))
            }
            val categoriesPlaceables = categoriesMeasurables.map {
                it.measure(Constraints.fixed(bounds.first.width, bounds.first.height))
            }
            layout(constraints.maxWidth, constraints.maxHeight) {
                categoriesPlaceables.forEach { it.place(bounds.first.left, bounds.first.top) }
                navHostPlaceables.forEach { it.place(bounds.second.left, bounds.second.top) }
            }
        }
    }
}
