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
import com.github.mytv.core.data.entities.actions.GestureZoneAction
import com.github.mytv.core.designsystem.Icon.Filled
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 滑动调节中的屏上提示项 */
data class PlayerSwipeIndicator(
    val action: GestureZoneAction,
    val fraction: Float,
)

private const val SWIPE_DISTANCE_THRESHOLD_DP = 10f
private const val INDICATOR_HIDE_DELAY_MS = 600L
private const val MIN_BRIGHTNESS = 0.01f

/**
 * 全屏三区滑动：按手指落点把屏幕分成左/中/右三个区域，竖向滑动执行各自配置的操作。
 * 亮度、音量跟手连续调节；换台在滑动结束时换一个频道。
 */
@Stable
class PlayerSwipeState internal constructor(
    private val currentBrightness: () -> Float,
    private val applyBrightness: (Float) -> Unit,
    private val currentVolume: () -> Float,
    private val applyVolume: (Float) -> Unit,
    private val onChannelStep: (next: Boolean) -> Unit,
    private val scope: CoroutineScope,
) {
    var indicator by mutableStateOf<PlayerSwipeIndicator?>(null)
        private set

    private var action = GestureZoneAction.NoAction
    private var startFraction = 0f
    private var fractionDelta = 0f
    private var hideJob: Job? = null

    fun begin(zoneAction: GestureZoneAction) {
        action = zoneAction
        fractionDelta = 0f
        startFraction = when (zoneAction) {
            GestureZoneAction.Brightness -> currentBrightness()
            GestureZoneAction.Volume -> currentVolume()
            else -> 0f
        }
    }

    /** @param deltaY 本次拖动在竖直方向上的位移（向下为正） */
    fun drag(deltaY: Float, heightPx: Float) {
        if (heightPx <= 0f) return
        // 向上滑动为增大
        fractionDelta += -deltaY / heightPx
        when (action) {
            GestureZoneAction.Brightness -> {
                val value = (startFraction + fractionDelta).coerceIn(MIN_BRIGHTNESS, 1f)
                applyBrightness(value)
                show(PlayerSwipeIndicator(action, value))
            }

            GestureZoneAction.Volume -> {
                val value = (startFraction + fractionDelta).coerceIn(0f, 1f)
                applyVolume(value)
                show(PlayerSwipeIndicator(action, value))
            }

            else -> Unit
        }
    }

    fun end(totalDy: Float, thresholdPx: Float, reverseChannelDirection: Boolean) {
        if (action == GestureZoneAction.ChangeChannel && abs(totalDy) >= thresholdPx) {
            val next = totalDy < 0f
            onChannelStep(if (reverseChannelDirection) !next else next)
        }
        scheduleHide()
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
fun rememberPlayerSwipeState(onChannelStep: (next: Boolean) -> Unit): PlayerSwipeState {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }
    val scope = rememberCoroutineScope()
    val currentOnChannelStep by rememberUpdatedState(onChannelStep)
    return remember(activity, audioManager, scope) {
        PlayerSwipeState(
            currentBrightness = { currentWindowBrightness(context, activity) },
            applyBrightness = { value -> applyWindowBrightness(activity, value) },
            currentVolume = { currentMediaVolumeFraction(audioManager) },
            applyVolume = { value -> applyMediaVolume(audioManager, value) },
            onChannelStep = { next -> currentOnChannelStep(next) },
            scope = scope,
        )
    }
}

/** 全屏三区滑动的手势层：落点决定区域，竖向位移交给 [state] 执行该区域的操作 */
fun Modifier.playerSwipeGestures(
    state: PlayerSwipeState,
    reverseChannelDirectionProvider: () -> Boolean = { false },
): Modifier = composed {
    val view = LocalView.current
    val reverseChannelDirection by rememberUpdatedState(reverseChannelDirectionProvider)
    pointerInput(state) {
        val thresholdPx = SWIPE_DISTANCE_THRESHOLD_DP.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(
                requireUnconsumed = false,
                pass = PointerEventPass.Initial,
            )
            val width = size.width.toFloat()
            if (width <= 0f) return@awaitEachGesture
            val zoneAction = when {
                down.position.x < width / 3f -> Configs.gestureZoneLeftAction
                down.position.x < width * 2f / 3f -> Configs.gestureZoneMiddleAction
                else -> Configs.gestureZoneRightAction
            }
            // 该区域关闭滑动时不吃事件，单击、双击仍交给上层的点击手势
            if (zoneAction == GestureZoneAction.NoAction) return@awaitEachGesture

            var activePointerId = down.id
            var previousPosition = down.position
            var totalDy = 0f
            var swipeStarted = false
            var multiPointer = false
            var finished = false

            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.size > 1) {
                    multiPointer = true
                }

                val change = event.changes.firstOrNull { it.id == activePointerId } ?: break
                val deltaY = change.position.y - previousPosition.y
                previousPosition = change.position
                totalDy += deltaY

                if (!swipeStarted && abs(totalDy) > thresholdPx) {
                    swipeStarted = true
                    state.begin(zoneAction)
                    view.performHapticFeedback(HapticFeedbackConstantsCompat.KEYBOARD_TAP)
                }
                if (swipeStarted) {
                    change.consume()
                    state.drag(deltaY, size.height.toFloat())
                }

                if (change.changedToUpIgnoreConsumed()) {
                    val nextPointer = event.changes.firstOrNull { it.pressed }
                    if (nextPointer == null) {
                        if (swipeStarted && !multiPointer) {
                            state.end(totalDy, thresholdPx, reverseChannelDirection())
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
        GestureZoneAction.Brightness -> Filled.Brightness6
        GestureZoneAction.Volume -> if (indicator.fraction <= MIN_BRIGHTNESS) Filled.VolumeOff else Filled.VolumeUp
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
