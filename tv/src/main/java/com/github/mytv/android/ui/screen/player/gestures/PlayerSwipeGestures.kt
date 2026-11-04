package com.github.mytv.android.ui.screen.player.gestures

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.media.AudioManager
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.HapticFeedbackConstantsCompat
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.core.data.entities.actions.KeyDownAction
import com.github.mytv.core.designsystem.Icon.Filled
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 滑动调节中的屏上提示项 */
data class PlayerSwipeIndicator(
    val action: KeyDownAction,
    val fraction: Float,
)

private const val SWIPE_DISTANCE_THRESHOLD_DP = 10f
/** 左右各留这么宽完全不接管滑动：全面屏手势导航的返回/退出滑动从这两条走 */
private const val SWIPE_EDGE_EXCLUSION_DP = 24f
private const val INDICATOR_HIDE_DELAY_MS = 600L
private const val MIN_BRIGHTNESS = 0.01f
private const val BRIGHTNESS_STEP = 0.05f

private fun KeyDownAction.isBrightnessOrVolume(): Boolean = when (this) {
    KeyDownAction.BrightnessUp, KeyDownAction.BrightnessDown,
    KeyDownAction.VolumeUp, KeyDownAction.VolumeDown,
    -> true

    else -> false
}

/**
 * 全屏三区滑动：按手指落点把屏幕分成左/中/右三个区域（中区占一半，两侧各四分之一），
 * 竖向滑动执行各自配置的操作；横向滑动与遥控左右键同一动作（默认换源），一次滑动执行一次。
 * 左右边缘各留一条窄条不接管，让给系统全面屏返回手势。
 * 亮度、音量跟手连续调节；其余操作在滑动结束时执行一次。
 */
@Stable
class PlayerSwipeState internal constructor(
    private val adjustBrightness: (Float) -> Float,
    private val adjustVolume: (Float) -> Float,
    private val brightnessStep: Float,
    private val volumeStep: Float,
    private val onAction: (KeyDownAction) -> Unit,
    private val scope: CoroutineScope,
) {
    var indicator by mutableStateOf<PlayerSwipeIndicator?>(null)
        private set

    private var action = KeyDownAction.NoAction
    private var hideJob: Job? = null

    /** @param totalDy 手势至今在竖直方向的位移（向下为正），决定取上滑还是下滑的绑定 */
    fun begin(upAction: KeyDownAction, downAction: KeyDownAction, totalDy: Float) {
        action = if (totalDy < 0f) upAction else downAction
        when (action) {
            KeyDownAction.BrightnessUp, KeyDownAction.BrightnessDown ->
                show(PlayerSwipeIndicator(action, adjustBrightness(0f)))

            KeyDownAction.VolumeUp, KeyDownAction.VolumeDown ->
                show(PlayerSwipeIndicator(action, adjustVolume(0f)))

            else -> Unit
        }
    }

    /** @param deltaY 本次拖动在竖直方向上的位移（向下为正） */
    fun drag(deltaY: Float, heightPx: Float) {
        if (heightPx <= 0f) return
        // 向上滑动为增大
        val fractionDelta = -deltaY / heightPx
        when (action) {
            KeyDownAction.BrightnessUp, KeyDownAction.BrightnessDown ->
                show(PlayerSwipeIndicator(action, adjustBrightness(fractionDelta)))

            KeyDownAction.VolumeUp, KeyDownAction.VolumeDown ->
                show(PlayerSwipeIndicator(action, adjustVolume(fractionDelta)))

            else -> Unit
        }
    }

    fun end() {
        // 亮度、音量在拖动过程中已连续调节完，其余操作此时执行一次
        if (!action.isBrightnessOrVolume()) onAction(action)
        scheduleHide()
    }

    /** 横向滑动：与遥控左右键同一动作（默认上一个/下一个源），一次滑动执行一次 */
    fun horizontalAction(isLeft: Boolean) {
        onAction(if (isLeft) Configs.keyDownEventLeft else Configs.keyDownEventRight)
    }

    /** 按键单次步进：亮度/音量按固定步长增减，提示与滑动同一款 */
    fun step(action: KeyDownAction) {
        val fraction = when (action) {
            KeyDownAction.BrightnessUp -> adjustBrightness(brightnessStep)
            KeyDownAction.BrightnessDown -> adjustBrightness(-brightnessStep)
            KeyDownAction.VolumeUp -> adjustVolume(volumeStep)
            KeyDownAction.VolumeDown -> adjustVolume(-volumeStep)
            else -> return
        }
        show(PlayerSwipeIndicator(action, fraction))
    }

    fun cancel() {
        scheduleHide()
    }

    private fun show(value: PlayerSwipeIndicator) {
        indicator = value
        scheduleHide()
    }

    private fun scheduleHide() {
        hideJob?.cancel()
        hideJob = scope.launch {
            delay(INDICATOR_HIDE_DELAY_MS)
            indicator = null
        }
    }
}

