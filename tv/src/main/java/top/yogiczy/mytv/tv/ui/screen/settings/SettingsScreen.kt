package top.yogiczy.mytv.tv.ui.screen.settings

import top.yogiczy.mytv.tv.ui.screen.settings.subcategories.SettingsNetworkRetryIntervalScreen
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yogiczy.mytv.core.data.utils.Constants
import top.yogiczy.mytv.core.data.entities.channel.Channel
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList
import top.yogiczy.mytv.core.data.entities.epgsource.EpgSourceList
import top.yogiczy.mytv.core.data.entities.iptvsource.IptvSourceList
import top.yogiczy.mytv.core.data.repositories.epg.EpgRepository
import top.yogiczy.mytv.core.data.repositories.iptv.IptvRepository
import top.yogiczy.mytv.tv.ui.material.Snackbar
import top.yogiczy.mytv.tv.ui.screen.components.AppScreen
import top.yogiczy.mytv.tv.ui.screen.settings.categories.SettingsAppScreen
import top.yogiczy.mytv.tv.ui.screen.settings.categories.SettingsCloudSyncScreen
import top.yogiczy.mytv.tv.ui.screen.settings.categories.SettingsControlScreen
import top.yogiczy.mytv.tv.ui.screen.settings.categories.SettingsDebugScreen
import top.yogiczy.mytv.tv.ui.screen.settings.categories.SettingsEpgScreen
import top.yogiczy.mytv.tv.ui.screen.settings.categories.SettingsIptvScreen
import top.yogiczy.mytv.tv.ui.screen.settings.categories.SettingsLogScreen
import top.yogiczy.mytv.tv.ui.screen.settings.categories.SettingsNetworkScreen
import top.yogiczy.mytv.tv.ui.screen.settings.categories.SettingsPermissionsScreen
import top.yogiczy.mytv.tv.ui.screen.settings.categories.SettingsThemeScreen
import top.yogiczy.mytv.tv.ui.screen.settings.categories.SettingsUiScreen
import top.yogiczy.mytv.tv.ui.screen.settings.categories.SettingsUpdateScreen
import top.yogiczy.mytv.tv.ui.screen.settings.categories.SettingsVideoPlayerScreen
import top.yogiczy.mytv.tv.ui.screen.settings.categories.SettingsWebViewPlayerScreen
import top.yogiczy.mytv.tv.ui.screen.settings.subcategories.SettingsChannelGroupVisibilityScreen
import top.yogiczy.mytv.tv.ui.screen.settings.subcategories.SettingsCloudSyncProviderScreen
import top.yogiczy.mytv.tv.ui.screen.settings.subcategories.SettingsDecoderInfoScreen
import top.yogiczy.mytv.tv.ui.screen.settings.subcategories.SettingsChannelHiddenListScreen
import top.yogiczy.mytv.tv.ui.screen.settings.subcategories.SettingsEpgRefreshTimeThresholdScreen
import top.yogiczy.mytv.tv.ui.screen.settings.subcategories.SettingsEpgSourceScreen
import top.yogiczy.mytv.tv.ui.screen.settings.subcategories.SettingsIptvHybridModeScreen
import top.yogiczy.mytv.tv.ui.screen.settings.subcategories.SettingsUiControlSettingScreen
import top.yogiczy.mytv.tv.ui.screen.settings.subcategories.SettingsIptvSourceCacheTimeScreen
import top.yogiczy.mytv.tv.ui.screen.settings.subcategories.SettingsIptvSourceScreen
import top.yogiczy.mytv.tv.ui.screen.settings.subcategories.SettingsLanguageScreen
import top.yogiczy.mytv.tv.ui.screen.settings.subcategories.SettingsStartupScreen
import top.yogiczy.mytv.tv.ui.screen.settings.subcategories.SettingsNetworkRetryCountScreen
import top.yogiczy.mytv.tv.ui.screen.settings.subcategories.SettingsUiDensityScaleRatioScreen
import top.yogiczy.mytv.tv.ui.screen.settings.subcategories.SettingsUiFontScaleRatioScreen
import top.yogiczy.mytv.tv.ui.screen.settings.subcategories.SettingsUiScreenAutoCloseScreen
import top.yogiczy.mytv.tv.ui.screen.settings.subcategories.SettingsUiTimeShowModeScreen
import top.yogiczy.mytv.tv.ui.screen.settings.subcategories.SettingsUiVideoPlayerSubtitleSettingsScreen
import top.yogiczy.mytv.tv.ui.screen.settings.subcategories.SettingsUpdateChannelScreen
import top.yogiczy.mytv.tv.ui.screen.settings.subcategories.SettingsVideoPlayerCoreScreen
import top.yogiczy.mytv.tv.ui.screen.settings.subcategories.SettingsVideoPlayerConfigScreen
import top.yogiczy.mytv.tv.ui.screen.settings.subcategories.SettingsVideoPlayerVolumeBalanceScreen
import top.yogiczy.mytv.tv.ui.screen.settings.subcategories.SettingsWebViewCoreScreen
import top.yogiczy.mytv.tv.ui.screen.settings.subcategories.SettingsVideoPlayerDisplayModeScreen
import top.yogiczy.mytv.tv.ui.screen.settings.subcategories.SettingsVideoPlayerSeekToModeScreen
import top.yogiczy.mytv.tv.ui.screen.settings.subcategories.SettingsVideoPlayerLoadTimeoutScreen
import top.yogiczy.mytv.tv.ui.screen.settings.subcategories.SettingsVideoPlayerBufferTimeScreen
import top.yogiczy.mytv.tv.ui.screen.settings.subcategories.SettingsVideoPlayerASRScreen
import top.yogiczy.mytv.tv.ui.screen.settings.subcategories.SettingsVideoPlayerTranslationScreen
import top.yogiczy.mytv.tv.ui.screen.settings.subcategories.SettingsVideoPlayerTranslationEngineScreen
import top.yogiczy.mytv.tv.ui.screen.settings.subcategories.SettingsVideoPlayerTranslationTargetLangScreen
import top.yogiczy.mytv.tv.ui.screen.settings.subcategories.SettingsVideoPlayerRenderModeScreen
import top.yogiczy.mytv.tv.ui.screen.settings.subcategories.SettingsVideoPlayerRtspTransportScreen
import top.yogiczy.mytv.tv.ui.screen.settings.subcategories.SettingsWebViewPlayerLoadTimeoutScreen
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.ui.utils.navigateSingleTop
import top.yogiczy.mytv.tv.R
import androidx.compose.ui.platform.LocalContext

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
        while (true) {
            settingsViewModel.refresh()
            delay(1000)
        }
    }
    val context = LocalContext.current
    val navController = rememberNavController()

    AppScreen(modifier = modifier, onBackPressed = onBackPressed) {
        NavHost(
            navController = navController,
            enterTransition = { fadeIn(animationSpec = tween(150)) },
            exitTransition = { fadeOut(animationSpec = tween(150)) },
            popEnterTransition = { fadeIn(animationSpec = tween(150)) },
            popExitTransition = { fadeOut(animationSpec = tween(150)) },
            startDestination = startDestinationProvider() ?: "categories",
            builder = {
                composable(route = "categories") {
                    SettingsCategoriesScreen(
                        toSettingsCategoryScreen = { navController.navigateSingleTop(it.name) },
                        onBackPressed = onBackPressed,
                    )
                }

                composable(SettingsCategories.APP.name) {
                    SettingsAppScreen(
                        toLanguageScreen  = { navController.navigateSingleTop(SettingsSubCategories.APP_LANGUAGE.name) },
                        toStartupScreen = { navController.navigateSingleTop(SettingsSubCategories.APP_STARTUP_PAGE.name) },
                        onReload = onReload,
                        onBackPressed = { navController.navigateUp() },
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
                        onBackPressed = { navController.navigateUp() },
                    )
                }

                composable(SettingsCategories.EPG.name) {
                    SettingsEpgScreen(
                        toEpgSourceScreen = { navController.navigateSingleTop(SettingsSubCategories.EPG_SOURCE.name) },
                        toEpgRefreshTimeThresholdScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.EPG_REFRESH_TIME_THRESHOLD.name)
                        },
                        onBackPressed = { navController.navigateUp() },
                    )
                }

                composable(SettingsCategories.UI.name) {
                    SettingsUiScreen(
                        toUiTimeShowModeScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.UI_TIME_SHOW_MODE.name)
                        },
                        toUiScreenAutoCloseDelayScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.UI_SCREEN_AUTO_CLOSE_DELAY.name)
                        },
                        toUiDensityScaleRatioScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.UI_DENSITY_SCALE_RATIO.name)
                        },
                        toUiFontScaleRatioScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.UI_FONT_SCALE_RATIO.name)
                        },
                        toUiVideoPlayerSubtitleSettingsScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.UI_VIDEO_PLAYER_SUBTITLE.name)
                        },
                        onBackPressed = { navController.navigateUp() },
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
                        onBackPressed = { navController.navigateUp() },
                    )
                }

                composable(SettingsCategories.CONTROL.name) {
                    SettingsControlScreen(
                        settingsViewModel = settingsViewModel,
                        toUiControlActionSettingsScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.UI_CONTROL_ACTION.name)
                        },
                        onBackPressed = { navController.navigateUp() },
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
                        toVideoPlayerLoadTimeoutScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.VIDEO_PLAYER_LOAD_TIMEOUT.name)
                        },
                        toVideoPlayerBufferTimeScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.VIDEO_PLAYER_BUFFER_TIME.name)
                        },
                        toVideoPlayerASRScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.VIDEO_PLAYER_ASR.name)
                        },
                        toVideoPlayerTranslationScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.VIDEO_PLAYER_TRANSLATION.name)
                        },
                        onBackPressed = { navController.navigateUp() },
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
                        onBackPressed = { navController.navigateUp() },
                    )
                }

                composable(SettingsCategories.UPDATE.name) {
                    SettingsUpdateScreen(
                        toUpdateChannelScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.UPDATE_CHANNEL.name)
                        },
                        onBackPressed = { navController.navigateUp() },
                    )
                }

                composable(SettingsCategories.THEME.name) {
                    SettingsThemeScreen(
                        onBackPressed = { navController.navigateUp() },
                    )
                }

                composable(SettingsCategories.CLOUD_SYNC.name) {
                    SettingsCloudSyncScreen(
                        toCloudSyncProviderScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.CLOUD_SYNC_PROVIDER.name)
                        },
                        onReload = onReload,
                        onBackPressed = { navController.navigateUp() },
                    )
                }

                composable(SettingsCategories.DEBUG.name) {
                    SettingsDebugScreen(
                        toUiSettingsDecoderInfoScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.UI_SETTINGS_DECODER_INFO.name)
                        },
                        onBackPressed = { navController.navigateUp() },
                    )
                }

                composable(SettingsCategories.LOG.name) {
                    SettingsLogScreen(
                        onBackPressed = { navController.navigateUp() },
                    )
                }

                composable(SettingsCategories.PERMISSIONS.name) {
                    SettingsPermissionsScreen(
                        onBackPressed = { navController.navigateUp() },
                    )
                }

                composable(SettingsSubCategories.APP_LANGUAGE.name) {
                    SettingsLanguageScreen(
                        onBackPressed = { navController.navigateUp() },
                    )
                }

                composable(SettingsSubCategories.APP_STARTUP_PAGE.name) {
                    SettingsStartupScreen(
                        currentStartupPage = settingsViewModel.appStartupScreen,
                        onSelect = {
                            settingsViewModel.appStartupScreen = it
                        },
                        onBackPressed = { navController.navigateUp() },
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
                                IptvRepository(it).clearCache()
                                Snackbar.show("${context.getString(R.string.ui_cache_cleared)}")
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
                        cacheTimeProvider = { settingsViewModel.iptvSourceCacheTime },
                        onCacheTimeChanged = {
                            settingsViewModel.iptvSourceCacheTime = it
                            navController.navigateUp()
                        },
                        onBackPressed = { navController.navigateUp() },
                    )
                }

                composable(SettingsSubCategories.UI_CONTROL_ACTION.name) {
                    SettingsUiControlSettingScreen(
                        keyDownEventUpProvider = { settingsViewModel.keyDownEventUp },
                        onkeyDownEventUpChanged = {
                            settingsViewModel.keyDownEventUp = it
                        },
                        keyDownEventDownProvider = { settingsViewModel.keyDownEventDown },
                        onkeyDownEventDownChanged = {
                            settingsViewModel.keyDownEventDown = it
                        },
                        keyDownEventLeftProvider = { settingsViewModel.keyDownEventLeft },
                        onkeyDownEventLeftChanged = {
                            settingsViewModel.keyDownEventLeft = it
                        },
                        keyDownEventRightProvider = { settingsViewModel.keyDownEventRight },
                        onkeyDownEventRightChanged = {
                            settingsViewModel.keyDownEventRight = it
                        },
                        keyDownEventSelectProvider = { settingsViewModel.keyDownEventSelect },
                        onkeyDownEventSelectChanged = {
                            settingsViewModel.keyDownEventSelect = it
                        },
                        keyDownEventLongSelectProvider = { settingsViewModel.keyDownEventLongSelect },
                        onkeyDownEventLongSelectChanged = {
                            settingsViewModel.keyDownEventLongSelect = it
                        },
                        keyDownEventLongUpProvider = { settingsViewModel.keyDownEventLongUp },
                        onkeyDownEventLongUpChanged = {
                            settingsViewModel.keyDownEventLongUp = it
                        },
                        keyDownEventLongDownProvider = { settingsViewModel.keyDownEventLongDown },
                        onkeyDownEventLongDownChanged = {
                            settingsViewModel.keyDownEventLongDown = it
                        },
                        keyDownEventLongLeftProvider = { settingsViewModel.keyDownEventLongLeft },
                        onkeyDownEventLongLeftChanged = {
                            settingsViewModel.keyDownEventLongLeft = it
                        },
                        keyDownEventLongRightProvider = { settingsViewModel.keyDownEventLongRight },
                        onkeyDownEventLongRightChanged = {
                            settingsViewModel.keyDownEventLongRight = it
                        },
                        onBackPressed = { navController.navigateUp() },
                    )
                }

                composable(SettingsSubCategories.CHANNEL_GROUP_VISIBILITY.name) {
                    var hasChanged by remember { mutableStateOf(false) }
                    SettingsChannelGroupVisibilityScreen(
                        channelGroupListProvider = channelGroupListProvider,
                        channelGroupNameHiddenListProvider = { settingsViewModel.iptvChannelGroupHiddenList.toList() },
                        onChannelGroupNameHiddenListChange = {
                            settingsViewModel.iptvChannelGroupHiddenList = it.toSet()
                            hasChanged = true
                        },
                        onBackPressed = {
                            if (hasChanged) onReload()
                            else navController.navigateUp()
                        },
                    )
                }

                composable(SettingsSubCategories.CHANNEL_HIDDEN_LIST.name) {
                    var hasChanged by remember { mutableStateOf(false) }
                    SettingsChannelHiddenListScreen(
                        channelHiddenListProvider = { settingsViewModel.iptvChannelHiddenList.toList() },
                        onChannelHiddenListChange = {
                            settingsViewModel.iptvChannelHiddenList = it.toSet()
                            hasChanged = true
                        },
                        onBackPressed = {
                            if (hasChanged) onReload()
                            else navController.navigateUp()
                        },
                    )
                }

                composable(SettingsSubCategories.IPTV_HYBRID_MODE.name) {
                    SettingsIptvHybridModeScreen(
                        hybridModeProvider = { settingsViewModel.iptvHybridMode },
                        onHybridModeChanged = {
                            settingsViewModel.iptvHybridMode = it
                            navController.navigateUp()
                        },
                        onBackPressed = { navController.navigateUp() },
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
                                Snackbar.show("${context.getString(R.string.ui_cache_cleared)}")
                            }
                        },
                        onBackPressed = { navController.navigateUp() },
                    )
                }

                composable(SettingsSubCategories.EPG_REFRESH_TIME_THRESHOLD.name) {
                    SettingsEpgRefreshTimeThresholdScreen(
                        timeThresholdProvider = { settingsViewModel.epgRefreshTimeThreshold },
                        onTimeThresholdChanged = { settingsViewModel.epgRefreshTimeThreshold = it },
                        onBackPressed = { navController.navigateUp() },
                    )
                }

                composable(SettingsSubCategories.UI_TIME_SHOW_MODE.name) {
                    SettingsUiTimeShowModeScreen(
                        timeShowModeProvider = { settingsViewModel.uiTimeShowMode },
                        onTimeShowModeChanged = {
                            settingsViewModel.uiTimeShowMode = it
                            navController.navigateUp()
                        },
                        onBackPressed = { navController.navigateUp() },
                    )
                }

                composable(SettingsSubCategories.UI_SCREEN_AUTO_CLOSE_DELAY.name) {
                    SettingsUiScreenAutoCloseScreen(
                        delayProvider = { settingsViewModel.uiScreenAutoCloseDelay },
                        onDelayChanged = {
                            settingsViewModel.uiScreenAutoCloseDelay = it
                            navController.navigateUp()
                        },
                        onBackPressed = { navController.navigateUp() },
                    )
                }

                composable(SettingsSubCategories.UI_DENSITY_SCALE_RATIO.name) {
                    SettingsUiDensityScaleRatioScreen(
                        scaleRatioProvider = { settingsViewModel.uiDensityScaleRatio },
                        onScaleRatioChanged = { settingsViewModel.uiDensityScaleRatio = it },
                        onBackPressed = { navController.navigateUp() },
                    )
                }

                composable(SettingsSubCategories.UI_FONT_SCALE_RATIO.name) {
                    SettingsUiFontScaleRatioScreen(
                        scaleRatioProvider = { settingsViewModel.uiFontScaleRatio },
                        onScaleRatioChanged = { settingsViewModel.uiFontScaleRatio = it },
                        onBackPressed = { navController.navigateUp() },
                    )
                }

                composable(SettingsSubCategories.UI_VIDEO_PLAYER_SUBTITLE.name) {
                    SettingsUiVideoPlayerSubtitleSettingsScreen(
                        subtitleSettingsProvider = { settingsViewModel.uiVideoPlayerSubtitle },
                        onSubtitleSettingsChanged = {
                            settingsViewModel.uiVideoPlayerSubtitle = it
                            // navController.navigateUp()
                        },
                        onBackPressed = { navController.navigateUp() },
                    )
                }

                composable(SettingsSubCategories.NETWORK_RETRY_COUNT.name) {
                    SettingsNetworkRetryCountScreen(
                        countProvider = { settingsViewModel.networkRetryCount },
                        onCountChanged = { count ->
                            settingsViewModel.networkRetryCount = count
                            navController.navigateUp()
                        },
                        onBackPressed = { navController.navigateUp() },
                    )
                }

                composable(SettingsSubCategories.NETWORK_RETRY_INTERVAL.name) {
                    SettingsNetworkRetryIntervalScreen(
                        intervalProvider = { settingsViewModel.networkRetryInterval },
                        onIntervalChanged = { interval ->
                            settingsViewModel.networkRetryInterval = interval
                            navController.navigateUp()
                        },
                        onBackPressed = { navController.navigateUp() },
                    )
                }

                composable(SettingsSubCategories.VIDEO_PLAYER_CONFIG.name) {
                    SettingsVideoPlayerConfigScreen(
                        configProvider = { settingsViewModel.videoPlayerDecoderConfig },
                        onConfigChanged = {
                            settingsViewModel.videoPlayerDecoderConfig = it
                            settingsViewModel.videoPlayerDecoderConfigDeviceList = Configs.VideoPlayerDecoderConfigList()
                            navController.navigateUp()
                        },
                        onBackPressed = { navController.navigateUp() },
                    )
                }

                composable(SettingsSubCategories.VIDEO_PLAYER_CORE.name) {
                    SettingsVideoPlayerCoreScreen(
                        coreProvider = { settingsViewModel.globalVideoPlayerCore },
                        onCoreChanged = {
                            settingsViewModel.globalVideoPlayerCore = it
                            navController.navigateUp()
                        },
                        onBackPressed = { navController.navigateUp() },
                    )
                }

                composable(SettingsSubCategories.VIDEO_PLAYER_VOLUME_BALANCE.name) {
                    SettingsVideoPlayerVolumeBalanceScreen(
                        levelProvider = { settingsViewModel.videoPlayerVolumeBalanceLevel },
                        onLevelChanged = {
                            settingsViewModel.videoPlayerVolumeBalanceLevel = it
                            navController.navigateUp()
                        },
                        onBackPressed = { navController.navigateUp() },
                    )
                }

                composable(SettingsSubCategories.WEBVIEW_CORE.name) {
                    SettingsWebViewCoreScreen(
                        coreProvider = { settingsViewModel.webViewCore },
                        onCoreChanged = {
                            settingsViewModel.webViewCore = it
                            navController.navigateUp()
                        },
                        onBackPressed = { navController.navigateUp() },
                    )
                }

                composable(SettingsSubCategories.VIDEO_PLAYER_RENDER_MODE.name) {
                    SettingsVideoPlayerRenderModeScreen(
                        renderModeProvider = { settingsViewModel.videoPlayerRenderMode },
                        onRenderModeChanged = {
                            settingsViewModel.videoPlayerRenderMode = it
                            navController.navigateUp()
                        },
                        onBackPressed = { navController.navigateUp() },
                    )
                }

                composable(SettingsSubCategories.VIDEO_PLAYER_RTSP_TRANSPORT.name) {
                    SettingsVideoPlayerRtspTransportScreen(
                        transportProvider = { settingsViewModel.videoPlayerRtspTransport },
                        onTransportChanged = {
                            settingsViewModel.videoPlayerRtspTransport = it
                            navController.navigateUp()
                        },
                        onBackPressed = { navController.navigateUp() },
                    )
                }

                composable(SettingsSubCategories.VIDEO_PLAYER_DISPLAY_MODE.name) {
                    SettingsVideoPlayerDisplayModeScreen(
                        displayModeProvider = { settingsViewModel.videoPlayerDisplayMode },
                        onDisplayModeChanged = {
                            settingsViewModel.videoPlayerDisplayMode = it
                            navController.navigateUp()
                        },
                        onBackPressed = { navController.navigateUp() },
                    )
                }

                composable(SettingsSubCategories.VIDEO_PLAYER_SEEKTO_MODE.name) {
                    SettingsVideoPlayerSeekToModeScreen(
                        seekToModeProvider = { settingsViewModel.videoPlayerSeekToMode },
                        onSeekToModeChanged = {
                            settingsViewModel.videoPlayerSeekToMode = it
                            navController.navigateUp()
                        },
                        onBackPressed = { navController.navigateUp() },
                    )
                }

                composable(SettingsSubCategories.VIDEO_PLAYER_LOAD_TIMEOUT.name) {
                    SettingsVideoPlayerLoadTimeoutScreen(
                        timeoutProvider = { settingsViewModel.videoPlayerLoadTimeout },
                        onTimeoutChanged = {
                            settingsViewModel.videoPlayerLoadTimeout = it
                            navController.navigateUp()
                        },
                        onBackPressed = { navController.navigateUp() },
                    )
                }

                composable(SettingsSubCategories.WEBVIEW_PLAYER_LOAD_TIMEOUT.name) {
                    SettingsWebViewPlayerLoadTimeoutScreen(
                        timeoutProvider = { settingsViewModel.webViewLoadTimeout },
                        onTimeoutChanged = {
                            settingsViewModel.webViewLoadTimeout = it
                            navController.navigateUp()
                        },
                        onBackPressed = { navController.navigateUp() },
                    )
                }

                composable(SettingsSubCategories.VIDEO_PLAYER_BUFFER_TIME.name) {
                    SettingsVideoPlayerBufferTimeScreen(
                        bufferTimeProvider = { settingsViewModel.videoPlayerBufferTime },
                        onBufferTimeChanged = {
                            settingsViewModel.videoPlayerBufferTime = it
                            navController.navigateUp()
                        },
                        onBackPressed = { navController.navigateUp() },
                    )
                }

                composable(SettingsSubCategories.VIDEO_PLAYER_ASR.name) {
                    SettingsVideoPlayerASRScreen(
                        asrEnabledProvider = { settingsViewModel.videoPlayerRealTimeASR },
                        onASREnabledChanged = { enabled ->
                            settingsViewModel.videoPlayerRealTimeASR = enabled
                            if (enabled && !top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.SherpaNativeLoader.isLoaded()) {
                                GlobalScope.launch(Dispatchers.IO) {
                                    top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.SherpaNativeLoader.ensureLoaded()
                                }
                            }
                        },
                        selectedModelProvider = { settingsViewModel.videoPlayerASRModel },
                        onSelectedModelChanged = {
                            settingsViewModel.videoPlayerASRModel = it
                        },
                        onDownloadModel = { modelId ->
                            val model = top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.ASRModels.findById(modelId) ?: return@SettingsVideoPlayerASRScreen
                            GlobalScope.launch(Dispatchers.IO) {
                                top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.ASRModelManager.downloadModel(model)
                            }
                        },
                        onDeleteModel = { modelId ->
                            val model = top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.ASRModels.findById(modelId) ?: return@SettingsVideoPlayerASRScreen
                            if (settingsViewModel.videoPlayerASRModel == modelId) {
                                settingsViewModel.videoPlayerASRModel = ""
                            }
                            top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.ASRModelManager.deleteModel(model)
                        },
                        asrModeProvider = { settingsViewModel.videoPlayerASRMode },
                        onASRModeChanged = { settingsViewModel.videoPlayerASRMode = it },
                        onBackPressed = { navController.navigateUp() },
                    )
                }

                composable(SettingsSubCategories.VIDEO_PLAYER_TRANSLATION.name) {
                    SettingsVideoPlayerTranslationScreen(
                        engineProvider = { settingsViewModel.videoPlayerASRTranslationEngine },
                        toTranslationEngineScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.VIDEO_PLAYER_TRANSLATION_ENGINE.name)
                        },
                        targetLangProvider = { settingsViewModel.videoPlayerASRTranslationTargetLang },
                        toTranslationTargetLangScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.VIDEO_PLAYER_TRANSLATION_TARGET_LANG.name)
                        },
                        tencentSecretIdProvider = { settingsViewModel.videoPlayerASRTranslationTencentSecretId },
                        onTencentSecretIdChanged = { settingsViewModel.videoPlayerASRTranslationTencentSecretId = it },
                        tencentSecretKeyProvider = { settingsViewModel.videoPlayerASRTranslationTencentSecretKey },
                        onTencentSecretKeyChanged = { settingsViewModel.videoPlayerASRTranslationTencentSecretKey = it },
                        baiduAppIdProvider = { settingsViewModel.videoPlayerASRTranslationBaiduAppId },
                        onBaiduAppIdChanged = { settingsViewModel.videoPlayerASRTranslationBaiduAppId = it },
                        baiduSecretKeyProvider = { settingsViewModel.videoPlayerASRTranslationBaiduSecretKey },
                        onBaiduSecretKeyChanged = { settingsViewModel.videoPlayerASRTranslationBaiduSecretKey = it },
                        onBackPressed = { navController.navigateUp() },
                    )
                }

                composable(SettingsSubCategories.VIDEO_PLAYER_TRANSLATION_ENGINE.name) {
                    SettingsVideoPlayerTranslationEngineScreen(
                        engineProvider = { settingsViewModel.videoPlayerASRTranslationEngine },
                        onEngineChanged = {
                            settingsViewModel.videoPlayerASRTranslationEngine = it
                            navController.navigateUp()
                        },
                        onBackPressed = { navController.navigateUp() },
                    )
                }

                composable(SettingsSubCategories.VIDEO_PLAYER_TRANSLATION_TARGET_LANG.name) {
                    SettingsVideoPlayerTranslationTargetLangScreen(
                        targetLangProvider = { settingsViewModel.videoPlayerASRTranslationTargetLang },
                        onTargetLangChanged = {
                            settingsViewModel.videoPlayerASRTranslationTargetLang = it
                            navController.navigateUp()
                        },
                        onBackPressed = { navController.navigateUp() },
                    )
                }

                composable(SettingsSubCategories.UPDATE_CHANNEL.name) {
                    SettingsUpdateChannelScreen(
                        updateChannelProvider = { settingsViewModel.updateChannel },
                        onUpdateChannelChanged = {
                            settingsViewModel.updateChannel = it
                            navController.navigateUp()
                            onCheckUpdate()
                        },
                        onBackPressed = { navController.navigateUp() },
                    )
                }

                composable(SettingsSubCategories.CLOUD_SYNC_PROVIDER.name) {
                    SettingsCloudSyncProviderScreen(
                        providerProvider = { settingsViewModel.cloudSyncProvider },
                        onProviderChanged = {
                            settingsViewModel.cloudSyncProvider = it
                            navController.navigateUp()
                        },
                        onBackPressed = { navController.navigateUp() },
                    )
                }

                composable(SettingsSubCategories.UI_SETTINGS_DECODER_INFO.name) {
                    SettingsDecoderInfoScreen(
                        onBackPressed = { navController.navigateUp() },
                    )
                }
            }
        )
    }
}
