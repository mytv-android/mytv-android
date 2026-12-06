package com.github.mytv.android

import android.content.Intent
import android.content.Context
import android.Manifest
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.mutableStateOf
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.navigation.NavHostController
import com.github.mytv.android.ui.App
import com.github.mytv.android.ui.screen.Screens
import com.github.mytv.android.ui.screen.channels.ChannelsFusionBridge
import com.github.mytv.android.ui.screen.main.MainViewModel
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.ChannelChangeSource
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.FusionIntents
import com.github.mytv.android.ui.utils.FusionListOps
import com.github.mytv.android.ui.utils.OrientationPolicy
import com.github.mytv.android.ui.utils.hasLocalNetworkPermission
import com.github.mytv.android.ui.utils.isLocalNetworkPermissionRequired
import com.github.mytv.android.ui.utils.navigateSingleTop
import com.github.mytv.android.cast.CastReceiver
import com.github.mytv.android.services.ServiceRegistry
import com.github.mytv.android.utlis.DeepLinkHandler
import com.github.mytv.android.utlis.HttpServer
import com.github.mytv.android.widget.HomeWidgetRepository
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelFavorite
import com.github.mytv.core.data.entities.iptvsource.IptvSourceList
import com.github.mytv.core.data.utils.Logger
import com.github.mytv.core.data.utils.PROGRAM_QUERY
import com.github.mytv.core.data.utils.SP
import com.github.mytv.core.data.utils.WATCH_NEXT_QUERY
import kotlin.system.exitProcess

class MainActivity : AppCompatActivity() {

    private val log = Logger.create("MainActivity")
    private var sharJeckOpenReceiver: SharJeckOpenReceiver? = null
    private var sharJeckOpenService: Intent? = null
    private val toSettingsState = mutableStateOf(false)
    private val toSettingsSubState = mutableStateOf<String?>(null)
    private val toDashboardState = mutableStateOf(false)
    private val toEpgGuideState = mutableStateOf(false)
    private val toScreenState = mutableStateOf<String?>(null)
    private val toReloadState = mutableStateOf(false)
    private var navController: NavHostController? = null
    private var startupPlayerLaunched = false
    private var startupLaunchEvaluated = false

