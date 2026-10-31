package com.github.mytv.android.ui.utils

import android.app.Activity
import android.app.UiModeManager
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.provider.Settings
import android.view.OrientationEventListener
import androidx.activity.OnBackPressedCallback
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/**
 * 屏幕方向策略：把「屏幕方向」设置翻译成 Activity.requestedOrientation。
 * 电视设备永远横屏；手机、平板在「自动」下跟随系统旋转（平板横持时双栏，见 [resolvePaneSplit]）。
 */
object OrientationPolicy {
    fun resolve(context: Context): Int = resolveRequestedOrientation(
        mode = Configs.uiScreenOrientation,
        isTvDevice = isTvDevice(context),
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
): Int = when {
    isTvDevice -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    mode == Configs.UiScreenOrientation.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    mode == Configs.UiScreenOrientation.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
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
 * 手机（最小宽 < 600dp，折叠屏外屏也算）：进入全屏强制横屏；退出全屏先锁竖屏，等手机真正竖起来后再交还给策略，
 * 避免横握手机时一退出全屏就被传感器转回横屏。
 * - 系统开着自动旋转时，全屏后手机横过来再竖回去即退出全屏（常见视频应用的做法）；关着自动旋转则尊重方向锁，只能按返回退出。
 * 大屏（最小宽 ≥ 600dp，进出时现取）：横持时竖屏组件按双栏排，全屏靠 [onLandscapeOverrideChange] 打开强制横屏界面（电视浮层）；
 * 同样请求横屏（竖持时转过来）。退出时关掉强制横屏并交还给策略，不锁竖屏、不等传感器。
 * - [backCallback]：全屏态（见 [isInFullscreen]）时返回键先退出全屏。平时由 MainContent 的返回处理负责；Compose 没有消费返回键时
 *   （例如界面里没有任何焦点）由这里兜底，免得一按返回直接关掉播放器。
 */
class PlayerOrientationController(
    private val activity: Activity,
    private val onLandscapeOverrideChange: (Boolean) -> Unit,
) {
    private var restoreListener: OrientationEventListener? = null
    private var fullscreenWatcher: OrientationEventListener? = null
    private var forcedLandscape = false
    private var landscapeOverride = false

    val backCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = exitFullscreen()
    }

    fun enterFullscreen() {
        cancelRestoreListener()
        forcedLandscape = true
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        if (isLargeScreen(activity.resources.configuration)) {
            setLandscapeOverride(true)
        } else {
            startFullscreenWatcher()
        }
    }

    fun exitFullscreen() {
        forcedLandscape = false
        cancelFullscreenWatcher()
        // 全屏期间折到外屏（变成手机）也要关掉强制横屏
        setLandscapeOverride(false)
        if (isLargeScreen(activity.resources.configuration)) {
            OrientationPolicy.apply(activity)
            return
        }
        val policy = OrientationPolicy.resolve(activity)
        if (policy == ActivityInfo.SCREEN_ORIENTATION_FULL_USER) {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
            startRestoreListener(policy)
        } else {
            activity.requestedOrientation = policy
        }
    }

    /** onCreate 与 onConfigurationChanged 调用：全屏态时启用 [backCallback]。电视永远不启用。 */
    fun onConfigurationChanged(configuration: Configuration) {
        backCallback.isEnabled = isInFullscreen(configuration)
    }

    /**
     * 是否处于全屏态：强制横屏打开中；或手机上横屏且本可以竖屏。
     * 大屏横持的双栏不是全屏态，返回键照常离开播放页。
     */
    fun isInFullscreen(configuration: Configuration = activity.resources.configuration): Boolean = when {
        landscapeOverride -> true
        isLargeScreen(configuration) -> false
        else -> configuration.orientation == Configuration.ORIENTATION_LANDSCAPE &&
            OrientationPolicy.isPortraitCapable(activity)
    }

    /** onResume 调用：方向设置可能在设置页被改过。全屏中或等待复位时不打断。 */
    fun reapplyPolicy() {
        if (forcedLandscape || restoreListener != null) return
        OrientationPolicy.apply(activity)
    }

    fun release() {
        cancelRestoreListener()
        cancelFullscreenWatcher()
    }

    private fun isLargeScreen(configuration: Configuration): Boolean =
        configuration.smallestScreenWidthDp >= LARGE_SCREEN_MIN_SMALLEST_WIDTH_DP

    private fun setLandscapeOverride(value: Boolean) {
        if (landscapeOverride == value) return
        landscapeOverride = value
        onLandscapeOverrideChange(value)
        backCallback.isEnabled = isInFullscreen()
    }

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

    /** 全屏后：先等手机真正横过来，再等它竖回去（±20°），才退出全屏；防止刚点全屏、手机还竖着就被判成退出 */
    private fun startFullscreenWatcher() {
        cancelFullscreenWatcher()
        val autoRotate = Settings.System.getInt(
            activity.contentResolver,
            Settings.System.ACCELEROMETER_ROTATION,
            0,
        ) == 1
        if (!autoRotate) return
        var seenLandscape = false
        val listener = object : OrientationEventListener(activity) {
            override fun onOrientationChanged(orientation: Int) {
                if (orientation == ORIENTATION_UNKNOWN) return
                if (orientation in 60..120 || orientation in 240..300) {
                    seenLandscape = true
                } else if (seenLandscape && (orientation <= 20 || orientation >= 340)) {
                    exitFullscreen()
                }
            }
        }
        if (listener.canDetectOrientation()) {
            fullscreenWatcher = listener
            listener.enable()
        }
    }

    private fun cancelFullscreenWatcher() {
        fullscreenWatcher?.disable()
        fullscreenWatcher = null
    }
}

/** 大屏判定：最小宽 ≥ 600dp。折叠屏外屏仍按手机处理 */
private const val LARGE_SCREEN_MIN_SMALLEST_WIDTH_DP = 600

/**
 * 只适合横屏的页面（多屏同播）在进入时强制横屏，离开时恢复策略。
 * 同时打开 [LocalLandscapeOverride]：平板横持时保持电视界面，不走双栏。
 */
@Composable
fun ForceLandscapeEffect() {
    val view = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val landscapeOverride = LocalLandscapeOverride.current
    DisposableEffect(lifecycleOwner, landscapeOverride) {
        val activity = view.context.findHostActivity()
        // Activity.onResume 会重新应用策略；生命周期回调在它之后派发，这里再强制一次
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            }
        }
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        landscapeOverride.value = true
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            landscapeOverride.value = false
            activity?.let { OrientationPolicy.apply(it) }
        }
    }
}
