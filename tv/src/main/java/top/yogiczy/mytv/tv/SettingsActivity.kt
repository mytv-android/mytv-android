package top.yogiczy.mytv.tv

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList
import top.yogiczy.mytv.tv.ui.material.PopupHandleableApplication
import top.yogiczy.mytv.tv.ui.material.Snackbar
import top.yogiczy.mytv.tv.ui.material.SnackbarUI
import top.yogiczy.mytv.tv.ui.material.Visibility
import top.yogiczy.mytv.tv.ui.screen.main.MainUiState
import top.yogiczy.mytv.tv.ui.screen.main.mainVM
import top.yogiczy.mytv.tv.ui.screen.monitor.MonitorPopup
import top.yogiczy.mytv.tv.ui.screen.components.AppThemeWrapper
import top.yogiczy.mytv.tv.ui.screen.settings.SettingsScreen
import top.yogiczy.mytv.tv.ui.screen.settings.SettingsViewModel
import top.yogiczy.mytv.tv.ui.screen.settings.categories.applyThemeAppColor
import top.yogiczy.mytv.tv.ui.screen.settings.settingsVM
import top.yogiczy.mytv.tv.ui.utils.AppRefreshCoordinator
import top.yogiczy.mytv.tv.ui.utils.SpStateRegistry
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.ui.utils.OrientationPolicy
import top.yogiczy.mytv.tv.ui.utils.ProvideAdaptiveLayout
import top.yogiczy.mytv.tv.ui.screen.update.updateVM
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.tooling.PreviewWithLayoutGrids

/**
 * 设置独立 Activity（主进程）。
 *
 * 设计目标：让 [PlayerActivity] 能直接 startActivity 进入 Settings，而不必先经过
 * [MainActivity] 的 Compose NavHost。Android task 栈天然处理 Back，返回时直接回到
 * 调用者（通常是 PlayerActivity 或 MainActivity），不再有 Dashboard 闪现。
 */
class SettingsActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        OrientationPolicy.apply(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).let { controller ->
            controller.hide(WindowInsetsCompat.Type.statusBars())
            controller.hide(WindowInsetsCompat.Type.navigationBars())
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        val sub = intent?.getStringExtra(EXTRA_SUB)

        setContent {
            MyTvTheme {
                val settingsViewModel = settingsVM
                val mainViewModel = mainVM
                val updateViewModel = updateVM
                val context = LocalContext.current
                val coroutineScope = rememberCoroutineScope()

                // Collect uiState so recomposition is driven by StateFlow emissions,
                // not by raw .value reads that bypass Compose's observation.
                val uiState by mainViewModel.uiState.collectAsState()

                // provider lambda 用 remember 稳定下来：之前每次重组都生成新 lambda 实例，
                // 传递给 SettingsScreen 时让 Compose 把它们视为不稳定参数而触发无谓重组。
                // Remember 后引用稳定，下游只有在真正读 provider() 时才订阅 uiState 变化。
                val channelGroupListProvider = remember<() -> ChannelGroupList> {
                    { (uiState as? MainUiState.Ready)?.channelGroupList ?: ChannelGroupList() }
                }

                val currentThemeName = settingsViewModel.themeAppCurrent?.name
                LaunchedEffect(currentThemeName) {
                    val theme = settingsViewModel.themeAppCurrent
                    if (theme != null) {
                        applyThemeAppColor(context, settingsViewModel, theme)
                    }
                }

                ProvideAdaptiveLayout(portraitBackground = MaterialTheme.colorScheme.background) {
                    AppThemeWrapper {
                        PopupHandleableApplication {
                            SettingsScreen(
                                startDestinationProvider = { sub },
                                channelGroupListProvider = channelGroupListProvider,
                                onCheckUpdate = {
                                    // SettingsActivity 没有 NavHost，发现更新时只 Snackbar 提示；
                                    // 用户要安装更新可回到 Dashboard → 关于 → 检查更新。
                                    coroutineScope.launch {
                                        Snackbar.show(
                                            context.getString(R.string.ui_channel_info_update_checking),
                                            leadingLoading = true,
                                            duration = 5000,
                                        )
                                        delay(3000)
                                        updateViewModel.checkUpdate(
                                            BuildConfig.VERSION_NAME,
                                            Configs.updateChannel,
                                        )
                                        if (updateViewModel.isUpdateAvailable) {
                                            Snackbar.show(
                                                "${context.getString(R.string.ui_channel_info_update_found)}v${updateViewModel.latestRelease.version}",
                                            )
                                        } else {
                                            Snackbar.show(context.getString(R.string.ui_channel_info_update_latest))
                                        }
                                    }
                                },
                                onReload = {
                                    SpStateRegistry.refreshAll()
                                    AppRefreshCoordinator.requestSettingsRefresh(settingsViewModel)
                                    AppRefreshCoordinator.requestInit(mainViewModel, AppRefreshCoordinator.Reason.UserReload)
                                },
                                onBackPressed = { finish() },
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

    override fun onResume() {
        super.onResume()
        OrientationPolicy.apply(this)
    }

    companion object {
        const val EXTRA_SUB = "sub"

        fun intent(context: Context, sub: String? = null): Intent =
            Intent(context, SettingsActivity::class.java).apply {
                sub?.let { putExtra(EXTRA_SUB, it) }
            }
    }
}
