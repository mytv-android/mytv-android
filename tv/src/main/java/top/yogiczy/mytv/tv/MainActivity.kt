package top.yogiczy.mytv.tv

import android.content.Intent
import android.content.Context
import android.content.pm.ActivityInfo
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.navigation.NavHostController
import top.yogiczy.mytv.tv.ui.App
import top.yogiczy.mytv.tv.ui.screen.Screens
import top.yogiczy.mytv.tv.ui.screen.main.MainViewModel
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.ui.utils.navigateSingleTop
import top.yogiczy.mytv.tv.utlis.HttpServer
import top.yogiczy.mytv.core.data.utils.Logger
import top.yogiczy.mytv.core.data.utils.PROGRAM_QUERY
import top.yogiczy.mytv.core.data.utils.SP
import top.yogiczy.mytv.core.data.utils.WATCH_NEXT_QUERY
import kotlin.system.exitProcess

class MainActivity : AppCompatActivity() {

    private val log = Logger.create("MainActivity")
    private var sharJeckOpenReceiver: SharJeckOpenReceiver? = null
    private var sharJeckOpenService: Intent? = null
    private val voiceKeywordState = mutableStateOf<String?>(null)
    private val toSettingsState = mutableStateOf(false)
    private val toSettingsSubState = mutableStateOf<String?>(null)
    private val toDashboardState = mutableStateOf(false)
    private val toEpgGuideState = mutableStateOf(false)
    private val toReloadState = mutableStateOf(false)
    private var navController: NavHostController? = null
    private var startupPlayerLaunched = false

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        intent?.data?.let { log.i("Launched with data: $it") }

        // 深链 mytv://program?program=<hash>：找到收藏频道，写 SP，立刻启动 PlayerActivity。
        val favoriteChannel = intent?.data
            ?.getQueryParameter(PROGRAM_QUERY)
            ?.takeIf { it.isNotBlank() }
            ?.let { programId ->
                Configs.iptvChannelFavoriteList.find { it.channel.hash.toString() == programId }
            }
        if (favoriteChannel != null) {
            log.i("从外部启动，跳转至收藏频道: ${favoriteChannel.channel.name}")
            Configs.iptvChannelLastPlay = favoriteChannel.channel
            Configs.iptvChannelLastPlayLineIdx = 0
        }
        val watchNextChannel = intent?.data
            ?.getQueryParameter(WATCH_NEXT_QUERY)
            ?.takeIf { it.isNotBlank() }
            ?.let { true } ?: false

        applyNavIntent(intent)

        intent?.getStringExtra("voice_keyword")?.let {
            voiceKeywordState.value = it
        }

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
                    toReload = toReloadState.value,
                    voiceKeyword = voiceKeywordState.value,
                    onVoiceKeywordConsumed = { voiceKeywordState.value = null },
                    onNavRequestConsumed = {
                        toSettingsState.value = false
                        toSettingsSubState.value = null
                        toDashboardState.value = false
                        toEpgGuideState.value = false
                        toReloadState.value = false
                    },
                    onBackPressed = {
                        startTVProcessJob(applicationContext)
                        finish()
                        exitProcess(0)
                    },
                    onNavControllerReady = { nc -> navController = nc },
                )
            }
        }

        startTVProcessJob(applicationContext)

        // 直进直播：把启动决策放在 setContent 之后，让 MainActivity 先开始渲染（Dashboard 作为返回栈），
        // 然后再叠加 PlayerActivity。startupLive 模式下 PlayerActivity 接 exitOnBack=true，按 Back 退出整个应用。
        // 直接从 SP 读取启动界面设置，绕过 SpState 缓存，确保读到最新持久化值。
        val navTarget = intent?.getStringExtra(EXTRA_NAV_TARGET)
        val startupScreen = SP.getString(
            Configs.KEY.APP_STARTUP_SCREEN.name,
            Screens.Dashboard.name,
        )
        // 同步 SpState 缓存，避免 Compose UI 与 SP 不一致
        if (Configs.appStartupScreen != startupScreen) {
            Configs.appStartupScreen = startupScreen
        }
        val startupLive = shouldStartLivePlayer(
            startupScreen = startupScreen,
            isAppLaunchIntent = isAppLaunchIntent(
                action = intent?.action,
                explicitAppLaunch = intent?.getBooleanExtra(EXTRA_APP_LAUNCH, false) == true,
            ),
            startupPlayerAlreadyLaunched = startupPlayerLaunched,
            navTarget = navTarget,
        )
        if (favoriteChannel != null || watchNextChannel || startupLive) {
            if (startupLive) startupPlayerLaunched = true
            startActivity(PlayerActivity.intent(this, exitOnBack = startupLive))
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra("voice_keyword")?.let {
            voiceKeywordState.value = it
        }
        val navTarget = intent.getStringExtra(EXTRA_NAV_TARGET)
        if (navTarget != null) startupPlayerLaunched = false
        applyNavIntent(intent)
        if (shouldStartLivePlayer(
                startupScreen = SP.getString(
                    Configs.KEY.APP_STARTUP_SCREEN.name,
                    Screens.Dashboard.name,
                ),
                isAppLaunchIntent = isAppLaunchIntent(
                    action = intent.action,
                    explicitAppLaunch = intent.getBooleanExtra(EXTRA_APP_LAUNCH, false),
                ),
                startupPlayerAlreadyLaunched = startupPlayerLaunched,
                navTarget = navTarget,
            )
        ) {
            startupPlayerLaunched = true
            startActivity(PlayerActivity.intent(this, exitOnBack = true))
        }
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

    private fun navigateToEpgGuide() {
        val nc = navController
        if (nc != null) {
            nc.navigateSingleTop(Screens.EpgGuide())
        } else {
            toEpgGuideState.value = true
        }
    }

    override fun onResume() {
        super.onResume()
        HttpServer.startService(applicationContext)
        sharJeckOpenService?.let{
            startService(it)
        }
        Configs.voiceKeyword?.let {
            voiceKeywordState.value = it
            Configs.voiceKeyword = null
        }
        MainViewModel.instance?.checkEpgRollover()
    }

    private fun startTVProcessJob(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            DefaultChannelRecommendationJobService.startJob(context)
        }
    }
    override fun onDestroy() {
        HttpServer.stopService(applicationContext)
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

internal fun isAppLaunchIntent(
    action: String?,
    explicitAppLaunch: Boolean,
): Boolean = action == Intent.ACTION_MAIN || explicitAppLaunch

internal fun shouldStartLivePlayer(
    startupScreen: String,
    isAppLaunchIntent: Boolean,
    startupPlayerAlreadyLaunched: Boolean,
    navTarget: String?,
): Boolean =
    startupScreen == Screens.Live.name && isAppLaunchIntent &&
        !startupPlayerAlreadyLaunched && navTarget == null
