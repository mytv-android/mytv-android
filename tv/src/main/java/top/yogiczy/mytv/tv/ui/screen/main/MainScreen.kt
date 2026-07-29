package top.yogiczy.mytv.tv.ui.screen.main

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
import top.yogiczy.mytv.core.data.entities.channel.Channel
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import top.yogiczy.mytv.tv.SharJeckOpenConstant
import top.yogiczy.mytv.tv.SharJeckOpenUtils
import top.yogiczy.mytv.core.data.entities.channel.ChannelFavorite
import top.yogiczy.mytv.core.data.entities.channel.ChannelFavoriteList
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelGroup
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelList
import top.yogiczy.mytv.core.data.entities.channel.ChannelList
import top.yogiczy.mytv.core.data.entities.epg.EpgList
import top.yogiczy.mytv.core.data.entities.epg.EpgProgramme
import top.yogiczy.mytv.core.data.entities.epg.EpgProgrammeReserve
import top.yogiczy.mytv.core.data.entities.epg.EpgProgrammeReserveList
import top.yogiczy.mytv.core.data.utils.Globals
import kotlinx.serialization.encodeToString
import top.yogiczy.mytv.tv.BuildConfig
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.ui.material.Snackbar
import top.yogiczy.mytv.tv.ui.material.PopupContent
import top.yogiczy.mytv.tv.ui.material.Visibility
import top.yogiczy.mytv.tv.ui.screen.Screens
import top.yogiczy.mytv.tv.ui.screen.about.AboutScreen
import top.yogiczy.mytv.tv.ui.screen.agreement.AgreementScreen
import top.yogiczy.mytv.tv.ui.screen.channels.ChannelsScreen
import top.yogiczy.mytv.tv.ui.screen.dashboard.DashboardScreen
import top.yogiczy.mytv.tv.ui.screen.favorites.FavoritesScreen
import top.yogiczy.mytv.tv.ui.screen.loading.LoadingScreen
import top.yogiczy.mytv.tv.ui.screen.loading.LoadingBar
import top.yogiczy.mytv.tv.ui.screen.multiview.MultiViewScreen
import top.yogiczy.mytv.tv.ui.screen.push.PushScreen
import top.yogiczy.mytv.tv.ui.screen.search.SearchScreen
import top.yogiczy.mytv.tv.ui.screen.epgguide.EpgGuideScreen
import top.yogiczy.mytv.tv.ui.screen.settings.SettingsScreen
import top.yogiczy.mytv.tv.ui.screen.settings.SettingsSubCategories
import top.yogiczy.mytv.tv.ui.screen.settings.SettingsViewModel
import top.yogiczy.mytv.tv.ui.screen.settings.settingsVM
import top.yogiczy.mytv.tv.ui.screen.update.UpdateScreen
import top.yogiczy.mytv.tv.ui.screen.update.UpdateViewModel
import top.yogiczy.mytv.tv.ui.screen.update.updateVM
import top.yogiczy.mytv.tv.ui.utils.AppRefreshCoordinator
import top.yogiczy.mytv.tv.ui.utils.handleAppRemoteKeys
import top.yogiczy.mytv.tv.ui.utils.navigateSingleTop
import top.yogiczy.mytv.tv.R
import top.yogiczy.mytv.tv.PlayerActivity
import androidx.compose.ui.platform.LocalContext

@Composable
fun MainScreen(
    modifier: Modifier = Modifier,
    toSettings: Boolean = false,
    toSettingsSub: String? = null,
    toDashboard: Boolean = false,
    toEpgGuide: Boolean = false,
    toReload: Boolean = false,
    settingsViewModel: SettingsViewModel = settingsVM,
    updateViewModel: UpdateViewModel = updateVM,
    mainViewModel: MainViewModel = mainVM,
    voiceKeyword: String? = null,
    onVoiceKeywordConsumed: () -> Unit = {},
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
        { ChannelList(settingsViewModel.iptvChannelFavoriteList.map { it.channel.copy(index = -1) }) }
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

    fun onChannelSelected(channel: Channel) {
        settingsViewModel.iptvChannelLastPlay = channel
        settingsViewModel.iptvChannelLastPlayLineIdx = 0
        context.startActivity(PlayerActivity.intent(context))
    }

    fun onChannelFavoriteToggle(channel: Channel) {

        if (!Configs.iptvChannelFavoriteEnable) return
        if (settingsViewModel.iptvChannelFavoriteList.any { it.channel.name == channel.name }) {
            settingsViewModel.iptvChannelFavoriteList =
                ChannelFavoriteList(settingsViewModel.iptvChannelFavoriteList.filter {
                    it.channel.name != channel.name
                })
            Snackbar.show("${context.getString(R.string.ui_channel_info_favorite_cancel)}${channel.name}")
        } else {
            val logo = if (Configs.iptvChannelLogoOverride || channel.logo.isNullOrBlank()) {
                Configs.resolveChannelLogoUrl(channel.standardName)
            } else channel.logo
            val favoriteChannel = ChannelFavorite(
                channel = channel.copy(logo = logo),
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
            if (Configs.appLastLatestVersion == updateViewModel.latestRelease.version) return@launch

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

    LaunchedEffect(voiceKeyword, uiState) {
        if (voiceKeyword != null && uiState is MainUiState.Ready) {
            val channelList = filteredChannelGroupListProvider().channelList
            if (channelList.isNotEmpty()) {
                val matchChannel = channelList.firstOrNull {
                    it.name.equals(voiceKeyword, ignoreCase = true) ||
                    it.standardName.equals(voiceKeyword, ignoreCase = true)
                } ?: channelList.firstOrNull {
                    it.name.contains(voiceKeyword, ignoreCase = true) ||
                    it.standardName.contains(voiceKeyword, ignoreCase = true)
                }

                if (matchChannel != null) {
                    onChannelSelected(matchChannel)
                    Snackbar.show("已为您切换至：${matchChannel.name}")
                } else {
                    Snackbar.show("未找到频道：$voiceKeyword", type = top.yogiczy.mytv.tv.ui.material.SnackbarType.ERROR)
                }
                onVoiceKeywordConsumed()
            }
        }
    }

    // 处理 MainActivity onNewIntent 带来的导航请求（PlayerActivity 退出回 Settings/Dashboard/EpgGuide）。
    // 初始加载时由 Loading.toDashboardScreen 处理；这里只负责"已经过了 Loading 之后"再收到的 intent。
    LaunchedEffect(toSettings, toSettingsSub, toDashboard, toEpgGuide, uiState) {
        if (!toSettings && !toDashboard && !toEpgGuide) return@LaunchedEffect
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
                            val startup = Configs.appStartupScreen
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
                        onChannelSelected = onChannelSelectedCb,
                        onChannelFavoriteToggle = onChannelFavoriteToggleCb,
                        epgListProvider = epgListProvider,
                        onBackPressed = { navController.navigateUp() },
                    )
                }

                composable(Screens.Favorites()) {
                    FavoritesScreen(
                        channelFavoriteListProvider = { settingsViewModel.iptvChannelFavoriteList },
                        onChannelSelected = onChannelSelectedCb,
                        onChannelFavoriteToggle = onChannelFavoriteToggleCb,
                        onChannelFavoriteClear = onChannelFavoriteClearCb,
                        epgListProvider = epgListProvider,
                        onBackPressed = { navController.navigateUp() },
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
                            onChannelSelected = onChannelSelectedCb,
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
