package top.yogiczy.mytv.tv

import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.text.TextUtils
import android.util.Log
import androidx.core.app.NotificationCompat
import top.yogiczy.mytv.tv.R
import top.yogiczy.mytv.core.data.utils.Logger
import top.yogiczy.mytv.tv.ui.utils.Configs

object SharJeckOpenUtils {
    fun registerLiveTvApp(context: Context) {
        val pkgs = listOf("com.peasun.aispeech", "com.peasun.aispeechgl")
        for (pkg in pkgs) {
            val localIntent = Intent().apply {
                action = SharJeckOpenConstant.AI_OPEN_ACTION_APP_REGISTER
                val data = Bundle().apply {
                    putString("package_name", context.packageName)
                    putLong("category", SharJeckOpenConstant.SEMANTIC_LIVE)
                }
                putExtras(data)
                setPackage(pkg)
            }

            try {
                context.startService(localIntent)
            } catch (e: Exception) {
                Logger.create("SharJeckOpenUtils").e("registerLiveTvApp startService failed for $pkg: ${e.message}")
            }

            try {
                context.sendBroadcast(localIntent)
            } catch (e: Exception) {
                Logger.create("SharJeckOpenUtils").e("registerLiveTvApp sendBroadcast failed for $pkg: ${e.message}")
            }
        }
    }

    fun registerLiveTvReciver(context: Context): SharJeckOpenReceiver {
        val receiver = SharJeckOpenReceiver()
        val filter = IntentFilter().apply {
            addAction(SharJeckOpenConstant.AI_OPEN_ACTION_LIVE)
        }
        // Android 14+ 需要明确指定 RECEIVER_NOT_EXPORTED 或 RECEIVER_EXPORTED
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            context.registerReceiver(receiver, filter)
        }
        return receiver
    }

    fun startAISpeech(context: Context) {
        val pkgs = listOf("com.peasun.aispeech", "com.peasun.aispeechgl")
        for (pkg in pkgs) {
            val localIntent = Intent().apply {
                setPackage(pkg)
                setAction("com.peasun.aispeech.action.start")
            }
            try {
                context.startService(localIntent)
            } catch (e: Exception) {
                Logger.create("SharJeckOpenUtils").e("startAISpeech startService failed for $pkg: ${e.message}")
            }
        }
    }

    fun getForegroundActivityClass(context: Context): Class<*>? {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val topActivity = am?.appTasks?.firstOrNull()?.taskInfo?.topActivity
        return when (topActivity?.className) {
            PlayerActivity::class.java.name -> PlayerActivity::class.java
            MainActivity::class.java.name -> MainActivity::class.java
            else -> null
        }
    }
}

class SharJeckOpenReceiver : BroadcastReceiver() {
    private val TAG = "SharJeckOpenReceiver"
    private val Log = Logger.create(TAG)
    override fun onReceive(context: Context?, intent: Intent?) {
        if (intent == null || context == null) return

        val action = intent.action
        val data = intent.extras

        if (TextUtils.isEmpty(action)) return
        Log.i("receive $action $data")
        when (action) {
            SharJeckOpenConstant.AI_OPEN_ACTION_APP_REGISTER_REQUIRE -> {
                if (data != null) {
                    val category = data.getLong("category", -1)
                    if (category == SharJeckOpenConstant.SEMANTIC_LIVE) {
                        Log.i("register require, $category")
                        SharJeckOpenUtils.registerLiveTvApp(context)
                    }
                }
            }
        }
    }
}

class SharJeckOpenService : Service() {
    private val TAG = "SharJeckOpenService"
    private val Log = Logger.create(TAG)
    private var mHandler: Handler? = null

    override fun onCreate() {
        super.onCreate()
        mHandler = Handler(this.getMainLooper())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForce()
        mHandler?.removeCallbacks(stopServiceTask)
        mHandler?.postDelayed(stopServiceTask, 15000)
        intent?.let {
            val data = it.extras
            val action = it.action

            Log.i("action, $action")
            if (!TextUtils.isEmpty(action)) {
                when (action) {
                    SharJeckOpenConstant.AI_OPEN_ACTION_LIVE -> {
                        if (data != null) {
                            val command = data.getString("common")
                            val keyword = data.getString("keyword")

                            Log.i("receive : $command, $keyword")
                            if (!TextUtils.isEmpty(command) && !TextUtils.isEmpty(keyword)) {
                                Configs.voiceKeyword = keyword

                                val fgClass = SharJeckOpenUtils.getForegroundActivityClass(applicationContext)
                                if (fgClass == null) {
                                    val launchIntent = Intent(applicationContext, MainActivity::class.java).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                                        putExtra("voice_keyword", keyword)
                                    }
                                    startActivity(launchIntent)
                                }
                            }
                        }
                    }
                }
            }
        }
        return super.onStartCommand(intent, flags, startId)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startForce() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val CHANNEL_ONE_ID = "top.yogiczy.mytv.tv.SharJeck.openai"
                val CHANNEL_ONE_NAME = "MYTV SharJeck AI Service"
                val notificationChannel = NotificationChannel(
                    CHANNEL_ONE_ID,
                    CHANNEL_ONE_NAME,
                    NotificationManager.IMPORTANCE_HIGH
                )
                val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
                manager.createNotificationChannel(notificationChannel)

                val builder = NotificationCompat.Builder(applicationContext, CHANNEL_ONE_ID)
                val notification = builder.setOngoing(true)
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setPriority(NotificationCompat.PRIORITY_MIN)
                    .setCategory(Notification.CATEGORY_SERVICE)
                    .build()

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(10, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE)
                } else {
                    startForeground(10, notification)
                }
            }
        } catch (e: Exception) {
            Log.e(e.message ?: "Unknown error")
        }
    }

    private val stopServiceTask = Runnable {
        try {
            stopSelf()
        } catch (e: Exception) {
            Log.e(e.message ?: "Unknown error")
        }
    }
}

object SharJeckOpenConstant {
    const val AI_OPEN_ACTION_PERMISSION = "com.peasun.aispeech.aiopen.control"
    
    // open interface action define
    const val AI_OPEN_ACTION_APP_REGISTER_REQUIRE = "com.peasun.aispeech.action.app.register.require"
    const val AI_OPEN_ACTION_APP_REGISTER = "com.peasun.aispeech.action.app.register"
    const val AI_OPEN_ACTION_PLAY_SPEECH = "com.peasun.aispeech.play_speech"

    // ai open action
    const val AI_OPEN_ACTION_LIVE = "com.peasun.aispeech.action.live"
    const val AI_OPEN_ACTION_EDUCATION = "com.peasun.aispeech.action.education"
    const val AI_OPEN_ACTION_VIDEO = "com.peasun.aispeech.action.video"
    const val AI_OPEN_ACTION_MUSIC = "com.peasun.aispeech.action.music"
    const val AI_OPEN_ACTION_KTV = "com.peasun.aispeech.action.ktv"
    const val AI_OPEN_ACTION_STORY = "com.peasun.aispeech.action.story"
    const val AI_OPEN_ACTION_COOK = "com.peasun.aispeech.action.cook"
    const val AI_OPEN_ACTION_APP_STORE = "com.peasun.aispeech.action.app.store"

    const val SEMANTIC_LIVE: Long = 0x4

    // Custom actions
    const val ACTION_CHANGE_CHANNEL = "top.yogiczy.mytv.action.CHANGE_CHANNEL"
}