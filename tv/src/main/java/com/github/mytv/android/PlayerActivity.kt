package com.github.mytv.android

import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Rational
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import com.github.mytv.android.cast.CastPlayBridge
import com.github.mytv.android.mcp.RemoteControlBridge
import com.github.mytv.android.ui.material.PopupHandleableApplication
import com.github.mytv.android.ui.material.Snackbar
import com.github.mytv.android.ui.material.SnackbarUI
import com.github.mytv.android.ui.material.Visibility
import com.github.mytv.android.ui.screen.components.AppThemeWrapper
import com.github.mytv.android.ui.screen.monitor.MonitorPopup
import com.github.mytv.android.ui.screen.player.PlayerScreen
import com.github.mytv.android.ui.screen.player.PlayerViewModel
import com.github.mytv.android.ui.screen.settings.SettingsViewModel
import com.github.mytv.android.ui.screen.settings.categories.applyThemeAppColor
import com.github.mytv.android.ui.screen.settings.settingsVM
import com.github.mytv.android.ui.screensold.videoplayer.background.BackgroundPlayBridge
import com.github.mytv.android.ui.screensold.videoplayer.fusion.FusionCalibrationBridge
import com.github.mytv.android.ui.screensold.videoplayer.player.NativeComponent
import com.github.mytv.android.ui.screensold.videoplayer.player.NativeLibraryManager
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.tooling.PreviewWithLayoutGrids
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.FusionIntents
import com.github.mytv.android.ui.utils.FusionNavigation
import com.github.mytv.android.ui.utils.OrientationPolicy
import com.github.mytv.android.ui.utils.PlayerMediaKeyBridge
import com.github.mytv.android.ui.utils.PlayerCommandBridge
import com.github.mytv.android.ui.utils.PlayerCommand
import com.github.mytv.android.ui.utils.PlayerOrientationController
import com.github.mytv.android.ui.utils.ProvideAdaptiveLayout
import com.github.mytv.android.ui.utils.SpStateRegistry
import com.github.mytv.core.data.entities.epg.EpgProgramme
import com.github.mytv.core.data.utils.Globals
import com.github.mytv.core.data.utils.SP

/**
 * 播放器独立 Activity。运行在 `:player` 进程（见 Manifest），与主进程共享数据但内存/崩溃隔离。
 *
 * 调用方约定：先把 `iptvChannelLastPlay` / `iptvChannelLastPlayLineIdx` 写入 SP，再 startActivity。
 * 播放器进程通过 [com.github.mytv.core.data.utils.RemoteSPBackend] 读到同一值。
 */
class PlayerActivity : AppCompatActivity() {

