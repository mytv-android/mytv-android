package top.yogiczy.mytv.tv

import android.content.BroadcastReceiver
import android.content.Intent
import android.app.PictureInPictureParams
import android.content.Context
import android.content.pm.ActivityInfo
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.WindowManager
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import top.yogiczy.mytv.tv.ui.App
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
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        intent?.data?.let {
            log.i("Launched with data: $it")
            log.i("favoriteChannel parameters: ${it.getQueryParameter(PROGRAM_QUERY)}")
        }
        val favoriteChannel = intent?.data
            ?.getQueryParameter(PROGRAM_QUERY)
            ?.takeIf { it.isNotBlank() }
            ?.let { programId ->
                Configs.iptvChannelFavoriteList.find { it.channel.hash.toString() == programId }
            }
        val watchNextChannel = intent?.data
            ?.getQueryParameter(WATCH_NEXT_QUERY)
            ?.takeIf { it.isNotBlank() }
            ?.let { true} ?: false

        val toSettings = intent?.data?.host == "settings"
        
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

        setContent {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            WindowCompat.getInsetsController(window, window.decorView).let { insetsController ->
                insetsController.hide(WindowInsetsCompat.Type.statusBars())
                insetsController.hide(WindowInsetsCompat.Type.navigationBars())
                insetsController.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }

            MyTvTheme {
                App(
                    toFavoriteChannel = favoriteChannel,
                    toWatchNextChannel = watchNextChannel,
                    toSettings = toSettings,
                    voiceKeyword = voiceKeywordState.value,
                    onVoiceKeywordConsumed = {
                        voiceKeywordState.value = null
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
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra("voice_keyword")?.let {
            voiceKeywordState.value = it
        }
    }

    override fun onResume() {
        super.onResume()
        HttpServer.startService(applicationContext)
        sharJeckOpenService?.let{
            startService(it)
        }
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

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && Configs.appPipEnable) {
            try{
                val aspectRatio = Rational(16, 9)
                val params = PictureInPictureParams.Builder().setAspectRatio(aspectRatio).build()
                enterPictureInPictureMode(params)
            } catch (e: Exception) {
                // do nothing
            }
        }
    }
}
