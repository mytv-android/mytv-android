package com.github.mytv.android.ui.screen.main

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelFavorite
import com.github.mytv.core.data.entities.channel.ChannelFavoriteList
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelGroup
import com.github.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelList
import com.github.mytv.core.data.entities.channel.ChannelList
import com.github.mytv.core.data.entities.epg.EpgList
import com.github.mytv.core.data.entities.epg.EpgProgramme
import com.github.mytv.core.data.entities.epg.EpgProgrammeReserve
import com.github.mytv.core.data.entities.epg.EpgProgrammeReserveList
import com.github.mytv.core.data.utils.Globals
import kotlinx.serialization.encodeToString
import com.github.mytv.android.BuildConfig
import com.github.mytv.android.ui.utils.ChannelChangeSource
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.material.Snackbar
import com.github.mytv.android.ui.material.PopupContent
import com.github.mytv.android.ui.material.Visibility
import com.github.mytv.android.ui.screen.Screens
import com.github.mytv.android.ui.screen.about.AboutScreen
import com.github.mytv.android.ui.screen.agreement.AgreementScreen
import com.github.mytv.android.ui.screen.channels.ChannelsScreen
import com.github.mytv.android.ui.screen.dashboard.DashboardScreen
import com.github.mytv.android.ui.screen.favorites.FavoritesScreen
import com.github.mytv.android.ui.screen.loading.LoadingScreen
import com.github.mytv.android.ui.screen.loading.LoadingBar
import com.github.mytv.android.ui.screen.multiview.MultiViewScreen
import com.github.mytv.android.ui.screen.push.PushScreen
import com.github.mytv.android.ui.screen.search.SearchScreen
import com.github.mytv.android.ui.screen.epgguide.EpgGuideScreen
import com.github.mytv.android.ui.screen.settings.SettingsScreen
import com.github.mytv.android.ui.screen.settings.SettingsSubCategories
import com.github.mytv.android.ui.screen.settings.SettingsViewModel
import com.github.mytv.android.ui.screen.settings.settingsVM
import com.github.mytv.android.ui.screen.update.UpdateScreen
import com.github.mytv.android.ui.screen.update.UpdateViewModel
import com.github.mytv.android.ui.screen.update.updateVM
import com.github.mytv.android.ui.utils.AppRefreshCoordinator
import com.github.mytv.android.ui.utils.FavoriteListOps
import com.github.mytv.android.ui.utils.FusionListOps
import com.github.mytv.android.ui.utils.FavoritePlaybackResolver
import com.github.mytv.android.ui.utils.handleAppRemoteKeys
import com.github.mytv.android.ui.utils.navigateSingleTop
import com.github.mytv.android.R
import com.github.mytv.android.PlayerActivity
import androidx.compose.ui.platform.LocalContext

