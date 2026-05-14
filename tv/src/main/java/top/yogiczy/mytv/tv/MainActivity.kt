package top.yogiczy.mytv.tv

import android.content.BroadcastReceiver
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
import top.yogiczy.mytv.tv.ui.App
import top.yogiczy.mytv.tv.ui.screen.Screens
import top.yogiczy.mytv.tv.ui.screen.settings.SettingsViewModel
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.utlis.HttpServer
import top.yogiczy.mytv.core.data.utils.Logger
import top.yogiczy.mytv.core.data.utils.PROGRAM_QUERY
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
                    voiceKeyword = voiceKeywordState.value,
                    onVoiceKeywordConsumed = { voiceKeywordState.value = null },
                    onNavRequestConsumed = {
                        toSettingsState.value = false
                        toSettingsSubState.value = null
                        toDashboardState.value = false
                    },
                    onBackPressed = {
                        startTVProcessJob(applicationContext)
                        finish()
                        exitProcess(0)
                    },
                )
            }
        }

        startTVProcessJob(applicationContext)

        // 直进直播：把启动决策放在 setContent 之后，让 MainActivity 先开始渲染（Dashboard 作为返回栈），
        // 然后再叠加 PlayerActivity。startupLive 模式下 PlayerActivity 接 exitOnBack=true，按 Back 退出整个应用。
        val startupLive = Configs.appStartupScreen == Screens.Live.name
        if (favoriteChannel != null || watchNextChannel || startupLive) {
            startActivity(PlayerActivity.intent(this, exitOnBack = startupLive))
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra("voice_keyword")?.let {
            voiceKeywordState.value = it
        }
        applyNavIntent(intent)
    }

    private fun applyNavIntent(intent: Intent?) {
        intent ?: return
        if (intent.data?.host == "settings") {
            toSettingsState.value = true
            toSettingsSubState.value = null
            return
        }
        when (intent.getStringExtra(EXTRA_NAV_TARGET)) {
            NAV_SETTINGS -> {
                toSettingsState.value = true
                toSettingsSubState.value = intent.getStringExtra(EXTRA_NAV_SUB)
            }
            NAV_DASHBOARD -> {
                toDashboardState.value = true
            }
        }
    }

    override fun onResume() {
        super.onResume()
        HttpServer.startService(applicationContext)
        sharJeckOpenService?.let{
            startService(it)
        }
        // 播放器进程可能在退出前修改了 SP（收藏、上次播放、播放器设置等）；主进程的 SettingsViewModel
        // Compose state 是缓存值，必须强制刷新让 Dashboard / Settings 等界面看到最新值。
        SettingsViewModel.instance?.refresh()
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
        const val NAV_DASHBOARD = "dashboard"
        const val NAV_SETTINGS = "settings"
    }
}
