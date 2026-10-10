package com.github.mytv.android.ui.material

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideIn
import androidx.compose.animation.slideOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.expandIn
import androidx.compose.animation.shrinkOut
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.utils.DevicePerformance
import androidx.compose.runtime.Composable

private const val ANIM_DURATION_FALLBACK = 150

@Composable
fun Visibility(
    visibleProvider: () -> Boolean = { false },
    modifier: Modifier = Modifier,
    animateLevel: Int = 1,
    initialOffset: (fullSize: IntSize) -> IntOffset = { fullSize -> IntOffset(fullSize.width / 4, 100) },
    targetOffset: (fullSize: IntSize) -> IntOffset = { IntOffset(-180, 50) },
    transitionState: MutableTransitionState<Boolean>? = null,
    content: @Composable () -> Unit,
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val animDuration = dynamicCinema.motion.panelDurationMillis.let { if (it > 0) it else ANIM_DURATION_FALLBACK }
    val applyedAnimateLevel = if(android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q || DevicePerformance.isLowPerformance) 0 else animateLevel

    if (applyedAnimateLevel > 0) {
        var enter =  fadeIn(animationSpec = tween(animDuration))
        var exit  = fadeOut(animationSpec = tween(animDuration))

        if (applyedAnimateLevel.contains(3)){
            enter =  enter + slideIn(animationSpec = tween(animDuration), initialOffset = { fullSize -> initialOffset(fullSize) })
            exit = exit + slideOut(animationSpec = tween(animDuration), targetOffset = { fullSize -> targetOffset(fullSize) })
        }

        if (applyedAnimateLevel.contains(5)){
            enter = enter + slideInHorizontally(animationSpec = tween(animDuration))
            exit = exit + slideOutHorizontally(animationSpec = tween(animDuration))
        }

        if (applyedAnimateLevel.contains(7)){
            enter = enter + slideInVertically(animationSpec = tween(animDuration))
            exit = exit + slideOutVertically(animationSpec = tween(animDuration))
        }

        if (applyedAnimateLevel.contains(9)){
            enter = enter +expandIn(animationSpec = tween(animDuration))
            exit = exit +shrinkOut(animationSpec = tween(animDuration))
        }

        if (applyedAnimateLevel.contains(11)){
            enter = enter +expandHorizontally(animationSpec = tween(animDuration))
            exit = exit +shrinkHorizontally(animationSpec = tween(animDuration))
        }

        if (applyedAnimateLevel.contains(13)){
            enter = enter +expandVertically(animationSpec = tween(animDuration))
            exit = exit +shrinkVertically(animationSpec = tween(animDuration))
        }

        if (transitionState != null) {
            AnimatedVisibility(
                visibleState = transitionState,
                modifier = modifier,
                enter = enter,
                exit = exit
            ) { content() }
        } else {
            AnimatedVisibility(
                visibleProvider(),
                modifier = modifier,
                enter = enter,
                exit = exit
            ) { content() }
        }
    } else {
        // 无动画路径同样要应用 modifier：调用方（如 SnackbarUI）把 align/padding 放在这里，
        // 直接丢弃会让内容退回父 Box 的默认对齐（左上角）。
        if (visibleProvider()) {
            if (modifier === Modifier) content()
            else Box(modifier) { content() }
        }
    }
}

private fun Int.contains(flag: Int): Boolean {
    return this and flag == flag
}