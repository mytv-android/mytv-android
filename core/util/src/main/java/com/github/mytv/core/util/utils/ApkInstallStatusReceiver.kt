package com.github.mytv.core.util.utils

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.github.mytv.core.util.R

class ApkInstallStatusReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ApkInstaller.ACTION_INSTALL_STATUS) return

        val status = intent.getIntExtra(
            PackageInstaller.EXTRA_STATUS,
            PackageInstaller.STATUS_FAILURE,
        )
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()

        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                ApkInstallStatus.publish(context, ApkInstallState.AwaitingUserAction)
                val confirm = confirmIntent(intent)
                if (confirm == null) {
                    fail(context, context.getString(R.string.apk_install_status_pending_missing, message))
                    return
                }

                // Android 10+ 后台 startActivity 可能静默被拦截，因此先发通知，再尝试直接拉起。
                showConfirmationNotification(context, confirm)
                runCatching {
                    context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }

            PackageInstaller.STATUS_SUCCESS -> {
                runCatching { NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID) }
                ApkInstallStatus.publish(context, ApkInstallState.Success)
            }

            else -> fail(context, describeStatus(context, status, message))
        }
    }

    private fun fail(context: Context, text: String) {
        ApkInstallStatus.publish(context, ApkInstallState.Failed(text))
        showNotification(
            context = context,
            title = context.getString(R.string.apk_install_failed_title),
            text = text,
            contentIntent = appPendingIntent(context),
        )
    }

    private fun describeStatus(context: Context, status: Int, message: String): String =
        when (status) {
            PackageInstaller.STATUS_FAILURE_BLOCKED ->
                context.getString(R.string.apk_install_status_blocked, message)

            PackageInstaller.STATUS_FAILURE_ABORTED ->
                context.getString(R.string.apk_install_status_aborted)

            PackageInstaller.STATUS_FAILURE_INVALID ->
                context.getString(R.string.apk_install_status_invalid, message)

            PackageInstaller.STATUS_FAILURE_CONFLICT ->
                context.getString(R.string.apk_install_status_conflict, message)

            PackageInstaller.STATUS_FAILURE_STORAGE ->
                context.getString(R.string.apk_install_status_storage, message)

            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                context.getString(R.string.apk_install_status_incompatible, message)

            else -> context.getString(R.string.apk_install_status_unknown, message)
        }

    @Suppress("DEPRECATION")
    private fun confirmIntent(intent: Intent): Intent? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        } else {
            intent.getParcelableExtra(Intent.EXTRA_INTENT)
        }

    private fun showConfirmationNotification(context: Context, confirm: Intent) {
        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        showNotification(
            context = context,
            title = context.getString(R.string.apk_install_confirmation_title),
            text = context.getString(R.string.apk_install_confirmation_text),
            contentIntent = pendingIntent,
        )
    }

    private fun appPendingIntent(context: Context): PendingIntent? {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?: return null
        return PendingIntent.getActivity(
            context,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun showNotification(
        context: Context,
        title: String,
        text: String,
        contentIntent: PendingIntent?,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.apk_install_channel_name),
                    NotificationManager.IMPORTANCE_HIGH,
                ),
            )
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.sym_def_app_icon)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)

        contentIntent?.let { builder.setContentIntent(it) }
        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, builder.build())
        }.onFailure { error ->
            Log.w("ApkInstallStatusReceiver", "显示安装状态通知失败", error)
        }
    }

    companion object {
        private const val CHANNEL_ID = "update_install"
        private const val NOTIFICATION_ID = 0x4150
    }
}
