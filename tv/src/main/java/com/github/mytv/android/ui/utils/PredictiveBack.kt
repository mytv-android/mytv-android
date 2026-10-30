package com.github.mytv.android.ui.utils

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withContext

// 跟手幅度：向滑动边缘位移并轻微缩小，同时降低透明度。
internal val PredictiveBackShift = 40.dp
private const val PredictiveBackScaleDelta = 0.08f
private const val PredictiveBackAlphaDelta = 0.25f

/**
 * 由 NavHost 宿主提供：当前返回栈可弹出（含外层 NavHost 可弹出）时为 true。
 * 此时预测性返回交给 Navigation 驱动——手势期间它会同时组合上一级页面；
 * AppScreen 不能再注册自己的 PredictiveBackHandler，否则会抢在 NavHost 前面，
 * 上一级页面不会出现。
 */
val LocalNavHostPredictiveBack = compositionLocalOf { false }

/**
 * 预测性返回的视觉状态。由 [HandlePredictiveBack] 驱动，[predictiveBackLayer] 呈现。
 * 无手势来源（遥控器、三键导航、API 33 以下）时不产生进度事件，视觉层保持零开销。
 */
@Stable
class PredictiveBackVisuals internal constructor(
    internal val progressState: Animatable<Float, AnimationVector1D>,
    internal val edgeSignState: MutableFloatState,
    internal val activeState: MutableState<Boolean>,
    internal val gestureIdState: MutableIntState,
) {
    val isAnimating: Boolean get() = activeState.value

    /** 只在绘制阶段读取（如 drawBehind），避免逐帧重组。 */
    val progress: Float get() = progressState.value

    internal val edgeSign: Float get() = edgeSignState.floatValue
}

@Composable
fun rememberPredictiveBackVisuals(): PredictiveBackVisuals {
    val progress = remember { Animatable(0f) }
    val edgeSign = remember { mutableFloatStateOf(1f) }
    val active = remember { mutableStateOf(false) }
    val gestureId = remember { mutableIntStateOf(0) }
    return remember { PredictiveBackVisuals(progress, edgeSign, active, gestureId) }
}

/**
 * 注册返回手势：[onBack] 在手势提交后执行，取消时弹性回弹。
 * 提交后复位移除视觉层——若 [onBack] 没有离开当前界面（例如空返回），界面不应停在半透明位移态。
 */
@Composable
fun HandlePredictiveBack(
    visuals: PredictiveBackVisuals,
    enabled: Boolean = true,
    onBack: () -> Unit,
) {
    val currentOnBack by rememberUpdatedState(onBack)
    PredictiveBackHandler(enabled = enabled) { events ->
        var gesture = 0
        try {
            gesture = ++visuals.gestureIdState.intValue
            events.collect { event ->
                // 无手势来源时只有一个 progress=0 的合成事件，不必激活视觉层。
                if (event.progress > 0f) visuals.activeState.value = true
                visuals.edgeSignState.floatValue =
                    if (event.swipeEdge == BackEventCompat.EDGE_RIGHT) -1f else 1f
                visuals.progressState.snapTo(event.progress)
            }
            currentOnBack()
        } catch (_: CancellationException) {
            // 手势取消：落到 finally 统一回弹。
        } finally {
            // 提交后若界面没有离开（如根页双击退出提示），也平滑复位；离开时动画随组合一起取消。
            // 被新手势打断（代际已变）则不复位，交给新协程。
            withContext(NonCancellable) {
                if (visuals.gestureIdState.intValue == gesture) {
                    runCatching {
                        visuals.progressState.animateTo(
                            0f,
                            spring(stiffness = Spring.StiffnessMediumLow),
                        )
                    }
                    visuals.activeState.value = false
                }
            }
        }
    }
}

/**
 * 返回手势进行中时叠加跟手位移/缩放/透明度；其余时间返回原 Modifier，零开销。
 * 进度与边缘方向在绘制阶段读取，不触发重组。
 */
fun Modifier.predictiveBackLayer(visuals: PredictiveBackVisuals): Modifier =
    if (!visuals.isAnimating) this
    else graphicsLayer {
        val p = visuals.progress.coerceIn(0f, 1f)
        val sign = visuals.edgeSign
        scaleX = 1f - PredictiveBackScaleDelta * p
        scaleY = 1f - PredictiveBackScaleDelta * p
        translationX = PredictiveBackShift.toPx() * sign * p
        alpha = 1f - PredictiveBackAlphaDelta * p
        transformOrigin = TransformOrigin(
            pivotFractionX = if (sign > 0f) 0f else 1f,
            pivotFractionY = 0.5f,
        )
    }

/**
 * NavHost 的 predictivePopExitTransition：与 [predictiveBackLayer] 同一套位移/缩放/透明度，
 * 改由 Navigation 的 seekable transition 驱动，手势期间上一级页面已在下方合成。
 */
fun predictiveBackExitTransition(swipeEdge: Int, shiftPx: Int): ExitTransition =
    fadeOut(targetAlpha = 1f - PredictiveBackAlphaDelta) +
        scaleOut(
            targetScale = 1f - PredictiveBackScaleDelta,
            transformOrigin = TransformOrigin(
                pivotFractionX = if (swipeEdge == BackEventCompat.EDGE_RIGHT) 1f else 0f,
                pivotFractionY = 0.5f,
            ),
        ) +
        slideOutHorizontally {
            if (swipeEdge == BackEventCompat.EDGE_RIGHT) -shiftPx else shiftPx
        }
