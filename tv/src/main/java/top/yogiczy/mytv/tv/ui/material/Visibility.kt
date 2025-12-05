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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.runtime.Composable

@Composable
fun Visibility(
    visibleProvider: () -> Boolean = { false },
    modifier: Modifier = Modifier,
    animateLevel: Int = 1,
    initialOffset: (fullSize: IntSize) -> IntOffset = { fullSize -> IntOffset(fullSize.width / 4, 100) },
    targetOffset: (fullSize: IntSize) -> IntOffset = { IntOffset(-180, 50) },
    content: @Composable () -> Unit,
) {
    val applyedAnimateLevel = if(android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q) 0 else animateLevel // below Android 10 no animation

    if (applyedAnimateLevel > 0) {
        var enter =  fadeIn()
        var exit  = fadeOut()

        if (applyedAnimateLevel.contains(3)){
            enter =  enter + slideIn(initialOffset = { fullSize -> initialOffset(fullSize) })
            exit = exit + slideOut(targetOffset = { fullSize -> targetOffset(fullSize) })
        }

        if (applyedAnimateLevel.contains(5)){
            enter = enter + slideInHorizontally()
            exit = exit + slideOutHorizontally()
        }

        if (applyedAnimateLevel.contains(7)){
            enter = enter + slideInVertically()
            exit = exit + slideOutVertically()
        }

        if (applyedAnimateLevel.contains(9)){
            enter = enter +expandIn()
            exit = exit +shrinkOut()
        }

        if (applyedAnimateLevel.contains(11)){
            enter = enter +expandHorizontally()
            exit = exit +shrinkHorizontally()
        }

        if (applyedAnimateLevel.contains(13)){
            enter = enter +expandVertically()
            exit = exit +shrinkVertically()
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