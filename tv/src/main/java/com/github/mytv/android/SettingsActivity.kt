package com.github.mytv.android

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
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
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.android.ui.material.PopupHandleableApplication
import com.github.mytv.android.ui.material.Snackbar
import com.github.mytv.android.ui.material.SnackbarUI
import com.github.mytv.android.ui.material.Visibility
import com.github.mytv.android.ui.screen.main.MainUiState
import com.github.mytv.android.ui.screen.main.mainVM
import com.github.mytv.android.ui.screen.monitor.MonitorPopup
import com.github.mytv.android.ui.screen.components.AppThemeWrapper
import com.github.mytv.android.ui.screen.settings.SettingsScreen
import com.github.mytv.android.ui.screen.settings.SettingsViewModel
import com.github.mytv.android.ui.screen.settings.categories.applyThemeAppColor
import com.github.mytv.android.ui.screen.settings.settingsVM
import com.github.mytv.android.ui.utils.AppRefreshCoordinator
import com.github.mytv.android.ui.utils.SpStateRegistry
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.OrientationPolicy
import com.github.mytv.android.ui.utils.ProvideAdaptiveLayout
import com.github.mytv.android.ui.screen.update.updateVM
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.tooling.PreviewWithLayoutGrids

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

                ProvideAdaptiveLayout {
                    AppThemeWrapper(pageBackground = true) {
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
