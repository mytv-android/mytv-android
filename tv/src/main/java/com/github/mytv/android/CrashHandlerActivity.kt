package com.github.mytv.android

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.github.mytv.android.ui.screen.crash.CrashHandlerScreen
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.LayoutMode
import com.github.mytv.android.ui.utils.OrientationPolicy
import com.github.mytv.android.ui.utils.ProvideAdaptiveLayout
import com.github.mytv.android.ui.utils.resolveLayoutMode
import com.github.mytv.android.utlis.HttpServer
import kotlin.system.exitProcess

class CrashHandlerActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val errorMessage = intent.getStringExtra("error_message") ?: "未知错误"
        val errorStacktrace = intent.getStringExtra("error_stacktrace") ?: ""

        enableEdgeToEdge()
        // 与其他页面同一套方向策略：电视、平板与「横屏」设置下照旧横屏，手机可竖屏
        OrientationPolicy.apply(this)

        setContent {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            WindowCompat.getInsetsController(window, window.decorView).let { insetsController ->
                insetsController.hide(WindowInsetsCompat.Type.statusBars())
                insetsController.hide(WindowInsetsCompat.Type.navigationBars())
                insetsController.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }

            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

            MyTvTheme {
                val screen: @Composable () -> Unit = {
                    CrashHandlerScreen(
                        errorMessage = errorMessage,
                        errorStacktrace = errorStacktrace,
                        onRestart = {
                            startActivity(Intent(this, MainActivity::class.java))
                            finish()
                        },
                        onToSettings = {
                            startActivity(
                                Intent(this, MainActivity::class.java).apply {
                                    data = android.net.Uri.parse("mytv://settings")
                                }
                            )
                            finish()
                        },
                        onBackPressed = {
                            finish()
                            exitProcess(0)
                        },
                    )
                }

                // 横屏保持原样；竖屏套上自适应布局，拿到竖屏形态、缩放、系统栏与安全区
                val configuration = LocalConfiguration.current
                if (resolveLayoutMode(configuration.screenWidthDp, configuration.screenHeightDp) == LayoutMode.PORTRAIT) {
                    ProvideAdaptiveLayout { screen() }
                } else {
                    screen()
                }
            }
        }

        HttpServer.startService(applicationContext)
    }

    override fun onDestroy() {
        HttpServer.stopService(applicationContext)
        super.onDestroy()
    }
}