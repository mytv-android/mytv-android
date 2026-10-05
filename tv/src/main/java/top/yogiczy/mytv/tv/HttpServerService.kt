package top.yogiczy.mytv.tv

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import top.yogiczy.mytv.tv.R
import top.yogiczy.mytv.tv.python.PythonServiceManager
import top.yogiczy.mytv.tv.ui.utils.Configs
import top.yogiczy.mytv.tv.utlis.HttpServer

class HttpServerService : Service() {
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForce()
        HttpServer.start(applicationContext)
        // Python 服务跟随面板服务生命周期（同样在主进程运行）
        PythonServiceManager.startEnabledServices(Configs.pythonServiceList)
        return START_STICKY
    }

    private fun startForce() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val CHANNEL_ID = "top.yogiczy.mytv.tv.httpserver"
                val CHANNEL_NAME = "MYTV HTTP Server"
                val notificationChannel = NotificationChannel(
                    CHANNEL_ID,
                    CHANNEL_NAME,
                    NotificationManager.IMPORTANCE_LOW
                )
                val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
                manager.createNotificationChannel(notificationChannel)

                val builder = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
                val notification = builder.setOngoing(true)
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setContentTitle("遥控服务")
                    .setContentText("远程遥控服务正在后台运行...")
                    .setPriority(NotificationCompat.PRIORITY_LOW)
                    .setCategory(Notification.CATEGORY_SERVICE)
                    .build()

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    startForeground(11, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(11, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
                } else {
                    startForeground(11, notification)
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }

    override fun onDestroy() {
        super.onDestroy()
        PythonServiceManager.stopAll()
        HttpServer.stop()
    }
}