    // Android 17（API 37）本地网络保护：网页面板、本地脚本服务、DLNA 投屏的局域网可达性
    // 都依赖这个运行时权限。权限按 UID 生效，授予后已在监听的 socket 立刻恢复可达，无需重启服务。
    private val localNetworkPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            log.i("ACCESS_LOCAL_NETWORK granted=$granted")
        }

    private var localNetworkPermissionRequested = false

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        OrientationPolicy.apply(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        intent?.data?.let { log.i("Launched with data: $it") }

        // 启动器/桌面组件深链：找到频道，写 SP，立刻启动 PlayerActivity。
        val externalChannel = resolveExternalChannel(intent)
        if (externalChannel != null) {
            log.i("从外部启动，跳转至频道: ${externalChannel.name}")
            Configs.iptvChannelLastPlay = externalChannel
            Configs.iptvChannelLastPlayLineIdx = 0
            // 启动器收藏卡片 → 在收藏里换台；桌面组件/其它 → 来源未知，清掉上次的分组来源
            Configs.setChannelChangeScope(
                if (resolveFavoriteChannel(intent) != null) ChannelChangeSource.Favorite
                else ChannelChangeSource.Auto
            )
        }
        val watchNextChannel = hasWatchNextIntent(intent)

        handleDeepLink(intent, triggerReloadOnAdd = false)

        applyFusionNavigation(intent)
        applyNavIntent(intent)

        SharJeckOpenUtils.startAISpeech(this)
        SharJeckOpenUtils.registerLiveTvApp(this)
        sharJeckOpenReceiver = SharJeckOpenUtils.registerLiveTvReciver(this)
        sharJeckOpenService = Intent(this, SharJeckOpenService::class.java)
        sharJeckOpenService?.let{
            startService(it)
        }

        // Window 配置只在 Activity 创建时执行一次：放在 setContent lambda 内会随根 Composable 重组反复触发 IPC。
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).let { insetsController ->
            insetsController.hide(WindowInsetsCompat.Type.statusBars())
            insetsController.hide(WindowInsetsCompat.Type.navigationBars())
            insetsController.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        setContent {
            MyTvTheme {
                App(
                    toSettings = toSettingsState.value,
                    toSettingsSub = toSettingsSubState.value,
                    toDashboard = toDashboardState.value,
                    toEpgGuide = toEpgGuideState.value,
                    toScreen = toScreenState.value,
                    toReload = toReloadState.value,
                    onNavRequestConsumed = {
                        toSettingsState.value = false
                        toSettingsSubState.value = null
                        toDashboardState.value = false
                        toEpgGuideState.value = false
                        toScreenState.value = null
                        toReloadState.value = false
                    },
                    onBackPressed = {
                        // 进程即将被主动结束：先清运行哨兵，避免下次冷启动被误判为崩溃循环
                        ServiceRegistry.markCleanExit()
                        startTVProcessJob(applicationContext)
                        finish()
                        exitProcess(0)
                    },
                    onNavControllerReady = { nc -> navController = nc },
                )
            }
        }

        startTVProcessJob(applicationContext)

        // 深链直接播放（收藏节目 / Watch Next / 桌面组件）与启动页面设置无关，立即拉起播放器
        if (externalChannel != null || watchNextChannel) {
            startActivity(PlayerActivity.intent(this, exitOnBack = false))
        }

        // 直进直播：把启动决策放在 setContent 之后，让 MainActivity 先开始渲染（Dashboard 作为返回栈），
        // 然后再叠加 PlayerActivity。startupLive 模式下 PlayerActivity 接 exitOnBack=true，按 Back 退出整个应用。
        // 被系统回收后重建时（典型：播放器里点「主页」，而主进程已在后台被杀），onCreate 拿到的是原始启动
        // Intent，导航参数要等 onNewIntent 才送达（框架在首次 onResume 之前投递 pending new intents）。
        // 若此时按「没有导航目标」直接拉起播放器，会把刚打开的首页顶掉；因此推迟到首次 onResume 再判断。
        if (savedInstanceState == null) {
            startupLaunchEvaluated = true
            startStartupPlayerIfNeeded()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleDeepLink(intent, triggerReloadOnAdd = true)
        // 启动器点击收藏/继续观看时，若应用任务已存在，系统可能只把 Intent 投递给已有的
        // MainActivity（SINGLE_TOP / 任务复用），onCreate 里的处理不会执行；不在这里补上，
        // 点击收藏只会把应用带回首页。CLEAR_TOP 让正在播放的 PlayerActivity 换台而不是再叠一个。
        val externalChannel = resolveExternalChannel(intent)
        if (externalChannel != null) {
            log.i("从外部启动，跳转至频道: ${externalChannel.name}")
            Configs.iptvChannelLastPlay = externalChannel
            Configs.iptvChannelLastPlayLineIdx = 0
            Configs.setChannelChangeScope(
                if (resolveFavoriteChannel(intent) != null) ChannelChangeSource.Favorite
                else ChannelChangeSource.Auto
            )
        }
        if (externalChannel != null || hasWatchNextIntent(intent)) {
            startActivity(PlayerActivity.intent(this).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
            return
        }
        val navTarget = intent.getStringExtra(EXTRA_NAV_TARGET)
        if (navTarget != null) startupPlayerLaunched = false
        applyFusionNavigation(intent)
        applyNavIntent(intent)
        if (shouldStartLivePlayer(
                startupScreen = Screens.resolveStartupScreen(
                    SP.getString(
                        Configs.KEY.APP_STARTUP_SCREEN.name,
                        Screens.Dashboard.name,
                    )
                ).name,
                hasDeepLink = intent.data != null,
                startupPlayerAlreadyLaunched = startupPlayerLaunched,
                navTarget = navTarget,
            )
        ) {
            startupPlayerLaunched = true
            startActivity(PlayerActivity.intent(this, exitOnBack = true))
        }
    }

    /** 启动器收藏卡片：`mytv://android.recommendation?favorite_id=<channel.hash>` */
    private fun resolveFavoriteChannel(intent: Intent?): ChannelFavorite? =
        intent?.data
            ?.getQueryParameter(PROGRAM_QUERY)
            ?.takeIf { it.isNotBlank() }
            ?.let { favoriteId ->
                Configs.iptvChannelFavoriteList.find { it.channel.hash.toString() == favoriteId }
            }

    /** 启动器收藏卡片或桌面组件的按 hash 起播入口。 */
    private fun resolveExternalChannel(intent: Intent?): Channel? {
        resolveFavoriteChannel(intent)?.let { return it.channel }
        if (intent?.data?.host != "android.widget") return null
        val hash = intent.data?.getQueryParameter("channel_hash")?.toIntOrNull() ?: return null
        return HomeWidgetRepository.channelByHash(hash)
    }

    /** 启动器继续观看卡片：`mytv://android.watchnext?watchnext_id=<channel.hash>` */
    private fun hasWatchNextIntent(intent: Intent?): Boolean =
        intent?.data
            ?.getQueryParameter(WATCH_NEXT_QUERY)
            ?.takeIf { it.isNotBlank() } != null

    /**
     * 处理外部深链（nanotv://play、https://play.aptv.app/<url>、mytv://play、mytv://add）。
     * 播放：写入 lastPlay 后用 CLEAR_TOP 重建 PlayerActivity 读取新频道（与 EpgGuide 选台一致）。
     * 加订阅源：按 url 去重（已存在则更新），设为当前源；热启动时通过 reload 让 MainViewModel 加载新源。
     */
    private fun handleDeepLink(intent: Intent?, triggerReloadOnAdd: Boolean) {
        val action = DeepLinkHandler.parse(intent?.data, intent?.dataString) ?: return
        when (action) {
            is DeepLinkHandler.Action.Play -> {
                log.i("深链播放: ${action.channel.name} -> ${action.channel.lineList.firstOrNull()?.url}")
                Configs.iptvChannelLastPlay = action.channel
                Configs.iptvChannelLastPlayLineIdx = 0
                Configs.setChannelChangeScope(ChannelChangeSource.Auto)
                startActivity(
                    PlayerActivity.intent(this).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
                )
            }

            is DeepLinkHandler.Action.AddSource -> {
                log.i("深链添加订阅源: ${action.source.name} -> ${action.source.url}")
                val source = action.source
                val list = Configs.iptvSourceList
                val existingIdx = list.indexOfFirst { it.url == source.url }
                val newList = IptvSourceList(
                    if (existingIdx >= 0) list.toMutableList().apply { set(existingIdx, source) }
                    else list + source
                )
                Configs.iptvSourceList = newList
                // 同地址的源被覆盖时可能改了名：融合频道按「名 + 地址」引用，迁到新名字
                val replaced = list.getOrNull(existingIdx)
                if (replaced != null) {
                    val fusionList = Configs.iptvChannelFusionList
                    val migrated = FusionListOps.migrateSourceRef(
                        fusionList, replaced.name, replaced.url, source.name, source.url,
                    )
                    if (migrated !== fusionList) Configs.iptvChannelFusionList = migrated
                }
                Configs.iptvSourceCurrentIdx = newList.indexOf(source)
                Toast.makeText(this, "已添加订阅源：${source.name}", Toast.LENGTH_SHORT).show()
                if (triggerReloadOnAdd) toReloadState.value = true
            }
        }
    }

    /**
     * 播放器校准页 / 「声音」捷径要频道页接着做的事（选声音、选画面、回「融合频道」分组），交给频道页。
     * 要在导航到频道页之前放好：导航会重建频道页，新页面组合时取走。
     */
    private fun applyFusionNavigation(intent: Intent?) {
        FusionIntents.parseNavigation(intent)?.let { ChannelsFusionBridge.request(it) }
    }

    private fun applyNavIntent(intent: Intent?) {
        intent ?: return
        if (intent.data?.host == "settings") {
            navigateToSettings(null)
            return
        }
        when (intent.getStringExtra(EXTRA_NAV_TARGET)) {
            NAV_SETTINGS -> navigateToSettings(intent.getStringExtra(EXTRA_NAV_SUB))
            NAV_DASHBOARD -> navigateToDashboard()
            NAV_EPG_GUIDE -> navigateToEpgGuide()
            Screens.Channels.name -> navigateToScreen(Screens.Channels)
            Screens.Favorites.name -> navigateToScreen(Screens.Favorites)
            Screens.Search.name -> navigateToScreen(Screens.Search)
            NAV_RELOAD -> toReloadState.value = true
        }
    }

    private fun navigateToSettings(sub: String?) {
        val nc = navController
        if (nc != null) {
            val route = if (sub != null) Screens.Settings.withArgs(sub) else Screens.Settings()
            nc.navigateSingleTop(route)
        } else {
            toSettingsState.value = true
            toSettingsSubState.value = sub
        }
    }

    private fun navigateToDashboard() {
        val nc = navController
        if (nc != null) {
            if (!nc.popBackStack(Screens.Dashboard.name, false)) {
                nc.navigateSingleTop(Screens.Dashboard.name)
            }
        } else {
            toDashboardState.value = true
        }
    }

    private fun navigateToScreen(screen: Screens) {
        val nc = navController
        if (nc != null) {
            nc.navigateSingleTop(screen.name)
        } else {
            toScreenState.value = screen.name
        }
    }

    private fun navigateToEpgGuide() {
        val nc = navController
        if (nc != null) {
            nc.navigateSingleTop(Screens.EpgGuide())
        } else {
            toEpgGuideState.value = true
        }
    }

    /**
     * 直进直播：按启动页面设置决定是否在 MainActivity 之上再叠加播放器。
     * 必须晚于 onNewIntent 调用，恢复场景才能看到新 Intent 里的导航目标。
     */
    private fun startStartupPlayerIfNeeded() {
        // 直接从 SP 读取启动界面设置，绕过 SpState 缓存，确保读到最新持久化值。
        val startupScreen = Screens.resolveStartupScreen(
            SP.getString(
                Configs.KEY.APP_STARTUP_SCREEN.name,
                Screens.Dashboard.name,
            )
        ).name
        // 同步 SpState 缓存，避免 Compose UI 与 SP 不一致
        if (Configs.appStartupScreen != startupScreen) {
            Configs.appStartupScreen = startupScreen
        }
        if (!shouldStartLivePlayer(
                startupScreen = startupScreen,
                hasDeepLink = intent?.data != null,
                startupPlayerAlreadyLaunched = startupPlayerLaunched,
                navTarget = intent?.getStringExtra(EXTRA_NAV_TARGET),
            )
        ) return
        startupPlayerLaunched = true
        startActivity(PlayerActivity.intent(this, exitOnBack = true))
    }

    /**
     * 进首页后申请一次本地网络访问权限（只在 Android 17 且 targetSdk ≥ 37 时需要，
     * 见 [isLocalNetworkPermissionRequired]）。不重复申请：用户拒绝后每次回前台都弹会变成骚扰，
     * 需要时从「设置 → 权限 → 本地网络访问」重新授予。
     */
    private fun requestLocalNetworkPermissionIfNeeded() {
        if (localNetworkPermissionRequested) return
        if (!isLocalNetworkPermissionRequired(this)) return
        if (hasLocalNetworkPermission(this)) return
        localNetworkPermissionRequested = true
        localNetworkPermissionLauncher.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
    }

    override fun onResume() {
        super.onResume()
        OrientationPolicy.apply(this)
        requestLocalNetworkPermissionIfNeeded()
        HttpServer.startService(applicationContext)
        // 投屏接收端跟随面板服务的启动位置，按设置启停（回前台时也能吃到设置变更）
        if (Configs.castReceiverEnabled) {
            CastReceiver.start(applicationContext)
        } else {
            CastReceiver.stop(applicationContext)
        }
        sharJeckOpenService?.let{
            startService(it)
        }
        MainViewModel.instance?.checkEpgRollover()
        // 被系统回收后重建时，onCreate 里推迟的启动判断在这里做：框架已在此之前投递完 pending new intents
        if (!startupLaunchEvaluated) {
            startupLaunchEvaluated = true
            startStartupPlayerIfNeeded()
        }
    }

    private fun startTVProcessJob(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            DefaultChannelRecommendationJobService.startJob(context)
        }
    }
    override fun onDestroy() {
        HttpServer.stopService(applicationContext)
        CastReceiver.stop(applicationContext)
        sharJeckOpenReceiver?.let{
            this.unregisterReceiver(it)
        }
        super.onDestroy()
    }

    companion object {
        const val EXTRA_NAV_TARGET = "nav_target"
        const val EXTRA_NAV_SUB = "nav_sub"
        const val EXTRA_APP_LAUNCH = "app_launch"
        const val NAV_DASHBOARD = "dashboard"
        const val NAV_SETTINGS = "settings"
        const val NAV_EPG_GUIDE = "epg_guide"
        const val NAV_RELOAD = "reload"
    }
}

internal fun shouldStartLivePlayer(
    startupScreen: String,
    hasDeepLink: Boolean,
    startupPlayerAlreadyLaunched: Boolean,
    navTarget: String?,
): Boolean =
    startupScreen == Screens.Live.name && !hasDeepLink &&
        !startupPlayerAlreadyLaunched && navTarget == null
