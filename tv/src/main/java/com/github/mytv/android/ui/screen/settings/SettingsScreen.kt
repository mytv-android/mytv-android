package com.github.mytv.android.ui.screen.settings

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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
import com.github.mytv.android.ui.screen.settings.components.SettingsPickerHost
import com.github.mytv.android.ui.screen.settings.categories.SettingsAppScreen
import com.github.mytv.android.ui.screen.settings.categories.SettingsCastScreen
import com.github.mytv.android.ui.screen.settings.categories.SettingsControlScreen
import com.github.mytv.android.ui.screen.settings.categories.SettingsDebugScreen
import com.github.mytv.android.ui.screen.settings.categories.SettingsLogScreen
import com.github.mytv.android.ui.screen.settings.categories.SettingsNetworkScreen
import com.github.mytv.android.ui.screen.settings.categories.SettingsPermissionsScreen
import com.github.mytv.android.ui.screen.settings.categories.SettingsThemeScreen
import com.github.mytv.android.ui.screen.settings.categories.SettingsLookScreen
import com.github.mytv.android.ui.screen.settings.categories.SettingsSyncScreen
import com.github.mytv.android.ui.screen.settings.categories.SettingsChannelsScreen
import com.github.mytv.android.ui.screen.settings.categories.SettingsEnhanceScreen
import com.github.mytv.android.ui.screen.settings.categories.SettingsPlayerScreen
import com.github.mytv.android.ui.screen.settings.categories.SettingsSourceScreen
import com.github.mytv.android.ui.screen.settings.categories.SettingsWebViewPlayerScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsChannelGroupVisibilityScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsDecoderInfoScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsChannelHiddenListScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsEpgSourceScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsIptvSourceScreen
import com.github.mytv.android.ui.screen.settings.categories.SettingsComponentsScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsPythonServiceScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsUiVideoPlayerSubtitleSettingsScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsVideoPlayerEnhancementScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsVideoPlayerFilterScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsVideoPlayerASRScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsVideoPlayerTranslationScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsVideoPlayerTranslationStyleScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsVideoPlayerProxyRuleScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsVideoPlayerDecoderRegexScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsBackupScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsCacheScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsCastPanelScreen
import com.github.mytv.android.ui.screen.settings.subcategories.SettingsMcpScreen
import com.github.mytv.android.ui.screensold.videoplayer.player.RealtimeVulkanEnhancementRuntimeManager
import com.github.mytv.android.ui.screensold.videoplayer.player.RealtimeVulkanRuntimeKind
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.DevicePerformance
import com.github.mytv.android.ui.utils.FixedPane
import com.github.mytv.android.ui.utils.FusionListOps
import com.github.mytv.android.ui.utils.IptvSourceLoader
import com.github.mytv.android.ui.utils.PaneLayoutState
import com.github.mytv.android.ui.utils.PaneSplit
import com.github.mytv.android.ui.utils.ifElse
import com.github.mytv.android.ui.utils.isPortraitLayout
import com.github.mytv.android.ui.utils.navigateSingleTop
import com.github.mytv.android.ui.utils.paneContainer
import com.github.mytv.android.ui.utils.rememberPaneLayoutState
import com.github.mytv.android.R
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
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
        settingsViewModel.refresh()
    }
    val context = LocalContext.current
    val navController = rememberNavController()
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val panelDuration = dynamicCinema.motion.panelDurationMillis
    val currentBackStackEntry by navController.currentBackStackEntryAsState()
    // 设置自己的 NavHost 有可弹出的页面
    val innerNavHostCanPop = currentBackStackEntry != null && navController.previousBackStackEntry != null

    // 大屏左右两栏：左栏固定 400dp 是竖屏分类列表，右栏是下面的 NavHost，只显示分类页及其子页；
    // 有折痕时以折痕为界。上下分（桌上姿态）沿用单栏。
    val isPortrait = isPortraitLayout()
    val paneLayoutState = rememberPaneLayoutState(FixedPane.START)
    val isSideBySide = isPortrait && paneLayoutState.split == PaneSplit.SIDE_BY_SIDE
    val isSideBySideState = rememberUpdatedState(isSideBySide)
    val isPortraitState = rememberUpdatedState(isPortrait)
    val currentRoute = currentBackStackEntry?.destination?.route
    // 电视 / 横屏：分类页左侧是导航（SettingsNavRail），子页、搜索仍整页显示
    val navRailState = remember { SettingsNavRailState() }
    val currentCategory = SettingsCategories.entries.firstOrNull { it.name == currentRoute }
    val showNavRail = !isPortrait && currentCategory != null
    val showNavRailState = rememberUpdatedState(showNavRail)
    // 返回上一页；左右两栏且右栏已在根页（见 isAtPaneRoot）时直接退出设置，右栏不露出分类列表。
    // 电视导航旁的分类页：焦点在列表里时先回到导航，焦点已在导航上再退出设置。
    // 直接打开到子页（它就是起始页，没有上一页可弹）时退出设置，不然返回键没反应
    val navigateUpInPane: () -> Unit = {
        when {
            isSideBySideState.value && navController.isAtPaneRoot() -> onBackPressed()
            showNavRailState.value && navController.isAtPaneRoot() -> {
                val category = SettingsCategories.entries.firstOrNull {
                    it.name == navController.currentDestination?.route
                }
                if (navRailState.paneHasFocus && category != null) navRailState.focusNav(category) else onBackPressed()
            }

            else -> if (!navController.navigateUp()) onBackPressed()
        }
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
    // 左右两栏时右栏不显示分类列表 / 搜索：换成竖屏分类列表的第一项；
    // 电视 / 横屏没有分类列表页：打开设置直接进第一个分类（左侧导航）
    LaunchedEffect(isSideBySide, isPortrait, currentRoute) {
        if (
            (isSideBySide && (currentRoute == "categories" || currentRoute == "search")) ||
            (!isPortrait && currentRoute == "categories")
        ) {
            toPaneCategory(PortraitSettingsGroups.first().second.first())
        }
    }

    // NavHost 在各形态下都是同一个调用点（SettingsPanes 的第一个子项）：旋转、折叠 / 展开时返回栈与页面状态不丢
    val settingsNavHost: @Composable () -> Unit = {
        NavHost(
            navController = navController,
            enterTransition = { if (DevicePerformance.isLowPerformance) EnterTransition.None else fadeIn(animationSpec = tween(panelDuration)) },
            exitTransition = { if (DevicePerformance.isLowPerformance) ExitTransition.None else fadeOut(animationSpec = tween(panelDuration)) },
            popEnterTransition = { if (DevicePerformance.isLowPerformance) EnterTransition.None else fadeIn(animationSpec = tween(panelDuration)) },
            popExitTransition = { if (DevicePerformance.isLowPerformance) ExitTransition.None else fadeOut(animationSpec = tween(panelDuration)) },
            startDestination = startDestinationProvider() ?: "categories",
            builder = {
                composable(route = "categories") {
                    // 竖屏单栏才显示设置首页；左右两栏时它在左栏、电视 / 横屏由左侧导航代替，这一页留空并随即换成第一个分类（见上方 LaunchedEffect）
                    if (isPortraitState.value && !isSideBySideState.value) {
                        SettingsCategoriesScreen(
                            channelGroupListProvider = channelGroupListProvider,
                            settingsViewModel = settingsViewModel,
                            toSettingsCategoryScreen = { navController.navigateSingleTop(it.name) },
                            toSettingsSubCategoryScreen = { navController.navigateSingleTop(it.name) },
                            onCheckUpdate = onCheckUpdate,
                            onBackPressed = onBackPressed,
                        )
                    }
                }

                composable(route = "search") {
                    if (!isSideBySideState.value) {
                        SettingsSearchScreen(
                            onOpenSubCategory = { navController.navigateSingleTop(it.name) },
                            onOpenCategory = {
                                if (isPortraitState.value) {
                                    navController.navigateSingleTop(it.name)
                                } else {
                                    // 电视：回到左侧导航旁的分类页，焦点进入列表
                                    navRailState.paneLocked = false
                                    toPaneCategory(it)
                                }
                            },
                            onCheckUpdate = onCheckUpdate,
                            onBackPressed = navigateUpInPane,
                        )
                    }
                }

                composable(SettingsCategories.SOURCE.name) {
                    SettingsNavPage(SettingsCategories.SOURCE, if (isPortraitState.value) null else navRailState) {
                        SettingsSourceScreen(
                            channelGroupListProvider = channelGroupListProvider,
                            settingsViewModel = settingsViewModel,
                            toIptvSourceScreen = { navController.navigateSingleTop(SettingsSubCategories.IPTV_SOURCE.name) },
                            toEpgSourceScreen = { navController.navigateSingleTop(SettingsSubCategories.EPG_SOURCE.name) },
                            toChannelGroupVisibilityScreen = {
                                navController.navigateSingleTop(SettingsSubCategories.CHANNEL_GROUP_VISIBILITY.name)
                            },
                            toChannelHiddenListScreen = {
                                navController.navigateSingleTop(SettingsSubCategories.CHANNEL_HIDDEN_LIST.name)
                            },
                            onBackPressed = navigateUpInPane,
                        )
                    }
                }

                composable(SettingsCategories.PLAYER.name) {
                    SettingsNavPage(SettingsCategories.PLAYER, if (isPortraitState.value) null else navRailState) {
                        SettingsPlayerScreen(
                            settingsViewModel = settingsViewModel,
                            toVideoPlayerDecoderRegexScreen = {
                                navController.navigateSingleTop(SettingsSubCategories.VIDEO_PLAYER_DECODER_REGEX.name)
                            },
                            toWebViewPlayerScreen = {
                                navController.navigateSingleTop(SettingsSubCategories.WEBVIEW_PLAYER.name)
                            },
                            onBackPressed = navigateUpInPane,
                        )
                    }
                }

                composable(SettingsCategories.ENHANCE.name) {
                    SettingsNavPage(SettingsCategories.ENHANCE, if (isPortraitState.value) null else navRailState) {
                        SettingsEnhanceScreen(
                            toVideoPlayerASRScreen = {
                                navController.navigateSingleTop(SettingsSubCategories.VIDEO_PLAYER_ASR.name)
                            },
                            toVideoPlayerTranslationScreen = {
                                navController.navigateSingleTop(SettingsSubCategories.VIDEO_PLAYER_TRANSLATION.name)
                            },
                            toUiVideoPlayerSubtitleSettingsScreen = {
                                navController.navigateSingleTop(SettingsSubCategories.UI_VIDEO_PLAYER_SUBTITLE.name)
                            },
                            toVideoPlayerEnhancementScreen = {
                                navController.navigateSingleTop(SettingsSubCategories.VIDEO_PLAYER_ENHANCEMENT.name)
                            },
                            toVideoPlayerFilterScreen = {
                                navController.navigateSingleTop(SettingsSubCategories.VIDEO_PLAYER_FILTER.name)
                            },
                            onBackPressed = navigateUpInPane,
                        )
                    }
                }

                composable(SettingsCategories.CHANNELS.name) {
                    SettingsNavPage(SettingsCategories.CHANNELS, if (isPortraitState.value) null else navRailState) {
                        SettingsChannelsScreen(
                            onBackPressed = navigateUpInPane,
                        )
                    }
                }

                composable(SettingsCategories.LOOK.name) {
                    SettingsNavPage(SettingsCategories.LOOK, if (isPortraitState.value) null else navRailState) {
                        SettingsLookScreen(
                            settingsViewModel = settingsViewModel,
                            toThemeScreen = { navController.navigateSingleTop(SettingsSubCategories.THEME.name) },
                            onBackPressed = navigateUpInPane,
                        )
                    }
                }

                composable(SettingsCategories.CONTROL.name) {
                    SettingsNavPage(SettingsCategories.CONTROL, if (isPortraitState.value) null else navRailState) {
                        SettingsControlScreen(
                            onBackPressed = navigateUpInPane,
                        )
                    }
                }

                composable(SettingsCategories.CAST.name) {
                    SettingsNavPage(SettingsCategories.CAST, if (isPortraitState.value) null else navRailState) {
                        SettingsCastScreen(
                            toCastPanelScreen = { navController.navigateSingleTop(SettingsSubCategories.CAST_PANEL.name) },
                            toMcpScreen = { navController.navigateSingleTop(SettingsSubCategories.MCP.name) },
                            toPythonServiceScreen = {
                                navController.navigateSingleTop(SettingsSubCategories.PYTHON_SERVICE.name)
                            },
                            toComponentsScreen = { navController.navigateSingleTop(SettingsSubCategories.COMPONENTS.name) },
                            onBackPressed = navigateUpInPane,
                        )
                    }
                }

                composable(SettingsCategories.NETWORK.name) {
                    SettingsNavPage(SettingsCategories.NETWORK, if (isPortraitState.value) null else navRailState) {
                        SettingsNetworkScreen(
                            settingsViewModel = settingsViewModel,
                            toVideoPlayerProxyRuleScreen = {
                                navController.navigateSingleTop(SettingsSubCategories.VIDEO_PLAYER_PROXY_RULES.name)
                            },
                            onBackPressed = navigateUpInPane,
                        )
                    }
                }

                composable(SettingsCategories.SYNC.name) {
                    SettingsNavPage(SettingsCategories.SYNC, if (isPortraitState.value) null else navRailState) {
                        SettingsSyncScreen(
                            settingsViewModel = settingsViewModel,
                            toBackupScreen = { navController.navigateSingleTop(SettingsSubCategories.APP_BACKUP.name) },
                            onReload = onReload,
                            onBackPressed = navigateUpInPane,
                        )
                    }
                }

                composable(SettingsCategories.APP.name) {
                    SettingsNavPage(SettingsCategories.APP, if (isPortraitState.value) null else navRailState) {
                        SettingsAppScreen(
                            settingsViewModel = settingsViewModel,
                            toPermissionsScreen = { navController.navigateSingleTop(SettingsSubCategories.PERMISSIONS.name) },
                            toCacheManagementScreen = {
                                navController.navigateSingleTop(SettingsSubCategories.CACHE_MANAGEMENT.name)
                            },
                            onCheckUpdate = onCheckUpdate,
                            onReload = onReload,
                            onBackPressed = navigateUpInPane,
                        )
                    }
                }

                composable(SettingsCategories.DEBUG.name) {
                    SettingsNavPage(SettingsCategories.DEBUG, if (isPortraitState.value) null else navRailState) {
                        SettingsDebugScreen(
                            toUiSettingsDecoderInfoScreen = {
                                navController.navigateSingleTop(SettingsSubCategories.UI_SETTINGS_DECODER_INFO.name)
                            },
                            toLogScreen = { navController.navigateSingleTop(SettingsSubCategories.LOG.name) },
                            onBackPressed = navigateUpInPane,
                        )
                    }
                }

                // 原先是一级分类的页面，改版后从分类页里进入
                composable(SettingsSubCategories.WEBVIEW_PLAYER.name) {
                    SettingsWebViewPlayerScreen(
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.PYTHON_SERVICE.name) {
                    SettingsPythonServiceScreen(
                        toComponentsScreen = {
                            navController.navigateSingleTop(SettingsSubCategories.COMPONENTS.name)
                        },
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.PERMISSIONS.name) {
                    SettingsPermissionsScreen(
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.LOG.name) {
                    SettingsLogScreen(
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.COMPONENTS.name) {
                    SettingsComponentsScreen(
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.THEME.name) {
                    SettingsThemeScreen(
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
                        onDelete = { deleted ->
                            settingsViewModel.iptvSourceList =
                                IptvSourceList(settingsViewModel.iptvSourceList - deleted)
                            // 融合频道里引用这个源的路标失效；同名同址的源还在就不算删
                            if (settingsViewModel.iptvSourceList.none { it.name == deleted.name && it.url == deleted.url }) {
                                val fusionList = Configs.iptvChannelFusionList
                                val marked = FusionListOps.markSourceDeleted(fusionList, deleted.name, deleted.url)
                                if (marked !== fusionList) Configs.iptvChannelFusionList = marked
                            }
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
                            // 融合频道按「名 + 地址」引用订阅源，改名 / 改地址时把引用迁到新的
                            val fusionList = Configs.iptvChannelFusionList
                            val migrated = FusionListOps.migrateSourceRef(
                                fusionList, original.name, original.url, updated.name, updated.url,
                            )
                            if (migrated !== fusionList) Configs.iptvChannelFusionList = migrated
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

                composable(SettingsSubCategories.VIDEO_PLAYER_FILTER.name) {
                    SettingsVideoPlayerFilterScreen(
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
                        llmEndpointProvider = { Configs.videoPlayerASRTranslationLlmEndpoint },
                        onLlmEndpointChanged = { Configs.videoPlayerASRTranslationLlmEndpoint = it },
                        llmModelProvider = { Configs.videoPlayerASRTranslationLlmModel },
                        onLlmModelChanged = { Configs.videoPlayerASRTranslationLlmModel = it },
                        llmApiKeyProvider = { Configs.videoPlayerASRTranslationLlmApiKey },
                        onLlmApiKeyChanged = { Configs.videoPlayerASRTranslationLlmApiKey = it },
                        llmUaProvider = { Configs.videoPlayerASRTranslationLlmUa },
                        onLlmUaChanged = { Configs.videoPlayerASRTranslationLlmUa = it },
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

                composable(SettingsSubCategories.CACHE_MANAGEMENT.name) {
                    SettingsCacheScreen(
                        onReload = onReload,
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.CAST_PANEL.name) {
                    SettingsCastPanelScreen(
                        onBackPressed = navigateUpInPane,
                    )
                }

                composable(SettingsSubCategories.MCP.name) {
                    SettingsMcpScreen(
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
    ) {
        // 选择面板宿主：设置各页的取值行经 LocalSettingsPicker 打开右侧面板 / 底部弹层；不产生布局节点
        SettingsPickerHost {
            SettingsPanes(
                modifier = Modifier.ifElse(isPortrait, Modifier.paneContainer(paneLayoutState)),
                paneLayoutState = paneLayoutState,
                isSideBySide = isSideBySide,
                showNavRail = showNavRail,
                navHost = settingsNavHost,
                categories = {
                    SettingsCategoriesScreen(
                        channelGroupListProvider = channelGroupListProvider,
                        settingsViewModel = settingsViewModel,
                        toSettingsCategoryScreen = toPaneCategory,
                        toSettingsSubCategoryScreen = { navController.navigateSingleTop(it.name) },
                        onCheckUpdate = onCheckUpdate,
                        onBackPressed = onBackPressed,
                    )
                },
                navRail = {
                    SettingsNavRail(
                        state = navRailState,
                        current = currentCategory ?: SettingsCategories.SOURCE,
                        onSelectCategory = toPaneCategory,
                        onOpenSearch = { navController.navigateSingleTop("search") },
                    )
                },
            )
        }

        // 更新强提醒：SettingsActivity 没有承载更新页的 NavHost，启动检查发现新版本时
        // 只能消息提示。这里补上全屏覆盖层，与播放器侧同一套检查与忽略语义。
        UpdateRemindScreen()
    }

    // 返回键兜底：注册在 AppScreen 内容之后（回调列表最后、优先级最高），嵌套栈可弹时
    // 由这里直接弹出。遥控器返回键此前依赖 NavHost 内部/预测性返回的交接，实测存在
    // "闪一下停在当前页"的路径；这里保证返回键语义确定。代价是手机手势返回在设置
    // 子页不再走跟手预览，直接提交弹出。
    // 左右两栏时始终由这里处理：子页弹出，右栏根页退出设置（见 navigateUpInPane）。
    // 电视导航旁的分类页同样由这里处理：焦点在列表里先回导航，再按退出设置。
    BackHandler(enabled = innerNavHostCanPop || isSideBySide || showNavRail) {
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
 * （没有折痕时左栏固定宽，有折痕时以折痕为界，遮挡型铰链区域留空）；电视 / 横屏的分类页（[showNavRail]）
 * 在 [navHost] 之上左侧叠放 [navRail]（分类页自己让出导航宽度，见 SettingsNavPage）；其余形态只有 [navHost]，
 * 测量摆放与直接放在 Box 里相同。[navHost] 始终是第一个子项，切换形态时组合位置不变。
 * 本节点须挂 paneContainer（坐标原点）；两栏按物理左右摆放，从右到左语言下不镜像。
 */
@Composable
private fun SettingsPanes(
    paneLayoutState: PaneLayoutState,
    isSideBySide: Boolean,
    showNavRail: Boolean,
    modifier: Modifier = Modifier,
    navHost: @Composable () -> Unit,
    categories: @Composable () -> Unit,
    navRail: @Composable () -> Unit,
) {
    Layout(
        contents = listOf(
            navHost,
            when {
                isSideBySide -> categories
                showNavRail -> navRail
                else -> EmptyPane
            },
        ),
        modifier = modifier,
    ) { (navHostMeasurables, sideMeasurables), constraints ->
        val bounds = if (isSideBySide) paneLayoutState.bounds(constraints.maxWidth, constraints.maxHeight) else null
        if (bounds == null) {
            val placeables = navHostMeasurables.map { it.measure(constraints) }
            val navRailPlaceables = sideMeasurables.map {
                it.measure(constraints.copy(minWidth = 0, minHeight = 0))
            }
            layout(
                width = placeables.maxOfOrNull { it.width } ?: constraints.minWidth,
                height = placeables.maxOfOrNull { it.height } ?: constraints.minHeight,
            ) {
                placeables.forEach { it.place(0, 0) }
                navRailPlaceables.forEach { it.place(0, 0) }
            }
        } else {
            val navHostPlaceables = navHostMeasurables.map {
                it.measure(Constraints.fixed(bounds.second.width, bounds.second.height))
            }
            val categoriesPlaceables = sideMeasurables.map {
                it.measure(Constraints.fixed(bounds.first.width, bounds.first.height))
            }
            layout(constraints.maxWidth, constraints.maxHeight) {
                categoriesPlaceables.forEach { it.place(bounds.first.left, bounds.first.top) }
                navHostPlaceables.forEach { it.place(bounds.second.left, bounds.second.top) }
            }
        }
    }
}
