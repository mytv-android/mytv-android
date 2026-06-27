package top.yogiczy.mytv.tv.ui.screensold.videoplayercontroller.components

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconButtonShapes
import top.yogiczy.mytv.tv.ui.theme.LocalDynamicCinemaTokens
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun VideoPlayerControllerBtn(
    modifier: Modifier = Modifier,
    shape: Shape = CircleShape,
    focusedShape: Shape = CircleShape,
    pressedShape: Shape = CircleShape,
    onSelect: () -> Unit = {},
    content: @Composable () -> Unit,
) {
    var isFocused by remember { mutableStateOf(false) }
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val shapes = if (isFocused) {
        IconButtonShapes(focusedShape, pressedShape)
    } else {
        IconButtonShapes(shape, pressedShape)
    }

    val colors = if (isFocused) {
        IconButtonDefaults.iconButtonColors().copy(
            containerColor = dynamicCinema.focus.container,
            contentColor = dynamicCinema.focus.content,
        )
    } else {
        IconButtonDefaults.iconButtonColors().copy(
            containerColor = dynamicCinema.surfaces.content,
            contentColor = dynamicCinema.surfaces.overlayContent,
        )
    }
    IconButton(
        modifier = modifier
            .onFocusChanged { isFocused = it.hasFocus }
            .handleKeyEvents(onSelect = onSelect),
        shapes = shapes,
        colors = colors,
        onClick = {},
    ) {
        content()
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun VideoPlayerControllerBtn(
    modifier: Modifier = Modifier,
    imageVector: ImageVector,
    shape: Shape = CircleShape,
    focusedShape: Shape = CircleShape,
    pressedShape: Shape = CircleShape,
    onSelect: () -> Unit = {},
) {
    VideoPlayerControllerBtn(
        modifier = modifier,
        shape = shape,
        focusedShape = focusedShape,
        pressedShape = pressedShape,
        onSelect = onSelect,
        content = { Icon(imageVector = imageVector, contentDescription = null) },
    )
}
