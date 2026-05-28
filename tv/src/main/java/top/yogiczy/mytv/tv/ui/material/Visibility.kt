package top.yogiczy.mytv.tv.ui.material

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideIn
import androidx.compose.animation.slideOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.expandIn
import androidx.compose.animation.shrinkOut
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import top.yogiczy.mytv.tv.ui.utils.DevicePerformance
import androidx.compose.runtime.Composable

private const val ANIM_DURATION = 150

@Composable
fun Visibility(
    visibleProvider: () -> Boolean = { false },
    modifier: Modifier = Modifier,
    animateLevel: Int = 1,
    initialOffset: (fullSize: IntSize) -> IntOffset = { fullSize -> IntOffset(fullSize.width / 4, 100) },
    targetOffset: (fullSize: IntSize) -> IntOffset = { IntOffset(-180, 50) },
    content: @Composable () -> Unit,
) {
    val applyedAnimateLevel = if(android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q || DevicePerformance.isLowPerformance) 0 else animateLevel

    if (applyedAnimateLevel > 0) {
        var enter =  fadeIn(animationSpec = tween(ANIM_DURATION))
        var exit  = fadeOut(animationSpec = tween(ANIM_DURATION))

        if (applyedAnimateLevel.contains(3)){
            enter =  enter + slideIn(animationSpec = tween(ANIM_DURATION), initialOffset = { fullSize -> initialOffset(fullSize) })
            exit = exit + slideOut(animationSpec = tween(ANIM_DURATION), targetOffset = { fullSize -> targetOffset(fullSize) })
        }

        if (applyedAnimateLevel.contains(5)){
            enter = enter + slideInHorizontally(animationSpec = tween(ANIM_DURATION))
            exit = exit + slideOutHorizontally(animationSpec = tween(ANIM_DURATION))
        }

        if (applyedAnimateLevel.contains(7)){
            enter = enter + slideInVertically(animationSpec = tween(ANIM_DURATION))
            exit = exit + slideOutVertically(animationSpec = tween(ANIM_DURATION))
        }

        if (applyedAnimateLevel.contains(9)){
            enter = enter +expandIn(animationSpec = tween(ANIM_DURATION))
            exit = exit +shrinkOut(animationSpec = tween(ANIM_DURATION))
        }

        if (applyedAnimateLevel.contains(11)){
            enter = enter +expandHorizontally(animationSpec = tween(ANIM_DURATION))
            exit = exit +shrinkHorizontally(animationSpec = tween(ANIM_DURATION))
        }

        if (applyedAnimateLevel.contains(13)){
            enter = enter +expandVertically(animationSpec = tween(ANIM_DURATION))
            exit = exit +shrinkVertically(animationSpec = tween(ANIM_DURATION))
        }

        AnimatedVisibility(
            visibleProvider(),
            modifier = modifier,
            enter = enter,
            exit = exit
        ) { content() }
    } else {
        if (visibleProvider()) content()
    }
}

private fun Int.contains(flag: Int): Boolean {
    return this and flag == flag
}