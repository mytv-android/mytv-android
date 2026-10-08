package top.yogiczy.mytv.tv.ui.utils

import android.app.Activity
import android.app.UiModeManager
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.view.OrientationEventListener
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/**
 * 屏幕方向策略：把「屏幕方向」设置翻译成 Activity.requestedOrientation。
 * 电视设备永远横屏；平板在「自动」下横屏；手机在「自动」下跟随系统旋转。
 */
object OrientationPolicy {
    fun resolve(context: Context): Int = resolveRequestedOrientation(
        mode = Configs.uiScreenOrientation,
        isTvDevice = isTvDevice(context),
        isLargeScreen = context.resources.configuration.smallestScreenWidthDp >= 600,
    )

    /** 当前设备在当前设置下是否可能出现竖屏界面 */
    fun isPortraitCapable(context: Context): Boolean =
        resolve(context) != ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE

    fun apply(activity: Activity) {
        val target = resolve(activity)
        if (activity.requestedOrientation != target) activity.requestedOrientation = target
    }

    /** 设置页改完方向后调用，立刻作用于当前 Activity */
    fun applyTo(context: Context) {
        context.findHostActivity()?.let { apply(it) }
    }

    fun isTvDevice(context: Context): Boolean {
        val pm = context.packageManager
        val uiModeManager = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        return uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
            pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK) ||
            !pm.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
    }
}

internal fun resolveRequestedOrientation(
    mode: Configs.UiScreenOrientation,
    isTvDevice: Boolean,
    isLargeScreen: Boolean,
): Int = when {
    isTvDevice -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    mode == Configs.UiScreenOrientation.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    mode == Configs.UiScreenOrientation.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
    isLargeScreen -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    else -> ActivityInfo.SCREEN_ORIENTATION_FULL_USER
}

internal fun Context.findHostActivity(): Activity? {
    var ctx: Context? = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

/**
 * 播放页专用：可竖屏设备上的「临时全屏横屏」。
 * 进入全屏强制横屏；退出全屏先锁竖屏，等手机真正竖起来后再交还给策略，
 * 避免横握手机时一退出全屏就被传感器转回横屏。
 */
class PlayerOrientationController(private val activity: Activity) {
    private var restoreListener: OrientationEventListener? = null
    private var forcedLandscape = false

    fun enterFullscreen() {
        cancelRestoreListener()
        forcedLandscape = true
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    }

    fun exitFullscreen() {
        forcedLandscape = false
        val policy = OrientationPolicy.resolve(activity)
        if (policy == ActivityInfo.SCREEN_ORIENTATION_FULL_USER) {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
            startRestoreListener(policy)
        } else {
            activity.requestedOrientation = policy
        }
    }

    /** onResume 调用：方向设置可能在设置页被改过。全屏中或等待复位时不打断。 */
    fun reapplyPolicy() {
        if (forcedLandscape || restoreListener != null) return
        OrientationPolicy.apply(activity)
    }

    fun release() = cancelRestoreListener()

    private fun startRestoreListener(policy: Int) {
        cancelRestoreListener()
        val listener = object : OrientationEventListener(activity) {
            override fun onOrientationChanged(orientation: Int) {
                if (orientation == ORIENTATION_UNKNOWN) return
                if (orientation <= 30 || orientation >= 330) {
                    activity.requestedOrientation = policy
                    cancelRestoreListener()
                }
            }
        }
        if (listener.canDetectOrientation()) {
            restoreListener = listener
            listener.enable()
        } else {
            activity.requestedOrientation = policy
        }
    }

    private fun cancelRestoreListener() {
        restoreListener?.disable()
        restoreListener = null
    }
}

/** 只适合横屏的页面（多屏同播）在进入时强制横屏，离开时恢复策略。 */
@Composable
fun ForceLandscapeEffect() {
    val view = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val activity = view.context.findHostActivity()
        // Activity.onResume 会重新应用策略；生命周期回调在它之后派发，这里再强制一次
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            }
        }
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            activity?.let { OrientationPolicy.apply(it) }
        }
    }
}