    private val voiceKeywordState = mutableStateOf<String?>(null)
    /** 大屏全屏：强制横屏界面（电视浮层），由 [PlayerOrientationController] 开关 */
    private val landscapeOverrideState = mutableStateOf(false)
    private val standbyExit = PlayerStandbyExit(this)
    private var needsForegroundRefresh = true
    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var orientationController: PlayerOrientationController
    private var lastExitBackPressedAt = 0L
    private val startBackgroundPlayTask = Runnable {
        if (
            shouldStartBackgroundPlay(
                finishing = isFinishing,
                destroyed = isDestroyed,
                hasWindowFocus = hasWindowFocus(),
                backgroundPlayEnabled = Configs.appBackgroundPlayEnable,
                isPlaying = BackgroundPlayBridge.isPlaying,
            )
        ) {
            BackgroundPlayService.start(this)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (BuildConfig.FLAVOR == "standby") standbyExit.register()
        orientationController = PlayerOrientationController(this) { landscapeOverrideState.value = it }
        OrientationPolicy.apply(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).let { controller ->
            controller.hide(WindowInsetsCompat.Type.statusBars())
            controller.hide(WindowInsetsCompat.Type.navigationBars())
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        applyVoiceKeyword(intent)
        val exitOnBack = intent?.getBooleanExtra(EXTRA_EXIT_ON_BACK, false) ?: false
        if (exitOnBack) {
            // 开机直进直播时，系统返回键可能不会经过 MainContent 的遥控器按键处理，
            // 必须在 Activity 层兜底，否则默认行为会先销毁 PlayerActivity，露出 Dashboard。
            onBackPressedDispatcher.addCallback(
                this,
                object : OnBackPressedCallback(true) {
                    override fun handleOnBackPressed() {
                        exitAppWithConfirm()
                    }
                },
            )
        }
        // 横屏全屏时返回键先退出全屏。后加入的回调先执行，所以放在「开机直进直播」兜底之后。
        onBackPressedDispatcher.addCallback(this, orientationController.backCallback)
        orientationController.onConfigurationChanged(resources.configuration)
        // 回看节目随 Intent 传递（同一 IPC 信道，避免跨进程 SP 缓存时序竞争）。
        // 落到 SP，由 MainContent 就绪后统一消费，复用既有入口回看链路。
        intent?.getStringExtra(EXTRA_PENDING_PLAYBACK_PROGRAMME)
            ?.takeIf { it.isNotBlank() }
            ?.let { json ->
                runCatching { Globals.json.decodeFromString<EpgProgramme>(json) }.getOrNull()
            }
            ?.let { Configs.iptvChannelPendingPlaybackProgramme = it }
        // 投屏推送（DLNA/CastV2/AirPlay 视频）的播放地址，随 Intent 传入
        applyCastPlay(intent)
        applyRemoteCommand(intent)
        // 频道页要校准的融合频道：在 setContent 之前放好，播放页初始化时直接播它
        applyFusionCalibration(intent)

        setContent {
            MyTvTheme {
                val settingsViewModel = settingsVM
                val ctx = LocalContext.current
                val currentTheme = settingsViewModel.themeAppCurrent
                SideEffect(ctx, settingsViewModel, currentTheme?.background) {
                    applyThemeAppColor(ctx, settingsViewModel, currentTheme)
                }
                ProvideAdaptiveLayout(landscapeOverride = landscapeOverrideState.value) {
                    AppThemeWrapper(pageBackground = true) {
                        // 更新强提醒用 SimplePopup，必须由宿主渲染才能压在最上层、拿到焦点与返回；
                        // 挂在这里时它也随播放器内容一起继承主题与自适应布局。
                        PopupHandleableApplication {
                            PlayerScreen(
                                voiceKeyword = voiceKeywordState.value,
                                onVoiceKeywordConsumed = { voiceKeywordState.value = null },
                                onExitToHome = { target ->
                                    handleExit(target, exitOnBack)
                                },
                                onRequestFullscreen = { orientationController.enterFullscreen() },
                                onExitFullscreen = { orientationController.exitFullscreen() },
                                isInFullscreenProvider = { orientationController.isInFullscreen() },
                            )
                        }
                    }
                    SnackbarUI()
                    Visibility({ Configs.debugShowFps }) { MonitorPopup() }
                    Visibility({ Configs.debugShowLayoutGrids }) { PreviewWithLayoutGrids { } }
                }
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        orientationController.onConfigurationChanged(newConfig)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        applyVoiceKeyword(intent)
        applyCastPlay(intent)
        applyRemoteCommand(intent)
        applyFusionCalibration(intent)
        // AirPlay 视频推送控制命令（scrub/rate）：主进程 CastReceiverService 经同一条
        // Activity Intent 信道下发（与回看节目 EXTRA_PENDING_PLAYBACK_PROGRAMME 同信道），
        // 转给播放页注册的处理器执行（PlayerCommandBridge）
        intent.getStringExtra(EXTRA_AIRPLAY_COMMAND)
            ?.takeIf { it.isNotBlank() }
            ?.let { raw ->
                intent.removeExtra(EXTRA_AIRPLAY_COMMAND)
                PlayerCommand.fromWire(raw)?.let { PlayerCommandBridge.dispatch(it) }
            }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val isSeekKey = event.keyCode == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD ||
            event.keyCode == KeyEvent.KEYCODE_MEDIA_REWIND

        if (isSeekKey) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                if (PlayerMediaKeyBridge.dispatch(event.keyCode)) return true
            } else if (PlayerMediaKeyBridge.isAttached()) {
                // 首次按下已经完成 seek；重复和抬起事件只消费，避免交给原生播放器再次处理。
                return true
            }
        }

        return super.dispatchKeyEvent(event)
    }

    private fun applyVoiceKeyword(intent: Intent?) {
        intent?.getStringExtra(EXTRA_VOICE_KEYWORD)
            ?.takeIf { it.isNotBlank() }
            ?.let { keyword ->
                voiceKeywordState.value = keyword
                intent.removeExtra(EXTRA_VOICE_KEYWORD)
            }
    }

    /**
     * 投屏推送的播放地址转给播放页（[CastPlayBridge]，:player 进程内）切换播放。
     * 取出后移除，避免配置变更重建时重复触发。
     */
    private fun applyCastPlay(intent: Intent?) {
        intent ?: return
        val url = intent.getStringExtra(EXTRA_CAST_PLAY_URL)?.takeIf { it.isNotBlank() } ?: return
        val title = intent.getStringExtra(EXTRA_CAST_PLAY_TITLE).orEmpty()
        intent.removeExtra(EXTRA_CAST_PLAY_URL)
        intent.removeExtra(EXTRA_CAST_PLAY_TITLE)
        CastPlayBridge.request(url, title)
    }

    /**
     * AI 助手（MCP）冷启动命令：播放页还没起来时主进程只能靠 Intent 把命令带进来，
     * 播放页就绪（RemoteControlBridge.attach）后消费，与夏杰语音换台同一套等待条件。
     */
    private fun applyRemoteCommand(intent: Intent?) {
        val raw = intent?.getStringExtra(EXTRA_REMOTE_COMMAND)?.takeIf { it.isNotBlank() } ?: return
        intent.removeExtra(EXTRA_REMOTE_COMMAND)
        RemoteControlBridge.setPendingCommand(raw)
    }

    /**
     * 频道页（主进程）要校准的融合频道（[FusionIntents.calibrateNewIntent] / [FusionIntents.calibrateSavedIntent]），
     * 转给播放页（[FusionCalibrationBridge]）。取出后移除，配置变更重建时不会再触发。
     */
    private fun applyFusionCalibration(intent: Intent?) {
        FusionIntents.parseCalibration(intent)?.let { FusionCalibrationBridge.request(it) }
    }

    private fun handleExit(target: PlayerExitTarget, exitOnBack: Boolean) {
        when (target) {
            PlayerExitTarget.Back -> {
                if (exitOnBack) exitAppWithConfirm() else finish()
            }

            // 融合频道：回频道页选声音 / 回「融合频道」分组。频道页在主进程，播放器关掉，下次从频道页再拉起
            is PlayerExitTarget.Fusion -> {
                startActivity(FusionIntents.channelsIntent(this, target.navigation))
                finish()
            }

            PlayerExitTarget.Dashboard -> launchMain(MainActivity.NAV_DASHBOARD, null)
            PlayerExitTarget.Reload -> launchMain(MainActivity.NAV_RELOAD, null)
            is PlayerExitTarget.EpgGuide -> {
                // 走独立 EpgGuideActivity（主进程），叠加在 PlayerActivity 之上。Back 自然回到 Player；
                // 选频道则用 FLAG_ACTIVITY_CLEAR_TOP 重建 PlayerActivity 以读取新频道。
                startActivity(
                    EpgGuideActivity.intent(
                        context = this,
                        initialChannelHash = target.channelHash,
                        initialPlaybackStartAt = target.playbackStartAt,
                    )
                )
            }
            is PlayerExitTarget.Settings -> {
                // 走独立 SettingsActivity（主进程），叠加在 PlayerActivity 之上。Back 自然回到 Player，
                // 不再绕道 MainActivity 的 NavHost → 不会闪现 Dashboard，也不会回到 Dashboard。
                startActivity(SettingsActivity.intent(this, target.sub))
            }
        }
    }

    /** 直进直播时返回即退出应用：与主界面一致，先提示「再按一次退出」，两秒内再按才退出。 */
    private fun exitAppWithConfirm() {
        val now = SystemClock.uptimeMillis()
        if (now - lastExitBackPressedAt <= EXIT_CONFIRM_WINDOW_MS) {
            finishAffinity()
        } else {
            lastExitBackPressedAt = now
            Snackbar.show(getString(R.string.ui_app_exit))
        }
    }

    private fun launchMain(nav: String, sub: String?) {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(MainActivity.EXTRA_NAV_TARGET, nav)
            sub?.let { putExtra(MainActivity.EXTRA_NAV_SUB, it) }
        }
        startActivity(intent)
        finish()
    }

    override fun onResume() {
        super.onResume()
        // 语音 SINGLE_TOP 会先 onPause 再立刻 onResume：取消尚未执行的启动，
        // 避免 startForegroundService 后 5 秒内没 startForeground 被系统杀掉。
        mainHandler.removeCallbacks(startBackgroundPlayTask)
        BackgroundPlayService.stop(this)
        if (!needsForegroundRefresh) return
        needsForegroundRefresh = false
        // 仅在真正离开过前台后刷新：语音 SINGLE_TOP 不会走 onStop，避免主线程反复
        // 拉全量 SP / 解 JSON / 扫 so，这正是夏杰换台卡顿甚至卡死的来源。
        SP.invalidateRemoteCache()
        SpStateRegistry.refreshAll()
        orientationController.reapplyPolicy()
        NativeComponent.entries.forEach { NativeLibraryManager.checkStatus(it) }
        SettingsViewModel.instance?.refresh()
        PlayerViewModel.instance?.applyDisplaySettingsIfChanged(Configs.iptvSourceCurrent)
        PlayerViewModel.instance?.checkEpgRollover()
    }

    /**
     * 不在 onPause 同步 startForegroundService：语音 SINGLE_TOP / 透明覆盖层都会
     * onPause 后立刻 onResume，服务来不及 startForeground 就会被系统杀掉。
     * 延后到当前消息队列排空后再判断窗口是否仍无焦点，真正离开前台才启动。
     */
    override fun onPause() {
        super.onPause()
        if (!isFinishing && Configs.appBackgroundPlayEnable && BackgroundPlayBridge.isPlaying) {
            mainHandler.removeCallbacks(startBackgroundPlayTask)
            mainHandler.post(startBackgroundPlayTask)
        }
    }

    override fun onStop() {
        super.onStop()
        needsForegroundRefresh = true
        standbyExit.onStop()
    }

    override fun onDestroy() {
        standbyExit.unregister()
        mainHandler.removeCallbacks(startBackgroundPlayTask)
        BackgroundPlayService.stop(this)
        orientationController.release()
        super.onDestroy()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && Configs.appPipEnable) {
            try {
                val params = PictureInPictureParams.Builder()
                    .setAspectRatio(Rational(16, 9))
                    .build()
                enterPictureInPictureMode(params)
            } catch (e: Exception) {
                // ignore
            }
        }
    }

