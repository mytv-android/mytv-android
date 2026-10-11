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
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.github.mytv.android.ui.utils.DevicePerformance
import androidx.compose.runtime.Composable
import androidx.compose.material3.MaterialTheme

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
    // 进场 default 规格，退场 fast 规格（主题 motionScheme，standard 不回弹）
    val motionScheme = MaterialTheme.motionScheme
    val applyedAnimateLevel = if(android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q || DevicePerformance.isLowPerformance) 0 else animateLevel

    if (applyedAnimateLevel > 0) {
        var enter =  fadeIn(animationSpec = motionScheme.defaultEffectsSpec())
        var exit  = fadeOut(animationSpec = motionScheme.fastEffectsSpec())

        if (applyedAnimateLevel.contains(3)){
            enter =  enter + slideIn(animationSpec = motionScheme.defaultSpatialSpec(), initialOffset = { fullSize -> initialOffset(fullSize) })
            exit = exit + slideOut(animationSpec = motionScheme.fastSpatialSpec(), targetOffset = { fullSize -> targetOffset(fullSize) })
        }

        if (applyedAnimateLevel.contains(5)){
            enter = enter + slideInHorizontally(animationSpec = motionScheme.defaultSpatialSpec())
            exit = exit + slideOutHorizontally(animationSpec = motionScheme.fastSpatialSpec())
        }

        if (applyedAnimateLevel.contains(7)){
            enter = enter + slideInVertically(animationSpec = motionScheme.defaultSpatialSpec())
            exit = exit + slideOutVertically(animationSpec = motionScheme.fastSpatialSpec())
        }

        if (applyedAnimateLevel.contains(9)){
            enter = enter +expandIn(animationSpec = motionScheme.defaultSpatialSpec())
            exit = exit +shrinkOut(animationSpec = motionScheme.fastSpatialSpec())
        }

        if (applyedAnimateLevel.contains(11)){
            enter = enter +expandHorizontally(animationSpec = motionScheme.defaultSpatialSpec())
            exit = exit +shrinkHorizontally(animationSpec = motionScheme.fastSpatialSpec())
        }

        if (applyedAnimateLevel.contains(13)){
            enter = enter +expandVertically(animationSpec = motionScheme.defaultSpatialSpec())
            exit = exit +shrinkVertically(animationSpec = motionScheme.fastSpatialSpec())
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