@Composable
fun MainScreen(
    modifier: Modifier = Modifier,
    toSettings: Boolean = false,
    toSettingsSub: String? = null,
    toDashboard: Boolean = false,
    toEpgGuide: Boolean = false,
    toScreen: String? = null,
    toReload: Boolean = false,
    settingsViewModel: SettingsViewModel = settingsVM,
    updateViewModel: UpdateViewModel = updateVM,
    mainViewModel: MainViewModel = mainVM,
    onNavRequestConsumed: () -> Unit = {},
    onBackPressed: () -> Unit = {},
    onNavControllerReady: (NavHostController) -> Unit = {},
) {
    val coroutineScope = rememberCoroutineScope()
    val uiState by mainViewModel.uiState.collectAsState()

    mainViewModel.needRefresh = { AppRefreshCoordinator.requestSettingsRefresh(settingsViewModel) }

    // provider lambdas 用 remember 稳定下来：之前每次 MainScreen 重组都生成新 lambda 实例，
    // 通过 NavHost 传递给所有 Screen 时让 Compose 把它们视为不稳定参数，外层 uiState 一变所有 Screen 都跟着重组。
    // Remember 后引用稳定，下游只有在真正读 provider() 时才订阅 uiState 变化。
    val channelGroupListProvider = remember<() -> ChannelGroupList> {
        { (uiState as? MainUiState.Ready)?.channelGroupList ?: ChannelGroupList() }
    }
    val filteredChannelGroupListProvider = remember<() -> ChannelGroupList> {
        { (uiState as? MainUiState.Ready)?.filteredChannelGroupList ?: ChannelGroupList() }
    }
    val epgListProvider = remember<() -> EpgList> {
        { (uiState as? MainUiState.Ready)?.epgList ?: EpgList() }
    }
    val favoriteChannelListProvider = remember<() -> ChannelList> {
        // 每次读取都 map 一遍整个收藏列表会让所有读者在重组时重复分配；
        // 源列表对象没变时复用上次结果。
        var cachedSource: ChannelFavoriteList? = null
        var cachedList = ChannelList()
        val provider: () -> ChannelList = {
            val source = settingsViewModel.iptvChannelFavoriteList
            if (source !== cachedSource) {
                cachedSource = source
                cachedList = ChannelList(source.map { it.channel.copy(index = -1) })
            }
            cachedList
        }
        provider
    }
    val context = LocalContext.current
    val navController = rememberNavController()
    SideEffect { onNavControllerReady(navController) }

    var isLoading by remember { mutableStateOf(false) }

    LaunchedEffect(uiState) {
        if (!isLoading) return@LaunchedEffect
        // Error 状态下立即解除 isLoading：之前的 delay(2000) 会让 LoadingBar 多停 2 秒，错误提示走 Snackbar 即可。
        if (uiState is MainUiState.Ready || uiState is MainUiState.Error) {
            isLoading = false
        }
    }

    fun onChannelSelected(
        channel: Channel,
        source: ChannelChangeSource = ChannelChangeSource.Auto,
        groupName: String = "",
    ) {
        // 记录起播来源：播放器按这个列表换台，避免同台同时在收藏和分组里时总跳回收藏。
        // 来源未知（搜索等临时入口）时保留原来的列表上下文，不要退回「收藏优先」。
        if (source != ChannelChangeSource.Auto) {
            Configs.setChannelChangeScope(source, groupName)
        }
        // 跨订阅收藏：优先当前源目录里的同名频道，没有才按收藏记录的线路起播（不换源）
        val resolved = FavoritePlaybackResolver.resolve(
            channel = channel,
            channelGroupList = filteredChannelGroupListProvider(),
            favoriteChannels = favoriteChannelListProvider(),
        ) ?: channel
        settingsViewModel.iptvChannelLastPlay = resolved
        settingsViewModel.iptvChannelLastPlayLineIdx = 0
        context.startActivity(PlayerActivity.intent(context))
    }

    fun onChannelFavoriteToggle(channel: Channel) {

        if (!Configs.iptvChannelFavoriteEnable) return
        // 融合频道一期不能收藏：频道页的「融合频道」分组本身就是挑出来的列表
        if (FusionListOps.fusionIdOf(channel) != null) {
            Snackbar.show(context.getString(R.string.ui_fusion_favorite_unsupported))
            return
        }
        if (settingsViewModel.iptvChannelFavoriteList.any { it.channel.name == channel.name }) {
            settingsViewModel.iptvChannelFavoriteList =
                ChannelFavoriteList(settingsViewModel.iptvChannelFavoriteList.filter {
                    it.channel.name != channel.name
                })
            Snackbar.show("${context.getString(R.string.ui_channel_info_favorite_cancel)}${channel.name}")
        } else {
            val favoriteChannel = ChannelFavorite(
                channel = channel.copy(logo = FavoriteListOps.favoriteLogo(channel)),
                iptvSourceName = settingsViewModel.iptvSourceCurrent.name,
                groupName = filteredChannelGroupListProvider().channelGroup(channel).name,
            )

            settingsViewModel.iptvChannelFavoriteList =
                ChannelFavoriteList(settingsViewModel.iptvChannelFavoriteList + favoriteChannel)

            Snackbar.show("${context.getString(R.string.ui_channel_info_favorite_add)}${channel.name}")
        }
    }

    fun onChannelFavoriteClear() {
        if (!Configs.iptvChannelFavoriteEnable) return
        settingsViewModel.iptvChannelFavoriteList = ChannelFavoriteList()
        Snackbar.show("${context.getString(R.string.ui_channel_info_favorite_clear)}")
    }

    // 把 3 个高频回调包装成 stable lambda 引用：之前调用站点的 `{ onChannelSelected(it) }` 等 wrapper lambda
    // 每次重组都是新实例，导致下游 Screen 把 onChannelSelected 视为不稳定参数而无谓重组。
    val onChannelSelectedCb: (Channel) -> Unit = remember { { onChannelSelected(it) } }
    val onFavoriteChannelSelectedCb: (Channel) -> Unit = remember {
        { onChannelSelected(it, ChannelChangeSource.Favorite) }
    }
    val onHistoryChannelSelectedCb: (Channel) -> Unit = remember {
        { onChannelSelected(it, ChannelChangeSource.History) }
    }
    val onGroupChannelSelectedCb: (Channel, String) -> Unit = remember {
        { channel, groupName -> onChannelSelected(channel, ChannelChangeSource.Group, groupName) }
    }
    val onEpgChannelSelectedCb: (Channel, ChannelChangeSource, String) -> Unit = remember {
        { channel, source, groupName -> onChannelSelected(channel, source, groupName) }
    }
    val onChannelFavoriteToggleCb: (Channel) -> Unit = remember { { onChannelFavoriteToggle(it) } }
    val onChannelFavoriteClearCb: () -> Unit = remember { { onChannelFavoriteClear() } }

    // 节目单回看/预约。与 EpgGuideActivity 的处理保持一致：回看节目同时写 SP 与 Intent，
    // 规避跨进程 SP 缓存时序竞争导致 :player 进程读到空值。
    val onEpgPlaybackSelectedCb: (Channel, EpgProgramme) -> Unit = remember {
        { channel, programme ->
            settingsViewModel.iptvChannelLastPlay = channel
            settingsViewModel.iptvChannelLastPlayLineIdx = 0
            Configs.iptvChannelPendingPlaybackProgramme = programme
            context.startActivity(
                PlayerActivity.intent(context).apply {
                    putExtra(
                        PlayerActivity.EXTRA_PENDING_PLAYBACK_PROGRAMME,
                        Globals.json.encodeToString(programme),
                    )
                }
            )
        }
    }
    val onEpgReserveSelectedCb: (Channel, EpgProgramme) -> Unit = remember {
        { channel, programme ->
            val reserved = settingsViewModel.epgChannelReserveList.firstOrNull {
                it.test(channel, programme)
            }
            settingsViewModel.epgChannelReserveList = if (reserved != null) {
                Snackbar.show("取消预约：${reserved.channel} - ${reserved.programme}")
                EpgProgrammeReserveList(settingsViewModel.epgChannelReserveList - reserved)
            } else {
                Snackbar.show("已预约：${channel.name} - ${programme.title}")
                EpgProgrammeReserveList(
                    settingsViewModel.epgChannelReserveList + EpgProgrammeReserve(
                        channel = channel.name,
                        programme = programme.title,
                        startAt = programme.startAt,
                        endAt = programme.endAt,
                    )
                )
            }
        }
    }

    fun checkUpdate(quiet: Boolean = true) {
        coroutineScope.launch {
            if (!quiet) Snackbar.show("${context.getString(R.string.ui_channel_info_update_checking)}", leadingLoading = true, duration = 5000)

            delay(3000)
            updateViewModel.checkUpdate(BuildConfig.VERSION_NAME, Configs.updateChannel)

            if (!quiet) {
                if (updateViewModel.isUpdateAvailable) Snackbar.show("${context.getString(R.string.ui_channel_info_update_found)}v${updateViewModel.latestRelease.version}")
                else Snackbar.show("${context.getString(R.string.ui_channel_info_update_latest)}")
            }

            if (!updateViewModel.isUpdateAvailable) return@launch

            // 强提醒：只要还有新版本，每次启动都全屏提醒，不因忽略过而跳过。
            // 关闭强提醒时维持原行为，同一版本只消息提示一次。
            if (!Configs.updateForceRemind && Configs.appLastLatestVersion == updateViewModel.latestRelease.version) return@launch

            Configs.appLastLatestVersion = updateViewModel.latestRelease.version
            if (Configs.updateForceRemind) {
                navController.navigateSingleTop(Screens.Update())
            } else {
                if (quiet) Snackbar.show("${context.getString(R.string.ui_channel_info_update_found)}v${updateViewModel.latestRelease.version}")
            }
        }
    }

    fun reload() {
        AppRefreshCoordinator.requestSettingsRefresh(settingsViewModel)
        AppRefreshCoordinator.requestInit(mainViewModel, AppRefreshCoordinator.Reason.UserReload)
        navController.navigateUp()
        navController.navigateSingleTop(Screens.Loading())
    }

    fun reloadMainViewModelOnly() {
        AppRefreshCoordinator.requestInit(mainViewModel, AppRefreshCoordinator.Reason.UserReload)
        navController.navigateUp()
        navController.navigateSingleTop(Screens.Loading())
    }

    LaunchedEffect(toReload) {
        if (!toReload) return@LaunchedEffect
        reload()
        onNavRequestConsumed()
    }

    // 处理 MainActivity onNewIntent 带来的导航请求（PlayerActivity 退出回 Settings/Dashboard/EpgGuide）。
    // 初始加载时由 Loading.toDashboardScreen 处理；这里只负责"已经过了 Loading 之后"再收到的 intent。
    LaunchedEffect(toSettings, toSettingsSub, toDashboard, toEpgGuide, toScreen, uiState) {
        if (!toSettings && !toDashboard && !toEpgGuide && toScreen == null) return@LaunchedEffect
        if (uiState !is MainUiState.Ready) return@LaunchedEffect
        val route = navController.currentDestination?.route
        if (route == null || route.startsWith(Screens.Loading.name) || route.startsWith(Screens.Agreement.name)) {
            return@LaunchedEffect
        }
        when {
            toSettings -> {
                if (toSettingsSub != null) {
                    navController.navigateSingleTop(Screens.Settings.withArgs(toSettingsSub))
                } else {
                    navController.navigateSingleTop(Screens.Settings())
                }
            }
            toDashboard -> {
                if (!navController.popBackStack(Screens.Dashboard.name, false)) {
                    navController.navigateSingleTop(Screens.Dashboard.name)
                }
            }
            toEpgGuide -> {
                navController.navigateSingleTop(Screens.EpgGuide())
            }
            toScreen != null -> {
                navController.navigateSingleTop(toScreen)
            }
        }
        onNavRequestConsumed()
    }

    val currentRoute = navController.currentDestination?.route
    val hideContentForSettings = toSettings
        && uiState is MainUiState.Ready
        && currentRoute != null
        && !currentRoute.startsWith(Screens.Loading.name)
        && !currentRoute.startsWith(Screens.Agreement.name)

    Box(Modifier.fillMaxSize()) {
        NavHost(
            modifier = Modifier.fillMaxSize(),
            navController = navController,
            // 移除 fadeIn/fadeOut(150ms)：渐变期间新旧 Screen 同时存在，GPU 双倍合成、焦点系统竞争，
            // 在 TV 设备上是切屏掉帧的主因。改为瞬时切换，体感更顺。
            enterTransition = { EnterTransition.None },
            exitTransition = { ExitTransition.None },
            popEnterTransition = { EnterTransition.None },
            popExitTransition = { ExitTransition.None },
            startDestination = if (Configs.appAgreementAgreed) Screens.Loading() else Screens.Agreement(),
            builder = {
                composable(Screens.Agreement()) {
                    AgreementScreen(
                        onAgree = {
                            Configs.appAgreementAgreed = true
                            navController.navigateSingleTop(Screens.Loading())
                        },
                        onDisagree = onBackPressed,
                        onTouchTested = { Configs.uiFocusOptimize = false },
                    )
                }

                composable(Screens.Loading()) {
                    LoadingScreen(
                        onShowDialog = {
                            if (uiState is MainUiState.Loading)
                                isLoading = true
                        },
                        toDashboardScreen = {
                            navController.navigateUp()
                            // 启动起点：appStartupScreen=Live 已由 MainActivity 直接 startActivity(PlayerActivity)，
                            // MainScreen 这里只负责非播放器的着陆页。
                            // 启动页面来自持久化配置，云同步/网页面板推送可能写入设置页之外的值；
                            // 不收敛的话 navigateSingleTop 会先 popUpTo 一个返回栈上不存在的路由，
                            // 导航被忽略，用户停在主页。
                            val startup = Screens.resolveStartupScreen(Configs.appStartupScreen).name
                            if (toSettings) {
                                // 直接导航到设置，Dashboard 静默入栈保证 Back 键可退回
                                navController.navigate(Screens.Dashboard.name)
                                navController.navigate(
                                    if (toSettingsSub != null)
                                        Screens.Settings.withArgs(toSettingsSub)
                                    else
                                        Screens.Settings()
                                ) {
                                    launchSingleTop = true
                                }
                                onNavRequestConsumed()
                            } else if (toScreen != null) {
                                navController.navigateSingleTop(Screens.Dashboard.name)
                                navController.navigateSingleTop(toScreen)
                                onNavRequestConsumed()
                            } else if (startup != Screens.Dashboard.name && startup != Screens.Live.name) {
                                navController.navigateSingleTop(Screens.Dashboard.name)
                                navController.navigateSingleTop(startup)
                            } else {
                                navController.navigateSingleTop(Screens.Dashboard.name)
                            }
                            checkUpdate()
                        },
                    )
                }

                composable(Screens.Dashboard()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .handleAppRemoteKeys(
                                onDashboardToggle = {
                                    context.startActivity(PlayerActivity.intent(context))
                                },
                                onGlobalEpgToggle = {
                                    navController.navigateSingleTop(Screens.EpgGuide())
                                },
                            ),
                    ) {
                        DashboardScreen(
                            currentIptvSourceProvider = { settingsViewModel.iptvSourceCurrent },
                            channelFavoriteListProvider = { settingsViewModel.iptvChannelFavoriteList },
                            channelHistoryListProvider = { settingsViewModel.iptvChannelHistoryList },
                            onChannelSelected = onChannelSelectedCb,
                            onFavoriteChannelSelected = onFavoriteChannelSelectedCb,
                            onHistoryChannelSelected = onHistoryChannelSelectedCb,
                            epgListProvider = epgListProvider,
                            toLiveScreen = { context.startActivity(PlayerActivity.intent(context)) },
                            toChannelsScreen = { navController.navigateSingleTop(Screens.Channels()) },
                            toEPGScreen = { navController.navigateSingleTop(Screens.EpgGuide()) },
                            toFavoritesScreen = { navController.navigateSingleTop(Screens.Favorites()) },
                            toSearchScreen = { navController.navigateSingleTop(Screens.Search()) },
                            toMultiViewScreen = { navController.navigateSingleTop(Screens.MultiView()) },
                            toPushScreen = { navController.navigateSingleTop(Screens.Push()) },
                            toSettingsScreen = { navController.navigateSingleTop(Screens.Settings()) },
                            toAboutScreen = { navController.navigateSingleTop(Screens.About()) },
                            toSettingsIptvSourceScreen = {
                                navController.navigateSingleTop(
                                    Screens.Settings.withArgs(SettingsSubCategories.IPTV_SOURCE)
                                )
                            },
                            onReload = { reload() },
                            onBackPressed = onBackPressed,
                        )
                    }
                }

                composable(Screens.Channels()) {
                    ChannelsScreen(
                        channelGroupListProvider = filteredChannelGroupListProvider,
                        onChannelSelected = onGroupChannelSelectedCb,
                        onChannelFavoriteToggle = onChannelFavoriteToggleCb,
                        epgListProvider = epgListProvider,
                        onBackPressed = { navController.navigateUp() },
                        fusionEnabled = true,
                    )
                }

                composable(Screens.Favorites()) {
                    FavoritesScreen(
                        channelFavoriteListProvider = { settingsViewModel.iptvChannelFavoriteList },
                        onChannelSelected = onFavoriteChannelSelectedCb,
                        onChannelFavoriteToggle = onChannelFavoriteToggleCb,
                        onChannelFavoriteClear = onChannelFavoriteClearCb,
                        epgListProvider = epgListProvider,
                        onBackPressed = { navController.navigateUp() },
                        onChannelFavoriteListChange = { settingsViewModel.iptvChannelFavoriteList = it },
                        currentIptvSourceNameProvider = { settingsViewModel.iptvSourceCurrent.name },
                        iptvSourceNameListProvider = { settingsViewModel.iptvSourceList.map { it.name } },
                        catalogProvider = filteredChannelGroupListProvider,
                    )
                }

                composable(Screens.Search()) {
                    SearchScreen(
                        channelGroupListProvider = filteredChannelGroupListProvider,
                        onChannelSelected = onChannelSelectedCb,
                        onChannelFavoriteToggle = onChannelFavoriteToggleCb,
                        epgListProvider = epgListProvider,
                        onBackPressed = { navController.navigateUp() },
                    )
                }

                composable(Screens.Push()) {
                    PushScreen(
                        onBackPressed = { navController.navigateUp() },
                    )
                }

                composable(Screens.EpgGuide()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .handleAppRemoteKeys(
                                onGlobalEpgToggle = {
                                    context.startActivity(PlayerActivity.intent(context))
                                },
                            ),
                    ) {
                        EpgGuideScreen(
                            channelGroupListProvider = filteredChannelGroupListProvider,
                            epgListProvider = epgListProvider,
                            onChannelSelected = onEpgChannelSelectedCb,
                            onPlaybackSelected = onEpgPlaybackSelectedCb,
                            onReserveSelected = onEpgReserveSelectedCb,
                            isReservedProvider = { channel, programme ->
                                settingsViewModel.epgChannelReserveList.any { it.test(channel, programme) }
                            },
                            onBackPressed = { navController.navigateUp() },
                        )
                    }
                }

                composable(
                    Screens.Settings(),
                    arguments = listOf(
                        navArgument(SettingsScreen.START_DESTINATION) { type = NavType.StringType }
                    ),
                ) { backStackEntry ->
                    SettingsScreen(
                        startDestinationProvider = {
                            val startDestination =
                                backStackEntry.arguments?.getString(SettingsScreen.START_DESTINATION)

                            if (startDestination == "{${SettingsScreen.START_DESTINATION}}") null
                            else startDestination
                        },
                        channelGroupListProvider = channelGroupListProvider,
                        onCheckUpdate = { checkUpdate(false) },
                        onReload = { reload() },
                        onBackPressed = { navController.navigateUp() },
                    )
                }

                composable(Screens.About()) {
                    AboutScreen(
                        latestVersionProvider = { updateViewModel.latestRelease.version },
                        toUpdateScreen = { navController.navigateSingleTop(Screens.Update()) },
                        onBackPressed = { navController.navigateUp() },
                    )
                }

                composable(Screens.Update()) {
                    UpdateScreen(
                        onBackPressed = { navController.navigateUp() },
                    )
                }

                composable(Screens.MultiView()) {
                    MultiViewScreen(
                        channelGroupListProvider = filteredChannelGroupListProvider,
                        epgListProvider = epgListProvider,
                        onBackPressed = { navController.navigateUp() },
                    )
                }
            },
        )
        // PopupContent(
        //     visibleProvider = { isLoading },
        //     requestFocus = false,
        // ) {
        //     LoadingBar(
        //         mainUiState = uiState,
        //         visibleProvider = { isLoading },
        //     )
        // }
        LoadingBar(
            mainUiState = uiState,
            visibleProvider = { isLoading },
        )

        if (hideContentForSettings) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black),
            )
        }
    }
}