@Composable
fun rememberPlayerSwipeState(onAction: (KeyDownAction) -> Unit): PlayerSwipeState {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }
    val scope = rememberCoroutineScope()
    val currentOnAction by rememberUpdatedState(onAction)
    return remember(activity, audioManager, scope) {
        PlayerSwipeState(
            adjustBrightness = { delta ->
                val value = (currentWindowBrightness(context, activity) + delta)
                    .coerceIn(MIN_BRIGHTNESS, 1f)
                applyWindowBrightness(activity, value)
                value
            },
            adjustVolume = { delta ->
                val value = (currentMediaVolumeFraction(audioManager) + delta).coerceIn(0f, 1f)
                applyMediaVolume(audioManager, value)
                value
            },
            // 音量一档就是一格，按设备最大格数折算成比例，亮度固定 5%
            brightnessStep = BRIGHTNESS_STEP,
            volumeStep = 1f / (
                audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC)?.coerceAtLeast(1) ?: 15
                ),
            onAction = { action -> currentOnAction(action) },
            scope = scope,
        )
    }
}

/**
 * 全屏三区滑动的手势层：落点决定区域与上下滑绑定，竖向位移交给 [state] 执行；
 * 横向滑动按位移方向派发左右键动作，左右边缘窄条不接管（留给系统返回手势）。
 */
