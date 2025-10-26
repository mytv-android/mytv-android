package top.yogiczy.mytv.tv.ui.material

import androidx.compose.animation.animateColor
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.core.animateDp
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.material3.Surface as M3Surface
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import top.yogiczy.mytv.tv.ui.utils.ifElse
@Composable
fun Surface(
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    enabled: Boolean = true,
    tonalElevation: Dp = 0.dp,
    shape: Shape = MaterialTheme.shapes.medium,
    focusedShape: Shape = shape,
    color: Color = MaterialTheme.colorScheme.surface,
    focusedColor: Color = color,
    contentColor: Color = contentColorFor(color),
    focusedContentColor: Color = contentColorFor(focusedColor),
    border: BorderStroke? = null,
    focusedBorder: BorderStroke? = border,
    shadowElevation: Dp = 0.dp,
    focusedShadowElevation: Dp = shadowElevation,
    interactionSource: MutableInteractionSource = MutableInteractionSource(),
    content: @Composable BoxScope.() -> Unit
){
    val isFocused = interactionSource.collectIsFocusedAsState().value

    val focusTransition: Transition<Boolean> = updateTransition(targetState = isFocused, label = "SurfaceFocusTransition")
    val animatedColor by focusTransition.animateColor(transitionSpec = { tween(200) }, label = "bgColor") {
        if (it) focusedColor else color
    }
    val animatedContentColor by focusTransition.animateColor(transitionSpec = { tween(200) }, label = "fgColor") {
        if (it) focusedContentColor else contentColor
    }
    val animatedShadowElevation by focusTransition.animateDp(transitionSpec = { tween(200) }, label = "shadow") {
        if (it) focusedShadowElevation else shadowElevation
    }
    val shape = if (isFocused) focusedShape else shape
    val border = if (isFocused) focusedBorder else border
    M3Surface(
        modifier = modifier.focusable(interactionSource = interactionSource),
        enabled = enabled,
        onClick = onClick,
        shape = shape,
        color = animatedColor,
        contentColor = animatedContentColor,
        tonalElevation = tonalElevation,
        shadowElevation = animatedShadowElevation,
        border = border,
        interactionSource = interactionSource,
    ){
        Box(content = content)
    }
}

@Composable
fun Surface(
    modifier: Modifier = Modifier,
    isFocusable: Boolean = false,
    tonalElevation: Dp = 0.dp,
    shape: Shape = if (isFocusable) MaterialTheme.shapes.medium else RectangleShape,
    focusedShape: Shape = shape,
    color: Color = MaterialTheme.colorScheme.surface,
    focusedColor: Color = color,
    contentColor: Color = contentColorFor(color),
    focusedContentColor: Color = contentColorFor(focusedColor),
    border: BorderStroke? = null,
    focusedBorder: BorderStroke? = border,
    shadowElevation: Dp = 0.dp,
    focusedShadowElevation: Dp = shadowElevation,
    content: @Composable BoxScope.() -> Unit
){
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused = if(isFocusable) interactionSource.collectIsFocusedAsState().value else false
    val focusTransition: Transition<Boolean> = updateTransition(targetState = isFocused, label = "SurfaceFocusTransition")
    val animatedColor by focusTransition.animateColor(transitionSpec = { tween(200) }, label = "bgColor") {
        if (it) focusedColor else color
    }
    val animatedContentColor by focusTransition.animateColor(transitionSpec = { tween(200) }, label = "fgColor") {
        if (it) focusedContentColor else contentColor
    }
    val animatedShadowElevation by focusTransition.animateDp(transitionSpec = { tween(200) }, label = "shadow") {
        if (it) focusedShadowElevation else shadowElevation
    }
    val shape = if (isFocused) focusedShape else shape
    val border = if (isFocused) focusedBorder else border
    M3Surface(
        modifier = modifier.ifElse(isFocusable, Modifier.focusable(interactionSource = interactionSource)),
        shape = shape,
        color = animatedColor,
        contentColor = animatedContentColor,
        tonalElevation = tonalElevation,
        shadowElevation = animatedShadowElevation,
        border = border,
    ){
        Box(content = content)
    }
}