    override fun onPictureInPictureModeChanged(isInPip: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPip, newConfig)
        if (isInPip) return
        // 关闭小窗时 ON_STOP 可能先于 PiP 状态更新，旧的 isInPictureInPictureMode 仍是 true。
        // 等这一轮生命周期回调结束后再判断：退出画中画且没有回到前台，就按生命周期暂停。
        mainHandler.post {
            if (isDestroyed) return@post
            if (shouldPauseAfterPictureInPictureExit(
                    isInPictureInPicture = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                        isInPictureInPictureMode,
                    isResumed = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED),
                )
            ) {
                BackgroundPlayBridge.pauseForLifecycle()
            }
        }
    }

    companion object {
        /** 播放器 Back 时二次确认后 `finishAffinity()` 退出应用（用于 `appStartupScreen == Live` 直进直播）。 */
        const val EXTRA_EXIT_ON_BACK = "exit_on_back"

        /** 「再按一次退出」的确认窗口，与主界面 [com.github.mytv.android.ui.rememberDoubleBackPressedExitState] 的 2 秒一致。 */
        private const val EXIT_CONFIRM_WINDOW_MS = 2_000L

        /** 待回看节目（JSON 序列化的 [EpgProgramme]），随启动 Intent 传入。 */
        const val EXTRA_PENDING_PLAYBACK_PROGRAMME = "pending_playback_programme"

        /** 夏杰语音换台关键词，随启动 Intent 传入，避免跨进程 SP + onResume 中转。 */
        const val EXTRA_VOICE_KEYWORD = "voice_keyword"

        /**
         * AirPlay 视频推送控制命令（"rate:0"/"rate:1"/"scrub:<秒>"），随 Intent 传入，
         * onNewIntent 消费后移除；线格式与解析见 [PlayerCommand.fromWire]。
         */
        const val EXTRA_AIRPLAY_COMMAND = "airplay_command"

        /** 投屏推送（DLNA/CastV2/AirPlay 视频）的播放地址与标题，CastReceiverService 下发 */
        const val EXTRA_CAST_PLAY_URL = "cast_play_url"
        const val EXTRA_CAST_PLAY_TITLE = "cast_play_title"

        /** AI 助手（MCP）冷启动命令：RemoteRequest 的 JSON，播放页 attach 后消费 */
        const val EXTRA_REMOTE_COMMAND = "remote_command"

        fun intent(context: Context, exitOnBack: Boolean = false): Intent =
            Intent(context, PlayerActivity::class.java).apply {
                putExtra(EXTRA_EXIT_ON_BACK, exitOnBack)
            }
    }
}

internal fun shouldStartBackgroundPlay(
    finishing: Boolean,
    destroyed: Boolean,
    hasWindowFocus: Boolean,
    backgroundPlayEnabled: Boolean,
    isPlaying: Boolean,
): Boolean = !finishing && !destroyed && !hasWindowFocus && backgroundPlayEnabled && isPlaying

internal fun shouldPauseAfterPictureInPictureExit(
    isInPictureInPicture: Boolean,
    isResumed: Boolean,
): Boolean = !isInPictureInPicture && !isResumed

sealed interface PlayerExitTarget {
    data object Back : PlayerExitTarget
    data object Dashboard : PlayerExitTarget
    data object Reload : PlayerExitTarget
    data class EpgGuide(
        val channelHash: Int?,
        val playbackStartAt: Long?,
    ) : PlayerExitTarget
    data class Settings(val sub: String?) : PlayerExitTarget

    /** 融合频道校准页、「声音」捷径要主进程频道页接着做的事 */
    data class Fusion(val navigation: FusionNavigation) : PlayerExitTarget
}