fun Modifier.playerSwipeGestures(
    state: PlayerSwipeState,
): Modifier = composed {
    val view = LocalView.current
    pointerInput(state) {
        val thresholdPx = SWIPE_DISTANCE_THRESHOLD_DP.dp.toPx()
        val edgePx = SWIPE_EDGE_EXCLUSION_DP.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(
                requireUnconsumed = false,
                pass = PointerEventPass.Initial,
            )
            val width = size.width.toFloat()
            if (width <= 0f) return@awaitEachGesture
            // 左右边缘留给系统全面屏手势导航，完全不接管这里的滑动
            if (down.position.x < edgePx || down.position.x > width - edgePx) {
                return@awaitEachGesture
            }
            val zoneActions = when {
                down.position.x < width / 4f ->
                    Configs.gestureZoneLeftUp to Configs.gestureZoneLeftDown

                down.position.x < width * 3f / 4f ->
                    Configs.gestureZoneMiddleUp to Configs.gestureZoneMiddleDown

                else ->
                    Configs.gestureZoneRightUp to Configs.gestureZoneRightDown
            }
            // 该区域上下都关掉滑动时不吃竖向事件（横向仍可用），单击、双击仍交给上层的点击手势
            val verticalEnabled = zoneActions.first != KeyDownAction.NoAction ||
                zoneActions.second != KeyDownAction.NoAction

            var activePointerId = down.id
            var previousPosition = down.position
            var totalDx = 0f
            var totalDy = 0f
            var swipeStarted = false
            var horizontalSwipe = false
            var multiPointer = false
            var finished = false

            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.size > 1) {
                    multiPointer = true
                }

                val change = event.changes.firstOrNull { it.id == activePointerId } ?: break
                val deltaX = change.position.x - previousPosition.x
                val deltaY = change.position.y - previousPosition.y
                previousPosition = change.position
                totalDx += deltaX
                totalDy += deltaY

                if (!swipeStarted && (abs(totalDx) > thresholdPx || abs(totalDy) > thresholdPx)) {
                    // 先越过阈值且位移更大的方向生效：横向走左右键动作，竖向走该区域配置
                    val horizontal = abs(totalDx) > abs(totalDy)
                    if (horizontal || verticalEnabled) {
                        swipeStarted = true
                        horizontalSwipe = horizontal
                        if (!horizontalSwipe) {
                            state.begin(zoneActions.first, zoneActions.second, totalDy)
                        }
                        view.performHapticFeedback(HapticFeedbackConstantsCompat.KEYBOARD_TAP)
                    }
                }
                if (swipeStarted) {
                    change.consume()
                    if (!horizontalSwipe) state.drag(deltaY, size.height.toFloat())
                }

                if (change.changedToUpIgnoreConsumed()) {
                    val nextPointer = event.changes.firstOrNull { it.pressed }
                    if (nextPointer == null) {
                        if (swipeStarted && !multiPointer) {
                            if (horizontalSwipe) {
                                state.horizontalAction(isLeft = totalDx < 0f)
                            } else {
                                state.end()
                            }
                        }
                        finished = true
                        break
                    }
                    activePointerId = nextPointer.id
                    previousPosition = nextPointer.position
                }
            }
            if (!finished) state.cancel()
        }
    }
}

/** 滑动调节的屏上提示：图标 + 进度条，居中显示在视频区上 */
@Composable
fun PlayerSwipeIndicatorOverlay(
    state: PlayerSwipeState,
    modifier: Modifier = Modifier,
) {
    val indicator = state.indicator ?: return
    val icon = when (indicator.action) {
        KeyDownAction.BrightnessUp, KeyDownAction.BrightnessDown -> Filled.Brightness6
        KeyDownAction.VolumeUp, KeyDownAction.VolumeDown ->
            if (indicator.fraction <= MIN_BRIGHTNESS) Filled.VolumeOff else Filled.VolumeUp

        else -> return
    }
    val contentColor = MaterialTheme.colorScheme.onSurface
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .width(180.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.9f))
                .padding(horizontal = 18.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(contentColor.copy(alpha = 0.24f)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(indicator.fraction.coerceIn(0f, 1f))
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.primary),
                )
            }
        }
    }
}

private fun Context.findActivity(): Activity? {
    var ctx = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

private fun currentWindowBrightness(context: Context, activity: Activity?): Float {
    val windowBrightness = activity?.window?.attributes?.screenBrightness ?: -1f
    if (windowBrightness >= 0f) return windowBrightness
    val systemBrightness = Settings.System.getInt(
        context.contentResolver,
        Settings.System.SCREEN_BRIGHTNESS,
        128,
    )
    return (systemBrightness / 255f).coerceIn(MIN_BRIGHTNESS, 1f)
}

private fun applyWindowBrightness(activity: Activity?, value: Float) {
    val window = activity?.window ?: return
    val attributes = window.attributes
    attributes.screenBrightness = value.coerceIn(MIN_BRIGHTNESS, 1f)
    window.attributes = attributes
}

private fun currentMediaVolumeFraction(audioManager: AudioManager?): Float {
    if (audioManager == null) return 0f
    val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    if (max <= 0) return 0f
    return audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max
}

private fun applyMediaVolume(audioManager: AudioManager?, value: Float) {
    if (audioManager == null) return
    val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    if (max <= 0) return
    val target = (value.coerceIn(0f, 1f) * max).roundToInt().coerceIn(0, max)
    if (target == audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)) return
    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
}
