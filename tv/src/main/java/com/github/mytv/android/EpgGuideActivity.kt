package com.github.mytv.android

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.entities.epg.EpgList
import com.github.mytv.core.data.entities.epg.EpgProgrammeReserve
import com.github.mytv.core.data.entities.epg.EpgProgrammeReserveList
import com.github.mytv.core.data.utils.Globals
import kotlinx.serialization.encodeToString
import com.github.mytv.android.ui.material.Snackbar
import com.github.mytv.android.ui.material.PopupHandleableApplication
import com.github.mytv.android.ui.material.SnackbarUI
import com.github.mytv.android.ui.material.Visibility
import com.github.mytv.android.ui.screen.epgguide.EpgGuideScreen
import com.github.mytv.android.ui.screen.main.MainUiState
import com.github.mytv.android.ui.screen.main.mainVM
import com.github.mytv.android.ui.screen.monitor.MonitorPopup
import com.github.mytv.android.ui.screen.components.AppThemeWrapper
import com.github.mytv.android.ui.screen.settings.SettingsViewModel
import com.github.mytv.android.ui.screen.settings.categories.applyThemeAppColor
import com.github.mytv.android.ui.screen.settings.settingsVM
import com.github.mytv.android.ui.utils.ChannelChangeSource
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.OrientationPolicy
import com.github.mytv.android.ui.utils.ProvideAdaptiveLayout
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.tooling.PreviewWithLayoutGrids

/**
 * 节目单独立 Activity（主进程）。
 *
 * 设计目标：让 [PlayerActivity] 能直接 startActivity 进入 EpgGuide，而不必先经过
 * [MainActivity] 的 Compose NavHost。Back 自然回到 PlayerActivity，不再绕道 Dashboard。
 *
 * 频道选择：用 [Intent.FLAG_ACTIVITY_CLEAR_TOP] 启动 PlayerActivity——standard launchMode 下
 * 这会**销毁并重建** PlayerActivity（同时清掉本 Activity），新实例 onCreate 时从 SP 读到刚写入
 * 的新频道并播放。如果不重建，已存在的 PlayerActivity 的 MainContent 不会响应 SP 变化（其
 * `LaunchedEffect(uiState)` 只在 uiState 首次 Ready 时跑一次）。
 */
class EpgGuideActivity : AppCompatActivity() {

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

        setContent {
            MyTvTheme {
                val initialChannelHash = if (intent.hasExtra(EXTRA_INITIAL_CHANNEL_HASH)) {
                    intent.getIntExtra(EXTRA_INITIAL_CHANNEL_HASH, 0)
                } else {
                    null
                }
                val initialPlaybackStartAt = if (intent.hasExtra(EXTRA_INITIAL_PLAYBACK_START_AT)) {
                    intent.getLongExtra(EXTRA_INITIAL_PLAYBACK_START_AT, 0L)
                } else {
                    null
                }
                val settingsViewModel = settingsVM
                val mainViewModel = mainVM
                val context = LocalContext.current
                val uiState by mainViewModel.uiState.collectAsState()

                val currentTheme = settingsViewModel.themeAppCurrent
                SideEffect(context, settingsViewModel, currentTheme?.background) {
                    applyThemeAppColor(context, settingsViewModel, currentTheme)
                }

                // provider lambdas 用 remember 稳定下来：之前每次重组都生成新 lambda 实例，
                // 传递给 EpgGuideScreen 时让 Compose 把它们视为不稳定参数，外层 uiState 一变就触发无谓重组。
                // Remember 后引用稳定，下游只有在真正读 provider() 时才订阅 uiState 变化。
                val channelGroupListProvider = remember<() -> ChannelGroupList> {
                    { (uiState as? MainUiState.Ready)?.filteredChannelGroupList ?: ChannelGroupList() }
                }
                val epgListProvider = remember<() -> EpgList> {
                    { (uiState as? MainUiState.Ready)?.epgList ?: EpgList() }
                }

                ProvideAdaptiveLayout {
                    AppThemeWrapper(pageBackground = true) {
                        // 节目详情用 SimplePopup，必须有 PopupHandleableApplication 宿主来渲染，
                        // 否则弹窗被推进 LocalPopupState 的默认实例，本 Activity 里永远不显示。
                        PopupHandleableApplication {
                            EpgGuideScreen(
                                channelGroupListProvider = channelGroupListProvider,
                                epgListProvider = epgListProvider,
                                initialChannelHash = initialChannelHash,
                                initialPlaybackStartAt = initialPlaybackStartAt,
                                onChannelSelected = { channel ->
                                    settingsViewModel.iptvChannelLastPlay = channel
                                    settingsViewModel.iptvChannelLastPlayLineIdx = 0
                                    Configs.setChannelChangeScope(ChannelChangeSource.Auto)
                                    // FLAG_ACTIVITY_CLEAR_TOP（standard launchMode）：把 EpgGuideActivity（本 Activity）
                                    // 以及栈中已存在的 PlayerActivity 一并清掉，重建一个全新的 PlayerActivity——
                                    // 新实例 onCreate 时会从 SP 读到刚写入的新频道。
                                    val intent = PlayerActivity.intent(this@EpgGuideActivity).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
                                    }
                                    startActivity(intent)
                                },
                                onPlaybackSelected = { channel, programme ->
                                    // 写入待回看节目 + 目标频道，重建 PlayerActivity 消费后进入回看模式。
                                    settingsViewModel.iptvChannelLastPlay = channel
                                    settingsViewModel.iptvChannelLastPlayLineIdx = 0
                                    Configs.setChannelChangeScope(ChannelChangeSource.Auto)
                                    Configs.iptvChannelPendingPlaybackProgramme = programme
                                    val intent = PlayerActivity.intent(this@EpgGuideActivity).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
                                        // 跨进程 SP 缓存存在时序竞争，回看节目随 Intent 传递保证送达。
                                        putExtra(
                                            PlayerActivity.EXTRA_PENDING_PLAYBACK_PROGRAMME,
                                            Globals.json.encodeToString(programme),
                                        )
                                    }
                                    startActivity(intent)
                                },
                                onReserveSelected = { channel, programme ->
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
                                },
                                isReservedProvider = { channel, programme ->
                                    settingsViewModel.epgChannelReserveList.any { it.test(channel, programme) }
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
        private const val EXTRA_INITIAL_CHANNEL_HASH = "initial_channel_hash"
        private const val EXTRA_INITIAL_PLAYBACK_START_AT = "initial_playback_start_at"

        fun intent(
            context: Context,
            initialChannelHash: Int? = null,
            initialPlaybackStartAt: Long? = null,
        ): Intent = Intent(context, EpgGuideActivity::class.java).apply {
            initialChannelHash?.let { putExtra(EXTRA_INITIAL_CHANNEL_HASH, it) }
            initialPlaybackStartAt?.let { putExtra(EXTRA_INITIAL_PLAYBACK_START_AT, it) }
        }
    }
}
