package com.github.mytv.android

import android.app.Activity
import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.os.Build
import android.os.PowerManager
import android.util.Log

/**
 * A TV-only policy. Keep this receiver until destruction, including while Home
 * or another app covers the player. Projectivy handles launching after wake.
 */
internal class PlayerStandbyExit(private val activity: Activity) {
    private val policy = StandbyPolicy()
    private var registered = false
    private val power by lazy { activity.getSystemService(PowerManager::class.java) }
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) evaluate(screenOff = true)
        }
    }

    fun register() {
        val mode = activity.resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK
        if (registered || mode != Configuration.UI_MODE_TYPE_TELEVISION) return
        val filter = IntentFilter(Intent.ACTION_SCREEN_OFF)
        if (Build.VERSION.SDK_INT >= 33) {
            activity.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            activity.registerReceiver(receiver, filter)
        }
        registered = true
    }

    fun unregister() {
        if (registered) activity.unregisterReceiver(receiver)
        registered = false
    }

    // onStop can precede the screen broadcast. Ordinary Home presses are interactive.
    fun onStop() = evaluate(screenOff = false)

    private fun evaluate(screenOff: Boolean) {
        if (!registered || activity.isFinishing || activity.isDestroyed ||
            activity.isChangingConfigurations) return
        val interactive = power?.isInteractive ?: return
        when (policy.decide(screenOff, interactive)) {
            StandbyPolicy.Action.IGNORE -> return
            StandbyPolicy.Action.REBUILD -> {
                // A frozen process may receive SCREEN_OFF only after wake. Never
                // close the newly visible task in that case. Renew its player.
                Log.i(TAG, "Late screen-off after wake, recreating player")
                activity.recreate()
            }
            StandbyPolicy.Action.EXIT -> {
                Log.i(TAG, "TV standby, closing playback task")
                // Only remove the task containing this player, never another app.
                val removed = runCatching {
                    val am = activity.getSystemService(ActivityManager::class.java)
                    val own = am?.appTasks?.firstOrNull { task ->
                        val info = task.taskInfo
                        @Suppress("DEPRECATION")
                        val id = if (Build.VERSION.SDK_INT >= 29) info.taskId else info.id
                        id == activity.taskId &&
                            info.baseIntent.component?.packageName == activity.packageName
                    }
                    own?.finishAndRemoveTask()
                    own != null
                }.getOrElse {
                    Log.w(TAG, "Task removal unavailable, using normal exit", it)
                    false
                }
                if (!removed && !activity.isFinishing) activity.finishAffinity()
            }
        }
    }

    private companion object {
        const val TAG = "PlayerStandbyExit"
    }
}
