package top.yogiczy.mytv.tv.ui.material

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.ui.Modifier
import androidx.compose.runtime.Composable

@Composable
fun Visibility(
    visibleProvider: () -> Boolean = { false },
    modifier: Modifier = Modifier,
    animated: Boolean = true,
    enter: EnterTransition = fadeIn() + scaleIn(),
    exit: ExitTransition = fadeOut() + scaleOut(),
    content: @Composable () -> Unit,
) {
    if (animated) {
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