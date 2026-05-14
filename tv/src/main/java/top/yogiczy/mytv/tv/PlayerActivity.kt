package top.yogiczy.mytv.tv

import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import top.yogiczy.mytv.tv.ui.screen.player.PlayerScreen
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.utils.Configs

/**
 * 播放器独立 Activity。运行在 `:player` 进程（见 Manifest），与主进程共享数据但内存/崩溃隔离。
 *
 * 调用方约定：先把 `iptvChannelLastPlay` / `iptvChannelLastPlayLineIdx` 写入 SP，再 startActivity。
 * 播放器进程通过 [top.yogiczy.mytv.core.data.utils.RemoteSPBackend] 读到同一值。
 */
class PlayerActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).let { controller ->
            controller.hide(WindowInsetsCompat.Type.statusBars())
            controller.hide(WindowInsetsCompat.Type.navigationBars())
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        val exitOnBack = intent?.getBooleanExtra(EXTRA_EXIT_ON_BACK, false) ?: false

        setContent {
            MyTvTheme {
                PlayerScreen(
                    onExitToHome = { target -> handleExit(target, exitOnBack) },
                )
            }
        }
    }

    private fun handleExit(target: PlayerExitTarget, exitOnBack: Boolean) {
        when (target) {
            PlayerExitTarget.Back -> {
                if (exitOnBack) finishAffinity() else finish()
            }

            PlayerExitTarget.Dashboard -> launchMain(MainActivity.NAV_DASHBOARD, null)
            is PlayerExitTarget.Settings -> launchMain(MainActivity.NAV_SETTINGS, target.sub)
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

    companion object {
        /** 播放器 Back 时直接 `finishAffinity()` 退出应用（用于 `appStartupScreen == Live` 直进直播）。 */
        const val EXTRA_EXIT_ON_BACK = "exit_on_back"

        fun intent(context: Context, exitOnBack: Boolean = false): Intent =
            Intent(context, PlayerActivity::class.java).apply {
                putExtra(EXTRA_EXIT_ON_BACK, exitOnBack)
            }
    }
}

sealed interface PlayerExitTarget {
    data object Back : PlayerExitTarget
    data object Dashboard : PlayerExitTarget
    data class Settings(val sub: String?) : PlayerExitTarget
}
